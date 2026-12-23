package com.faro.finanzas

import com.faro.finanzas.domain.PortfolioMath
import com.faro.finanzas.domain.PortfolioOps
import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.model.Purchase
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortfolioMathTest {
    private fun bd(text: String) = BigDecimal(text)

    private fun asset(
        category: AssetCategory = AssetCategory.ETF,
        price: String = "150",
        purchases: List<Purchase>,
    ) = Asset(
        id = "a1",
        name = "Prueba",
        symbol = "TEST",
        category = category,
        currentPrice = bd(price),
        purchases = purchases,
    )

    private fun purchase(
        id: String,
        qty: String,
        price: String,
        fee: String = "0",
        date: String = "2025-01-01",
        note: String = "",
    ) = Purchase(
        id = id,
        quantity = bd(qty),
        unitPrice = bd(price),
        fee = bd(fee),
        date = date,
        note = note,
    )

    @Test
    fun `weighted average cost includes fees`() {
        val a = asset(
            purchases = listOf(
                purchase("p1", "2", "100", "2"),
                purchase("p2", "2", "120", "0"),
            ),
        )
        // Coste = 2*100 + 2 + 2*120 = 442; cantidad = 4; medio = 110,5
        assertEquals(bd("4"), PortfolioMath.totalQuantity(a))
        assertEquals(bd("442"), PortfolioMath.totalCost(a))
        assertEquals(bd("110.5"), PortfolioMath.averageCost(a))
        assertEquals(bd("2"), PortfolioMath.totalFees(a))
    }

    @Test
    fun `current value and pnl are computed correctly`() {
        val a = asset(
            price = "150",
            purchases = listOf(purchase("p1", "2", "100", "2"), purchase("p2", "2", "120")),
        )
        assertEquals(bd("600"), PortfolioMath.currentValue(a))
        assertEquals(bd("158"), PortfolioMath.unrealizedPnl(a))
        assertEquals(bd("35.74660633"), PortfolioMath.unrealizedPnlPercent(a))
    }

    @Test
    fun `summary aggregates assets and percent`() {
        val a = asset(
            price = "120",
            purchases = listOf(purchase("p1", "10", "100")),
        )
        val fiat = Asset(
            id = "f1",
            name = "Cuenta",
            symbol = "Banco",
            category = AssetCategory.FIAT,
            currentPrice = BigDecimal.ONE,
            purchases = listOf(purchase("p2", "500", "1")),
        )
        val summary = PortfolioMath.summary(listOf(a, fiat))
        assertEquals(bd("1700"), summary.totalValue)
        assertEquals(bd("1500"), summary.totalCost)
        assertEquals(bd("200"), summary.unrealizedPnl)
        assertEquals(bd("13.33333333"), summary.unrealizedPnlPercent)
        assertEquals(2, summary.assetCount)
    }

    @Test
    fun `summary with zero cost has no percent`() {
        val a = Asset(
            id = "a",
            name = "Regalo",
            symbol = "",
            category = AssetCategory.CRYPTO,
            currentPrice = bd("10"),
            purchases = listOf(purchase("p", "1", "0")),
        )
        val summary = PortfolioMath.summary(listOf(a))
        assertNull(summary.unrealizedPnlPercent)
        assertEquals(bd("10"), summary.unrealizedPnl)
    }

    @Test
    fun `allocation groups by category and sorts by value`() {
        val etf = asset(price = "100", purchases = listOf(purchase("p1", "3", "50")))
        val fiat = Asset(
            id = "f",
            name = "Efectivo",
            symbol = "",
            category = AssetCategory.FIAT,
            currentPrice = BigDecimal.ONE,
            purchases = listOf(purchase("p2", "100", "1")),
        )
        val crypto = Asset(
            id = "c",
            name = "Bitcoin",
            symbol = "BTC",
            category = AssetCategory.CRYPTO,
            currentPrice = bd("500"),
            purchases = listOf(purchase("p3", "0.5", "100")),
        )
        val allocation = PortfolioMath.allocation(listOf(etf, fiat, crypto))
        assertEquals(listOf(AssetCategory.ETF, AssetCategory.CRYPTO, AssetCategory.FIAT), allocation.map { it.category })
        assertEquals(bd("300"), allocation[0].value)
        assertEquals(bd("250"), allocation[1].value)
        assertEquals(bd("100"), allocation[2].value)
        // Shares add up to roughly 100.
        val totalShare = allocation.fold(BigDecimal.ZERO) { acc, entry -> acc + entry.share }
        assertTrue(totalShare in bd("99.999999")..bd("100.000001"))
    }

    @Test
    fun `allocation of empty or zero portfolio is empty`() {
        assertTrue(PortfolioMath.allocation(emptyList()).isEmpty())
        val zero = asset(price = "0", purchases = listOf(purchase("p1", "1", "100")))
        assertTrue(PortfolioMath.allocation(listOf(zero)).isEmpty())
    }

    @Test
    fun `summary and allocation ignore assets excluded from totals`() {
        val counted = asset(price = "100", purchases = listOf(purchase("p1", "3", "50")))
        val excluded = Asset(
            id = "excluded",
            name = "Excluido",
            symbol = "OUT",
            category = AssetCategory.CRYPTO,
            currentPrice = bd("500"),
            purchases = listOf(purchase("p2", "2", "100")),
            includeInTotals = false,
        )
        val summary = PortfolioMath.summary(listOf(counted, excluded))
        assertEquals(bd("300"), summary.totalValue)
        assertEquals(bd("150"), summary.totalCost)
        assertEquals(bd("150"), summary.unrealizedPnl)
        assertEquals(1, summary.assetCount)

        val allocation = PortfolioMath.allocation(listOf(counted, excluded))
        assertEquals(listOf(AssetCategory.ETF), allocation.map { it.category })
        assertEquals(bd("300"), allocation.single().value)
        assertEquals(bd("100"), allocation.single().share)
    }

    @Test
    fun `asset allocation splits a category by individual assets`() {
        val first = Asset(
            id = "a1",
            name = "MSCI World",
            symbol = "VWCE",
            category = AssetCategory.ETF,
            currentPrice = bd("100"),
            purchases = listOf(purchase("p1", "3", "50")),
        )
        val second = Asset(
            id = "a2",
            name = "S&P 500",
            symbol = "CSPX",
            category = AssetCategory.ETF,
            currentPrice = bd("50"),
            purchases = listOf(purchase("p2", "2", "20")),
        )
        val excluded = Asset(
            id = "a3",
            name = "Excluido",
            symbol = "OUT",
            category = AssetCategory.ETF,
            currentPrice = bd("100"),
            purchases = listOf(purchase("p3", "10", "10")),
            includeInTotals = false,
        )
        val otherCategory = Asset(
            id = "c1",
            name = "Bitcoin",
            symbol = "BTC",
            category = AssetCategory.CRYPTO,
            currentPrice = bd("500"),
            purchases = listOf(purchase("p4", "1", "100")),
        )
        val allocation = PortfolioMath.assetAllocation(listOf(first, second, excluded, otherCategory))
        assertEquals(listOf("c1", "a1", "a2"), allocation.map { it.asset.id })
        assertEquals(bd("500"), allocation[0].value)
        assertEquals(bd("300"), allocation[1].value)
        assertEquals(bd("100"), allocation[2].value)
        val totalShare = allocation.fold(BigDecimal.ZERO) { acc, entry -> acc + entry.share }
        assertTrue(totalShare in bd("99.999999")..bd("100.000001"))
    }

    @Test
    fun `sort for display uses manual order and falls back to value`() {
        val low = Asset(
            id = "low",
            name = "Bajo",
            symbol = "LOW",
            category = AssetCategory.CRYPTO,
            currentPrice = bd("10"),
            purchases = listOf(purchase("p1", "1", "5")),
            sortOrder = 1,
        )
        val high = Asset(
            id = "high",
            name = "Alto",
            symbol = "HIGH",
            category = AssetCategory.CRYPTO,
            currentPrice = bd("100"),
            purchases = listOf(purchase("p2", "1", "50")),
        )
        val manual = Asset(
            id = "manual",
            name = "Manual",
            symbol = "MAN",
            category = AssetCategory.CRYPTO,
            currentPrice = bd("1"),
            purchases = listOf(purchase("p3", "1", "1")),
            sortOrder = 0,
        )
        assertEquals(
            listOf("manual", "low", "high"),
            PortfolioMath.sortForDisplay(listOf(high, low, manual)).map { it.id },
        )
        assertEquals(
            listOf("high", "low", "manual"),
            PortfolioMath.sortForDisplay(
                listOf(high, low.copy(sortOrder = null), manual.copy(sortOrder = null)),
            ).map { it.id },
        )
    }

    @Test
    fun `move asset relative to visible order keeps other positions`() {
        val order = listOf("other1", "fiat1", "other2", "fiat2", "fiat3")
        val visible = listOf("fiat1", "fiat2", "fiat3")
        assertEquals(
            listOf("other1", "fiat2", "other2", "fiat1", "fiat3"),
            PortfolioMath.moveAssetRelativeToVisible(order, visible, "fiat1", 1),
        )
        assertEquals(
            listOf("other1", "fiat1", "other2", "fiat3", "fiat2"),
            PortfolioMath.moveAssetRelativeToVisible(order, visible, "fiat3", -1),
        )
        assertEquals(
            order,
            PortfolioMath.moveAssetRelativeToVisible(order, visible, "fiat1", -1),
        )
        assertEquals(
            order,
            PortfolioMath.moveAssetRelativeToVisible(order, visible, "fiat3", 1),
        )
    }

    @Test
    fun `currency conversion scales monetary values and leaves quantities untouched`() {
        val etf = Asset(
            id = "etf",
            name = "MSCI World",
            symbol = "VWCE",
            category = AssetCategory.ETF,
            currentPrice = bd("120"),
            purchases = listOf(purchase("p1", "2.5", "100", "2")),
            isin = "IE00B4L5Y983",
            priceUpdatedAt = 1_700_000_000_000L,
            priceSource = "justETF · XETRA",
        )
        val fiat = Asset(
            id = "fiat",
            name = "Cuenta",
            symbol = "Banco",
            category = AssetCategory.FIAT,
            currentPrice = BigDecimal.ONE,
            purchases = listOf(purchase("p2", "500", "1")),
        )
        val other = Asset(
            id = "other",
            name = "Plan",
            symbol = "",
            category = AssetCategory.OTHER,
            currentPrice = bd("50"),
            purchases = listOf(purchase("p3", "2", "40", "1")),
        )
        val converted = PortfolioMath.convertCurrency(listOf(etf, fiat, other), bd("1.1"))

        val convertedEtf = converted[0]
        assertEquals(bd("2.5"), PortfolioMath.totalQuantity(convertedEtf))
        assertEquals(bd("132"), convertedEtf.currentPrice)
        assertEquals(bd("110"), convertedEtf.purchases.single().unitPrice)
        assertEquals(bd("2.2"), convertedEtf.purchases.single().fee)
        assertEquals(bd("277.2"), PortfolioMath.totalCost(convertedEtf))
        assertEquals("IE00B4L5Y983", convertedEtf.isin)
        assertEquals(1_700_000_000_000L, convertedEtf.priceUpdatedAt)
        assertEquals("justETF · XETRA", convertedEtf.priceSource)

        val convertedFiat = converted[1]
        assertEquals(BigDecimal.ONE, convertedFiat.currentPrice)
        assertEquals(bd("550"), convertedFiat.purchases.single().quantity)
        assertEquals(BigDecimal.ONE, convertedFiat.purchases.single().unitPrice)
        assertEquals(BigDecimal.ZERO, convertedFiat.purchases.single().fee)
        assertEquals(bd("550"), PortfolioMath.currentValue(convertedFiat))

        val convertedOther = converted[2]
        assertEquals(bd("2"), convertedOther.purchases.single().quantity)
        assertEquals(bd("44"), convertedOther.purchases.single().unitPrice)
        assertEquals(bd("1.1"), convertedOther.purchases.single().fee)
        assertEquals(bd("55"), convertedOther.currentPrice)
    }

    @Test
    fun `currency conversion rounds to eight decimals and rejects invalid rates`() {
        val crypto = Asset(
            id = "c",
            name = "Bitcoin",
            symbol = "BTC",
            category = AssetCategory.CRYPTO,
            currentPrice = bd("0.00000001"),
            purchases = listOf(purchase("p", "12345678", "0.12345678")),
        )
        val converted = PortfolioMath.convertCurrency(listOf(crypto), bd("1.333333333"))
        assertEquals(bd("0.00000001"), converted.single().currentPrice)
        assertEquals(bd("0.16460904"), converted.single().purchases.single().unitPrice)
        try {
            PortfolioMath.convertCurrency(listOf(crypto), BigDecimal.ZERO)
            org.junit.Assert.fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `pending online prices are excluded from summary and allocations`() {
        val priced = Asset(
            id = "crypto",
            name = "Bitcoin",
            symbol = "BTC",
            category = AssetCategory.CRYPTO,
            currentPrice = bd("50000"),
            purchases = listOf(purchase("pc", "0.1", "40000")),
        )
        val pendingCrypto = Asset(
            id = "pending-crypto",
            name = "Ethereum",
            symbol = "ETH",
            category = AssetCategory.CRYPTO,
            currentPrice = BigDecimal.ZERO,
            purchases = listOf(purchase("pe", "1", "2000")),
        )
        val pendingEtf = Asset(
            id = "pending-etf",
            name = "MSCI World",
            symbol = "VWCE",
            category = AssetCategory.ETF,
            currentPrice = BigDecimal.ZERO,
            purchases = listOf(purchase("pf", "2", "100")),
            isin = "IE00B4L5Y983",
        )
        val assets = listOf(priced, pendingCrypto, pendingEtf)
        assertTrue(PortfolioMath.isPendingQuote(pendingCrypto))
        assertTrue(PortfolioMath.isPendingQuote(pendingEtf))
        assertFalse(PortfolioMath.isPendingQuote(priced))

        val summary = PortfolioMath.summary(assets)
        assertEquals(bd("5000"), summary.totalValue)
        assertEquals(bd("4000"), summary.totalCost)
        assertEquals(bd("1000"), summary.unrealizedPnl)
        assertEquals(bd("25"), summary.unrealizedPnlPercent)
        assertEquals(1, summary.assetCount)
        assertEquals(listOf(priced), PortfolioMath.includedInTotals(assets))
        assertEquals(listOf(pendingCrypto, pendingEtf), PortfolioMath.excludedFromTotals(assets))

        val allocation = PortfolioMath.allocation(assets)
        assertEquals(listOf(AssetCategory.CRYPTO), allocation.map { it.category })
        assertEquals(bd("5000"), allocation.single().value)
        assertEquals(bd("100"), allocation.single().share)

        val byAsset = PortfolioMath.assetAllocation(assets)
        assertEquals(listOf("crypto"), byAsset.map { it.asset.id })
        assertEquals(bd("5000"), byAsset.single().value)
        assertEquals(bd("100"), byAsset.single().share)
    }

    @Test
    fun `clean removes trailing zeros and avoids negative scale`() {
        assertEquals(bd("12.5"), PortfolioMath.clean(bd("12.5000")))
        assertEquals(bd("0"), PortfolioMath.clean(bd("0.000")))
        assertEquals(0, PortfolioMath.clean(bd("1000")).scale())
        assertEquals(bd("1000"), PortfolioMath.clean(bd("1E+3")))
    }
}

class PortfolioOpsTest {
    private fun bd(text: String) = BigDecimal(text)

    private fun purchase(
        id: String,
        qty: String,
        price: String,
        fee: String = "0",
        date: String = "2025-01-01",
    ) = Purchase(
        id = id,
        quantity = bd(qty),
        unitPrice = bd(price),
        fee = bd(fee),
        date = date,
    )

    private fun asset(category: AssetCategory = AssetCategory.ETF, purchases: List<Purchase>) = Asset(
        id = "a",
        name = "Activo",
        symbol = "SYM",
        category = category,
        currentPrice = bd("100"),
        purchases = purchases,
    )

    @Test
    fun `add update and delete purchase`() {
        var a = asset(purchases = listOf(purchase("p1", "1", "10")))
        a = PortfolioOps.addPurchase(a, purchase("p2", "2", "20"))
        assertEquals(2, a.purchases.size)
        a = PortfolioOps.updatePurchase(a, purchase("p2", "3", "30"))
        assertEquals(bd("3"), a.purchases.last().quantity)
        a = PortfolioOps.deletePurchase(a, "p1")
        assertEquals(listOf("p2"), a.purchases.map { it.id })
    }

    @Test
    fun `increasing quantity adds adjustment lot at average cost and preserves it`() {
        val a = asset(
            purchases = listOf(
                purchase("p1", "2", "100", "0", "2025-01-01"),
                purchase("p2", "2", "120", "0", "2025-02-01"),
            ),
        )
        val averageBefore = PortfolioMath.averageCost(a)
        val updated = PortfolioOps.adjustQuantity(a, bd("6"), LocalDate.of(2026, 12, 15)) { "new-id" }
        assertEquals(bd("6"), PortfolioMath.totalQuantity(updated))
        assertEquals(bd("660"), PortfolioMath.totalCost(updated))
        assertEquals(averageBefore, PortfolioMath.averageCost(updated))
        val lot = updated.purchases.last()
        assertEquals("new-id", lot.id)
        assertEquals(bd("2"), lot.quantity)
        assertEquals(bd("110"), lot.unitPrice)
        assertEquals("2026-12-15", lot.date)
        assertEquals(PortfolioOps.ADJUSTMENT_NOTE, lot.note)
        assertEquals(bd("0"), lot.fee)
    }

    @Test
    fun `reducing quantity trims newest lots first and scales fees proportionally`() {
        val a = asset(
            purchases = listOf(
                purchase("old", "4", "100", "4", "2025-01-01"),
                purchase("new", "2", "150", "2", "2025-06-01"),
            ),
        )
        val partial = PortfolioOps.adjustQuantity(a, bd("5"), LocalDate.of(2026, 12, 15))
        assertEquals(2, partial.purchases.size)
        val newer = partial.purchases.first { it.id == "new" }
        assertEquals(bd("1"), newer.quantity)
        assertEquals(bd("1"), newer.fee)
        assertEquals(bd("4"), partial.purchases.first { it.id == "old" }.quantity)
        assertEquals(bd("4"), partial.purchases.first { it.id == "old" }.fee)
        assertEquals(bd("5"), PortfolioMath.totalQuantity(partial))

        val deeper = PortfolioOps.adjustQuantity(a, bd("3"), LocalDate.of(2026, 12, 15))
        assertEquals(1, deeper.purchases.size)
        val older = deeper.purchases.single()
        assertEquals("old", older.id)
        assertEquals(bd("3"), older.quantity)
        assertEquals(bd("3"), older.fee)
    }

    @Test
    fun `reducing quantity twice is consistent`() {
        val a = asset(
            purchases = listOf(
                purchase("p1", "5", "10", "0", "2025-01-01"),
                purchase("p2", "5", "20", "0", "2025-02-01"),
            ),
        )
        val once = PortfolioOps.adjustQuantity(a, bd("3"), LocalDate.of(2026, 1, 1))
        assertEquals(1, once.purchases.size)
        assertEquals(bd("3"), PortfolioMath.totalQuantity(once))
        assertEquals(bd("10"), once.purchases.single().unitPrice)
    }

    @Test
    fun `same quantity returns same asset instance`() {
        val a = asset(purchases = listOf(purchase("p1", "2", "10")))
        val updated = PortfolioOps.adjustQuantity(a, bd("2.0"), LocalDate.of(2026, 1, 1))
        assertTrue(a === updated)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `zero target quantity is rejected`() {
        val a = asset(purchases = listOf(purchase("p1", "2", "10")))
        PortfolioOps.adjustQuantity(a, BigDecimal.ZERO, LocalDate.of(2026, 1, 1))
    }
}
