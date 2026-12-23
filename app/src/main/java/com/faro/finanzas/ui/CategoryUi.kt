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
import androidx.compose.ui.res.stringResource
import com.faro.finanzas.data.RelockTimeout
import com.faro.finanzas.data.ThemeMode
import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.model.AssetIcons
import com.faro.finanzas.ui.theme.faroExtendedColors
import com.faro.finanzas.R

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
    @Composable
    fun symbolLabel(category: AssetCategory): String = when (category) {
        AssetCategory.FUND -> stringResource(R.string.ui_isin)
        AssetCategory.ETF -> stringResource(R.string.ui_ticker_opcional)
        AssetCategory.CRYPTO -> stringResource(R.string.ui_ticker)
        AssetCategory.FIAT, AssetCategory.DEPOSIT, AssetCategory.OTHER -> stringResource(R.string.ui_entidad_o_identificador)
    }

    @Composable
    fun symbolPlaceholder(category: AssetCategory): String = when (category) {
        AssetCategory.FUND -> stringResource(R.string.ui_ie00b4l5y983)
        AssetCategory.ETF -> stringResource(R.string.ui_vwce)
        AssetCategory.CRYPTO -> stringResource(R.string.ui_btc)
        AssetCategory.FIAT -> stringResource(R.string.ui_banco_cuenta)
        AssetCategory.DEPOSIT -> stringResource(R.string.ui_banco_o_entidad)
        AssetCategory.OTHER -> stringResource(R.string.ui_opcional)
    }

    @Composable
    fun symbolHint(category: AssetCategory): String? = when (category) {
        AssetCategory.FUND -> stringResource(R.string.ui_12_caracteres_se_usa_para_consultar_el_valor_liquidativo)
        AssetCategory.ETF -> stringResource(R.string.ui_opcional_ej_vwce_cspx)
        AssetCategory.CRYPTO -> stringResource(R.string.ui_ej_btc_eth_sol_obligatorio_al_crear_un_activo_nuevo)
        else -> null
    }

    @Composable
    fun quantityLabel(category: AssetCategory): String = when (category) {
        AssetCategory.FIAT, AssetCategory.DEPOSIT -> stringResource(R.string.ui_importe)
        AssetCategory.ETF, AssetCategory.FUND -> stringResource(R.string.ui_participaciones)
        AssetCategory.CRYPTO -> stringResource(R.string.ui_cantidad)
        AssetCategory.OTHER -> stringResource(R.string.ui_cantidad)
    }

    @Composable
    fun initialQuantityHint(category: AssetCategory): String = when (category) {
        AssetCategory.FIAT -> stringResource(R.string.ui_dinero_disponible_en_esta_cuenta_o_efectivo)
        AssetCategory.DEPOSIT -> stringResource(R.string.ui_importe_aportado_al_deposito)
        AssetCategory.ETF -> stringResource(R.string.ui_numero_de_participaciones_o_unidades_del_etf_etc)
        AssetCategory.CRYPTO -> stringResource(R.string.ui_cantidad_de_criptomonedas_admite_hasta_8_decimales)
        AssetCategory.FUND -> stringResource(R.string.ui_participaciones_del_fondo)
        AssetCategory.OTHER -> stringResource(R.string.ui_unidades_del_activo)
    }

    @Composable
    fun purchaseWord(category: AssetCategory): String =
        if (category.isUnitPriced) stringResource(R.string.ui_compra) else stringResource(R.string.ui_aportacion)

    @Composable
    fun purchasesTitle(category: AssetCategory): String =
        if (category.isUnitPriced) stringResource(R.string.ui_compras) else stringResource(R.string.ui_aportaciones)

    @Composable
    fun addPurchaseLabel(category: AssetCategory): String =
        if (category.isUnitPriced) stringResource(R.string.ui_anadir_compra) else stringResource(R.string.ui_anadir_fondos)

    @Composable
    fun editQuantityLabel(category: AssetCategory): String = when (category) {
        AssetCategory.FIAT, AssetCategory.DEPOSIT -> stringResource(R.string.ui_editar_saldo)
        AssetCategory.ETF, AssetCategory.FUND -> stringResource(R.string.ui_editar_participaciones)
        AssetCategory.CRYPTO, AssetCategory.OTHER -> stringResource(R.string.ui_editar_cantidad)
    }

    @Composable
    fun quantityWithUnit(category: AssetCategory, quantityText: String): String = when (category) {
        AssetCategory.ETF, AssetCategory.FUND -> if (quantityText == "1") {
            stringResource(R.string.ui_participacion_singular, quantityText)
        } else {
            stringResource(R.string.ui_participaciones_plural, quantityText)
        }
        AssetCategory.CRYPTO, AssetCategory.OTHER -> stringResource(R.string.ui_quantitytext_unidades, quantityText)
        AssetCategory.FIAT, AssetCategory.DEPOSIT -> quantityText
    }

    @Composable
    fun priceUnitLabel(category: AssetCategory): String = when (category) {
        AssetCategory.ETF, AssetCategory.FUND -> stringResource(R.string.ui_por_participacion)
        else -> stringResource(R.string.ui_por_unidad)
    }

    @Composable
    fun purchasePriceLabel(category: AssetCategory): String = when (category) {
        AssetCategory.ETF, AssetCategory.FUND -> stringResource(R.string.ui_precio_de_compra_por_participacion)
        else -> stringResource(R.string.ui_precio_de_compra_por_unidad)
    }

    @Composable
    fun quantityStatLabel(category: AssetCategory): String = when (category) {
        AssetCategory.ETF, AssetCategory.FUND -> stringResource(R.string.ui_participaciones)
        else -> stringResource(R.string.ui_cantidad)
    }

    @Composable
    fun namePlaceholder(category: AssetCategory): String = when (category) {
        AssetCategory.FIAT -> stringResource(R.string.ui_cuenta_corriente_efectivo)
        AssetCategory.DEPOSIT -> stringResource(R.string.ui_deposito_a_plazo_cuenta_remunerada)
        AssetCategory.ETF -> stringResource(R.string.ui_msci_world_s_p_500)
        AssetCategory.CRYPTO -> stringResource(R.string.ui_bitcoin_ethereum)
        AssetCategory.FUND -> stringResource(R.string.ui_fondo_indexado)
        AssetCategory.OTHER -> stringResource(R.string.ui_plan_de_pensiones_materia_prima)
    }
}

/** UI labels resolved from resources, keeping domain/model classes free of Android resources. */
@Composable
fun categoryLabel(category: AssetCategory): String = when (category) {
    AssetCategory.FIAT -> stringResource(R.string.category_fiat)
    AssetCategory.DEPOSIT -> stringResource(R.string.category_deposit)
    AssetCategory.ETF -> stringResource(R.string.category_etf)
    AssetCategory.CRYPTO -> stringResource(R.string.category_crypto)
    AssetCategory.FUND -> stringResource(R.string.category_fund_full)
    AssetCategory.OTHER -> stringResource(R.string.category_other)
}

@Composable
fun themeModeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
    ThemeMode.LIGHT -> stringResource(R.string.theme_light)
    ThemeMode.DARK -> stringResource(R.string.theme_dark)
}

@Composable
fun relockTimeoutLabel(timeout: RelockTimeout): String = when (timeout) {
    RelockTimeout.IMMEDIATELY -> stringResource(R.string.ui_inmediatamente)
    RelockTimeout.ONE_MINUTE -> stringResource(R.string.ui_1_minuto)
    RelockTimeout.FIVE_MINUTES -> stringResource(R.string.ui_5_minutos)
    RelockTimeout.FIFTEEN_MINUTES -> stringResource(R.string.ui_15_minutos)
    RelockTimeout.THIRTY_MINUTES -> stringResource(R.string.ui_30_minutos)
    RelockTimeout.ONE_HOUR -> stringResource(R.string.ui_1_hora)
    RelockTimeout.FOUR_HOURS -> stringResource(R.string.ui_4_horas)
}

@Composable
fun currencyName(code: String): String = when (code) {
    "EUR" -> stringResource(R.string.currency_eur)
    "USD" -> stringResource(R.string.currency_usd)
    "GBP" -> stringResource(R.string.currency_gbp)
    "CHF" -> stringResource(R.string.currency_chf)
    "JPY" -> stringResource(R.string.currency_jpy)
    "MXN" -> stringResource(R.string.currency_mxn)
    "COP" -> stringResource(R.string.currency_cop)
    "ARS" -> stringResource(R.string.currency_ars)
    "CLP" -> stringResource(R.string.currency_clp)
    "PEN" -> stringResource(R.string.currency_pen)
    "BRL" -> stringResource(R.string.currency_brl)
    else -> code
}

@Composable
fun assetIconLabel(key: String): String? = when (key) {
    "account_balance" -> stringResource(R.string.ui_icon_banco)
    "payments" -> stringResource(R.string.ui_icon_pagos)
    "savings" -> stringResource(R.string.ui_icon_ahorro)
    "account_balance_wallet" -> stringResource(R.string.ui_icon_cartera)
    "credit_card" -> stringResource(R.string.ui_icon_tarjeta)
    "currency_exchange" -> stringResource(R.string.ui_icon_divisa)
    "currency_bitcoin" -> stringResource(R.string.category_crypto)
    "show_chart" -> stringResource(R.string.ui_icon_grafica)
    "pie_chart" -> stringResource(R.string.category_fund_short)
    "trending_up" -> stringResource(R.string.ui_icon_rentabilidad)
    "real_estate_agent" -> stringResource(R.string.ui_icon_inmueble)
    "directions_car" -> stringResource(R.string.ui_icon_vehiculo)
    "business" -> stringResource(R.string.ui_icon_empresa)
    "school" -> stringResource(R.string.ui_icon_formacion)
    "diamond" -> stringResource(R.string.ui_icon_lujo)
    "shield" -> stringResource(R.string.ui_icon_seguro)
    "inventory_2" -> stringResource(R.string.ui_icon_bienes)
    "rocket_launch" -> stringResource(R.string.ui_icon_proyecto)
    "category" -> stringResource(R.string.category_other)
    else -> null
}
