package com.faro.finanzas.util

import java.math.BigDecimal

/**
 * Parses amounts typed by people, accepting both Spanish (1.234,56) and
 * English (1,234.56 or 1234.56) conventions.
 */
object DecimalInput {
    private val allowed = Regex("^[+-]?[0-9.,]+$")
    private val normalized = Regex("^[0-9]+(\\.[0-9]+)?$")

    fun parse(raw: String): BigDecimal? {
        var text = raw.trim()
            .replace("\u00A0", "")
            .replace(" ", "")
            .replace("€", "")
            .replace("$", "")
            .replace("£", "")
            .replace("¥", "")
        if (text.isEmpty() || text.length > 40) return null
        if (!allowed.matches(text)) return null

        var sign = ""
        if (text.startsWith("+") || text.startsWith("-")) {
            sign = text.substring(0, 1)
            text = text.substring(1)
        }
        if (text.isEmpty()) return null

        val lastDot = text.lastIndexOf('.')
        val lastComma = text.lastIndexOf(',')
        val clean: String = when {
            lastDot >= 0 && lastComma >= 0 -> {
                val decimalSep = if (lastDot > lastComma) '.' else ','
                val groupSep = if (decimalSep == '.') ',' else '.'
                if (text.count { it == decimalSep } != 1) return null
                text.replace(groupSep.toString(), "").replace(decimalSep, '.')
            }

            lastComma >= 0 || lastDot >= 0 -> {
                val sep = if (lastComma >= 0) ',' else '.'
                val count = text.count { it == sep }
                if (count == 1) {
                    text.replace(sep, '.')
                } else {
                    // Several separators of the same kind can only be thousands grouping.
                    val parts = text.split(sep)
                    if (parts.size < 2 || parts[0].isEmpty() || parts[0].length > 3) return null
                    if (parts.drop(1).any { it.length != 3 }) return null
                    parts.joinToString("")
                }
            }

            else -> text
        }

        val fixed = when {
            clean.startsWith(".") -> "0$clean"
            clean.endsWith(".") -> clean.dropLast(1)
            else -> clean
        }
        if (!normalized.matches(fixed)) return null
        return try {
            BigDecimal(sign + fixed)
        } catch (e: NumberFormatException) {
            null
        }
    }

    /** Plain editable representation using a comma as decimal separator and no grouping. */
    fun formatForInput(value: BigDecimal): String {
        val stripped = if (value.signum() == 0) BigDecimal.ZERO else value.stripTrailingZeros()
        val plain = (if (stripped.scale() < 0) stripped.setScale(0) else stripped).toPlainString()
        return plain.replace('.', ',')
    }

    /**
     * Ensures values stay within the supported range: up to 12 integer digits and
     * 8 decimals, non-negative. Sign rules are checked separately by the caller.
     */
    fun fitsLimits(value: BigDecimal, max: BigDecimal = com.faro.finanzas.domain.PortfolioMath.MAX_AMOUNT): Boolean {
        if (value.abs() > max) return false
        if (value.signum() == 0) return true
        val stripped = value.stripTrailingZeros()
        return stripped.scale() <= com.faro.finanzas.domain.PortfolioMath.MAX_DECIMALS
    }
}
