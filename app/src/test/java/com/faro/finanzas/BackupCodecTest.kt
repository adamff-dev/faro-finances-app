package com.faro.finanzas

import com.faro.finanzas.backup.BackupCodec
import com.faro.finanzas.backup.BackupDocument
import com.faro.finanzas.backup.BackupFormatException
import com.faro.finanzas.backup.BackupPasswordRequiredException
import com.faro.finanzas.backup.BackupPayload
import com.faro.finanzas.backup.BackupWrongPasswordException
import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.model.Purchase
import java.math.BigDecimal
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupCodecTest {
    private val sampleAssets = listOf(
        Asset(
            id = "etf-1",
            name = "MSCI World",
            symbol = "VWCE",
            category = AssetCategory.ETF,
            currentPrice = BigDecimal("112.34567891"),
            purchases = listOf(
                Purchase(
                    id = "p1",
                    quantity = BigDecimal("12.5"),
                    unitPrice = BigDecimal("100.10"),
                    fee = BigDecimal("1.95"),
                    date = "2025-03-14",
                    note = "Compra mensual",
                ),
            ),
        ),
        Asset(
            id = "fiat-1",
            name = "Cuenta nómina",
            symbol = "Banco",
            category = AssetCategory.FIAT,
            currentPrice = BigDecimal.ONE,
            purchases = listOf(
                Purchase(
                    id = "p2",
                    quantity = BigDecimal("2500.00"),
                    unitPrice = BigDecimal.ONE,
                    fee = BigDecimal.ZERO,
                    date = "2026-01-01",
                ),
            ),
        ),
    )

    @Test
    fun `plain backup is readable json and roundtrips`() {
        val bytes = BackupCodec.encodePlain(sampleAssets, "EUR", 1_700_000_000_000L)
        val text = bytes.toString(Charsets.UTF_8)
        assertTrue(text.contains("\"format\": \"faro-backup\""))
        assertTrue(text.contains("MSCI World"))
        assertTrue(text.contains("\"112.34567891\""))

        val decoded = BackupCodec.decode(bytes)
        assertEquals("EUR", decoded.baseCurrency)
        assertEquals(2, decoded.assets.size)
        assertEquals("MSCI World", decoded.assets[0].name)
        assertEquals(sampleAssets[0].symbol, decoded.assets[0].symbol)
        assertEquals(sampleAssets[0].currentPrice, decoded.assets[0].currentPrice)
        assertEquals("Compra mensual", decoded.assets[0].purchases[0].note)
        assertEquals(0, BigDecimal("100.10").compareTo(decoded.assets[0].purchases[0].unitPrice))
        assertEquals(0, BigDecimal("2500.00").compareTo(decoded.assets[1].purchases[0].quantity))
    }

    @Test
    fun `encrypted backup hides payload and requires correct password`() {
        val password = "caballo correcto batería"
        val bytes = BackupCodec.encodeEncrypted(sampleAssets, "USD", password, 1_700_000_000_000L)
        val text = bytes.toString(Charsets.UTF_8)
        assertFalse(text.contains("MSCI World"))
        assertFalse(text.contains("VWCE"))
        assertTrue(text.contains("\"encrypted\": true"))
        assertTrue(text.contains("\"cipher\": \"AES-256-GCM\""))

        try {
            BackupCodec.decode(bytes)
            fail("Expected password required")
        } catch (e: BackupPasswordRequiredException) {
            // expected
        }

        try {
            BackupCodec.decode(bytes, "contraseña incorrecta")
            fail("Expected wrong password")
        } catch (e: BackupWrongPasswordException) {
            // expected
        }

        val decoded = BackupCodec.decode(bytes, password)
        assertEquals("USD", decoded.baseCurrency)
        assertEquals(sampleAssets.map { it.id to it.name }, decoded.assets.map { it.id to it.name })
        assertEquals(sampleAssets.map { it.category }, decoded.assets.map { it.category })
        assertEquals(2, decoded.assets.size)
        assertEquals(
            0,
            BigDecimal("100.10").compareTo(decoded.assets[0].purchases[0].unitPrice),
        )
        assertEquals(0, BigDecimal("2500.00").compareTo(decoded.assets[1].purchases[0].quantity))
    }

    @Test
    fun `tampered ciphertext is rejected`() {
        val bytes = BackupCodec.encodeEncrypted(sampleAssets, "EUR", "secreto123", 1L)
        val document = Json { ignoreUnknownKeys = true }.decodeFromString<BackupDocument>(bytes.toString(Charsets.UTF_8))
        val raw = java.util.Base64.getDecoder().decode(document.ciphertext)
        raw[raw.size - 1] = (raw[raw.size - 1].toInt() xor 0x01).toByte()
        val tampered = document.copy(ciphertext = java.util.Base64.getEncoder().encodeToString(raw))
        val tamperedBytes = Json.encodeToString(tampered).toByteArray()
        try {
            BackupCodec.decode(tamperedBytes, "secreto123")
            fail("Expected wrong password / damaged")
        } catch (e: BackupWrongPasswordException) {
            // expected
        }
    }

    @Test
    fun `invalid files are rejected with format errors`() {
        assertFormatError("esto no es json".toByteArray())
        assertFormatError("".toByteArray())
        assertFormatError("{\"format\":\"otra-app\",\"version\":1}".toByteArray())
        assertFormatError("{\"format\":\"faro-backup\",\"version\":99,\"payload\":{\"assets\":[]}}".toByteArray())
        assertFormatError("{\"format\":\"faro-backup\",\"version\":1,\"encrypted\":false}".toByteArray())
        assertFormatError(
            "{\"format\":\"faro-backup\",\"version\":1,\"payload\":{\"baseCurrency\":\"XXX\",\"assets\":[]}}".toByteArray(),
        )
    }

    private fun assertFormatError(bytes: ByteArray) {
        try {
            BackupCodec.decode(bytes)
            fail("Expected BackupFormatException")
        } catch (e: BackupFormatException) {
            assertNotNull(e.message)
        }
    }

    @Test
    fun `sanitizer normalizes unit priced assets and fixes ids`() {
        val payload = BackupPayload(
            baseCurrency = "EUR",
            assets = listOf(
                Asset(
                    id = "same",
                    name = "  Efectivo  ",
                    symbol = "Banco",
                    category = AssetCategory.DEPOSIT,
                    currentPrice = BigDecimal("5"),
                    purchases = listOf(
                        Purchase(
                            id = "dup",
                            quantity = BigDecimal("100.50"),
                            unitPrice = BigDecimal("3"),
                            fee = BigDecimal("2"),
                            date = "2026-02-30",
                            note = "x".repeat(300),
                        ),
                    ),
                ),
            ),
        )
        try {
            BackupCodec.validateAndSanitize(payload)
            fail("Invalid date must be rejected")
        } catch (e: BackupFormatException) {
            // expected
        }

        val fixed = payload.copy(
            assets = payload.assets.map { asset ->
                asset.copy(purchases = asset.purchases.map { it.copy(date = "2026-02-28") })
            },
        )
        val sanitized = BackupCodec.validateAndSanitize(fixed)
        val asset = sanitized.assets.single()
        assertEquals("Efectivo", asset.name)
        assertEquals(BigDecimal.ONE, asset.currentPrice)
        assertEquals(BigDecimal.ONE, asset.purchases.single().unitPrice)
        assertEquals(BigDecimal.ZERO, asset.purchases.single().fee)
        assertEquals(200, asset.purchases.single().note.length)
        assertEquals("2026-02-28", asset.purchases.single().date)
    }

    @Test
    fun `sanitizer rejects negative or zero quantities and unsupported currencies`() {
        val base = Asset(
            id = "a",
            name = "Activo",
            category = AssetCategory.CRYPTO,
            currentPrice = BigDecimal("10"),
            purchases = listOf(
                Purchase(
                    id = "p",
                    quantity = BigDecimal("1"),
                    unitPrice = BigDecimal("5"),
                    date = "2025-01-01",
                ),
            ),
        )
        try {
            BackupCodec.validateAndSanitize(BackupPayload("EUR", listOf(base.copy(purchases = base.purchases.map { it.copy(quantity = BigDecimal.ZERO) }))))
            fail("Zero quantity must be rejected")
        } catch (e: BackupFormatException) {
            // expected
        }
        try {
            BackupCodec.validateAndSanitize(BackupPayload("XXX", listOf(base)))
            fail("Unsupported currency must be rejected")
        } catch (e: BackupFormatException) {
            // expected
        }
        try {
            BackupCodec.validateAndSanitize(BackupPayload("EUR", listOf(base.copy(name = "   "))))
            fail("Blank name must be rejected")
        } catch (e: BackupFormatException) {
            // expected
        }
        try {
            BackupCodec.decode(ByteArray(BackupCodec.MAX_BACKUP_BYTES + 1))
            fail("Oversized file must be rejected")
        } catch (e: BackupFormatException) {
            // expected
        }
    }

    @Test
    fun `version 1 plain document decodes with unknown future fields ignored`() {
        val json = """
            {
              "format": "faro-backup",
              "version": 1,
              "createdAt": 123,
              "encrypted": false,
              "futureField": "ignored",
              "payload": {
                "baseCurrency": "GBP",
                "assets": [
                  {
                    "id": "f1",
                    "name": "Fondo",
                    "symbol": "ie00b4l5y983",
                    "category": "fund",
                    "currentPrice": "15.5",
                    "purchases": [
                      {
                        "id": "p1",
                        "quantity": "10",
                        "unitPrice": "12.25",
                        "fee": "0",
                        "date": "2025-05-01",
                        "note": ""
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        val payload = BackupCodec.decode(json.toByteArray())
        assertEquals("GBP", payload.baseCurrency)
        val asset = payload.assets.single()
        assertEquals(AssetCategory.FUND, asset.category)
        assertEquals("IE00B4L5Y983", asset.symbol)
        assertEquals(BigDecimal("15.5"), asset.currentPrice)
        assertEquals("", asset.isin)
        assertEquals(0L, asset.priceUpdatedAt)
        assertEquals("", asset.priceSource)
        assertEquals("", asset.iconKey)
        assertTrue(asset.includeInTotals)
        assertEquals(null, asset.sortOrder)
    }

    @Test
    fun `backup preserves custom icon inclusion and manual order and sanitizes them`() {
        val purchase = Purchase(
            id = "p",
            quantity = BigDecimal.ONE,
            unitPrice = BigDecimal.TEN,
            date = "2025-01-01",
        )
        val custom = Asset(
            id = "custom",
            name = "Personalizado",
            category = AssetCategory.ETF,
            currentPrice = BigDecimal("12"),
            purchases = listOf(purchase),
            iconKey = "rocket_launch",
            includeInTotals = false,
            sortOrder = 4,
        )
        val invalid = Asset(
            id = "invalid",
            name = "Inválido",
            category = AssetCategory.ETF,
            currentPrice = BigDecimal("12"),
            purchases = listOf(purchase.copy(id = "p2")),
            iconKey = "no-existe",
            sortOrder = -3,
        )

        val decoded = BackupCodec.decode(BackupCodec.encodePlain(listOf(custom, invalid), "EUR", 1L)).assets
        assertEquals("rocket_launch", decoded[0].iconKey)
        assertFalse(decoded[0].includeInTotals)
        assertEquals(4, decoded[0].sortOrder)
        assertEquals("", decoded[1].iconKey)
        assertTrue(decoded[1].includeInTotals)
        assertEquals(null, decoded[1].sortOrder)
    }

    @Test
    fun `plain backup keeps online quote metadata and etf isin`() {
        val asset = Asset(
            id = "etf-quote",
            name = "MSCI World",
            symbol = "VWCE",
            category = AssetCategory.ETF,
            currentPrice = BigDecimal("124.33"),
            purchases = listOf(
                Purchase(
                    id = "p1",
                    quantity = BigDecimal("2.5"),
                    unitPrice = BigDecimal("100"),
                    date = "2025-02-01",
                ),
            ),
            isin = "IE00B4L5Y983",
            priceUpdatedAt = 1_700_000_000_000L,
            priceSource = "justETF · XETRA",
        )
        val decoded = BackupCodec.decode(
            BackupCodec.encodePlain(listOf(asset), "EUR", 1_700_000_000_000L),
        ).assets.single()
        assertEquals("IE00B4L5Y983", decoded.isin)
        assertEquals(1_700_000_000_000L, decoded.priceUpdatedAt)
        assertEquals("justETF · XETRA", decoded.priceSource)
    }

    @Test
    fun `sanitizer validates and bounds online quote metadata`() {
        val purchase = Purchase(
            id = "p",
            quantity = BigDecimal.ONE,
            unitPrice = BigDecimal.TEN,
            date = "2025-01-01",
        )
        val fiat = Asset(
            id = "fiat",
            name = "Cuenta",
            category = AssetCategory.FIAT,
            currentPrice = BigDecimal.ONE,
            purchases = listOf(purchase.copy(unitPrice = BigDecimal.ONE)),
            isin = "IE00B4L5Y983",
            priceUpdatedAt = 123L,
            priceSource = "CoinGecko",
        )
        val fund = Asset(
            id = "fund",
            name = "Fondo",
            symbol = "IE00B03HCZ61",
            category = AssetCategory.FUND,
            currentPrice = BigDecimal("60.7"),
            purchases = listOf(purchase.copy(unitPrice = BigDecimal.TEN)),
            isin = "IE00B4L5Y983",
            priceUpdatedAt = 1_700_000_000_000L,
            priceSource = "x".repeat(90),
        )
        val etf = Asset(
            id = "etf",
            name = "ETF",
            symbol = "VWCE",
            category = AssetCategory.ETF,
            currentPrice = BigDecimal("124.33"),
            purchases = listOf(purchase.copy(unitPrice = BigDecimal.TEN)),
            isin = " ie00b4l5y983 ",
            priceUpdatedAt = 1_700_000_000_000L,
            priceSource = " justETF · XETRA ",
        )
        val badEtf = Asset(
            id = "bad-etf",
            name = "ETF malo",
            symbol = "VWCE",
            category = AssetCategory.ETF,
            currentPrice = BigDecimal("12"),
            purchases = listOf(purchase.copy(unitPrice = BigDecimal.TEN)),
            isin = "NO-ES-ISIN",
            priceUpdatedAt = -5L,
            priceSource = "CoinGecko",
        )

        val sanitized = BackupCodec.validateAndSanitize(
            BackupPayload("EUR", listOf(fiat, fund, etf, badEtf)),
        ).assets

        val cleanedFiat = sanitized[0]
        assertEquals("", cleanedFiat.isin)
        assertEquals(0L, cleanedFiat.priceUpdatedAt)
        assertEquals("", cleanedFiat.priceSource)

        val cleanedFund = sanitized[1]
        assertEquals("", cleanedFund.isin)
        assertEquals(1_700_000_000_000L, cleanedFund.priceUpdatedAt)
        assertEquals(60, cleanedFund.priceSource.length)
        assertEquals(0, BigDecimal("60.7").compareTo(cleanedFund.currentPrice))

        val cleanedEtf = sanitized[2]
        assertEquals("IE00B4L5Y983", cleanedEtf.isin)
        assertEquals(1_700_000_000_000L, cleanedEtf.priceUpdatedAt)
        assertEquals("justETF · XETRA", cleanedEtf.priceSource)

        val cleanedBadEtf = sanitized[3]
        assertEquals("", cleanedBadEtf.isin)
        assertEquals(0L, cleanedBadEtf.priceUpdatedAt)
        assertEquals("", cleanedBadEtf.priceSource)
    }
}
