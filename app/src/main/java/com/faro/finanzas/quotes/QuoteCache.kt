package com.faro.finanzas.quotes

import com.faro.finanzas.data.BigDecimalSerializer
import com.faro.finanzas.model.Asset
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CachedQuote(
    val quoteKey: String,
    val baseCurrency: String,
    @Serializable(with = BigDecimalSerializer::class)
    val price: BigDecimal,
    val source: String = "",
    val updatedAt: Long = 0L,
    @Serializable(with = BigDecimalSerializer::class)
    val nativePrice: BigDecimal,
    val nativeCurrency: String = "",
) {
    val compositeKey: String
        get() = QuoteCacheStore.cacheKey(quoteKey, baseCurrency)
}

@Serializable
data class CachedFxRates(
    val base: String,
    val fetchedAt: Long,
    val rates: Map<String, String> = emptyMap(),
) {
    fun toRates(): Map<String, BigDecimal> = rates.mapNotNull { (code, raw) ->
        raw.toBigDecimalOrNull()?.let { code.uppercase(Locale.ROOT) to it }
    }.toMap()
}

@Serializable
private data class QuoteCacheFile(
    val version: Int = 1,
    val quotes: Map<String, CachedQuote> = emptyMap(),
    val fxRates: Map<String, CachedFxRates> = emptyMap(),
    val coinIds: Map<String, String> = emptyMap(),
)

private data class CacheSnapshot(
    val quotes: Map<String, CachedQuote> = emptyMap(),
    val fxRates: Map<String, CachedFxRates> = emptyMap(),
    val coinIds: Map<String, String> = emptyMap(),
)

/**
 * Small local cache of the latest online quotes, FX rates and CoinGecko ids.
 * It is loaded synchronously on startup so the UI can paint the last known values
 * immediately, and written atomically after every successful network lookup.
 * Cache failures are deliberately silent: the cache must never break the app.
 */
class QuoteCacheStore(
    private val file: File,
    private val maxQuotes: Int = MAX_QUOTE_ENTRIES,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val mutex = Mutex()

    @Volatile
    private var snapshot: CacheSnapshot = loadSnapshot()

    private val _quotes = MutableStateFlow(snapshot.quotes)
    val quotes: StateFlow<Map<String, CachedQuote>> = _quotes.asStateFlow()

    private fun loadSnapshot(): CacheSnapshot {
        if (!file.exists()) return CacheSnapshot()
        return try {
            val decoded = json.decodeFromString<QuoteCacheFile>(file.readText(Charsets.UTF_8))
            val cleanQuotes = decoded.quotes.filter { (key, entry) ->
                entry.price.signum() > 0 &&
                    entry.baseCurrency.length == 3 &&
                    key == cacheKey(entry.quoteKey, entry.baseCurrency)
            }
            val cleanFx = decoded.fxRates.filter { (base, fx) ->
                fx.fetchedAt > 0L && base == fx.base.uppercase(Locale.ROOT) && fx.base.length == 3
            }
            CacheSnapshot(
                quotes = cleanQuotes,
                fxRates = cleanFx,
                coinIds = decoded.coinIds.filterValues { it.isNotBlank() },
            )
        } catch (e: Exception) {
            runCatching {
                val backup = File(file.absoluteFile.parentFile, "${file.name}.corrupt.bak")
                file.copyTo(backup, overwrite = true)
            }
            CacheSnapshot()
        }
    }

    fun getQuote(quoteKey: String, baseCurrency: String): CachedQuote? =
        snapshot.quotes[cacheKey(quoteKey, baseCurrency)]

    fun getFxRates(base: String, nowMs: Long, maxAgeMs: Long): CachedFxRates? {
        val upper = base.uppercase(Locale.ROOT)
        val fx = snapshot.fxRates[upper] ?: return null
        return if (nowMs - fx.fetchedAt in 0 until maxAgeMs) fx else null
    }

    fun getCoinId(query: String): String? = snapshot.coinIds[query.uppercase(Locale.ROOT)]

    suspend fun putQuote(quoteKey: String, baseCurrency: String, quote: QuoteResult) = mutex.withLock {
        val entry = CachedQuote(
            quoteKey = quoteKey,
            baseCurrency = baseCurrency.uppercase(Locale.ROOT),
            price = quote.price,
            source = quote.source,
            updatedAt = quote.fetchedAt,
            nativePrice = quote.nativePrice,
            nativeCurrency = quote.nativeCurrency.uppercase(Locale.ROOT),
        )
        val merged = (snapshot.quotes + (entry.compositeKey to entry))
            .entries
            .sortedByDescending { it.value.updatedAt }
            .take(maxQuotes.coerceAtLeast(1))
            .associate { it.key to it.value }
        updateSnapshot(snapshot.copy(quotes = merged))
    }

    suspend fun putFxRates(base: String, fetchedAt: Long, rates: Map<String, BigDecimal>) = mutex.withLock {
        val upper = base.uppercase(Locale.ROOT)
        val encoded = rates.mapKeys { (code, _) -> code.uppercase(Locale.ROOT) }
            .mapValues { (_, value) -> value.toPlainString() }
        val entry = CachedFxRates(base = upper, fetchedAt = fetchedAt, rates = encoded)
        updateSnapshot(snapshot.copy(fxRates = snapshot.fxRates + (upper to entry)))
    }

    suspend fun putCoinId(query: String, coinId: String) = mutex.withLock {
        val upper = query.uppercase(Locale.ROOT)
        val ids = (snapshot.coinIds + (upper to coinId))
            .entries
            .toList()
            .takeLast(MAX_COIN_IDS)
            .associate { it.key to it.value }
        updateSnapshot(snapshot.copy(coinIds = ids))
    }

    private suspend fun updateSnapshot(next: CacheSnapshot) {
        snapshot = next
        _quotes.value = next.quotes
        persist(next)
    }

    private suspend fun persist(next: CacheSnapshot) = withContext(Dispatchers.IO) {
        runCatching {
            val dir = file.absoluteFile.parentFile
            dir?.mkdirs()
            val content = json.encodeToString(
                QuoteCacheFile(
                    quotes = next.quotes,
                    fxRates = next.fxRates,
                    coinIds = next.coinIds,
                ),
            )
            val tmp = File(dir, "${file.name}.tmp")
            FileOutputStream(tmp).use { output ->
                output.write(content.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        const val MAX_QUOTE_ENTRIES = 200
        private const val MAX_COIN_IDS = 300

        fun cacheKey(quoteKey: String, baseCurrency: String): String =
            "${quoteKey.uppercase(Locale.ROOT)}|${baseCurrency.uppercase(Locale.ROOT)}"
    }
}

/** Pure rules to combine cached quotes with the portfolio on startup. */
object QuoteCache {
    /**
     * Applies cached quotes in [baseCurrency] to online-priced assets whose stored
     * price is pending or older than the cached quote. Cached values for another
     * base currency or a different identifier are ignored.
     */
    fun mergeAssets(
        assets: List<Asset>,
        baseCurrency: String,
        cachedQuotes: Map<String, CachedQuote>,
    ): List<Asset> {
        if (assets.isEmpty() || cachedQuotes.isEmpty()) return assets
        return assets.map { asset ->
            if (!QuoteEligibility.supportsOnlineQuotes(asset.category)) return@map asset
            val key = QuoteEligibility.quoteKey(
                asset.category,
                asset.name,
                asset.symbol,
                asset.isin,
            ) ?: return@map asset
            val cached = cachedQuotes[QuoteCacheStore.cacheKey(key, baseCurrency)]
                ?: return@map asset
            if (cached.price.signum() <= 0) return@map asset
            val shouldUse = asset.currentPrice.signum() <= 0 ||
                cached.updatedAt > asset.priceUpdatedAt
            if (shouldUse) {
                asset.copy(
                    currentPrice = cached.price,
                    priceUpdatedAt = cached.updatedAt,
                    priceSource = cached.source,
                )
            } else {
                asset
            }
        }
    }
}

internal fun CachedQuote.toQuoteResult(): QuoteResult = QuoteResult(
    price = price,
    source = source,
    nativePrice = nativePrice,
    nativeCurrency = nativeCurrency,
    fetchedAt = updatedAt,
    fromCache = true,
)
