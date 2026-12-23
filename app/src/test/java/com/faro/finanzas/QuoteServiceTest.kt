package com.faro.finanzas

import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.model.Purchase
import com.faro.finanzas.quotes.QuoteCacheStore
import com.faro.finanzas.quotes.QuoteEligibility
import com.faro.finanzas.quotes.QuoteException
import com.faro.finanzas.quotes.QuoteHttpException
import com.faro.finanzas.quotes.QuoteLookupResult
import com.faro.finanzas.quotes.QuoteService
import com.faro.finanzas.quotes.QuoteTransport
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.nio.file.Files
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class QuoteServiceTest {
    private class FakeTransport(
        private val handler: (String, String?) -> String,
    ) : QuoteTransport {
        val requests = mutableListOf<Pair<String, String?>>()
        override suspend fun get(url: String, referer: String?): String {
            requests += url to referer
            return handler(url, referer)
        }
    }

    private fun bd(text: String) = BigDecimal(text)

    private fun assertDecimalEquals(expected: String, actual: BigDecimal) {
        assertEquals(0, bd(expected).compareTo(actual))
    }

    private fun asset(
        category: AssetCategory,
        name: String = "Activo",
        symbol: String = "",
        isin: String = "",
        price: String = "10",
        updatedAt: Long = 0L,
        source: String = "",
    ) = Asset(
        id = "a1",
        name = name,
        symbol = symbol,
        category = category,
        currentPrice = bd(price),
        purchases = listOf(
            Purchase(
                id = "p1",
                quantity = bd("1"),
                unitPrice = bd("10"),
                date = "2025-01-01",
            ),
        ),
        isin = isin,
        priceUpdatedAt = updatedAt,
        priceSource = source,
    )

    private fun assertQuoteError(expectedSubstring: String, block: suspend () -> Unit) {
        try {
            runBlocking { block() }
            fail("Expected QuoteException containing «$expectedSubstring»")
        } catch (e: QuoteException) {
            val message = e.message.orEmpty()
            assertTrue("Mensaje inesperado: $message", message.contains(expectedSubstring))
        }
    }

    // ------------------------------------------------------------ Eligibility

    @Test
    fun `eligibility allows only online priced categories and resolves identifiers`() {
        assertTrue(QuoteEligibility.supportsOnlineQuotes(AssetCategory.ETF))
        assertTrue(QuoteEligibility.supportsOnlineQuotes(AssetCategory.FUND))
        assertTrue(QuoteEligibility.supportsOnlineQuotes(AssetCategory.CRYPTO))
        assertFalse(QuoteEligibility.supportsOnlineQuotes(AssetCategory.FIAT))
        assertFalse(QuoteEligibility.supportsOnlineQuotes(AssetCategory.DEPOSIT))
        assertFalse(QuoteEligibility.supportsOnlineQuotes(AssetCategory.OTHER))

        assertEquals("IE00B4L5Y983", QuoteEligibility.etfIsin(" ie00b4l5y983 ", "VWCE"))
        assertEquals("IE00B4L5Y983", QuoteEligibility.etfIsin("", "IE00B4L5Y983"))
        assertNull(QuoteEligibility.etfIsin("", "VWCE"))
        assertNull(QuoteEligibility.etfIsin("NO-ES-ISIN", "VWCE"))
        assertEquals("IE00B4L5Y983", QuoteEligibility.fundIsin("ie00b4l5y983"))
        assertNull(QuoteEligibility.fundIsin("VWCE"))

        assertEquals("btc", QuoteEligibility.symbolQuery(" btc ", "Bitcoin"))
        assertEquals("Bitcoin", QuoteEligibility.symbolQuery("", " Bitcoin "))

        assertEquals(
            "IE00B4L5Y983",
            QuoteEligibility.lookupIdentifier(AssetCategory.ETF, "", "VWCE", "IE00B4L5Y983"),
        )
        assertEquals(
            "IE00B4L5Y983",
            QuoteEligibility.lookupIdentifier(AssetCategory.FUND, "", "IE00B4L5Y983", ""),
        )
        assertEquals(
            "BTC",
            QuoteEligibility.lookupIdentifier(AssetCategory.CRYPTO, "Bitcoin", "BTC", ""),
        )
        assertEquals(
            "Bitcoin",
            QuoteEligibility.lookupIdentifier(AssetCategory.CRYPTO, "Bitcoin", "", ""),
        )
        assertNull(QuoteEligibility.lookupIdentifier(AssetCategory.OTHER, "Plan", "PLAN", ""))

        assertEquals(
            "ETF:IE00B4L5Y983",
            QuoteEligibility.quoteKey(AssetCategory.ETF, "", "VWCE", "ie00b4l5y983"),
        )
        assertEquals(
            "CRYPTO:BTC",
            QuoteEligibility.quoteKey(AssetCategory.CRYPTO, "Bitcoin", "btc", ""),
        )
        assertNull(QuoteEligibility.quoteKey(AssetCategory.FUND, "", "VWCE", ""))
        assertNull(QuoteEligibility.quoteKey(AssetCategory.OTHER, "Plan", "PLAN", ""))

        assertTrue(
            QuoteEligibility.canUpdateOnline(
                asset(AssetCategory.ETF, symbol = "VWCE", isin = "IE00B4L5Y983"),
            ),
        )
        assertFalse(
            QuoteEligibility.canUpdateOnline(asset(AssetCategory.ETF, symbol = "VWCE")),
        )
        assertTrue(QuoteEligibility.canUpdateOnline(asset(AssetCategory.CRYPTO, symbol = "BTC")))
        assertTrue(
            QuoteEligibility.canUpdateOnline(asset(AssetCategory.CRYPTO, name = "Bitcoin")),
        )
        assertFalse(QuoteEligibility.canUpdateOnline(asset(AssetCategory.FIAT)))

        assertTrue(QuoteEligibility.isPendingQuote(asset(AssetCategory.CRYPTO, symbol = "BTC", price = "0")))
        assertFalse(QuoteEligibility.isPendingQuote(asset(AssetCategory.CRYPTO, symbol = "BTC", price = "1")))
        assertFalse(QuoteEligibility.isPendingQuote(asset(AssetCategory.FIAT, price = "0")))

        val now = 10_000_000L
        val interval = 900_000L
        val fresh = asset(AssetCategory.CRYPTO, symbol = "BTC", updatedAt = now - 1000L)
        val stale = asset(AssetCategory.CRYPTO, symbol = "BTC", updatedAt = now - interval)
        val never = asset(AssetCategory.CRYPTO, symbol = "BTC", updatedAt = 0L)
        assertFalse(QuoteEligibility.needsRefresh(fresh, now, interval))
        assertTrue(QuoteEligibility.needsRefresh(stale, now, interval))
        assertTrue(QuoteEligibility.needsRefresh(never, now, interval))
        assertFalse(
            QuoteEligibility.needsRefresh(
                asset(AssetCategory.FIAT, updatedAt = 0L),
                now,
                interval,
            ),
        )

        assertTrue(QuoteEligibility.missingIdentifierMessage(AssetCategory.ETF).contains("ISIN"))
        assertTrue(QuoteEligibility.missingIdentifierMessage(AssetCategory.FUND).contains("ISIN"))
        assertTrue(QuoteEligibility.missingIdentifierMessage(AssetCategory.CRYPTO).contains("ticker"))
        assertTrue(QuoteEligibility.missingIdentifierMessage(AssetCategory.FIAT).contains("no tiene"))
    }

    // ------------------------------------------------------------------ Crypto

    @Test
    fun `crypto quote uses known CoinGecko id in the requested base currency`() {
        val transport = FakeTransport { url, referer ->
            assertEquals(
                "https://api.coingecko.com/api/v3/simple/price" +
                    "?ids=bitcoin&vs_currencies=eur&include_last_updated_at=true",
                url,
            )
            assertNull(referer)
            """{"bitcoin":{"eur":41059.5,"last_updated_at":123}}"""
        }
        val service = QuoteService(transport) { 1_700_000_000_000L }
        val result = runBlocking {
            service.fetchDraftQuote(AssetCategory.CRYPTO, "Bitcoin", "btc", "", "EUR")
        }
        assertDecimalEquals("41059.5", result.price)
        assertEquals("CoinGecko", result.source)
        assertDecimalEquals("41059.5", result.nativePrice)
        assertEquals("EUR", result.nativeCurrency)
        assertEquals(1_700_000_000_000L, result.fetchedAt)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `crypto asset quote uses symbol and base currency from settings`() {
        val transport = FakeTransport { url, _ ->
            assertTrue(url.contains("ids=bitcoin"))
            assertTrue(url.contains("vs_currencies=usd"))
            """{"bitcoin":{"usd":"95000.123456789"}}"""
        }
        val service = QuoteService(transport) { 42L }
        val result = runBlocking {
            service.fetchAssetQuote(asset(AssetCategory.CRYPTO, symbol = "BTC"), "USD")
        }
        // Normalized to the maximum 8 decimals used by Faro.
        assertDecimalEquals("95000.12345679", result.price)
        assertEquals("USD", result.nativeCurrency)
        assertEquals(42L, result.fetchedAt)
    }

    @Test
    fun `unknown crypto ticker is resolved through CoinGecko search and cached`() {
        val transport = FakeTransport { url, _ ->
            when {
                url == "https://api.coingecko.com/api/v3/search?query=pepe2" ->
                    """{"coins":[{"id":"other","symbol":"OTHER","name":"Other"},{"id":"pepe-2-0","symbol":"PEPE2","name":"Pepe 2.0"}]}"""
                url == "https://api.coingecko.com/api/v3/simple/price?ids=pepe-2-0&vs_currencies=usd&include_last_updated_at=true" ->
                    """{"pepe-2-0":{"usd":0.00001234}}"""
                else -> throw IllegalStateException("URL inesperada: $url")
            }
        }
        val service = QuoteService(transport) { 100L }
        val result = runBlocking {
            service.fetchDraftQuote(AssetCategory.CRYPTO, "", "pepe2", "", "USD")
        }
        assertDecimalEquals("0.00001234", result.price)
        assertEquals("CoinGecko", result.source)
        assertEquals(2, transport.requests.size)

        // The resolved id is cached; the next lookup skips /search.
        val second = runBlocking {
            service.fetchDraftQuote(AssetCategory.CRYPTO, "", "pepe2", "", "USD")
        }
        assertDecimalEquals("0.00001234", second.price)
        assertEquals(3, transport.requests.size)
        assertEquals(1, transport.requests.count { it.first.contains("/search?") })
    }

    // -------------------------------------------------------------- ETF / ETC

    @Test
    fun `etf quote uses justETF in a supported currency and stores provenance`() {
        val transport = FakeTransport { url, referer ->
            assertEquals(
                "https://www.justetf.com/api/etfs/IE00B4L5Y983/quote?currency=USD&locale=en",
                url,
            )
            assertEquals(
                "https://www.justetf.com/en/etf-profile.html?isin=IE00B4L5Y983",
                referer,
            )
            """{"latestQuote":{"raw":124.33,"localized":"124.33"},"quoteTradingVenue":"XETRA"}"""
        }
        val service = QuoteService(transport) { 1_700_000_000_000L }
        val result = runBlocking {
            service.fetchAssetQuote(
                asset(AssetCategory.ETF, symbol = "VWCE", isin = "IE00B4L5Y983"),
                "USD",
            )
        }
        assertDecimalEquals("124.33", result.price)
        assertEquals("justETF · XETRA", result.source)
        assertDecimalEquals("124.33", result.nativePrice)
        assertEquals("USD", result.nativeCurrency)
        assertEquals(1_700_000_000_000L, result.fetchedAt)
    }

    @Test
    fun `etf quote in another currency converts with FX and caches the rates`() {
        var now = 1_000_000_000_000L
        val transport = FakeTransport { url, _ ->
            when {
                url.startsWith("https://www.justetf.com/api/etfs/IE00B4L5Y983/quote") -> {
                    assertTrue(url.contains("currency=EUR"))
                    """{"latestQuote":{"raw":100},"quoteTradingVenue":"XETRA"}"""
                }
                url == "https://open.er-api.com/v6/latest/EUR" ->
                    """{"result":"success","base_code":"EUR","rates":{"MXN":20,"USD":1.1}}"""
                else -> throw IllegalStateException("URL inesperada: $url")
            }
        }
        val service = QuoteService(transport) { now }
        val raw = asset(AssetCategory.ETF, symbol = "VWCE", isin = "IE00B4L5Y983")

        val first = runBlocking { service.fetchAssetQuote(raw, "MXN") }
        assertDecimalEquals("2000", first.price)
        assertEquals("justETF · XETRA", first.source)
        assertDecimalEquals("100", first.nativePrice)
        assertEquals("EUR", first.nativeCurrency)
        assertEquals(1, transport.requests.count { it.first.contains("open.er-api.com") })

        // Within the 6h cache window the FX endpoint is not called again.
        now += 60_000L
        val second = runBlocking { service.fetchAssetQuote(raw, "MXN") }
        assertDecimalEquals("2000", second.price)
        assertEquals(1, transport.requests.count { it.first.contains("open.er-api.com") })

        // After 6h the rates are refreshed.
        now += 6 * 60 * 60 * 1000L
        val third = runBlocking { service.fetchAssetQuote(raw, "MXN") }
        assertDecimalEquals("2000", third.price)
        assertEquals(2, transport.requests.count { it.first.contains("open.er-api.com") })
    }

    // ------------------------------------------------------------------- Funds

    @Test
    fun `fund quote uses Onvista search, NAV quote and FX conversion`() {
        val transport = FakeTransport { url, _ ->
            when (url) {
                "https://api.onvista.de/api/v1/instruments/search?searchValue=IE00B03HCZ61" ->
                    """{"list":[
                        {"isin":"ES0000000000","entityType":"FUND","entityValue":"999"},
                        {"isin":"IE00B03HCZ61","entityType":"FUND","entityValue":"12534153"}
                    ]}"""
                "https://api.onvista.de/api/v1/instruments/FUND/12534153/quote" ->
                    """{"last":60.7011,"isoCurrency":"USD","codeQualityPrice":"RLT"}"""
                "https://open.er-api.com/v6/latest/USD" ->
                    """{"result":"success","base_code":"USD","rates":{"EUR":0.92}}"""
                else -> throw IllegalStateException("URL inesperada: $url")
            }
        }
        val service = QuoteService(transport) { 555L }
        val result = runBlocking {
            service.fetchDraftQuote(AssetCategory.FUND, "Vanguard", "IE00B03HCZ61", "", "EUR")
        }
        assertDecimalEquals("55.845012", result.price)
        assertEquals("Onvista · valor liquidativo", result.source)
        assertDecimalEquals("60.7011", result.nativePrice)
        assertEquals("USD", result.nativeCurrency)
        assertEquals(555L, result.fetchedAt)
        assertEquals(3, transport.requests.size)
    }

    @Test
    fun `fund quote in the same currency does not call FX`() {
        val transport = FakeTransport { url, _ ->
            when {
                url.contains("/instruments/search?searchValue=IE00B03HCZ61") ->
                    """{"list":[{"isin":"IE00B03HCZ61","entityType":"FUND","entityValue":"12534153"}]}"""
                url.endsWith("/instruments/FUND/12534153/quote") ->
                    """{"last":"60,7011","isoCurrency":"EUR","codeQualityPrice":"DLY"}"""
                else -> throw IllegalStateException("URL inesperada: $url")
            }
        }
        val service = QuoteService(transport) { 777L }
        val result = runBlocking {
            service.fetchDraftQuote(AssetCategory.FUND, "Vanguard", "IE00B03HCZ61", "", "EUR")
        }
        assertDecimalEquals("60.7011", result.price)
        assertEquals("Onvista", result.source)
        assertEquals("EUR", result.nativeCurrency)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun `same quote identity follows effective identifier including crypto name fallback`() {
        assertTrue(
            QuoteEligibility.sameQuoteIdentity(
                AssetCategory.CRYPTO, "Bitcoin", "", "",
                AssetCategory.CRYPTO, "bitcoin", "", "",
            ),
        )
        assertFalse(
            QuoteEligibility.sameQuoteIdentity(
                AssetCategory.CRYPTO, "Bitcoin", "", "",
                AssetCategory.CRYPTO, "Ethereum", "", "",
            ),
        )
        assertTrue(
            QuoteEligibility.sameQuoteIdentity(
                AssetCategory.CRYPTO, "Bitcoin", "BTC", "",
                AssetCategory.CRYPTO, "Bitcoin renombrado", "btc", "",
            ),
        )
        assertFalse(
            QuoteEligibility.sameQuoteIdentity(
                AssetCategory.CRYPTO, "Bitcoin", "BTC", "",
                AssetCategory.CRYPTO, "Bitcoin", "ETH", "",
            ),
        )
        assertTrue(
            QuoteEligibility.sameQuoteIdentity(
                AssetCategory.ETF, "World", "VWCE", "IE00B4L5Y983",
                AssetCategory.ETF, "MSCI World", "VWCE", "IE00B4L5Y983",
            ),
        )
        assertFalse(
            QuoteEligibility.sameQuoteIdentity(
                AssetCategory.ETF, "World", "VWCE", "IE00B4L5Y983",
                AssetCategory.ETF, "World", "VWCE", "",
            ),
        )
        assertTrue(
            QuoteEligibility.sameQuoteIdentity(
                AssetCategory.FUND, "Fondo", "IE00B03HCZ61", "",
                AssetCategory.FUND, "Fondo renombrado", "IE00B03HCZ61", "",
            ),
        )
        assertFalse(
            QuoteEligibility.sameQuoteIdentity(
                AssetCategory.ETF, "World", "VWCE", "IE00B4L5Y983",
                AssetCategory.FUND, "Fondo", "IE00B4L5Y983", "",
            ),
        )
        assertTrue(
            QuoteEligibility.sameQuoteIdentity(
                AssetCategory.FIAT, "Cuenta", "Banco", "",
                AssetCategory.FIAT, "Cuenta nómina", "Banco", "",
            ),
        )
        assertFalse(
            QuoteEligibility.sameQuoteIdentity(
                AssetCategory.DEPOSIT, "Depósito", "Banco", "",
                AssetCategory.FIAT, "Cuenta", "Banco", "",
            ),
        )
    }

    @Test
    fun `exchange rate converts between currencies and rejects unsupported ones`() {
        val transport = FakeTransport { url, _ ->
            when (url) {
                "https://open.er-api.com/v6/latest/EUR" ->
                    """{"result":"success","base_code":"EUR","rates":{"EUR":1,"USD":1.08,"GBP":0.85}}"""
                else -> throw IllegalStateException("URL inesperada: $url")
            }
        }
        val service = QuoteService(transport) { 500L }
        runBlocking {
            assertDecimalEquals("1", service.exchangeRate("eur", "EUR"))
            assertDecimalEquals("1.08", service.exchangeRate("EUR", "usd"))
            assertDecimalEquals("1.08", service.exchangeRate("eur", "USD"))
        }
        // Rates are cached: only one FX request despite three calls.
        assertEquals(1, transport.requests.size)
        assertQuoteError("divisa no soportada") {
            service.exchangeRate("EUR", "XYZ")
        }
        assertQuoteError("No se pudo obtener el tipo de cambio") {
            QuoteService(FakeTransport { _, _ -> """{"result":"error"}""" })
                .exchangeRate("EUR", "USD")
        }
    }

    // ------------------------------------------------------------------ Errors

    @Test
    fun `unsupported categories and missing identifiers fail with clear messages`() {
        val service = QuoteService(FakeTransport { _, _ -> "{}" })
        assertQuoteError("no tiene cotización online") {
            service.fetchDraftQuote(AssetCategory.FIAT, "Cuenta", "Banco", "", "EUR")
        }
        assertQuoteError("ISIN") {
            service.fetchDraftQuote(AssetCategory.ETF, "MSCI World", "VWCE", "", "EUR")
        }
        assertQuoteError("ISIN") {
            service.fetchDraftQuote(AssetCategory.FUND, "Fondo", "VWCE", "", "EUR")
        }
        assertQuoteError("ticker") {
            service.fetchDraftQuote(AssetCategory.CRYPTO, "", "", "", "EUR")
        }
    }

    @Test
    fun `provider HTTP and network failures map to Spanish messages`() {
        fun serviceFailing(error: Throwable) = QuoteService(
            FakeTransport { _, _ -> throw error },
            retryDelay = {},
        ) { 1L }

        assertQuoteError("No se encontró ningún ETF/ETC con ISIN IE00B4L5Y983") {
            serviceFailing(QuoteHttpException(404)).fetchDraftQuote(
                AssetCategory.ETF,
                "MSCI World",
                "VWCE",
                "IE00B4L5Y983",
                "EUR",
            )
        }
        assertQuoteError("ha limitado las consultas") {
            serviceFailing(QuoteHttpException(429)).fetchDraftQuote(
                AssetCategory.CRYPTO,
                "Bitcoin",
                "BTC",
                "",
                "EUR",
            )
        }
        assertQuoteError("no está disponible ahora mismo") {
            serviceFailing(QuoteHttpException(503)).fetchDraftQuote(
                AssetCategory.CRYPTO,
                "Bitcoin",
                "BTC",
                "",
                "EUR",
            )
        }
        assertQuoteError("No se pudo conectar con CoinGecko") {
            serviceFailing(IOException("timeout")).fetchDraftQuote(
                AssetCategory.CRYPTO,
                "Bitcoin",
                "BTC",
                "",
                "EUR",
            )
        }
        assertQuoteError("respuesta no válida") {
            QuoteService(FakeTransport { _, _ -> "{\"broken\":" }).fetchDraftQuote(
                AssetCategory.CRYPTO,
                "Bitcoin",
                "BTC",
                "",
                "EUR",
            )
        }
    }

    @Test
    fun `provider error bodies and invalid prices are rejected`() {
        assertQuoteError("ha limitado las consultas") {
            QuoteService(
                FakeTransport { _, _ -> """{"ERROR":"TOO_MANY_REQUESTS"}""" },
                retryDelay = {},
            ).fetchDraftQuote(AssetCategory.FUND, "Fondo", "IE00B03HCZ61", "", "EUR")
        }
        assertQuoteError("Onvista devolvió un error") {
            QuoteService(
                FakeTransport { _, _ -> """{"ERROR":"SOMETHING_ELSE"}""" },
            ).fetchDraftQuote(AssetCategory.FUND, "Fondo", "IE00B03HCZ61", "", "EUR")
        }
        assertQuoteError("No se encontró el fondo con ISIN IE00B03HCZ61") {
            QuoteService(
                FakeTransport { _, _ -> """{"list":[]}""" },
            ).fetchDraftQuote(AssetCategory.FUND, "Fondo", "IE00B03HCZ61", "", "EUR")
        }
        assertQuoteError("precio no válido") {
            QuoteService(
                FakeTransport { url, _ ->
                    if (url.contains("/search")) {
                        """{"list":[{"isin":"IE00B03HCZ61","entityType":"FUND","entityValue":"1"}]}"""
                    } else {
                        """{"last":0,"isoCurrency":"EUR"}"""
                    }
                },
            ).fetchDraftQuote(AssetCategory.FUND, "Fondo", "IE00B03HCZ61", "", "EUR")
        }
        assertQuoteError("no indicó la divisa") {
            QuoteService(
                FakeTransport { url, _ ->
                    if (url.contains("/search")) {
                        """{"list":[{"isin":"IE00B03HCZ61","entityType":"FUND","entityValue":"1"}]}"""
                    } else {
                        """{"last":10}"""
                    }
                },
            ).fetchDraftQuote(AssetCategory.FUND, "Fondo", "IE00B03HCZ61", "", "EUR")
        }
        assertQuoteError("divisa no soportada") {
            QuoteService(
                FakeTransport { url, _ ->
                    when {
                        url.startsWith("https://www.justetf.com") -> """{"latestQuote":{"raw":10}}"""
                        url.contains("open.er-api.com") -> """{"result":"success","rates":{"EUR":1}}"""
                        else -> "{}"
                    }
                },
            ).fetchDraftQuote(
                AssetCategory.ETF,
                "MSCI World",
                "VWCE",
                "IE00B4L5Y983",
                "MXN",
            )
        }
    }

    @Test
    fun `batch crypto quotes share one request and cache all prices with provider timestamps`() {
        val dir = Files.createTempDirectory("faro-batch-quotes").toFile()
        try {
            val store = QuoteCacheStore(File(dir, "quote_cache.json"))
            val transport = FakeTransport { url, _ ->
                assertEquals(
                    "https://api.coingecko.com/api/v3/simple/price" +
                        "?ids=bitcoin,ethereum&vs_currencies=eur&include_last_updated_at=true",
                    url,
                )
                """{
                    "bitcoin":{"eur":41000,"last_updated_at":1700000000},
                    "ethereum":{"eur":2200,"last_updated_at":1700000010}
                }"""
            }
            val service = QuoteService(transport, store) { 1_700_000_100_000L }
            val btc = asset(AssetCategory.CRYPTO, name = "Bitcoin", symbol = "BTC").copy(id = "btc")
            val eth = asset(AssetCategory.CRYPTO, name = "Ethereum", symbol = "ETH").copy(id = "eth")
            val results = runBlocking { service.fetchCryptoQuotes(listOf(btc, eth), "EUR") }

            assertEquals(1, transport.requests.size)
            val btcQuote = (results["btc"] as QuoteLookupResult.Success).quote
            val ethQuote = (results["eth"] as QuoteLookupResult.Success).quote
            assertDecimalEquals("41000", btcQuote.price)
            assertDecimalEquals("2200", ethQuote.price)
            assertEquals(1_700_000_000_000L, btcQuote.fetchedAt)
            assertEquals(1_700_000_010_000L, ethQuote.fetchedAt)
            assertEquals(1_700_000_000_000L, store.getQuote("CRYPTO:BTC", "EUR")?.updatedAt)
            assertEquals(1_700_000_010_000L, store.getQuote("CRYPTO:ETH", "EUR")?.updatedAt)

            val reloaded = QuoteCacheStore(File(dir, "quote_cache.json"))
            assertDecimalEquals("41000", reloaded.getQuote("CRYPTO:BTC", "EUR")!!.price)
            assertDecimalEquals("2200", reloaded.getQuote("CRYPTO:ETH", "EUR")!!.price)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `fund instrument coordinates are cached and reused without searching again`() {
        val dir = Files.createTempDirectory("faro-fund-cache").toFile()
        try {
            val file = File(dir, "quote_cache.json")
            val transport = FakeTransport { url, _ ->
                when (url) {
                    "https://api.onvista.de/api/v1/instruments/search?searchValue=IE00B03HCZ61" ->
                        """{"list":[{"isin":"IE00B03HCZ61","entityType":"FUND","entityValue":"12534153"}]}"""
                    "https://api.onvista.de/api/v1/instruments/FUND/12534153/quote" ->
                        """{"last":"60,7011","isoCurrency":"EUR"}"""
                    else -> throw IllegalStateException("URL inesperada: $url")
                }
            }
            val firstStore = QuoteCacheStore(file)
            val firstService = QuoteService(transport, firstStore) { 100L }
            val fund = asset(AssetCategory.FUND, name = "Vanguard", symbol = "IE00B03HCZ61")
            val first = runBlocking { firstService.fetchAssetQuote(fund, "EUR") }
            assertDecimalEquals("60.7011", first.price)
            assertEquals("FUND|12534153", firstStore.getFundInstrumentId("ie00b03hcz61"))
            assertEquals(2, transport.requests.size)

            // A new service/store simulates an app restart: only the quote is requested.
            val secondStore = QuoteCacheStore(file)
            val secondService = QuoteService(transport, secondStore) { 200L }
            val second = runBlocking { secondService.fetchAssetQuote(fund, "EUR") }
            assertDecimalEquals("60.7011", second.price)
            assertEquals(3, transport.requests.size)
            assertEquals(1, transport.requests.count { it.first.contains("/search") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `provider timestamps are used when plausible and ignored when invalid or future`() {
        val now = Instant.parse("2025-02-01T00:00:00Z").toEpochMilli()
        val etfTime = Instant.parse("2025-01-02T03:04:05Z").toEpochMilli()
        val etfTransport = FakeTransport { _, _ ->
            """{"latestQuote":{"raw":124.33,"datetime":"2025-01-02T03:04:05Z"}}"""
        }
        val etfService = QuoteService(etfTransport, retryDelay = {}) { now }
        val etf = runBlocking {
            etfService.fetchAssetQuote(
                asset(AssetCategory.ETF, symbol = "VWCE", isin = "IE00B4L5Y983"),
                "EUR",
            )
        }
        assertEquals(etfTime, etf.fetchedAt)

        val fundTime = Instant.parse("2025-01-03T04:05:06Z").toEpochMilli()
        val fundTransport = FakeTransport { url, _ ->
            if (url.contains("/search")) {
                """{"list":[{"isin":"IE00B03HCZ61","entityType":"FUND","entityValue":"1"}]}"""
            } else {
                """{"last":60.7,"isoCurrency":"EUR","date":"2025-01-03T04:05:06Z"}"""
            }
        }
        val fundService = QuoteService(fundTransport, retryDelay = {}) { now }
        val fund = runBlocking {
            fundService.fetchAssetQuote(asset(AssetCategory.FUND, symbol = "IE00B03HCZ61"), "EUR")
        }
        assertEquals(fundTime, fund.fetchedAt)

        val futureTransport = FakeTransport { _, _ ->
            """{"latestQuote":{"raw":10,"datetime":"2030-01-01T00:00:00Z"}}"""
        }
        val futureService = QuoteService(futureTransport, retryDelay = {}) { now }
        val future = runBlocking {
            futureService.fetchAssetQuote(
                asset(AssetCategory.ETF, symbol = "VWCE", isin = "IE00B4L5Y983"),
                "EUR",
            )
        }
        assertEquals(now, future.fetchedAt)
    }

    @Test
    fun `transient provider errors retry with backoff and respect Retry-After`() {
        var calls = 0
        val transport = FakeTransport { _, _ ->
            calls++
            if (calls <= 2) {
                throw QuoteHttpException(429, retryAfterMs = 1_500L)
            }
            """{"bitcoin":{"eur":41000}}"""
        }
        val delays = mutableListOf<Long>()
        val service = QuoteService(transport, retryDelay = { delays += it }) { 100L }
        val result = runBlocking {
            service.fetchDraftQuote(AssetCategory.CRYPTO, "Bitcoin", "BTC", "", "EUR")
        }
        assertDecimalEquals("41000", result.price)
        assertEquals(3, calls)
        assertEquals(listOf(1_500L, 1_500L), delays)

        var serverCalls = 0
        val serverTransport = FakeTransport { _, _ ->
            serverCalls++
            if (serverCalls <= 2) throw QuoteHttpException(503)
            """{"bitcoin":{"eur":42000}}"""
        }
        val serverDelays = mutableListOf<Long>()
        val serverService = QuoteService(serverTransport, retryDelay = { serverDelays += it }) { 100L }
        runBlocking { serverService.fetchDraftQuote(AssetCategory.CRYPTO, "Bitcoin", "BTC", "", "EUR") }
        assertEquals(3, serverCalls)
        assertEquals(listOf(350L, 700L), serverDelays)
    }

    @Test
    fun `long Retry-After is not retried and Onvista rate errors back off`() {
        val tooLongTransport = FakeTransport { _, _ ->
            throw QuoteHttpException(429, retryAfterMs = 60_000L)
        }
        val noDelays = mutableListOf<Long>()
        val tooLongService = QuoteService(tooLongTransport, retryDelay = { noDelays += it }) { 1L }
        assertQuoteError("ha limitado las consultas") {
            tooLongService.fetchDraftQuote(AssetCategory.CRYPTO, "Bitcoin", "BTC", "", "EUR")
        }
        assertEquals(1, tooLongTransport.requests.size)
        assertTrue(noDelays.isEmpty())

        var calls = 0
        val onvistaTransport = FakeTransport { url, _ ->
            when {
                calls++ == 0 -> """{"ERROR":"TOO_MANY_REQUESTS"}"""
                url.contains("/search") ->
                    """{"list":[{"isin":"IE00B03HCZ61","entityType":"FUND","entityValue":"1"}]}"""
                else -> """{"last":60.7,"isoCurrency":"EUR"}"""
            }
        }
        val delays = mutableListOf<Long>()
        val onvistaService = QuoteService(onvistaTransport, retryDelay = { delays += it }) { 1L }
        val quote = runBlocking {
            onvistaService.fetchDraftQuote(
                AssetCategory.FUND,
                "Fondo",
                "IE00B03HCZ61",
                "",
                "EUR",
            )
        }
        assertDecimalEquals("60.7", quote.price)
        assertEquals(listOf(350L), delays)
        assertEquals(3, onvistaTransport.requests.size)
    }

    @Test
    fun `anomalous price jump needs a second matching confirmation`() {
        val dir = Files.createTempDirectory("faro-anomaly").toFile()
        try {
            val store = QuoteCacheStore(File(dir, "quote_cache.json"))
            var providerPrice = "5000"
            val transport = FakeTransport { _, _ -> """{"bitcoin":{"eur":$providerPrice}}""" }
            val service = QuoteService(transport, store, retryDelay = {}) { 999L }
            val current = asset(
                AssetCategory.CRYPTO,
                name = "Bitcoin",
                symbol = "BTC",
                price = "100",
                updatedAt = 500L,
            )

            assertQuoteError("parece anómalo") { service.fetchAssetQuote(current, "EUR") }
            assertNull(store.getQuote("CRYPTO:BTC", "EUR"))

            val confirmed = runBlocking { service.fetchAssetQuote(current, "EUR") }
            assertDecimalEquals("5000", confirmed.price)
            assertNotNull(store.getQuote("CRYPTO:BTC", "EUR"))

            providerPrice = "6000"
            assertQuoteError("parece anómalo") { service.fetchAssetQuote(current, "EUR") }
            assertTrue(QuoteEligibility.isAnomalousPriceChange(BigDecimal("100"), BigDecimal("0.1")))
            assertFalse(QuoteEligibility.isAnomalousPriceChange(BigDecimal("100"), BigDecimal("150")))
            assertFalse(QuoteEligibility.isAnomalousPriceChange(BigDecimal.ZERO, BigDecimal("5000")))
        } finally {
            dir.deleteRecursively()
        }
    }
}
