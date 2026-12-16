package com.faro.finanzas

import com.faro.finanzas.domain.IsinValidator
import com.faro.finanzas.util.DecimalInput
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecimalInputTest {
    @Test
    fun `parses spanish and english decimal conventions`() {
        assertEquals(BigDecimal("1234.56"), DecimalInput.parse("1.234,56"))
        assertEquals(BigDecimal("1234.56"), DecimalInput.parse("1,234.56"))
        assertEquals(BigDecimal("1234.56"), DecimalInput.parse("1234,56"))
        assertEquals(BigDecimal("1234.56"), DecimalInput.parse("1234.56"))
        assertEquals(BigDecimal("1234567"), DecimalInput.parse("1.234.567"))
        assertEquals(BigDecimal("0.5"), DecimalInput.parse(".5"))
        assertEquals(BigDecimal("0.5"), DecimalInput.parse("0,5"))
        assertEquals(BigDecimal("12"), DecimalInput.parse(" 12 "))
        assertEquals(BigDecimal("0.00000001"), DecimalInput.parse("0,00000001"))
        assertEquals(BigDecimal("-3.5"), DecimalInput.parse("-3,5"))
    }

    @Test
    fun `rejects invalid input`() {
        assertNull(DecimalInput.parse(""))
        assertNull(DecimalInput.parse("   "))
        assertNull(DecimalInput.parse("abc"))
        assertNull(DecimalInput.parse("12a"))
        assertNull(DecimalInput.parse("1,2,3"))
        assertNull(DecimalInput.parse("1.2.3.4"))
        assertNull(DecimalInput.parse("1..2"))
        assertNull(DecimalInput.parse(","))
        assertNull(DecimalInput.parse("."))
        assertNull(DecimalInput.parse("12/34"))
        assertEquals(BigDecimal("1234"), DecimalInput.parse("12 34"))
        assertNull(DecimalInput.parse("+"))
        assertNull(DecimalInput.parse("123456789012345678901234567890123456789012345"))
        assertNull(DecimalInput.parse("1e5"))
    }

    @Test
    fun `formats for editing with comma and no grouping`() {
        assertEquals("1234,56", DecimalInput.formatForInput(BigDecimal("1234.5600")))
        assertEquals("0", DecimalInput.formatForInput(BigDecimal("0.000")))
        assertEquals("10", DecimalInput.formatForInput(BigDecimal("10")))
        assertEquals("0,00000001", DecimalInput.formatForInput(BigDecimal("0.00000001")))
    }

    @Test
    fun `respects numeric limits`() {
        assertTrue(DecimalInput.fitsLimits(BigDecimal("999999999999.99999999")))
        assertFalse(DecimalInput.fitsLimits(BigDecimal("1000000000000")))
        assertTrue(DecimalInput.fitsLimits(BigDecimal("0.12345678")))
        assertFalse(DecimalInput.fitsLimits(BigDecimal("0.123456789")))
        // fitsLimits checks magnitude only; sign rules are validated by each caller.
        assertTrue(DecimalInput.fitsLimits(BigDecimal("-1")))
        // Trailing zeros do not count as extra decimals.
        assertTrue(DecimalInput.fitsLimits(BigDecimal("1.2300000000")))
    }
}

class IsinValidatorTest {
    @Test
    fun `accepts known valid isins`() {
        assertTrue(IsinValidator.isValid("IE00B4L5Y983"))
        assertTrue(IsinValidator.isValid("US0378331005"))
        assertTrue(IsinValidator.isValid("ie00b4l5y983"))
    }

    @Test
    fun `rejects invalid checksums and formats`() {
        assertFalse(IsinValidator.isValid("IE00B4L5Y984"))
        assertFalse(IsinValidator.isValid("IE00B4L5Y98"))
        assertFalse(IsinValidator.isValid("IE00B4L5Y9831"))
        assertFalse(IsinValidator.isValid(""))
        assertFalse(IsinValidator.isValid("123456789012"))
        assertFalse(IsinValidator.isValid("IE00B4L5Y98A"))
    }

    @Test
    fun `normalizes user typing`() {
        assertEquals("IE00B4L5Y983", IsinValidator.normalize(" ie00-b4l5 y983 "))
        assertEquals(12, IsinValidator.normalize("IE00B4L5Y983EXTRA").length)
    }
}
