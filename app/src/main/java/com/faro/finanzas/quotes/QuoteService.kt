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
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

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
    private val retryDelay: suspend (Long) -> Unit = { delay(it) },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val fxCache = ConcurrentHashMap<String, CachedRates>()
    private val coinIdCache = ConcurrentHashMap<String, String>()
    private val fundEntityCache = ConcurrentHashMap<String, String>()
    private val anomalousPriceCandidates = ConcurrentHashMap<String, BigDecimal>()

    private data class CachedRates(val fetchedAt: Long, val rates: Map<String, BigDecimal>)

    suspend fun fetchAssetQuote(
        asset: Asset,
        baseCurrency: String,
        persistCache: Boolean = true,
    ): QuoteResult {
        val key = QuoteEligibility.quoteKey(asset.category, asset.name, asset.symbol, asset.isin)
        val result = fetchQuoteValue(
            category = asset.category,
            name = asset.name,
            symbol = asset.symbol,
            isin = asset.isin,
            baseCurrency = baseCurrency,
        )
        if (key != null) {
            val previousPrice = asset.currentPrice.takeIf {
                asset.priceUpdatedAt > 0L && it.signum() > 0
            }
            if (previousPrice != null) {
                checkPriceAnomaly(key, baseCurrency, previousPrice, result.price)
            }
            if (persistCache) cache?.putQuotes(listOf(cachedEntry(key, baseCurrency, result)))
        }
        return result
    }

    suspend fun fetchDraftQuote(
        category: AssetCategory,
        name: String,
        symbol: String,
        isin: String,
        baseCurrency: String,
        allowCacheFallback: Boolean = false,
        persistCache: Boolean = true,
    ): QuoteResult {
        val key = QuoteEligibility.quoteKey(category, name, symbol, isin)
        return try {
            val result = fetchQuoteValue(category, name, symbol, isin, baseCurrency)
            if (key != null && persistCache) {
                cache?.putQuotes(listOf(cachedEntry(key, baseCurrency, result)))
            }
            result
        } catch (e: QuoteNetworkException) {
            if (allowCacheFallback && key != null) {
                cache?.getQuote(key, baseCurrency)?.let { return it.toQuoteResult() }
            }
            throw e
        }
    }

    private suspend fun fetchQuoteValue(
        category: AssetCategory,
        name: String,
        symbol: String,
        isin: String,
        baseCurrency: String,
    ): QuoteResult = when (category) {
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

    /**
     * Fetches all crypto assets with one CoinGecko `simple/price` request after resolving ids.
     * Each asset gets its own result so one unknown ticker does not discard the others.
     */
    suspend fun fetchCryptoQuotes(
        assets: List<Asset>,
        baseCurrency: String,
        persistCache: Boolean = true,
    ): Map<String, QuoteLookupResult> {
        if (assets.isEmpty()) return emptyMap()
        val results = mutableMapOf<String, QuoteLookupResult>()
        data class Resolved(val asset: Asset, val query: String, val coinId: String, val key: String)
        val resolved = mutableListOf<Resolved>()
        for (asset in assets) {
            val query = QuoteEligibility.symbolQuery(asset.symbol, asset.name)
            if (query.isEmpty()) {
                results[asset.id] = QuoteLookupResult.Failure(
                    QuoteException(QuoteEligibility.missingIdentifierMessage(AssetCategory.CRYPTO)),
                )
                continue
            }
            try {
                val coinId = resolveCoinId(query)
                val key = QuoteEligibility.quoteKey(
                    AssetCategory.CRYPTO,
                    asset.name,
                    asset.symbol,
                    asset.isin,
                ) ?: "CRYPTO:${query.uppercase(Locale.ROOT)}"
                resolved += Resolved(asset, query, coinId, key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                results[asset.id] = QuoteLookupResult.Failure(e)
            }
        }
        if (resolved.isEmpty()) return results

        val vs = baseCurrency.lowercase(Locale.ROOT)
        val ids = resolved.map { it.coinId }.distinct()
        val url = "https://api.coingecko.com/api/v3/simple/price" +
            "?ids=${ids.joinToString(",") { encode(it) }}" +
            "&vs_currencies=$vs&include_last_updated_at=true"
        val payload = try {
            getJson(
                url = url,
                provider = "CoinGecko",
                notFoundMessage = null,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            resolved.forEach { item -> results[item.asset.id] = QuoteLookupResult.Failure(e) }
            return results
        }
        val root = payload as? JsonObject
        if (root == null) {
            val error = QuoteException("CoinGecko devolvió una respuesta no válida.")
            resolved.forEach { item -> results[item.asset.id] = QuoteLookupResult.Failure(error) }
            return results
        }

        val nowMs = now()
        val updates = mutableListOf<QuoteUpdate>()
        for (item in resolved) {
            try {
                val coin = root[item.coinId] as? JsonObject
                    ?: throw QuoteException("CoinGecko no devolvió el precio de «${item.query}».")
                val raw = coin[vs]?.let { (it as? JsonPrimitive)?.contentOrNull }
                    ?: throw QuoteException(
                        "CoinGecko no tiene precio en $baseCurrency para «${item.query}».",
                    )
                val price = normalizePrice(
                    parseDecimal(raw, "CoinGecko devolvió un precio no válido para «${item.query}»."),
                    "CoinGecko",
                )
                val timestamp = providerTimestampMs(
                    listOf((coin["last_updated_at"] as? JsonPrimitive)?.contentOrNull),
                    nowMs,
                ) ?: nowMs
                val quote = QuoteResult(
                    price = price,
                    source = "CoinGecko",
                    nativePrice = price,
                    nativeCurrency = baseCurrency,
                    fetchedAt = timestamp,
                )
                if (item.asset.priceUpdatedAt > 0L && item.asset.currentPrice.signum() > 0) {
                    checkPriceAnomaly(item.key, baseCurrency, item.asset.currentPrice, quote.price)
                }
                results[item.asset.id] = QuoteLookupResult.Success(quote)
                updates += QuoteUpdate(item.asset, quote)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                results[item.asset.id] = QuoteLookupResult.Failure(
                    e as? QuoteException
                        ?: QuoteException("No se pudo actualizar el precio de «${item.query}»."),
                )
            }
        }
        if (persistCache && updates.isNotEmpty()) storeQuotes(updates, baseCurrency)
        return results
    }

    /** Persists several fetched quotes in a single cache write. */
    suspend fun storeQuotes(updates: List<QuoteUpdate>, baseCurrency: String) {
        if (updates.isEmpty()) return
        val entries = updates.mapNotNull { update ->
            val key = QuoteEligibility.quoteKey(
                update.asset.category,
                update.asset.name,
                update.asset.symbol,
                update.asset.isin,
            ) ?: return@mapNotNull null
            cachedEntry(key, baseCurrency, update.quote)
        }
        if (entries.isNotEmpty()) cache?.putQuotes(entries)
    }

    private fun cachedEntry(quoteKey: String, baseCurrency: String, quote: QuoteResult) =
        com.faro.finanzas.quotes.CachedQuote(
            quoteKey = quoteKey,
            baseCurrency = baseCurrency.uppercase(Locale.ROOT),
            price = quote.price,
            source = quote.source,
            updatedAt = quote.fetchedAt,
            nativePrice = quote.nativePrice,
            nativeCurrency = quote.nativeCurrency.uppercase(Locale.ROOT),
        )

    private fun checkPriceAnomaly(
        quoteKey: String,
        baseCurrency: String,
        previousPrice: BigDecimal,
        newPrice: BigDecimal,
    ) {
        val candidateKey = "${quoteKey.uppercase(Locale.ROOT)}|${baseCurrency.uppercase(Locale.ROOT)}"
        if (!QuoteEligibility.isAnomalousPriceChange(previousPrice, newPrice)) {
            anomalousPriceCandidates.remove(candidateKey)
            return
        }
        val pending = anomalousPriceCandidates[candidateKey]
        if (pending != null && pricesClose(pending, newPrice)) {
            anomalousPriceCandidates.remove(candidateKey)
            return
        }
        anomalousPriceCandidates[candidateKey] = newPrice
        throw QuoteException(
            "El precio recibido parece anómalo respecto al último guardado. " +
                "Vuelve a actualizar para confirmarlo.",
        )
    }

    private fun pricesClose(first: BigDecimal, second: BigDecimal): Boolean {
        if (first.signum() <= 0 || second.signum() <= 0) return false
        val tolerance = first.abs().max(BigDecimal.ONE).multiply(BigDecimal("0.01"))
        return first.subtract(second).abs() <= tolerance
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
        val nowMs = now()
        return QuoteResult(
            price = price,
            source = "CoinGecko",
            nativePrice = price,
            nativeCurrency = baseCurrency,
            fetchedAt = providerTimestampMs(
                listOf((coin["last_updated_at"] as? JsonPrimitive)?.contentOrNull),
                nowMs,
            ) ?: nowMs,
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
        val nowMs = now()
        return QuoteResult(
            price = converted,
            source = source,
            nativePrice = native,
            nativeCurrency = requestCurrency,
            fetchedAt = providerTimestampMs(
                listOf(
                    (latest?.get("datetime") as? JsonPrimitive)?.contentOrNull,
                    (latest?.get("date") as? JsonPrimitive)?.contentOrNull,
                    (latest?.get("timestamp") as? JsonPrimitive)?.contentOrNull,
                    (root["datetime"] as? JsonPrimitive)?.contentOrNull,
                    (root["timestamp"] as? JsonPrimitive)?.contentOrNull,
                ),
                nowMs,
            ) ?: nowMs,
        )
    }

    // ---------------------------------------------------------------- Funds

    private suspend fun fetchFund(isin: String, baseCurrency: String): QuoteResult {
        val normalizedIsin = isin.uppercase(Locale.ROOT)
        val cachedEntity = fundEntityCache[normalizedIsin]
            ?: cache?.getFundInstrumentId(normalizedIsin)?.also {
                fundEntityCache[normalizedIsin] = it
            }
        val entity = cachedEntity?.let(::parseFundEntity) ?: searchFundEntity(isin)
        val (entityType, entityValue) = entity
        if (cachedEntity == null || cachedEntity != "${entity.first}|${entity.second}") {
            fundEntityCache[normalizedIsin] = "${entity.first}|${entity.second}"
            cache?.putFundInstrumentId(normalizedIsin, entity.first, entity.second)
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
        val nowMs = now()
        return QuoteResult(
            price = converted,
            source = source,
            nativePrice = native,
            nativeCurrency = nativeCurrency,
            fetchedAt = providerTimestampMs(
                listOf(
                    (root["datetime"] as? JsonPrimitive)?.contentOrNull,
                    (root["timestamp"] as? JsonPrimitive)?.contentOrNull,
                    (root["time"] as? JsonPrimitive)?.contentOrNull,
                    (root["date"] as? JsonPrimitive)?.contentOrNull,
                    (root["lastUpdated"] as? JsonPrimitive)?.contentOrNull,
                ),
                nowMs,
            ) ?: nowMs,
        )
    }

    private fun parseFundEntity(raw: String): Pair<String, String>? {
        val parts = raw.split('|', limit = 2)
        if (parts.size != 2) return null
        val entityType = parts[0].trim()
        val entityValue = parts[1].trim()
        if (entityType.isEmpty() || entityValue.isEmpty()) return null
        return entityType to entityValue
    }

    private suspend fun searchFundEntity(isin: String): Pair<String, String> {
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
        return entityType to entityValue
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
        var attempt = 0
        while (true) {
            val bodyText = try {
                transport.get(url, referer)
            } catch (e: QuoteHttpException) {
                val retryable = e.statusCode == 429 ||
                    e.statusCode == 408 ||
                    e.statusCode in 500..599
                if (retryable && attempt < MAX_RETRIES) {
                    val waitMs = retryWaitMs(attempt, e.retryAfterMs)
                    if (waitMs != null) {
                        retryDelay(waitMs)
                        attempt++
                        continue
                    }
                }
                throw mapHttpError(e, provider, notFoundMessage)
            } catch (e: IOException) {
                if (attempt < MAX_RETRIES) {
                    retryDelay(backoffMs(attempt))
                    attempt++
                    continue
                }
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
                val rateLimited = apiError.contains("TOO_MANY", ignoreCase = true) ||
                    apiError.contains("RATE", ignoreCase = true)
                if (rateLimited && attempt < MAX_RETRIES) {
                    retryDelay(backoffMs(attempt))
                    attempt++
                    continue
                }
                if (rateLimited) {
                    throw QuoteException(
                        "$provider ha limitado las consultas. Inténtalo de nuevo en unos minutos.",
                    )
                }
                throw QuoteException("$provider devolvió un error.")
            }
            return element
        }
    }

    private fun mapHttpError(
        error: QuoteHttpException,
        provider: String,
        notFoundMessage: String?,
    ): QuoteException = when {
        error.statusCode == 404 && notFoundMessage != null -> QuoteException(notFoundMessage)
        error.statusCode == 429 -> QuoteException(
            "$provider ha limitado las consultas. Inténtalo de nuevo en unos minutos.",
        )
        error.statusCode in 500..599 -> QuoteException(
            "$provider no está disponible ahora mismo (error ${error.statusCode}).",
        )
        else -> QuoteException("$provider respondió con un error (código ${error.statusCode}).")
    }

    private fun backoffMs(attempt: Int): Long =
        (RETRY_BASE_DELAY_MS shl attempt.coerceAtMost(4))
            .coerceAtMost(MAX_RETRY_WAIT_MS)

    private fun retryWaitMs(attempt: Int, retryAfterMs: Long?): Long? {
        val wait = maxOf(backoffMs(attempt), retryAfterMs?.coerceAtLeast(0L) ?: 0L)
        return wait.takeIf { it <= MAX_RETRY_WAIT_MS }
    }

    private fun providerTimestampMs(values: List<String?>, nowMs: Long): Long? {
        val maxAllowed = nowMs + MAX_FUTURE_TIMESTAMP_SKEW_MS
        for (raw in values) {
            val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val parsed = parseProviderTimestamp(value) ?: continue
            if (parsed in MIN_PROVIDER_TIMESTAMP_MS..maxAllowed) return parsed
        }
        return null
    }

    private fun parseProviderTimestamp(value: String): Long? {
        val numeric = value.toBigDecimalOrNull()
        if (numeric != null) {
            return when {
                numeric >= BigDecimal("1000000000000") -> numeric.toLong()
                numeric >= BigDecimal("1000000000") ->
                    numeric.multiply(BigDecimal(1000)).toLong()
                else -> null
            }
        }
        val instant = runCatching { Instant.parse(value) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(value).toInstant() }.getOrNull()
            ?: return null
        return instant.toEpochMilli()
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
        private const val MAX_RETRIES = 2
        private const val RETRY_BASE_DELAY_MS = 350L
        private const val MAX_RETRY_WAIT_MS = 10_000L
        private const val MIN_PROVIDER_TIMESTAMP_MS = 946_684_800_000L
        private const val MAX_FUTURE_TIMESTAMP_SKEW_MS = 10 * 60 * 1000L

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
