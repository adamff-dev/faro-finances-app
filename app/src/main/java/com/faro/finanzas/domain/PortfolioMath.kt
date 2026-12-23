package com.faro.finanzas.domain

import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.model.Purchase
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.UUID

data class CategoryAllocation(
    val category: AssetCategory,
    val value: BigDecimal,
    val share: BigDecimal,
)

data class AssetAllocation(
    val asset: Asset,
    val value: BigDecimal,
    val share: BigDecimal,
)

data class PortfolioSummary(
    val totalValue: BigDecimal,
    val totalCost: BigDecimal,
    val unrealizedPnl: BigDecimal,
    val unrealizedPnlPercent: BigDecimal?,
    val assetCount: Int,
)

object PortfolioMath {
    val ZERO: BigDecimal = BigDecimal.ZERO
    val ONE: BigDecimal = BigDecimal.ONE

    /** Up to 12 integer digits and 8 decimals: 999,999,999,999.99999999. */
    val MAX_AMOUNT: BigDecimal = BigDecimal("999999999999.99999999")
    const val MAX_DECIMALS = 8

    private const val DIVISION_SCALE = 12
    private const val PERCENT_SCALE = 10

    /** Removes trailing zeros without producing scientific notation-friendly negative scales. */
    fun clean(value: BigDecimal): BigDecimal {
        if (value.signum() == 0) return ZERO
        val stripped = value.stripTrailingZeros()
        return if (stripped.scale() < 0) stripped.setScale(0) else stripped
    }

    fun totalQuantity(asset: Asset): BigDecimal =
        clean(asset.purchases.fold(ZERO) { acc, purchase -> acc + purchase.quantity })

    fun totalFees(asset: Asset): BigDecimal =
        clean(asset.purchases.fold(ZERO) { acc, purchase -> acc + purchase.fee })

    fun totalCost(asset: Asset): BigDecimal =
        clean(
            asset.purchases.fold(ZERO) { acc, purchase ->
                acc + purchase.quantity * purchase.unitPrice + purchase.fee
            },
        )

    fun averageCost(asset: Asset, quantity: BigDecimal = totalQuantity(asset)): BigDecimal {
        if (quantity.signum() == 0) return ZERO
        return clean(totalCost(asset).divide(quantity, DIVISION_SCALE, RoundingMode.HALF_UP))
    }

    fun currentValue(asset: Asset): BigDecimal = clean(totalQuantity(asset) * asset.currentPrice)

    fun unrealizedPnl(asset: Asset): BigDecimal = clean(currentValue(asset) - totalCost(asset))

    fun unrealizedPnlPercent(asset: Asset): BigDecimal? {
        val cost = totalCost(asset)
        if (cost.signum() == 0) return null
        return clean(unrealizedPnl(asset).divide(cost, PERCENT_SCALE, RoundingMode.HALF_UP) * BigDecimal(100))
    }

    /** Online-priced asset still waiting for its first quote (no value yet). */
    fun isPendingQuote(asset: Asset): Boolean =
        asset.category.isOnlinePriced && asset.currentPrice.signum() <= 0

    /** Assets that contribute to totals and allocation. */
    fun includedInTotals(assets: List<Asset>): List<Asset> =
        assets.filter { it.includeInTotals && !isPendingQuote(it) }

    /** Assets excluded from totals (pending online quotes or explicitly excluded). */
    fun excludedFromTotals(assets: List<Asset>): List<Asset> =
        assets.filter { !it.includeInTotals || isPendingQuote(it) }

    fun summary(assets: List<Asset>): PortfolioSummary {
        val included = includedInTotals(assets)
        val totalValue = clean(included.fold(ZERO) { acc, asset -> acc + currentValue(asset) })
        val totalCost = clean(included.fold(ZERO) { acc, asset -> acc + totalCost(asset) })
        val pnl = clean(totalValue - totalCost)
        val pnlPercent = if (totalCost.signum() == 0) {
            null
        } else {
            clean(pnl.divide(totalCost, PERCENT_SCALE, RoundingMode.HALF_UP) * BigDecimal(100))
        }
        return PortfolioSummary(
            totalValue = totalValue,
            totalCost = totalCost,
            unrealizedPnl = pnl,
            unrealizedPnlPercent = pnlPercent,
            assetCount = included.size,
        )
    }

    /**
     * Re-denominates all stored monetary values from one base currency to another using [rate]
     * (units of the new currency per unit of the old one).
     * - Unit-priced assets: purchase prices, fees and the current price are scaled;
     *   quantities (participations, coins, units) stay untouched.
     * - Fiat and deposits: the stored amount (quantity) is scaled; price stays 1.
     */
    fun convertCurrency(assets: List<Asset>, rate: BigDecimal): List<Asset> {
        require(rate.signum() > 0) { "El tipo de cambio debe ser mayor que cero" }
        fun scale(value: BigDecimal): BigDecimal {
            if (value.signum() == 0) return ZERO
            return clean(value.multiply(rate).setScale(MAX_DECIMALS, RoundingMode.HALF_UP))
        }
        return assets.map { asset ->
            if (asset.category.isUnitPriced) {
                asset.copy(
                    currentPrice = scale(asset.currentPrice),
                    purchases = asset.purchases.map { purchase ->
                        purchase.copy(
                            unitPrice = scale(purchase.unitPrice),
                            fee = scale(purchase.fee),
                        )
                    },
                )
            } else {
                asset.copy(
                    currentPrice = ONE,
                    purchases = asset.purchases.map { purchase ->
                        purchase.copy(
                            quantity = scale(purchase.quantity),
                            unitPrice = ONE,
                            fee = ZERO,
                        )
                    },
                )
            }
        }
    }

    fun allocation(assets: List<Asset>): List<CategoryAllocation> {
        val included = includedInTotals(assets)
        val total = included.fold(ZERO) { acc, asset -> acc + currentValue(asset) }
        if (total.signum() <= 0) return emptyList()
        return AssetCategory.entries
            .map { category ->
                category to included.filter { it.category == category }
                    .fold(ZERO) { acc, asset -> acc + currentValue(asset) }
            }
            .filter { (_, value) -> value.signum() > 0 }
            .sortedByDescending { (_, value) -> value }
            .map { (category, value) ->
                CategoryAllocation(
                    category = category,
                    value = clean(value),
                    share = clean(value.divide(total, PERCENT_SCALE, RoundingMode.HALF_UP) * BigDecimal(100)),
                )
            }
    }

    /** Splits the value of a category (or any asset list) between its individual assets. */
    fun assetAllocation(assets: List<Asset>): List<AssetAllocation> {
        val included = includedInTotals(assets)
        val total = included.fold(ZERO) { acc, asset -> acc + currentValue(asset) }
        if (total.signum() <= 0) return emptyList()
        return included
            .mapNotNull { asset ->
                val value = currentValue(asset)
                if (value.signum() <= 0) {
                    null
                } else {
                    AssetAllocation(
                        asset = asset,
                        value = clean(value),
                        share = clean(
                            value.divide(total, PERCENT_SCALE, RoundingMode.HALF_UP) * BigDecimal(100),
                        ),
                    )
                }
            }
            .sortedWith(
                compareByDescending<AssetAllocation> { it.value }
                    .thenBy { it.asset.name.lowercase() },
            )
    }

    /**
     * Manual order when any asset has a [Asset.sortOrder]; assets without it go last and fall back
     * to value descending. Without manual positions the whole list keeps the value-desc order.
     */
    fun sortForDisplay(assets: List<Asset>): List<Asset> =
        assets.sortedWith(
            compareBy<Asset> { it.sortOrder ?: Int.MAX_VALUE }
                .thenByDescending { currentValue(it) }
                .thenBy { it.name.lowercase() },
        )

    /**
     * Swaps [assetId] with the asset one step up/down inside [visibleIds], keeping the positions of
     * all other assets in [orderedIds]. Returns [orderedIds] unchanged if the move is not possible.
     */
    fun moveAssetRelativeToVisible(
        orderedIds: List<String>,
        visibleIds: List<String>,
        assetId: String,
        offset: Int,
    ): List<String> {
        val visibleIndex = visibleIds.indexOf(assetId)
        val targetIndex = visibleIndex + offset
        if (visibleIndex < 0 || targetIndex !in visibleIds.indices) return orderedIds
        val otherId = visibleIds[targetIndex]
        val from = orderedIds.indexOf(assetId)
        val to = orderedIds.indexOf(otherId)
        if (from < 0 || to < 0) return orderedIds
        return orderedIds.toMutableList().apply {
            this[from] = otherId
            this[to] = assetId
        }
    }
}

object PortfolioOps {
    const val ADJUSTMENT_NOTE = "Ajuste de cantidad"

    fun addPurchase(asset: Asset, purchase: Purchase): Asset =
        asset.copy(purchases = asset.purchases + purchase)

    fun updatePurchase(asset: Asset, purchase: Purchase): Asset =
        asset.copy(purchases = asset.purchases.map { if (it.id == purchase.id) purchase else it })

    fun deletePurchase(asset: Asset, purchaseId: String): Asset =
        asset.copy(purchases = asset.purchases.filterNot { it.id == purchaseId })

    /**
     * Sets the total quantity while keeping the position coherent:
     * - Increasing adds an adjustment lot at the current average cost, so the average is preserved.
     * - Reducing trims the most recent lots first (by date, then by insertion order) and scales
     *   their fees proportionally. Emptying the position entirely is not allowed here.
     */
    fun adjustQuantity(
        asset: Asset,
        targetQuantity: BigDecimal,
        today: LocalDate,
        newId: () -> String = { UUID.randomUUID().toString() },
    ): Asset {
        require(targetQuantity.signum() > 0) { "La cantidad debe ser mayor que cero" }
        val target = PortfolioMath.clean(targetQuantity)
        val current = PortfolioMath.totalQuantity(asset)
        if (target.compareTo(current) == 0) return asset

        if (target > current) {
            val delta = PortfolioMath.clean(target - current)
            val unitPrice = if (asset.category.isUnitPriced) {
                PortfolioMath.averageCost(asset, current).takeIf { current.signum() > 0 } ?: PortfolioMath.ZERO
            } else {
                PortfolioMath.ONE
            }
            val lot = Purchase(
                id = newId(),
                quantity = delta,
                unitPrice = unitPrice,
                fee = PortfolioMath.ZERO,
                date = today.toString(),
                note = ADJUSTMENT_NOTE,
            )
            return asset.copy(purchases = asset.purchases + lot)
        }

        var toRemove = PortfolioMath.clean(current - target)
        val ordered = asset.purchases.withIndex().sortedWith(
            compareByDescending<IndexedValue<Purchase>> { it.value.date }.thenByDescending { it.index },
        )
        val removed = mutableSetOf<Int>()
        val replacements = mutableMapOf<Int, Purchase>()

        for ((index, lot) in ordered) {
            if (toRemove.signum() <= 0) break
            if (lot.quantity <= toRemove) {
                toRemove = PortfolioMath.clean(toRemove - lot.quantity)
                removed.add(index)
            } else {
                val remaining = PortfolioMath.clean(lot.quantity - toRemove)
                val newFee = if (lot.fee.signum() == 0) {
                    PortfolioMath.ZERO
                } else {
                    PortfolioMath.clean(
                        lot.fee.multiply(remaining)
                            .divide(lot.quantity, PortfolioMath.MAX_DECIMALS, RoundingMode.HALF_UP),
                    )
                }
                replacements[index] = lot.copy(quantity = remaining, fee = newFee)
                toRemove = PortfolioMath.ZERO
            }
        }

        val updated = asset.purchases.mapIndexedNotNull { index, lot ->
            when {
                index in replacements -> replacements[index]
                index in removed -> null
                else -> lot
            }
        }
        check(updated.isNotEmpty()) { "La posición no puede quedarse sin compras" }
        return asset.copy(purchases = updated)
    }

}

