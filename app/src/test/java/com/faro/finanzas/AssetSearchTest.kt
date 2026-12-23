package com.faro.finanzas

import com.faro.finanzas.domain.AssetSearch
import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetSearchTest {
    private fun asset(
        id: String,
        name: String,
        symbol: String = "",
        category: AssetCategory = AssetCategory.ETF,
        isin: String = "",
    ) = Asset(
        id = id,
        name = name,
        symbol = symbol,
        category = category,
        currentPrice = BigDecimal("10"),
        isin = isin,
    )

    @Test
    fun `blank query keeps every asset in order`() {
        val assets = listOf(
            asset("1", "iShares MSCI World"),
            asset("2", "Bitcoin", symbol = "BTC", category = AssetCategory.CRYPTO),
        )
        assertEquals(assets, AssetSearch.filter(assets, ""))
        assertEquals(assets, AssetSearch.filter(assets, "   "))
    }

    @Test
    fun `matches name ignoring case and accents`() {
        val assets = listOf(
            asset("1", "Acción Iberdrola"),
            asset("2", "Bonos del Estado", category = AssetCategory.OTHER),
        )
        assertEquals(listOf("1"), AssetSearch.filter(assets, "accion").map { it.id })
        assertEquals(listOf("1"), AssetSearch.filter(assets, "IBERDROLA").map { it.id })
        assertEquals(listOf("2"), AssetSearch.filter(assets, "estado").map { it.id })
    }

    @Test
    fun `matches ticker isin and category label`() {
        val assets = listOf(
            asset("1", "Bitcoin", symbol = "BTC", category = AssetCategory.CRYPTO),
            asset("2", "iShares MSCI World", isin = "IE00B4L5Y983"),
            asset("3", "Cuenta nómina", category = AssetCategory.DEPOSIT),
        )
        assertEquals(listOf("1"), AssetSearch.filter(assets, "btc").map { it.id })
        assertEquals(listOf("2"), AssetSearch.filter(assets, "ie00b4l5y983").map { it.id })
        assertEquals(listOf("3"), AssetSearch.filter(assets, "deposito").map { it.id })
    }

    @Test
    fun `returns empty when nothing matches`() {
        val assets = listOf(asset("1", "iShares MSCI World"))
        assertTrue(AssetSearch.filter(assets, "no existe").isEmpty())
    }
}
