package com.faro.finanzas.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.CurrencyBitcoin
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.RealEstateAgent
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.model.AssetIcons
import com.faro.finanzas.ui.theme.faroExtendedColors

val AssetCategory.icon: ImageVector
    get() = when (this) {
        AssetCategory.FIAT -> Icons.Rounded.Payments
        AssetCategory.DEPOSIT -> Icons.Rounded.AccountBalance
        AssetCategory.ETF -> Icons.AutoMirrored.Rounded.ShowChart
        AssetCategory.CRYPTO -> Icons.Rounded.CurrencyBitcoin
        AssetCategory.FUND -> Icons.Rounded.PieChart
        AssetCategory.OTHER -> Icons.Rounded.Category
    }

fun assetIconVector(key: String): ImageVector? = when (key) {
    "account_balance" -> Icons.Rounded.AccountBalance
    "payments" -> Icons.Rounded.Payments
    "savings" -> Icons.Rounded.Savings
    "account_balance_wallet" -> Icons.Rounded.AccountBalanceWallet
    "credit_card" -> Icons.Rounded.CreditCard
    "currency_exchange" -> Icons.Rounded.CurrencyExchange
    "currency_bitcoin" -> Icons.Rounded.CurrencyBitcoin
    "show_chart" -> Icons.AutoMirrored.Rounded.ShowChart
    "pie_chart" -> Icons.Rounded.PieChart
    "trending_up" -> Icons.AutoMirrored.Rounded.TrendingUp
    "real_estate_agent" -> Icons.Rounded.RealEstateAgent
    "directions_car" -> Icons.Rounded.DirectionsCar
    "business" -> Icons.Rounded.Business
    "school" -> Icons.Rounded.School
    "diamond" -> Icons.Rounded.Diamond
    "shield" -> Icons.Rounded.Shield
    "inventory_2" -> Icons.Rounded.Inventory2
    "rocket_launch" -> Icons.Rounded.RocketLaunch
    "category" -> Icons.Rounded.Category
    else -> null
}

val Asset.displayIcon: ImageVector
    get() = assetIconVector(AssetIcons.sanitize(iconKey)) ?: category.icon

@Composable
fun AssetCategory.tint(): Color {
    val ext = faroExtendedColors()
    return when (this) {
        AssetCategory.FIAT -> ext.fiat
        AssetCategory.DEPOSIT -> ext.deposit
        AssetCategory.ETF -> ext.etf
        AssetCategory.CRYPTO -> ext.crypto
        AssetCategory.FUND -> ext.fund
        AssetCategory.OTHER -> ext.other
    }
}

/** Category-dependent wording so fiat/deposits read naturally. */
object CategoryCopy {
    fun symbolLabel(category: AssetCategory): String = when (category) {
        AssetCategory.FUND -> "ISIN"
        AssetCategory.ETF -> "Ticker (opcional)"
        AssetCategory.CRYPTO -> "Ticker"
        AssetCategory.FIAT, AssetCategory.DEPOSIT, AssetCategory.OTHER -> "Entidad o identificador"
    }

    fun symbolPlaceholder(category: AssetCategory): String = when (category) {
        AssetCategory.FUND -> "IE00B4L5Y983"
        AssetCategory.ETF -> "VWCE"
        AssetCategory.CRYPTO -> "BTC"
        AssetCategory.FIAT -> "Banco, cuenta…"
        AssetCategory.DEPOSIT -> "Banco o entidad"
        AssetCategory.OTHER -> "Opcional"
    }

    fun symbolHint(category: AssetCategory): String? = when (category) {
        AssetCategory.FUND -> "12 caracteres. Se usa para consultar el valor liquidativo online."
        AssetCategory.ETF -> "Opcional. Ej.: VWCE, CSPX."
        AssetCategory.CRYPTO -> "Ej.: BTC, ETH, SOL. Obligatorio al crear un activo nuevo."
        else -> null
    }

    fun quantityLabel(category: AssetCategory): String = when (category) {
        AssetCategory.FIAT, AssetCategory.DEPOSIT -> "Importe"
        AssetCategory.ETF, AssetCategory.FUND -> "Participaciones"
        AssetCategory.CRYPTO -> "Cantidad"
        AssetCategory.OTHER -> "Cantidad"
    }

    fun initialQuantityHint(category: AssetCategory): String = when (category) {
        AssetCategory.FIAT -> "Dinero disponible en esta cuenta o efectivo."
        AssetCategory.DEPOSIT -> "Importe aportado al depósito."
        AssetCategory.ETF -> "Número de participaciones o unidades del ETF/ETC."
        AssetCategory.CRYPTO -> "Cantidad de criptomonedas. Admite hasta 8 decimales."
        AssetCategory.FUND -> "Participaciones del fondo."
        AssetCategory.OTHER -> "Unidades del activo."
    }

    fun purchaseWord(category: AssetCategory): String =
        if (category.isUnitPriced) "compra" else "aportación"

    fun purchasesTitle(category: AssetCategory): String =
        if (category.isUnitPriced) "Compras" else "Aportaciones"

    fun addPurchaseLabel(category: AssetCategory): String =
        if (category.isUnitPriced) "Añadir compra" else "Añadir fondos"

    fun editQuantityLabel(category: AssetCategory): String = when (category) {
        AssetCategory.FIAT, AssetCategory.DEPOSIT -> "Editar saldo"
        AssetCategory.ETF, AssetCategory.FUND -> "Editar participaciones"
        AssetCategory.CRYPTO, AssetCategory.OTHER -> "Editar cantidad"
    }

    fun quantityWithUnit(category: AssetCategory, quantityText: String): String = when (category) {
        AssetCategory.ETF, AssetCategory.FUND -> "$quantityText ${if (quantityText == "1") "participación" else "participaciones"}"
        AssetCategory.CRYPTO -> "$quantityText unidades"
        AssetCategory.OTHER -> "$quantityText unidades"
        AssetCategory.FIAT, AssetCategory.DEPOSIT -> quantityText
    }

    fun priceUnitLabel(category: AssetCategory): String = when (category) {
        AssetCategory.ETF, AssetCategory.FUND -> "por participación"
        else -> "por unidad"
    }

    fun purchasePriceLabel(category: AssetCategory): String = when (category) {
        AssetCategory.ETF, AssetCategory.FUND -> "Precio de compra por participación"
        else -> "Precio de compra por unidad"
    }

    fun quantityStatLabel(category: AssetCategory): String = when (category) {
        AssetCategory.ETF, AssetCategory.FUND -> "Participaciones"
        else -> "Cantidad"
    }

    fun namePlaceholder(category: AssetCategory): String = when (category) {
        AssetCategory.FIAT -> "Cuenta corriente, efectivo…"
        AssetCategory.DEPOSIT -> "Depósito a plazo, cuenta remunerada…"
        AssetCategory.ETF -> "MSCI World, S&P 500…"
        AssetCategory.CRYPTO -> "Bitcoin, Ethereum…"
        AssetCategory.FUND -> "Fondo indexado…"
        AssetCategory.OTHER -> "Plan de pensiones, materia prima…"
    }
}
