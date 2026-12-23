package com.faro.finanzas

import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.model.Purchase
import com.faro.finanzas.quotes.CachedQuote
import com.faro.finanzas.quotes.QuoteCache
import com.faro.finanzas.quotes.QuoteCacheStore
import com.faro.finanzas.quotes.QuoteNetworkException
import com.faro.finanzas.quotes.QuoteResult
import com.faro.finanzas.quotes.QuoteService
import com.faro.finanzas.quotes.QuoteTransport
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class QuoteCacheTest {
    private val tempDirs = mutableListOf<File>()

    private fun bd(text: String) = BigDecimal(text)

    private fun newCacheFile(): File {
        val dir = Files.createTempDirectory("faro-quote-cache").toFile()
        tempDirs += dir
        return File(dir, "quote_cache.json")
    }

    private class RecordingTransport(
        private val handler: (String) -> String,
    ) : QuoteTransport {
        val requests = mutableListOf<String>()
        override suspend fun get(url: String, referer: String?): String {
            requests += url
            return handler(url)
        }
    }

    private fun asset(
        category: AssetCategory,
        name: String = "Activo",
        symbol: String = "",
        isin: String = "",
        price: String = "10",
        updatedAt: Long = 0L,
        source: String = "",
        id: String = "a1",
    ) = Asset(
        id = id,
        name = name,
        symbol = symbol,
        category = category,
        currentPrice = bd(price),
        purchases = listOf(
            Purchase(
                id = "p-$id",
                quantity = bd("1"),
                unitPrice = bd("10"),
                date = "2025-01-01",
            ),
        ),
        isin = isin,
        priceUpdatedAt = updatedAt,
        priceSource = source,
    )

    private fun cached(
        quoteKey: String,
        baseCurrency: String = "EUR",
        price: String,
        updatedAt: Long,
        source: String = "Proveedor",
    ) = CachedQuote(
        quoteKey = quoteKey,
        baseCurrency = baseCurrency,
        price = bd(price),
        source = source,
        updatedAt = updatedAt,
        nativePrice = bd(price),
        nativeCurrency = baseCurrency,
    )

    @After
    fun tearDown() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun `mergeAssets hydrates pending assets and prefers newer cached quotes`() {
        val assets = listOf(
            asset(
                AssetCategory.ETF,
                name = "MSCI World",
                symbol = "VWCE",
                isin = "IE00B4L5Y983",
                price = "120",
                updatedAt = 100L,
                source = "justETF · XETRA",
                id = "etf",
            ),
            asset(
                AssetCategory.CRYPTO,
                name = "Bitcoin",
                symbol = "BTC",
                price = "0",
                updatedAt = 0L,
                id = "btc",
            ),
            asset(
                AssetCategory.FUND,
                name = "Vanguard",
                symbol = "IE00B03HCZ61",
                price = "50",
                updatedAt = 200L,
                source = "Onvista",
                id = "fund",
            ),
            asset(
                AssetCategory.CRYPTO,
                name = "Ethereum",
                symbol = "ETH",
                price = "0",
                updatedAt = 0L,
                id = "eth",
            ),
            asset(
                AssetCategory.FIAT,
                name = "Cuenta",
                symbol = "Banco",
                price = "1",
                updatedAt = 0L,
                id = "fiat",
            ),
        )
        val quotes = listOf(
            cached("ETF:IE00B4L5Y983", price = "124.5", updatedAt = 200L, source = "justETF · XETRA"),
            cached("CRYPTO:BTC", price = "41000", updatedAt = 150L, source = "CoinGecko"),
            cached("FUND:IE00B03HCZ61", price = "49.9", updatedAt = 100L, source = "Onvista"),
            // Cached in another currency: must not replace the EUR value.
            cached("CRYPTO:ETH", baseCurrency = "USD", price = "2500", updatedAt = 300L, source = "CoinGecko"),
        ).associateBy { it.compositeKey }

        val merged = QuoteCache.mergeAssets(assets, "EUR", quotes)

        val etf = merged[0]
        assertEquals(bd("124.5"), etf.currentPrice)
        assertEquals(200L, etf.priceUpdatedAt)
        assertEquals("justETF · XETRA", etf.priceSource)

        val btc = merged[1]
        assertEquals(bd("41000"), btc.currentPrice)
        assertEquals(150L, btc.priceUpdatedAt)
        assertEquals("CoinGecko", btc.priceSource)

        val fund = merged[2]
        assertEquals(bd("50"), fund.currentPrice)
        assertEquals(200L, fund.priceUpdatedAt)
        assertEquals("Onvista", fund.priceSource)

        val eth = merged[3]
        assertEquals(bd("0"), eth.currentPrice)
        assertEquals(0L, eth.priceUpdatedAt)
        assertEquals("", eth.priceSource)

        assertEquals(assets[4], merged[4])
    }

    @Test
    fun `cache persists quotes, FX rates and coin ids across restarts`() = runBlocking {
        val file = newCacheFile()
        val store = QuoteCacheStore(file)
        store.putQuote(
            "CRYPTO:BTC",
            "eur",
            QuoteResult(
                price = bd("41000.5"),
                source = "CoinGecko",
                nativePrice = bd("41000.5"),
                nativeCurrency = "eur",
                fetchedAt = 1_000_000L,
            ),
        )
        store.putFxRates(
            "eur",
            fetchedAt = 2_000_000L,
            rates = mapOf("EUR" to bd("1"), "USD" to bd("1.1")),
        )
        store.putCoinId("pepe2", "pepe-2-0")

        assertTrue(file.exists())
        val reloaded = QuoteCacheStore(file)
        val quote = reloaded.getQuote("CRYPTO:BTC", "EUR")
        assertNotNull(quote)
        assertEquals(bd("41000.5"), quote!!.price)
        assertEquals("CoinGecko", quote.source)
        assertEquals(1_000_000L, quote.updatedAt)
        assertEquals(bd("41000.5"), quote.nativePrice)
        assertEquals("EUR", quote.nativeCurrency)
        assertEquals(quote, reloaded.quotes.value[quote.compositeKey])

        val fx = reloaded.getFxRates("eur", nowMs = 2_000_000L + 60_000L, maxAgeMs = 6 * 60 * 60 * 1000L)
        assertNotNull(fx)
        assertEquals(2_000_000L, fx!!.fetchedAt)
        assertEquals(bd("1.1"), fx.toRates()["USD"])
        assertNull(
            reloaded.getFxRates("EUR", nowMs = 2_000_000L + 6 * 60 * 60 * 1000L, maxAgeMs = 6 * 60 * 60 * 1000L),
        )
        assertEquals("pepe-2-0", reloaded.getCoinId("PEPE2"))
        assertNull(reloaded.getQuote("CRYPTO:BTC", "USD"))
    }

    @Test
    fun `cache prunes old quotes and recovers from a corrupt file`() = runBlocking {
        val file = newCacheFile()
        val store = QuoteCacheStore(file, maxQuotes = 2)
        listOf(
            Triple("CRYPTO:BTC", 100L, "30000"),
            Triple("CRYPTO:ETH", 200L, "2000"),
            Triple("CRYPTO:SOL", 300L, "150"),
        ).forEach { (key, updatedAt, price) ->
            store.putQuote(
                key,
                "EUR",
                QuoteResult(
                    price = bd(price),
                    source = "CoinGecko",
                    fetchedAt = updatedAt,
                ),
            )
        }
        val reloaded = QuoteCacheStore(file, maxQuotes = 2)
        assertNull(reloaded.getQuote("CRYPTO:BTC", "EUR"))
        assertNotNull(reloaded.getQuote("CRYPTO:ETH", "EUR"))
        assertNotNull(reloaded.getQuote("CRYPTO:SOL", "EUR"))
        assertEquals(2, reloaded.quotes.value.size)

        val corruptFile = newCacheFile()
        corruptFile.writeText("{no es json")
        val recovered = QuoteCacheStore(corruptFile)
        assertTrue(recovered.quotes.value.isEmpty())
        assertNull(recovered.getQuote("CRYPTO:BTC", "EUR"))
        recovered.putQuote(
            "CRYPTO:BTC",
            "EUR",
            QuoteResult(price = bd("42000"), source = "CoinGecko", fetchedAt = 400L),
        )
        assertEquals(
            bd("42000"),
            QuoteCacheStore(corruptFile).getQuote("CRYPTO:BTC", "EUR")?.price,
        )
    }

    @Test
    fun `quote service caches lookups and falls back to cache for offline forms`() = runBlocking {
        val store = QuoteCacheStore(newCacheFile())
        val onlineTransport = RecordingTransport { url ->
            assertTrue(url.contains("ids=bitcoin"))
            """{"bitcoin":{"eur":41000}}"""
        }
        val onlineService = QuoteService(onlineTransport, store) { 1_000_000L }
        val fetched = onlineService.fetchDraftQuote(
            AssetCategory.CRYPTO,
            "Bitcoin",
            "btc",
            "",
            "EUR",
        )
        assertEquals(bd("41000"), fetched.price)
        assertFalse(fetched.fromCache)
        assertNotNull(store.getQuote("CRYPTO:BTC", "EUR"))

        val offlineTransport = RecordingTransport { throw IOException("sin red") }
        val offlineService = QuoteService(offlineTransport, store, retryDelay = {}) { 2_000_000L }
        val fallback = offlineService.fetchDraftQuote(
            AssetCategory.CRYPTO,
            "Bitcoin",
            "BTC",
            "",
            "EUR",
            allowCacheFallback = true,
        )
        assertEquals(bd("41000"), fallback.price)
        assertEquals("CoinGecko", fallback.source)
        assertEquals(1_000_000L, fallback.fetchedAt)
        assertTrue(fallback.fromCache)
        assertEquals(3, offlineTransport.requests.size)

        try {
            offlineService.fetchDraftQuote(AssetCategory.CRYPTO, "Bitcoin", "BTC", "", "EUR")
            fail("Expected QuoteNetworkException")
        } catch (e: QuoteNetworkException) {
            assertTrue(e.message.orEmpty().contains("No se pudo conectar con CoinGecko"))
        }
        try {
            offlineService.fetchAssetQuote(
                asset(AssetCategory.CRYPTO, name = "Bitcoin", symbol = "BTC"),
                "EUR",
            )
            fail("Expected QuoteNetworkException")
        } catch (e: QuoteNetworkException) {
            assertTrue(e.message.orEmpty().contains("Comprueba tu conexión"))
        }
        try {
            offlineService.fetchDraftQuote(
                AssetCategory.CRYPTO,
                "Bitcoin",
                "BTC",
                "",
                "USD",
                allowCacheFallback = true,
            )
            fail("Expected QuoteNetworkException")
        } catch (_: QuoteNetworkException) {
            // No cached quote in USD: the original network error is reported.
        }
    }

    @Test
    fun `batch quote writes persist together and merge with existing entries`() = runBlocking {
        val file = newCacheFile()
        val store = QuoteCacheStore(file)
        store.putQuote(
            "CRYPTO:BTC",
            "EUR",
            QuoteResult(
                price = bd("100"),
                source = "CoinGecko",
                nativePrice = bd("100"),
                nativeCurrency = "EUR",
                fetchedAt = 10L,
            ),
        )
        store.putQuotes(
            listOf(
                cached("CRYPTO:ETH", price = "200", updatedAt = 20L, source = "CoinGecko"),
                cached("CRYPTO:BTC", price = "150", updatedAt = 30L, source = "CoinGecko"),
            ),
        )
        assertEquals(2, store.quotes.value.size)
        val reloaded = QuoteCacheStore(file)
        assertEquals(bd("150"), reloaded.getQuote("CRYPTO:BTC", "EUR")?.price)
        assertEquals(bd("200"), reloaded.getQuote("CRYPTO:ETH", "EUR")?.price)
    }

    @Test
    fun `persisted FX rates work offline and expire after the cache window`() = runBlocking {
        val store = QuoteCacheStore(newCacheFile())
        val onlineTransport = RecordingTransport { url ->
            assertEquals("https://open.er-api.com/v6/latest/EUR", url)
            """{"result":"success","base_code":"EUR","rates":{"EUR":1,"USD":1.1}}"""
        }
        val start = 1_000_000_000L
        val onlineService = QuoteService(onlineTransport, store) { start }
        assertEquals(0, bd("1.1").compareTo(onlineService.exchangeRate("EUR", "USD")))

        val offlineTransport = RecordingTransport { throw IOException("sin red") }
        val offlineService = QuoteService(offlineTransport, store) { start + 60_000L }
        assertEquals(0, bd("1.1").compareTo(offlineService.exchangeRate("EUR", "USD")))
        assertTrue(offlineTransport.requests.isEmpty())

        val expiredService = QuoteService(offlineTransport, store, retryDelay = {}) {
            start + 6 * 60 * 60 * 1000L + 1L
        }
        try {
            expiredService.exchangeRate("EUR", "USD")
            fail("Expected QuoteNetworkException")
        } catch (e: QuoteNetworkException) {
            assertTrue(e.message.orEmpty().contains("servicio de divisas"))
        }
        assertEquals(3, offlineTransport.requests.size)
    }
}
