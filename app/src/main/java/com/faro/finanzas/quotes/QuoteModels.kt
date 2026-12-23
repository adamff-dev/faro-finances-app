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

open class QuoteException(message: String) : Exception(message)

/** Network/connectivity failure while contacting a quote provider. */
class QuoteNetworkException(message: String) : QuoteException(message)

/** HTTP non-2xx error thrown by a [QuoteTransport]. */
class QuoteHttpException(
    val statusCode: Int,
    val retryAfterMs: Long? = null,
) : Exception("HTTP $statusCode")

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
            if (!response.isSuccessful) {
                val retryAfter = parseRetryAfterMs(response.header("Retry-After"))
                throw QuoteHttpException(response.code, retryAfter)
            }
            text
        }
    }

    private fun parseRetryAfterMs(header: String?, nowMs: Long = System.currentTimeMillis()): Long? {
        val value = header?.trim().orEmpty()
        if (value.isEmpty()) return null
        value.toLongOrNull()?.let { seconds ->
            return (seconds.coerceAtLeast(0L) * 1000L)
        }
        val dateMs = runCatching {
            java.time.ZonedDateTime.parse(value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli()
        }.getOrNull() ?: return null
        return (dateMs - nowMs).coerceAtLeast(0L)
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

/** A quote associated with its asset, used to persist batch refreshes in one write. */
data class QuoteUpdate(
    val asset: Asset,
    val quote: QuoteResult,
)

/** Per-asset result of a batched provider lookup. */
sealed interface QuoteLookupResult {
    data class Success(val quote: QuoteResult) : QuoteLookupResult
    data class Failure(val error: Exception) : QuoteLookupResult
}

/** Pure rules that decide which assets can ask a free provider for a price. */
object QuoteEligibility {
    fun supportsOnlineQuotes(category: AssetCategory): Boolean =
        category.isOnlinePriced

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

    fun isPendingQuote(asset: Asset): Boolean = PortfolioMath.isPendingQuote(asset)

    /** Maximum plausible single-update price jump; larger changes need confirmation. */
    val MAX_PRICE_CHANGE_FACTOR: BigDecimal = BigDecimal("20")

    /**
     * True when a new provider price moves more than [MAX_PRICE_CHANGE_FACTOR]
     * above or below the previous saved price. Pending prices (<= 0) never trigger.
     */
    fun isAnomalousPriceChange(previousPrice: BigDecimal, newPrice: BigDecimal): Boolean {
        if (previousPrice.signum() <= 0 || newPrice.signum() <= 0) return false
        return newPrice > previousPrice.multiply(MAX_PRICE_CHANGE_FACTOR) ||
            newPrice.multiply(MAX_PRICE_CHANGE_FACTOR) < previousPrice
    }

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
