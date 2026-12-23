package com.faro.finanzas.quotes

import com.faro.finanzas.data.AtomicFiles
import com.faro.finanzas.data.BigDecimalSerializer
import com.faro.finanzas.data.LocalFileCodec
import com.faro.finanzas.data.LocalFileProtection
import com.faro.finanzas.data.VaultCrypto
import com.faro.finanzas.model.Asset
import java.io.File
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
    /** Onvista instrument coordinates `ENTITYTYPE|entityValue` by normalized ISIN. */
    val fundInstruments: Map<String, String> = emptyMap(),
)

private data class CacheSnapshot(
    val quotes: Map<String, CachedQuote> = emptyMap(),
    val fxRates: Map<String, CachedFxRates> = emptyMap(),
    val coinIds: Map<String, String> = emptyMap(),
    val fundInstruments: Map<String, String> = emptyMap(),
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
    private val protection: LocalFileProtection? = null,
) {
    private val aad = VaultCrypto.fileAad(file.name)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val mutex = Mutex()

    @Volatile
    private var snapshot: CacheSnapshot =
        if (protection?.isLocked == true) CacheSnapshot() else loadSnapshot()

    private val _quotes = MutableStateFlow(snapshot.quotes)
    val quotes: StateFlow<Map<String, CachedQuote>> = _quotes.asStateFlow()

    /** Reloads the cached data after unlocking the app. */
    suspend fun reloadFromDisk() = mutex.withLock {
        val next = if (protection?.isLocked == true) CacheSnapshot() else loadSnapshot()
        if (protection?.isLocked == true) {
            snapshot = CacheSnapshot()
            _quotes.value = emptyMap()
        } else {
            snapshot = next
            _quotes.value = next.quotes
        }
    }

    /** Drops in-memory cached data while the app is locked. */
    suspend fun clearMemory() = mutex.withLock {
        snapshot = CacheSnapshot()
        _quotes.value = emptyMap()
    }

    /** Best-effort synchronous drop used when the ViewModel is destroyed. */
    fun clearMemoryNow() {
        snapshot = CacheSnapshot()
        _quotes.value = emptyMap()
    }

    private fun loadSnapshot(): CacheSnapshot {
        if (!file.exists()) return CacheSnapshot()
        return try {
            val raw = file.readBytes()
            val bytes = LocalFileCodec.decodeForRead(raw, aad, protection) ?: return CacheSnapshot()
            val decoded = json.decodeFromString<QuoteCacheFile>(bytes.toString(Charsets.UTF_8))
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
                fundInstruments = decoded.fundInstruments.mapKeys { (key, _) ->
                    key.uppercase(Locale.ROOT)
                }.filter { (key, value) ->
                    key.isNotBlank() && value.count { it == '|' } == 1 &&
                        value.split('|').all { it.isNotBlank() }
                },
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

    fun getFundInstrumentId(isin: String): String? =
        snapshot.fundInstruments[isin.uppercase(Locale.ROOT)]

    suspend fun putQuote(quoteKey: String, baseCurrency: String, quote: QuoteResult) =
        putQuotes(listOf(cachedEntry(quoteKey, baseCurrency, quote)))

    /** Saves several quotes in one atomic disk write (used by batch refreshes). */
    suspend fun putQuotes(entries: List<CachedQuote>) = mutex.withLock {
        if (protection?.isLocked == true || entries.isEmpty()) return@withLock
        val cleanEntries = entries.mapNotNull { entry ->
            if (entry.price.signum() <= 0 || entry.baseCurrency.length != 3) return@mapNotNull null
            entry.copy(
                baseCurrency = entry.baseCurrency.uppercase(Locale.ROOT),
                nativeCurrency = entry.nativeCurrency.uppercase(Locale.ROOT),
            )
        }
        if (cleanEntries.isEmpty()) return@withLock
        val merged = (snapshot.quotes + cleanEntries.associateBy { it.compositeKey })
            .entries
            .sortedByDescending { it.value.updatedAt }
            .take(maxQuotes.coerceAtLeast(1))
            .associate { it.key to it.value }
        updateSnapshot(snapshot.copy(quotes = merged))
    }

    suspend fun putFxRates(base: String, fetchedAt: Long, rates: Map<String, BigDecimal>) = mutex.withLock {
        if (protection?.isLocked == true) return@withLock
        val upper = base.uppercase(Locale.ROOT)
        val encoded = rates.mapKeys { (code, _) -> code.uppercase(Locale.ROOT) }
            .mapValues { (_, value) -> value.toPlainString() }
        val entry = CachedFxRates(base = upper, fetchedAt = fetchedAt, rates = encoded)
        updateSnapshot(snapshot.copy(fxRates = snapshot.fxRates + (upper to entry)))
    }

    suspend fun putCoinId(query: String, coinId: String) = mutex.withLock {
        if (protection?.isLocked == true) return@withLock
        val upper = query.uppercase(Locale.ROOT)
        val ids = (snapshot.coinIds + (upper to coinId))
            .entries
            .toList()
            .takeLast(MAX_COIN_IDS)
            .associate { it.key to it.value }
        updateSnapshot(snapshot.copy(coinIds = ids))
    }

    suspend fun putFundInstrumentId(isin: String, entityType: String, entityValue: String) = mutex.withLock {
        if (protection?.isLocked == true) return@withLock
        val key = isin.uppercase(Locale.ROOT)
        if (key.isBlank() || entityType.isBlank() || entityValue.isBlank()) {
            return@withLock
        }
        if ('|' in entityType || '|' in entityValue) return@withLock
        val value = "$entityType|$entityValue"
        val next = (snapshot.fundInstruments + (key to value))
            .entries
            .toList()
            .takeLast(MAX_FUND_INSTRUMENTS)
            .associate { it.key to it.value }
        updateSnapshot(snapshot.copy(fundInstruments = next))
    }

    private fun cachedEntry(quoteKey: String, baseCurrency: String, quote: QuoteResult) =
        CachedQuote(
            quoteKey = quoteKey,
            baseCurrency = baseCurrency.uppercase(Locale.ROOT),
            price = quote.price,
            source = quote.source,
            updatedAt = quote.fetchedAt,
            nativePrice = quote.nativePrice,
            nativeCurrency = quote.nativeCurrency.uppercase(Locale.ROOT),
        )

    private suspend fun updateSnapshot(next: CacheSnapshot) {
        if (protection?.isLocked == true) return
        persist(next)
        if (protection?.isLocked == true) return
        snapshot = next
        _quotes.value = next.quotes
    }

    /** Re-writes the current cache using the active protection (used on enable/unlock migration). */
    suspend fun rewriteForCurrentProtection() = mutex.withLock {
        persistStrict(snapshot)
    }

    /** Re-writes the current cache as readable JSON (used before disabling protection). */
    suspend fun rewritePlaintext() = mutex.withLock {
        persistStrict(snapshot, forcePlain = true)
    }

    private suspend fun persist(next: CacheSnapshot, forcePlain: Boolean = false) = withContext(Dispatchers.IO) {
        runCatching {
            if (protection?.isLocked == true && !forcePlain) return@runCatching
            writeSnapshot(next, forcePlain)
        }
    }

    /**
     * Strict persistence for protection migration/removal: failures must propagate so
     * the caller can roll back instead of reporting a change that did not reach disk.
     */
    private suspend fun persistStrict(next: CacheSnapshot, forcePlain: Boolean = false) =
        withContext(Dispatchers.IO) {
            if (protection?.isLocked == true && !forcePlain) {
                throw IllegalStateException("Los datos están bloqueados.")
            }
            writeSnapshot(next, forcePlain)
        }

    private fun writeSnapshot(next: CacheSnapshot, forcePlain: Boolean) {
        val content = json.encodeToString(
            QuoteCacheFile(
                quotes = next.quotes,
                fxRates = next.fxRates,
                coinIds = next.coinIds,
                fundInstruments = next.fundInstruments,
            ),
        )
        val bytes = LocalFileCodec.encodeForWrite(
            plainBytes = content.toByteArray(Charsets.UTF_8),
            aad = aad,
            protection = protection,
            forcePlain = forcePlain,
        )
        AtomicFiles.write(file, bytes)
    }

    companion object {
        const val MAX_QUOTE_ENTRIES = 200
        private const val MAX_COIN_IDS = 300
        private const val MAX_FUND_INSTRUMENTS = 300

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
