package com.faro.finanzas

import com.faro.finanzas.drive.DriveMultipart
import com.faro.finanzas.util.Formatters
import java.math.BigDecimal
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FormattingTest {
    private lateinit var previousLocale: Locale

    @Before
    fun setUp() {
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("es-ES"))
    }

    @After
    fun tearDown() {
        Locale.setDefault(previousLocale)
    }

    @Test
    fun `money uses currency decimals and spanish grouping`() {
        assertEquals("1.234,56 €", Formatters.money(BigDecimal("1234.56"), "EUR"))
        assertEquals("0,00 €", Formatters.money(BigDecimal.ZERO, "EUR"))
        assertEquals("−1.234,56 €", Formatters.money(BigDecimal("-1234.56"), "EUR"))
        assertEquals("+1.234,56 €", Formatters.money(BigDecimal("1234.56"), "EUR", signed = true))
        assertEquals("$1.234,56", Formatters.money(BigDecimal("1234.56"), "USD"))
        assertEquals("¥1.235", Formatters.money(BigDecimal("1234.56"), "JPY"))
    }

    @Test
    fun `percent is signed by default`() {
        assertEquals("+12,35 %", Formatters.percent(BigDecimal("12.345")))
        assertEquals("−3,20 %", Formatters.percent(BigDecimal("-3.2")))
        assertEquals("7,50 %", Formatters.percent(BigDecimal("7.5"), signed = false))
        assertEquals("—", Formatters.percent(null))
    }

    @Test
    fun `price keeps up to eight decimals`() {
        assertEquals("96.234,12345678 €", Formatters.price(BigDecimal("96234.12345678"), "EUR"))
        assertEquals("0,00012345 €", Formatters.price(BigDecimal("0.00012345"), "EUR"))
    }

    @Test
    fun `quantity trims zeros`() {
        assertEquals("12,5", Formatters.quantity(BigDecimal("12.5000")))
        assertEquals("0,00000001", Formatters.quantity(BigDecimal("0.00000001")))
    }

    @Test
    fun `backup file names contain date and encryption hint`() {
        val now = java.time.LocalDateTime.of(2026, 2, 3, 9, 5)
        assertEquals(
            "faro-copia-20260203-0905.json",
            com.faro.finanzas.backup.BackupFiles.suggestedFileName(encrypted = false, now = now),
        )
        assertEquals(
            "faro-copia-cifrada-20260203-0905.json",
            com.faro.finanzas.backup.BackupFiles.suggestedFileName(encrypted = true, now = now),
        )
    }
}

class DriveMultipartTest {
    @Test
    fun `multipart body has metadata part then media part`() {
        val metadata = "{\"name\":\"Faro-backup.json\"}"
        val media = "{\"hola\":\"mundo\"}".toByteArray()
        val (boundary, body) = DriveMultipart.build(metadata, media, "test_boundary")
        assertEquals("test_boundary", boundary)
        val expected = (
            "--test_boundary\r\n" +
                "Content-Type: application/json; charset=UTF-8\r\n\r\n" +
                metadata +
                "\r\n--test_boundary\r\n" +
                "Content-Type: application/json; charset=UTF-8\r\n\r\n" +
                "{\"hola\":\"mundo\"}" +
                "\r\n--test_boundary--\r\n"
            ).toByteArray(Charsets.UTF_8)
        assertArrayEquals(expected, body)
        assertTrue(body.toString(Charsets.UTF_8).contains("\"name\":\"Faro-backup.json\""))
    }

    @Test
    fun `metadata json stays valid`() {
        val metadata = "{\"name\":\"Faro-backup.json\",\"mimeType\":\"application/json\"}"
        val (_, body) = DriveMultipart.build(metadata, byteArrayOf(1, 7, 2), "b")
        assertTrue(body.size > metadata.length + 3)
        val parsed = Json.parseToJsonElement(metadata).jsonObject
        assertEquals("Faro-backup.json", parsed["name"]?.jsonPrimitive?.content)
    }
}
