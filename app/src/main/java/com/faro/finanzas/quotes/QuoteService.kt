package com.faro.finanzas.quotes

import com.faro.finanzas.domain.IsinValidator
import com.faro.finanzas.domain.PortfolioMath
import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.util.DecimalInput
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

open class QuoteException(message: String) : Exception(message)

/** Network/connectivity failure while contacting a quote provider. */
class QuoteNetworkException(message: String) : QuoteException(message)

/** HTTP non-2xx error thrown by a [QuoteTransport]. */
class QuoteHttpException(val statusCode: Int) : Exception("HTTP $statusCode")

/** Performs the HTTP GET used by [QuoteService]; injectable for tests. */
fun interface QuoteTransport {
    suspend fun get(url: String, referer: String?): String
}

private const val QUOTE_BROWSER_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124 Safari/537.36"

/** Default transport backed by OkHttp with a browser-like User-Agent. */
class OkHttpQuoteTransport(
    private val client: OkHttpClient = QuoteService.defaultClient(),
) : QuoteTransport {
    override suspend fun get(url: String, referer: String?): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", QUOTE_BROWSER_USER_AGENT)
            .header("Accept", "application/json")
            .get()
        if (referer != null) builder.header("Referer", referer)
        client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw QuoteHttpException(response.code)
            text
        }
    }
}

/** A price converted to the app's base currency, with provenance for the UI. */
data class QuoteResult(
    val price: BigDecimal,
    val source: String,
    val nativePrice: BigDecimal = price,
    val nativeCurrency: String = "",
    val fetchedAt: Long = System.currentTimeMillis(),
    /** True when the result comes from the local cache because there is no connection. */
    val fromCache: Boolean = false,
)

/** Pure rules that decide which assets can ask a free provider for a price. */
object QuoteEligibility {
    fun supportsOnlineQuotes(category: AssetCategory): Boolean =
        category == AssetCategory.ETF || category == AssetCategory.FUND || category == AssetCategory.CRYPTO

    fun etfIsin(isin: String, symbol: String = ""): String? {
        val normalized = IsinValidator.normalize(isin)
        if (IsinValidator.isValid(normalized)) return normalized
        val fallback = IsinValidator.normalize(symbol)
        return fallback.takeIf { IsinValidator.isValid(it) }
    }

    fun fundIsin(symbol: String): String? {
        val normalized = IsinValidator.normalize(symbol)
        return normalized.takeIf { IsinValidator.isValid(it) }
    }

    fun symbolQuery(symbol: String, name: String = ""): String =
        symbol.trim().ifEmpty { name.trim() }

    /** Identifier sent to the provider, or null when the asset cannot be looked up online. */
    fun lookupIdentifier(
        category: AssetCategory,
        name: String,
        symbol: String,
        isin: String,
    ): String? = when (category) {
        AssetCategory.ETF -> etfIsin(isin, symbol)
        AssetCategory.FUND -> fundIsin(symbol)
        AssetCategory.CRYPTO -> symbolQuery(symbol, name).takeIf { it.isNotEmpty() }
        else -> null
    }

    /** Stable key used by the UI to discard stale lookups when the identifier changes. */
    fun quoteKey(
        category: AssetCategory,
        name: String,
        symbol: String,
        isin: String,
    ): String? {
        val identifier = lookupIdentifier(category, name, symbol, isin) ?: return null
        return "${category.name}:${identifier.uppercase(Locale.ROOT)}"
    }

    /**
     * True when two versions of an asset resolve to the same online identifier.
     * For priced categories the quote key decides (crypto ticker falls back to
     * name); when neither version has an identifier, symbol/ISIN must match.
     */
    fun sameQuoteIdentity(
        category: AssetCategory,
        name: String,
        symbol: String,
        isin: String,
        otherCategory: AssetCategory,
        otherName: String,
        otherSymbol: String,
        otherIsin: String,
    ): Boolean {
        if (category != otherCategory) return false
        val current = quoteKey(category, name, symbol, isin)
        val other = quoteKey(otherCategory, otherName, otherSymbol, otherIsin)
        return if (current != null || other != null) {
            current == other
        } else {
            symbol == otherSymbol && isin == otherIsin
        }
    }

    fun canUpdateOnline(asset: Asset): Boolean = when (asset.category) {
        AssetCategory.ETF -> etfIsin(asset.isin, asset.symbol) != null
        AssetCategory.FUND -> fundIsin(asset.symbol) != null
        AssetCategory.CRYPTO -> symbolQuery(asset.symbol, asset.name).isNotEmpty()
        else -> false
    }

    fun isPendingQuote(asset: Asset): Boolean =
        supportsOnlineQuotes(asset.category) && asset.currentPrice.signum() <= 0

    fun needsRefresh(asset: Asset, now: Long, intervalMs: Long): Boolean =
        supportsOnlineQuotes(asset.category) &&
            canUpdateOnline(asset) &&
            (asset.priceUpdatedAt <= 0L || now - asset.priceUpdatedAt >= intervalMs)

    fun missingIdentifierMessage(category: AssetCategory): String = when (category) {
        AssetCategory.ETF -> "Añade el ISIN del ETF/ETC para actualizar el precio online."
        AssetCategory.FUND -> "Añade un ISIN válido para actualizar el precio online."
        AssetCategory.CRYPTO -> "Añade el ticker de la criptomoneda (por ejemplo, BTC)."
        else -> "Este activo no tiene cotización online."
    }
}

/**
 * Free, key-less price lookup:
 * - Crypto: CoinGecko (search by ticker/name, price in any base currency).
 * - ETF / ETC: justETF quote API by ISIN (EUR/USD/GBP/CHF directly, other currencies via FX).
 * - Investment funds: Onvista instrument search + quote by ISIN (NAV, with FX if needed).
 * - FX: open.er-api.com daily rates, cached in memory for a few hours.
 */
class QuoteService(
    private val transport: QuoteTransport = OkHttpQuoteTransport(),
    private val cache: QuoteCacheStore? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val fxCache = ConcurrentHashMap<String, CachedRates>()
    private val coinIdCache = ConcurrentHashMap<String, String>()

    private data class CachedRates(val fetchedAt: Long, val rates: Map<String, BigDecimal>)

    suspend fun fetchAssetQuote(asset: Asset, baseCurrency: String): QuoteResult =
        fetchDraftQuote(asset.category, asset.name, asset.symbol, asset.isin, baseCurrency)

    suspend fun fetchDraftQuote(
        category: AssetCategory,
        name: String,
        symbol: String,
        isin: String,
        baseCurrency: String,
        allowCacheFallback: Boolean = false,
    ): QuoteResult {
        val key = QuoteEligibility.quoteKey(category, name, symbol, isin)
        return try {
            val result = when (category) {
                AssetCategory.CRYPTO -> fetchCrypto(name, symbol, baseCurrency)
                AssetCategory.ETF -> {
                    val resolved = QuoteEligibility.etfIsin(isin, symbol)
                        ?: throw QuoteException(QuoteEligibility.missingIdentifierMessage(category))
                    fetchEtf(resolved, baseCurrency)
                }

                AssetCategory.FUND -> {
                    val resolved = QuoteEligibility.fundIsin(symbol)
                        ?: throw QuoteException(QuoteEligibility.missingIdentifierMessage(category))
                    fetchFund(resolved, baseCurrency)
                }

                else -> throw QuoteException(QuoteEligibility.missingIdentifierMessage(category))
            }
            if (key != null) cache?.putQuote(key, baseCurrency, result)
            result
        } catch (e: QuoteNetworkException) {
            if (allowCacheFallback && key != null) {
                cache?.getQuote(key, baseCurrency)?.let { return it.toQuoteResult() }
            }
            throw e
        }
    }

    // ---------------------------------------------------------------- Crypto

    private suspend fun fetchCrypto(name: String, symbol: String, baseCurrency: String): QuoteResult {
        val query = QuoteEligibility.symbolQuery(symbol, name)
        if (query.isEmpty()) throw QuoteException(QuoteEligibility.missingIdentifierMessage(AssetCategory.CRYPTO))
        val id = resolveCoinId(query)
        val vs = baseCurrency.lowercase(Locale.ROOT)
        val url = "https://api.coingecko.com/api/v3/simple/price" +
            "?ids=${encode(id)}&vs_currencies=$vs&include_last_updated_at=true"
        val payload = getJson(
            url = url,
            provider = "CoinGecko",
            notFoundMessage = "No se encontró la criptomoneda «$query» en CoinGecko.",
        )
        val coin = (payload as? JsonObject)?.get(id) as? JsonObject
            ?: throw QuoteException("CoinGecko no devolvió el precio de «$query».")
        val raw = coin[vs]?.let { (it as? JsonPrimitive)?.contentOrNull }
            ?: throw QuoteException("CoinGecko no tiene precio en $baseCurrency para «$query».")
        val price = normalizePrice(parseDecimal(raw, "CoinGecko devolvió un precio no válido para «$query»."), "CoinGecko")
        return QuoteResult(
            price = price,
            source = "CoinGecko",
            nativePrice = price,
            nativeCurrency = baseCurrency,
            fetchedAt = now(),
        )
    }

    private suspend fun resolveCoinId(query: String): String {
        val upper = query.uppercase(Locale.ROOT)
        KNOWN_COIN_IDS[upper]?.let { return it }
        coinIdCache[upper]?.let { return it }
        cache?.getCoinId(upper)?.let {
            coinIdCache[upper] = it
            return it
        }

        val url = "https://api.coingecko.com/api/v3/search?query=${encode(query)}"
        val payload = getJson(
            url = url,
            provider = "CoinGecko",
            notFoundMessage = "No se encontró la criptomoneda «$query» en CoinGecko.",
        )
        val coins = ((payload as? JsonObject)?.get("coins") as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            .orEmpty()
        val match = coins.firstOrNull { coin ->
            val coinSymbol = (coin["symbol"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val coinId = (coin["id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val coinName = (coin["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            coinSymbol.equals(query, ignoreCase = true) ||
                coinId.equals(query, ignoreCase = true) ||
                coinName.equals(query, ignoreCase = true)
        } ?: throw QuoteException("No se encontró la criptomoneda «$query» en CoinGecko.")
        val id = (match["id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (id.isBlank()) throw QuoteException("CoinGecko no devolvió un identificador válido para «$query».")
        coinIdCache[upper] = id
        cache?.putCoinId(upper, id)
        return id
    }

    // ------------------------------------------------------------ ETF / ETC

    private suspend fun fetchEtf(isin: String, baseCurrency: String): QuoteResult {
        val directCurrencies = setOf("EUR", "USD", "GBP", "CHF")
        val requestCurrency = baseCurrency.takeIf { it in directCurrencies } ?: "EUR"
        val url = "https://www.justetf.com/api/etfs/$isin/quote" +
            "?currency=$requestCurrency&locale=en"
        val referer = "https://www.justetf.com/en/etf-profile.html?isin=$isin"
        val payload = getJson(
            url = url,
            provider = "justETF",
            notFoundMessage = "No se encontró ningún ETF/ETC con ISIN $isin en justETF.",
            referer = referer,
        )
        val root = payload as? JsonObject
            ?: throw QuoteException("justETF devolvió una respuesta no válida.")
        val latest = root["latestQuote"] as? JsonObject
        val raw = latest?.get("raw")?.let { (it as? JsonPrimitive)?.contentOrNull }
            ?: throw QuoteException("justETF no devolvió una cotización para $isin.")
        val native = normalizePrice(
            parseDecimal(raw, "justETF devolvió un precio no válido para $isin."),
            "justETF",
        )
        val venue = (root["quoteTradingVenue"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val source = if (venue.isNotBlank()) "justETF · $venue" else "justETF"
        val converted = if (requestCurrency == baseCurrency) {
            native
        } else {
            normalizePrice(convertCurrency(native, requestCurrency, baseCurrency), "justETF")
        }
        return QuoteResult(
            price = converted,
            source = source,
            nativePrice = native,
            nativeCurrency = requestCurrency,
            fetchedAt = now(),
        )
    }

    // ---------------------------------------------------------------- Funds

    private suspend fun fetchFund(isin: String, baseCurrency: String): QuoteResult {
        val searchUrl = "https://api.onvista.de/api/v1/instruments/search?searchValue=$isin"
        val search = getJson(
            url = searchUrl,
            provider = "Onvista",
            notFoundMessage = "No se encontró el fondo con ISIN $isin en Onvista.",
        )
        val list = (search as? JsonObject)?.get("list") as? JsonArray
            ?: throw QuoteException("No se encontró el fondo con ISIN $isin en Onvista.")
        val match = list.mapNotNull { it as? JsonObject }.firstOrNull { item ->
            (item["isin"] as? JsonPrimitive)?.contentOrNull?.equals(isin, ignoreCase = true) == true
        } ?: throw QuoteException("No se encontró el fondo con ISIN $isin en Onvista.")
        val entityType = (match["entityType"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val entityValue = (match["entityValue"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (entityType.isBlank() || entityValue.isBlank()) {
            throw QuoteException("Onvista no devolvió datos válidos para $isin.")
        }
        val quoteUrl = "https://api.onvista.de/api/v1/instruments/" +
            "${encode(entityType)}/${encode(entityValue)}/quote"
        val quote = getJson(
            url = quoteUrl,
            provider = "Onvista",
            notFoundMessage = "Onvista no tiene cotización para el fondo $isin.",
        )
        val root = quote as? JsonObject
            ?: throw QuoteException("Onvista devolvió una respuesta no válida.")
        val raw = root["last"]?.let { (it as? JsonPrimitive)?.contentOrNull }
            ?: throw QuoteException("Onvista no devolvió un valor para el fondo $isin.")
        val native = normalizePrice(
            parseDecimal(raw, "Onvista devolvió un precio no válido para $isin."),
            "Onvista",
        )
        val nativeCurrency = (root["isoCurrency"] as? JsonPrimitive)?.contentOrNull
            ?.trim()
            ?.uppercase(Locale.ROOT)
            ?.takeIf { it.length == 3 }
            ?: throw QuoteException("Onvista no indicó la divisa del fondo $isin.")
        val quality = (root["codeQualityPrice"] as? JsonPrimitive)?.contentOrNull
        val source = if (quality == "RLT") "Onvista · valor liquidativo" else "Onvista"
        val converted = if (nativeCurrency == baseCurrency) {
            native
        } else {
            normalizePrice(convertCurrency(native, nativeCurrency, baseCurrency), "Onvista")
        }
        return QuoteResult(
            price = converted,
            source = source,
            nativePrice = native,
            nativeCurrency = nativeCurrency,
            fetchedAt = now(),
        )
    }

    // ------------------------------------------------------------------- FX

    /** Multiplier to convert an amount from [from] to [to] using daily cached rates. */
    suspend fun exchangeRate(from: String, to: String): BigDecimal {
        val upperFrom = from.uppercase(Locale.ROOT)
        val upperTo = to.uppercase(Locale.ROOT)
        if (upperFrom == upperTo) return BigDecimal.ONE
        val rates = fxRates(upperFrom)
        val rate = rates[upperTo]
            ?: throw QuoteException("No se pudo convertir $upperFrom a $upperTo: divisa no soportada.")
        if (rate.signum() <= 0) throw QuoteException("El tipo de cambio $upperFrom/$upperTo no es válido.")
        return rate
    }

    private suspend fun convertCurrency(amount: BigDecimal, from: String, to: String): BigDecimal {
        if (from == to) return amount
        return amount.multiply(exchangeRate(from, to))
    }

    private suspend fun fxRates(from: String): Map<String, BigDecimal> {
        val upperFrom = from.uppercase(Locale.ROOT)
        val nowMs = now()
        val cached = fxCache[upperFrom]
        if (cached != null && nowMs - cached.fetchedAt in 0 until FX_CACHE_MS) return cached.rates

        val persistent = cache?.getFxRates(upperFrom, nowMs, FX_CACHE_MS)
        if (persistent != null) {
            val rates = persistent.toRates()
            if (rates.isNotEmpty()) {
                fxCache[upperFrom] = CachedRates(persistent.fetchedAt, rates)
                return rates
            }
        }

        val url = "https://open.er-api.com/v6/latest/$upperFrom"
        val payload = getJson(url = url, provider = "el servicio de divisas")
        val root = payload as? JsonObject
            ?: throw QuoteException("El servicio de divisas devolvió una respuesta no válida.")
        val result = (root["result"] as? JsonPrimitive)?.contentOrNull
        if (result != null && result != "success") {
            throw QuoteException("No se pudo obtener el tipo de cambio de $upperFrom.")
        }
        val ratesObject = root["rates"] as? JsonObject
            ?: throw QuoteException("El servicio de divisas no devolvió tipos de cambio.")
        val rates = ratesObject.mapNotNull { (code, value) ->
            val rate = (value as? JsonPrimitive)?.contentOrNull?.toBigDecimalOrNull()
            if (rate != null) code.uppercase(Locale.ROOT) to rate else null
        }.toMap()
        fxCache[upperFrom] = CachedRates(nowMs, rates)
        cache?.putFxRates(upperFrom, nowMs, rates)
        return rates
    }

    // ------------------------------------------------------------- Transport

    private suspend fun getJson(
        url: String,
        provider: String,
        notFoundMessage: String? = null,
        referer: String? = null,
    ): JsonElement {
        val bodyText = try {
            transport.get(url, referer)
        } catch (e: QuoteHttpException) {
            when {
                e.statusCode == 404 && notFoundMessage != null -> throw QuoteException(notFoundMessage)
                e.statusCode == 429 -> throw QuoteException(
                    "$provider ha limitado las consultas. Inténtalo de nuevo en unos minutos.",
                )
                e.statusCode in 500..599 -> throw QuoteException(
                    "$provider no está disponible ahora mismo (error ${e.statusCode}).",
                )
                else -> throw QuoteException("$provider respondió con un error (código ${e.statusCode}).")
            }
        } catch (e: IOException) {
            throw QuoteNetworkException("No se pudo conectar con $provider. Comprueba tu conexión a internet.")
        }
        val element = try {
            json.parseToJsonElement(bodyText)
        } catch (e: Exception) {
            throw QuoteException("$provider devolvió una respuesta no válida.")
        }
        val apiError = ((element as? JsonObject)?.get("ERROR") as? JsonPrimitive)?.contentOrNull
        if (!apiError.isNullOrBlank()) {
            // Onvista returns HTTP 200 with an ERROR body when rate limiting.
            val message = if (apiError.contains("TOO_MANY", ignoreCase = true) ||
                apiError.contains("RATE", ignoreCase = true)
            ) {
                "$provider ha limitado las consultas. Inténtalo de nuevo en unos minutos."
            } else {
                "$provider devolvió un error."
            }
            throw QuoteException(message)
        }
        return element
    }

    private fun parseDecimal(raw: String, errorMessage: String): BigDecimal =
        raw.trim().replace(',', '.').toBigDecimalOrNull()
            ?: throw QuoteException(errorMessage)

    private fun normalizePrice(value: BigDecimal, provider: String): BigDecimal {
        if (value.signum() <= 0) throw QuoteException("$provider devolvió un precio no válido.")
        val rounded = value.setScale(PortfolioMath.MAX_DECIMALS, RoundingMode.HALF_UP)
        if (rounded.signum() <= 0) {
            throw QuoteException("El precio de este activo es demasiado pequeño para el formato de Faro.")
        }
        val clean = PortfolioMath.clean(rounded)
        if (!DecimalInput.fitsLimits(clean)) {
            throw QuoteException("El precio recibido de $provider no es válido.")
        }
        return clean
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        private const val FX_CACHE_MS = 6 * 60 * 60 * 1000L

        private val KNOWN_COIN_IDS = mapOf(
            "BTC" to "bitcoin",
            "XBT" to "bitcoin",
            "ETH" to "ethereum",
            "SOL" to "solana",
            "XRP" to "ripple",
            "ADA" to "cardano",
            "BNB" to "binancecoin",
            "DOGE" to "dogecoin",
            "DOT" to "polkadot",
            "LTC" to "litecoin",
            "LINK" to "chainlink",
            "BCH" to "bitcoin-cash",
            "XLM" to "stellar",
            "AVAX" to "avalanche-2",
            "TRX" to "tron",
            "USDT" to "tether",
            "USDC" to "usd-coin",
            "SHIB" to "shiba-inu",
            "TON" to "the-open-network",
            "ATOM" to "cosmos",
            "MATIC" to "matic-network",
            "POL" to "polygon-ecosystem-token",
            "UNI" to "uniswap",
            "ETC" to "ethereum-classic",
            "XMR" to "monero",
            "NEAR" to "near",
            "APT" to "aptos",
            "ICP" to "internet-computer",
            "ARB" to "arbitrum",
            "OP" to "optimism",
            "SUI" to "sui",
            "PEPE" to "pepe",
            "AAVE" to "aave",
            "ALGO" to "algorand",
            "FIL" to "filecoin",
            "VET" to "vechain",
            "HBAR" to "hedera-hashgraph",
            "RENDER" to "render-token",
            "IMX" to "immutable-x",
            "INJ" to "injective-protocol",
            "STX" to "blockstack",
            "GRT" to "the-graph",
            "RUNE" to "thorchain",
            "SAND" to "the-sandbox",
            "MANA" to "decentraland",
            "EOS" to "eos",
            "XTZ" to "tezos",
            "NEO" to "neo",
            "KAS" to "kaspa",
            "TAO" to "bittensor",
            "FET" to "fetch-ai",
            "WIF" to "dogwifcoin",
            "BONK" to "bonk",
            "JUP" to "jupiter-exchange-solana",
            "ONDO" to "ondo-finance",
            "ENA" to "ethena",
            "WLD" to "worldcoin-wld",
            "SEI" to "sei-network",
            "TIA" to "celestia",
            "ZEC" to "zcash",
            "DASH" to "dash",
            "IOTA" to "iota",
            "EGLD" to "elrond-erd-2",
            "FLOW" to "flow",
            "CHZ" to "chiliz",
            "CRV" to "curve-dao-token",
            "MKR" to "maker",
            "LDO" to "lido-dao",
            "SNX" to "havven",
            "COMP" to "compound-governance-token",
            "1INCH" to "1inch",
            "ENS" to "ethereum-name-service",
            "BAT" to "basic-attention-token",
            "GALA" to "gala",
            "AXS" to "axie-infinity",
            "DYDX" to "dydx-chain",
            "STRK" to "starknet",
            "PYTH" to "pyth-network",
            "BLUR" to "blur",
        )

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
