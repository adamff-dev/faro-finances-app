package com.faro.finanzas.model

/** Selectable custom icons for an asset. [Asset.iconKey] empty means the category icon. */
data class AssetIconOption(
    val key: String,
    val label: String,
)

object AssetIcons {
    const val DEFAULT_KEY = ""

    val options: List<AssetIconOption> = listOf(
        AssetIconOption("account_balance", "Banco"),
        AssetIconOption("payments", "Pagos"),
        AssetIconOption("savings", "Ahorro"),
        AssetIconOption("account_balance_wallet", "Cartera"),
        AssetIconOption("credit_card", "Tarjeta"),
        AssetIconOption("currency_exchange", "Divisa"),
        AssetIconOption("currency_bitcoin", "Cripto"),
        AssetIconOption("show_chart", "Gráfica"),
        AssetIconOption("pie_chart", "Fondos"),
        AssetIconOption("trending_up", "Rentabilidad"),
        AssetIconOption("real_estate_agent", "Inmueble"),
        AssetIconOption("directions_car", "Vehículo"),
        AssetIconOption("business", "Empresa"),
        AssetIconOption("school", "Formación"),
        AssetIconOption("diamond", "Lujo"),
        AssetIconOption("shield", "Seguro"),
        AssetIconOption("inventory_2", "Bienes"),
        AssetIconOption("rocket_launch", "Proyecto"),
        AssetIconOption("category", "Otros"),
    )

    private val validKeys: Set<String> = options.map { it.key }.toSet()

    fun sanitize(raw: String): String {
        val key = raw.trim().take(40)
        return if (key in validKeys) key else DEFAULT_KEY
    }

    fun label(key: String): String? = options.firstOrNull { it.key == key }?.label
}
