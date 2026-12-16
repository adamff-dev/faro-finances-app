package com.faro.finanzas.domain

import java.util.Locale

/** Validates ISIN codes (ISO 6166), including the Luhn check digit. */
object IsinValidator {
    private val pattern = Regex("^[A-Z]{2}[A-Z0-9]{9}[0-9]$")

    fun normalize(raw: String): String =
        raw.trim().uppercase(Locale.ROOT).filter { it.isLetterOrDigit() }.take(12)

    fun isValid(raw: String): Boolean {
        val isin = raw.trim().uppercase(Locale.ROOT)
        if (!pattern.matches(isin)) return false
        val expanded = buildString {
            for (ch in isin) {
                if (ch.isDigit()) {
                    append(ch)
                } else {
                    append(ch.code - 'A'.code + 10)
                }
            }
        }
        var sum = 0
        var double = false
        for (i in expanded.indices.reversed()) {
            var digit = expanded[i] - '0'
            if (double) {
                digit *= 2
                if (digit > 9) digit -= 9
            }
            sum += digit
            double = !double
        }
        return sum % 10 == 0
    }
}
