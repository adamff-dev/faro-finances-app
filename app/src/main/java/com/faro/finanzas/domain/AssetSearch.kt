package com.faro.finanzas.domain

import com.faro.finanzas.model.Asset
import java.text.Normalizer
import java.util.Locale

/**
 * Búsqueda de activos por nombre, ticker, ISIN o clase, ignorando mayúsculas y tildes.
 * Lógica pura para poder probarla sin Android.
 */
object AssetSearch {
    private val DIACRITICS = Regex("\\p{Mn}+")

    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .lowercase(Locale.ROOT)
            .trim()

    fun filter(assets: List<Asset>, query: String): List<Asset> {
        val needle = normalize(query)
        if (needle.isEmpty()) return assets
        return assets.filter { asset ->
            listOf(asset.name, asset.symbol, asset.isin, asset.category.label)
                .any { normalize(it).contains(needle) }
        }
    }
}
