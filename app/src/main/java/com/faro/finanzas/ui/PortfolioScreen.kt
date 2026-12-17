package com.faro.finanzas.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.faro.finanzas.domain.AssetAllocation
import com.faro.finanzas.domain.CategoryAllocation
import com.faro.finanzas.domain.PortfolioMath
import com.faro.finanzas.domain.PortfolioSummary
import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.quotes.QuoteEligibility
import com.faro.finanzas.ui.components.CategoryIconTile
import com.faro.finanzas.ui.components.CircleIconButton
import com.faro.finanzas.ui.components.FaroCard
import com.faro.finanzas.ui.components.FaroMark
import com.faro.finanzas.ui.components.FaroPrimaryButton
import com.faro.finanzas.ui.components.FaroSecondaryButton
import com.faro.finanzas.ui.components.HeroSurface
import com.faro.finanzas.ui.theme.faroExtendedColors
import com.faro.finanzas.util.Formatters
import java.math.BigDecimal
import java.time.LocalDate

@Composable
fun PortfolioScreen(
    assets: List<Asset>,
    currencyCode: String,
    quotesRefreshing: Boolean,
    refreshingAssetIds: Set<String>,
    quoteErrors: Map<String, String>,
    autoPriceUpdates: Boolean,
    offline: Boolean,
    onRefreshAll: () -> Unit,
    onAddAsset: () -> Unit,
    onOpenAsset: (String) -> Unit,
    onReorderAssets: (List<String>) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var filterName by rememberSaveable { mutableStateOf<String?>(null) }
    var reordering by rememberSaveable { mutableStateOf(false) }
    val presentCategories = remember(assets) {
        AssetCategory.entries.filter { category -> assets.any { it.category == category } }
    }
    val selectedCategory = filterName
        ?.let { name -> presentCategories.firstOrNull { it.name == name } }
    // Pending online quotes have no fiat value yet; excluding them prevents a
    // misleading total and a -100% loss while the quote is being fetched.
    // Assets excluded from totals still appear in the list but never count.
    val summaryAssets = remember(assets) {
        assets.filter { it.includeInTotals && !QuoteEligibility.isPendingQuote(it) }
    }
    val summary = remember(summaryAssets) { PortfolioMath.summary(summaryAssets) }
    val categoryAllocation = remember(summaryAssets) { PortfolioMath.allocation(summaryAssets) }
    val selectedAssetAllocation = remember(summaryAssets, selectedCategory) {
        if (selectedCategory == null) {
            emptyList()
        } else {
            PortfolioMath.assetAllocation(summaryAssets.filter { it.category == selectedCategory })
        }
    }
    val hasAllocation = if (selectedCategory == null) {
        categoryAllocation.isNotEmpty()
    } else {
        selectedAssetAllocation.isNotEmpty()
    }
    val onlineAssets = remember(assets) {
        assets.filter { QuoteEligibility.supportsOnlineQuotes(it.category) }
    }
    val canRefreshOnline = remember(onlineAssets) {
        onlineAssets.any { QuoteEligibility.canUpdateOnline(it) }
    }
    val lastQuoteUpdate = remember(onlineAssets) {
        onlineAssets.maxOfOrNull { it.priceUpdatedAt } ?: 0L
    }
    val pendingQuoteCount = remember(onlineAssets) {
        onlineAssets.count { QuoteEligibility.isPendingQuote(it) }
    }
    val activeErrorCount = remember(assets, quoteErrors) {
        quoteErrors.keys.count { id -> assets.any { it.id == id } }
    }
    val sorted = remember(assets) { PortfolioMath.sortForDisplay(assets) }
    val sortedIds = remember(sorted) { sorted.map { it.id } }
    val filtered = remember(sorted, selectedCategory) {
        if (selectedCategory == null) sorted else sorted.filter { it.category == selectedCategory }
    }
    val filteredIds = remember(filtered) { filtered.map { it.id } }
    val reorderingActive = reordering && assets.size > 1

    fun moveVisibleAsset(assetId: String, offset: Int) {
        val updatedOrder = PortfolioMath.moveAssetRelativeToVisible(
            orderedIds = sortedIds,
            visibleIds = filteredIds,
            assetId = assetId,
            offset = offset,
        )
        if (updatedOrder != sortedIds) onReorderAssets(updatedOrder)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = Formatters.formatLongDate(LocalDate.now()),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Cartera",
                            style = MaterialTheme.typography.displayMedium,
                            color = scheme.onBackground,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    FaroMark(size = 46.dp)
                }
            }

            item(key = "hero") {
                PortfolioHero(
                    summary = summary,
                    currencyCode = currencyCode,
                )
            }

            if (onlineAssets.isNotEmpty()) {
                item(key = "quotes-status") {
                    QuotesStatusCard(
                        lastUpdatedAt = lastQuoteUpdate,
                        refreshing = quotesRefreshing,
                        autoPriceUpdates = autoPriceUpdates,
                        offline = offline,
                        pendingCount = pendingQuoteCount,
                        errorCount = activeErrorCount,
                        canRefresh = canRefreshOnline,
                        onRefreshAll = onRefreshAll,
                    )
                }
            }

            if (assets.isEmpty()) {
                item(key = "empty") {
                    EmptyPortfolioCard(onAddAsset = onAddAsset)
                }
            } else {
                if (hasAllocation) {
                    item(key = "allocation") {
                        AllocationCard(
                            categoryAllocation = categoryAllocation,
                            assetAllocation = selectedAssetAllocation,
                            showByAsset = selectedCategory != null,
                            currencyCode = currencyCode,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }

                item(key = "assets-header") {
                    Column(modifier = Modifier.padding(top = 6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Tus activos",
                                style = MaterialTheme.typography.headlineSmall,
                                color = scheme.onBackground,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (filtered.size == assets.size) {
                                    if (assets.size == 1) "1 activo" else "${assets.size} activos"
                                } else {
                                    "${filtered.size} de ${assets.size}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                            if (assets.size > 1) {
                                Spacer(Modifier.width(4.dp))
                                TextButton(
                                    onClick = { reordering = !reordering },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Icon(
                                        imageVector = if (reorderingActive) {
                                            Icons.Rounded.Check
                                        } else {
                                            Icons.Rounded.SwapVert
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (reorderingActive) "Listo" else "Reordenar",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                        }
                        if (reorderingActive) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Usa las flechas para cambiar el orden. Se guarda automáticamente.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterPill(
                                label = "Todos",
                                selected = selectedCategory == null,
                                onClick = { filterName = null },
                            )
                            presentCategories.forEach { category ->
                                FilterPill(
                                    label = category.label,
                                    selected = selectedCategory == category,
                                    onClick = { filterName = category.name },
                                )
                            }
                        }
                    }
                }

                itemsIndexed(filtered, key = { _, asset -> asset.id }) { index, asset ->
                    AssetRowCard(
                        asset = asset,
                        currencyCode = currencyCode,
                        refreshing = asset.id in refreshingAssetIds,
                        quoteError = quoteErrors[asset.id],
                        reordering = reorderingActive,
                        canMoveUp = index > 0,
                        canMoveDown = index < filtered.lastIndex,
                        onMoveUp = { moveVisibleAsset(asset.id, -1) },
                        onMoveDown = { moveVisibleAsset(asset.id, 1) },
                        onClick = { onOpenAsset(asset.id) },
                    )
                }

                item(key = "add-asset") {
                    FaroSecondaryButton(
                        text = "Añadir activo",
                        onClick = onAddAsset,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        icon = Icons.Rounded.Add,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuotesStatusCard(
    lastUpdatedAt: Long,
    refreshing: Boolean,
    autoPriceUpdates: Boolean,
    offline: Boolean,
    pendingCount: Int,
    errorCount: Int,
    canRefresh: Boolean,
    onRefreshAll: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val status = when {
        offline && lastUpdatedAt > 0L ->
            "Sin conexión · últimos precios guardados (${Formatters.formatQuoteTime(lastUpdatedAt)})"
        offline -> "Sin conexión · sin precios guardados"
        refreshing -> "Actualizando cotizaciones…"
        lastUpdatedAt > 0L -> "Actualizado: ${Formatters.formatQuoteTime(lastUpdatedAt)}"
        !canRefresh -> "Añade un ISIN o ticker para consultar precios."
        else -> "Aún sin cotizaciones online"
    }
    val mode = if (autoPriceUpdates) "Automático" else "Manual"
    val statusLine = if (offline) status else "$status · $mode"
    val issues = buildList {
        if (pendingCount > 0) {
            add(if (pendingCount == 1) "1 sin cotización" else "$pendingCount sin cotización")
        }
        if (errorCount > 0) {
            add(if (errorCount == 1) "1 con error" else "$errorCount con error")
        }
    }.joinToString(" · ")
    FaroCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = CircleShape,
                color = scheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Cotizaciones online",
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (issues.isNotEmpty() && !refreshing) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = issues,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            QuoteRefreshButton(
                loading = refreshing,
                onClick = onRefreshAll,
                enabled = canRefresh,
            )
        }
    }
}

@Composable
private fun PortfolioHero(
    summary: PortfolioSummary,
    currencyCode: String,
) {
    val ext = faroExtendedColors()
    val pnl = summary.unrealizedPnl
    val tone = when {
        pnl.signum() > 0 -> ext.onHeroPositive
        pnl.signum() < 0 -> ext.onHeroNegative
        else -> ext.heroMuted
    }
    HeroSurface {
        Text(
            text = "VALOR TOTAL",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.4.sp),
            color = ext.heroMuted,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = Formatters.money(summary.totalValue, currencyCode),
            style = MaterialTheme.typography.displayMedium,
            color = ext.heroText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PnlChip(
                percent = summary.unrealizedPnlPercent,
                tone = tone,
                background = tone.copy(alpha = 0.16f),
            )
            Text(
                text = when {
                    pnl.signum() > 0 -> "Plusvalía no realizada"
                    pnl.signum() < 0 -> "Pérdida no realizada"
                    else -> "Sin cambios latentes"
                },
                style = MaterialTheme.typography.bodySmall,
                color = ext.heroMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(20.dp))
        HorizontalDivider(color = ext.heroMuted.copy(alpha = 0.16f))
        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Invertido",
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.heroMuted,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = Formatters.money(summary.totalCost, currencyCode),
                    style = MaterialTheme.typography.titleMedium,
                    color = ext.heroText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Resultado latente",
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.heroMuted,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = Formatters.money(pnl, currencyCode, signed = true),
                    style = MaterialTheme.typography.titleMedium,
                    color = tone,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PnlChip(
    percent: BigDecimal?,
    tone: Color,
    background: Color,
) {
    val icon = when {
        percent == null -> Icons.AutoMirrored.Rounded.TrendingFlat
        percent.signum() > 0 -> Icons.AutoMirrored.Rounded.TrendingUp
        percent.signum() < 0 -> Icons.AutoMirrored.Rounded.TrendingDown
        else -> Icons.AutoMirrored.Rounded.TrendingFlat
    }
    Surface(shape = CircleShape, color = background) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tone,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = Formatters.percent(percent),
                style = MaterialTheme.typography.labelLarge,
                color = tone,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun EmptyPortfolioCard(onAddAsset: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    FaroCard(
        modifier = Modifier.padding(top = 4.dp),
        contentPadding = PaddingValues(24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FaroMark(size = 64.dp)
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Tu cartera empieza aquí",
                style = MaterialTheme.typography.headlineSmall,
                color = scheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Añade efectivo, depósitos, ETF, cripto o fondos indexados. " +
                    "Faro calculará tu patrimonio y tu rentabilidad latente.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            FaroPrimaryButton(
                text = "Añadir mi primer activo",
                onClick = onAddAsset,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Add,
            )
        }
    }
}

private data class AllocationRowUi(
    val label: String,
    val value: BigDecimal,
    val share: BigDecimal,
    val color: Color,
    val icon: ImageVector?,
)

@Composable
private fun AllocationCard(
    categoryAllocation: List<CategoryAllocation>,
    assetAllocation: List<AssetAllocation>,
    showByAsset: Boolean,
    currencyCode: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val ext = faroExtendedColors()
    val palette = listOf(ext.etf, ext.crypto, ext.fund, ext.fiat, ext.deposit, ext.other)
    val rows = if (showByAsset) {
        assetAllocation.mapIndexed { index, entry ->
            AllocationRowUi(
                label = entry.asset.name,
                value = entry.value,
                share = entry.share,
                color = palette[index % palette.size],
                icon = entry.asset.displayIcon,
            )
        }
    } else {
        categoryAllocation.map { entry ->
            AllocationRowUi(
                label = entry.category.label,
                value = entry.value,
                share = entry.share,
                color = entry.category.tint(),
                icon = null,
            )
        }
    }
    FaroCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Distribución",
                style = MaterialTheme.typography.headlineSmall,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (showByAsset) "Por cada activo" else "Por clase de activo",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(6.dp)),
        ) {
            rows.forEach { entry ->
                val weight = entry.share.toFloat().coerceAtLeast(0.5f)
                Box(
                    modifier = Modifier
                        .weight(weight)
                        .fillMaxHeight()
                        .background(entry.color),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            rows.forEach { entry ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (entry.icon != null) {
                        Surface(
                            modifier = Modifier.size(28.dp),
                            shape = CircleShape,
                            color = entry.color.copy(alpha = 0.14f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = entry.icon,
                                    contentDescription = null,
                                    tint = entry.color,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(entry.color),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = entry.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = Formatters.percent(entry.share, signed = false),
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.onSurface,
                            maxLines = 1,
                        )
                        Text(
                            text = Formatters.money(entry.value, currencyCode),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) scheme.primary else scheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (selected) scheme.primary else scheme.outlineVariant,
        ),
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun AssetRowCard(
    asset: Asset,
    currencyCode: String,
    refreshing: Boolean,
    quoteError: String?,
    reordering: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val ext = faroExtendedColors()
    val pendingQuote = QuoteEligibility.isPendingQuote(asset)
    val quantity = remember(asset) { PortfolioMath.totalQuantity(asset) }
    val value = remember(asset) { PortfolioMath.currentValue(asset) }
    val pnl = remember(asset) { PortfolioMath.unrealizedPnl(asset) }
    val pnlPercent = remember(asset) { PortfolioMath.unrealizedPnlPercent(asset) }
    val tone = when {
        pnl.signum() > 0 -> ext.positive
        pnl.signum() < 0 -> ext.negative
        else -> scheme.onSurfaceVariant
    }
    val subtitle = if (asset.category.isUnitPriced) {
        listOfNotNull(
            asset.symbol.takeIf { it.isNotBlank() },
            Formatters.quantity(quantity),
        ).joinToString(" · ")
    } else {
        listOfNotNull(
            asset.symbol.takeIf { it.isNotBlank() },
            "Saldo ${Formatters.money(quantity, currencyCode)}",
        ).joinToString(" · ")
    }
    FaroCard(
        onClick = if (reordering) null else onClick,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryIconTile(
                category = asset.category,
                size = 44.dp,
                iconSize = 21.dp,
                icon = asset.displayIcon,
            )
            Spacer(Modifier.width(13.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = asset.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!asset.includeInTotals) {
                    Spacer(Modifier.height(5.dp))
                    Surface(
                        shape = CircleShape,
                        color = scheme.surfaceVariant,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "No contabilizado",
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            if (reordering) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CircleIconButton(
                        icon = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Subir ${asset.name}",
                        onClick = onMoveUp,
                        enabled = canMoveUp,
                        size = 38.dp,
                        iconSize = 22.dp,
                    )
                    CircleIconButton(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Bajar ${asset.name}",
                        onClick = onMoveDown,
                        enabled = canMoveDown,
                        size = 38.dp,
                        iconSize = 22.dp,
                    )
                }
            } else if (pendingQuote) {
                if (refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = scheme.primary,
                    )
                } else {
                    Text(
                        text = "Sin cotización",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (quoteError != null) scheme.error else scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            } else {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = Formatters.money(value, currencyCode),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurface,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (pnlPercent != null) {
                            Icon(
                                imageVector = when {
                                    pnlPercent.signum() > 0 -> Icons.AutoMirrored.Rounded.TrendingUp
                                    pnlPercent.signum() < 0 -> Icons.AutoMirrored.Rounded.TrendingDown
                                    else -> Icons.AutoMirrored.Rounded.TrendingFlat
                                },
                                contentDescription = null,
                                tint = tone,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = Formatters.percent(pnlPercent),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = tone,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = Formatters.money(pnl, currencyCode, signed = true),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = tone,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
