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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.faro.finanzas.domain.AssetAllocation
import com.faro.finanzas.domain.AssetSearch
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
import com.faro.finanzas.R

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
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(assets.isEmpty()) {
        if (assets.isEmpty()) query = ""
    }
    val presentCategories = remember(assets) {
        AssetCategory.entries.filter { category -> assets.any { it.category == category } }
    }
    val selectedCategory = filterName
        ?.let { name -> presentCategories.firstOrNull { it.name == name } }
    // Pending online quotes have no fiat value yet; excluding them prevents a
    // misleading total and a -100% loss while the quote is being fetched.
    // Assets excluded from totals still appear in the list but never count.
    val summaryAssets = remember(assets) {
        assets.filter { it.includeInTotals && !PortfolioMath.isPendingQuote(it) }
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
    val categoryFiltered = remember(sorted, selectedCategory) {
        if (selectedCategory == null) sorted else sorted.filter { it.category == selectedCategory }
    }
    val queryActive = query.isNotBlank()
    val filtered = remember(categoryFiltered, query) { AssetSearch.filter(categoryFiltered, query) }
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
                            text = stringResource(R.string.nav_portfolio),
                            style = MaterialTheme.typography.displayMedium,
                            color = scheme.onBackground,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    FaroMark(size = 46.dp)
                }
            }

            if (assets.isNotEmpty()) {
                item(key = "add-asset") {
                    FaroSecondaryButton(
                        text = stringResource(R.string.ui_anadir_activo),
                        onClick = onAddAsset,
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Rounded.Add,
                    )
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
                if (hasAllocation && !queryActive) {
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
                                text = stringResource(R.string.ui_tus_activos),
                                style = MaterialTheme.typography.headlineSmall,
                                color = scheme.onBackground,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (filtered.size == assets.size) {
                                    if (assets.size == 1) stringResource(R.string.ui_1_activo) else stringResource(R.string.ui_assets_size_activos, assets.size)
                                } else {
                                    stringResource(R.string.ui_filtered_size_de_assets_size, filtered.size, assets.size)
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
                                        text = if (reorderingActive) stringResource(R.string.ui_listo) else stringResource(R.string.ui_reordenar),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                        }
                        if (reorderingActive) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.ui_usa_las_flechas_para_cambiar_el_orden_se_guarda_automati),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        AssetSearchField(
                            query = query,
                            onQueryChange = { query = it },
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterPill(
                                label = stringResource(R.string.ui_todos),
                                selected = selectedCategory == null,
                                onClick = { filterName = null },
                            )
                            presentCategories.forEach { category ->
                                FilterPill(
                                    label = categoryLabel(category),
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

                if (queryActive && filtered.isEmpty()) {
                    item(key = "no-search-results") {
                        NoSearchResultsCard(onClearSearch = { query = "" })
                    }
                }
            }
        }
    }
}
