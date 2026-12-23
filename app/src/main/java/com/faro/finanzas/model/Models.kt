package com.faro.finanzas.model

import com.faro.finanzas.data.BigDecimalSerializer
import java.math.BigDecimal
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class AssetCategory(val label: String) {
    @SerialName("fiat")
    FIAT("Fiat"),

    @SerialName("deposit")
    DEPOSIT("Depósitos"),

    @SerialName("etf")
    ETF("ETF / ETC"),

    @SerialName("crypto")
    CRYPTO("Cripto"),

    @SerialName("fund")
    FUND("Fondos indexados"),

    @SerialName("other")
    OTHER("Otros");

    /** Fiat and deposits are stored as 1:1 balances without a separate unit price. */
    val isUnitPriced: Boolean
        get() = this != FIAT && this != DEPOSIT

    /** Categories whose price can be fetched from an online provider. */
    val isOnlinePriced: Boolean
        get() = this == ETF || this == CRYPTO || this == FUND
}

@Serializable
data class Purchase(
    val id: String,
    @Serializable(with = BigDecimalSerializer::class)
    val quantity: BigDecimal,
    @Serializable(with = BigDecimalSerializer::class)
    val unitPrice: BigDecimal,
    @Serializable(with = BigDecimalSerializer::class)
    val fee: BigDecimal = BigDecimal.ZERO,
    /** ISO-8601 local date, e.g. 2026-12-15. */
    val date: String,
    val note: String = "",
)

@Serializable
data class Asset(
    val id: String,
    val name: String,
    val symbol: String = "",
    val category: AssetCategory,
    @Serializable(with = BigDecimalSerializer::class)
    val currentPrice: BigDecimal,
    val purchases: List<Purchase> = emptyList(),
    /** Optional ISIN for ETF/ETC online quotes. Funds keep their ISIN in [symbol]. */
    val isin: String = "",
    /** Epoch millis of the last successful online quote; 0 when the price is manual. */
    val priceUpdatedAt: Long = 0L,
    /** Online provider label, empty when the price is manual. */
    val priceSource: String = "",
    /** Optional custom icon key; empty uses the category icon. */
    val iconKey: String = AssetIcons.DEFAULT_KEY,
    /** Whether the asset contributes to total value and allocation. */
    val includeInTotals: Boolean = true,
    /** Manual position in the asset list; null keeps the default value-desc order. */
    val sortOrder: Int? = null,
)

data class AssetDraft(
    val name: String,
    val symbol: String,
    val category: AssetCategory,
    val currentPrice: BigDecimal,
    /** Present only when creating an asset. */
    val initialPurchase: PurchaseDraft? = null,
    /** Optional ISIN for ETF/ETC online quotes. */
    val isin: String = "",
    /** Last online quote timestamp included by the form, 0 when manual or pending. */
    val priceUpdatedAt: Long = 0L,
    /** Last online quote provider included by the form, empty when manual or pending. */
    val priceSource: String = "",
    /** Optional custom icon key; empty uses the category icon. */
    val iconKey: String = AssetIcons.DEFAULT_KEY,
    /** Whether the asset contributes to total value and allocation. */
    val includeInTotals: Boolean = true,
)

data class PurchaseDraft(
    val quantity: BigDecimal,
    val unitPrice: BigDecimal,
    val fee: BigDecimal,
    val date: String,
    val note: String,
)
