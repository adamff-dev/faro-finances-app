package com.faro.finanzas.util

import com.faro.finanzas.domain.PortfolioMath
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class CurrencyOption(
    val code: String,
    val displayName: String,
    val symbol: String,
    val symbolBefore: Boolean,
    val decimals: Int = 2,
)

object Currencies {
    val all: List<CurrencyOption> = listOf(
        CurrencyOption("EUR", "Euro", "€", symbolBefore = false),
        CurrencyOption("USD", "Dólar estadounidense", "$", symbolBefore = true),
        CurrencyOption("GBP", "Libra esterlina", "£", symbolBefore = true),
        CurrencyOption("CHF", "Franco suizo", "CHF", symbolBefore = false),
        CurrencyOption("JPY", "Yen japonés", "¥", symbolBefore = true, decimals = 0),
        CurrencyOption("MXN", "Peso mexicano", "MX$", symbolBefore = true),
        CurrencyOption("COP", "Peso colombiano", "COL$", symbolBefore = true),
        CurrencyOption("ARS", "Peso argentino", "AR$", symbolBefore = true),
        CurrencyOption("CLP", "Peso chileno", "CLP$", symbolBefore = true, decimals = 0),
        CurrencyOption("PEN", "Sol peruano", "S/", symbolBefore = true),
        CurrencyOption("BRL", "Real brasileño", "R$", symbolBefore = true),
    )

    val default: CurrencyOption = all.first()
    val codes: Set<String> = all.map { it.code }.toSet()

    fun byCode(code: String): CurrencyOption = all.firstOrNull { it.code == code } ?: default

    fun label(code: String): String {
        val option = byCode(code)
        return "${option.displayName} (${option.code})"
    }
}

object Formatters {
    private val locale = Locale.forLanguageTag("es-ES")
    private val shortDateFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
    private val longDateFormatter = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", locale)
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", locale)

    private fun numberFormat(minDecimals: Int, maxDecimals: Int): NumberFormat =
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = minDecimals
            maximumFractionDigits = maxDecimals
            isGroupingUsed = true
        }

    /** Currency amount with the currency's standard number of decimals. */
    fun money(value: BigDecimal, currencyCode: String, signed: Boolean = false): String {
        val currency = Currencies.byCode(currencyCode)
        val rounded = value.setScale(currency.decimals, RoundingMode.HALF_UP)
        val absText = numberFormat(currency.decimals, currency.decimals).format(rounded.abs())
        val body = if (currency.symbolBefore) {
            "${currency.symbol}$absText"
        } else {
            "$absText ${currency.symbol}"
        }
        return signPrefix(rounded, signed) + body
    }

    /**
     * Unit prices keep between 2 and 8 decimals so small crypto prices and
     * fractional fund prices remain meaningful.
     */
    fun price(value: BigDecimal, currencyCode: String, signed: Boolean = false): String {
        val currency = Currencies.byCode(currencyCode)
        val minDecimals = currency.decimals
        val maxDecimals = maxOf(minDecimals, PortfolioMath.MAX_DECIMALS)
        val scale = if (minDecimals == 0) maxDecimals else maxDecimals
        val rounded = value.setScale(scale, RoundingMode.HALF_UP)
        val absText = numberFormat(minDecimals, maxDecimals).format(rounded.abs())
        val body = if (currency.symbolBefore) {
            "${currency.symbol}$absText"
        } else {
            "$absText ${currency.symbol}"
        }
        return signPrefix(rounded, signed) + body
    }

    fun percent(value: BigDecimal?, signed: Boolean = true): String {
        if (value == null) return "—"
        val rounded = value.setScale(2, RoundingMode.HALF_UP)
        val absText = numberFormat(2, 2).format(rounded.abs())
        return signPrefix(rounded, signed) + "$absText %"
    }

    fun quantity(value: BigDecimal): String {
        val clean = PortfolioMath.clean(value)
        return numberFormat(0, PortfolioMath.MAX_DECIMALS).format(clean)
    }

    private fun signPrefix(value: BigDecimal, signed: Boolean): String = when {
        value.signum() < 0 -> "−"
        signed && value.signum() > 0 -> "+"
        else -> ""
    }

    fun parseDate(iso: String): LocalDate = LocalDate.parse(iso)

    fun formatDate(iso: String): String = runCatching {
        parseDate(iso).format(shortDateFormatter)
    }.getOrDefault(iso)

    fun formatDate(date: LocalDate): String = date.format(shortDateFormatter)

    fun formatLongDate(date: LocalDate): String {
        val text = date.format(longDateFormatter)
        return text.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
    }

    fun formatBackupTime(timestamp: Long, now: Long = System.currentTimeMillis()): String {
        val zone = ZoneId.systemDefault()
        val then = Instant.ofEpochMilli(timestamp).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val time = then.format(timeFormatter)
        return when (then.toLocalDate()) {
            today -> "Hoy, $time"
            today.minusDays(1) -> "Ayer, $time"
            else -> "${then.format(shortDateFormatter)}, $time"
        }
    }

    fun formatQuoteTime(timestamp: Long, now: Long = System.currentTimeMillis()): String =
        formatBackupTime(timestamp, now)
}
