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

private data class AllocationRowUi(
    val label: String,
    val value: BigDecimal,
    val share: BigDecimal,
    val color: Color,
    val icon: ImageVector?,
)

@Composable
internal fun AllocationCard(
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
                label = categoryLabel(entry.category),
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
                text = stringResource(R.string.ui_distribucion),
                style = MaterialTheme.typography.headlineSmall,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (showByAsset) stringResource(R.string.ui_por_cada_activo) else stringResource(R.string.ui_por_clase_de_activo),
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
internal fun FilterPill(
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
internal fun AssetRowCard(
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
            stringResource(R.string.ui_saldo_formatters_money_quantity_currencycode, Formatters.money(quantity, currencyCode)),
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
                                text = stringResource(R.string.ui_no_contabilizado),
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
                        contentDescription = stringResource(R.string.ui_subir_asset_name, asset.name),
                        onClick = onMoveUp,
                        enabled = canMoveUp,
                        size = 38.dp,
                        iconSize = 22.dp,
                    )
                    CircleIconButton(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.ui_bajar_asset_name, asset.name),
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
                        text = stringResource(R.string.ui_sin_cotizacion),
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
