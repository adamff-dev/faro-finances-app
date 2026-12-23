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
internal fun AssetSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = {
            Text(
                text = stringResource(R.string.ui_buscar_por_nombre_ticker_o_isin),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.ui_borrar_busqueda),
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            null
        },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = scheme.primary,
            unfocusedBorderColor = scheme.outlineVariant,
            focusedContainerColor = scheme.surface,
            unfocusedContainerColor = scheme.surface,
            cursorColor = scheme.primary,
            focusedPlaceholderColor = scheme.onSurfaceVariant,
            unfocusedPlaceholderColor = scheme.onSurfaceVariant,
        ),
    )
}

@Composable
internal fun NoSearchResultsCard(onClearSearch: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    FaroCard(contentPadding = PaddingValues(20.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = CircleShape,
                color = scheme.surfaceVariant,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.ui_sin_resultados),
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.ui_no_hay_activos_que_coincidan_con_tu_busqueda),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(14.dp))
            FaroSecondaryButton(
                text = stringResource(R.string.ui_borrar_busqueda),
                onClick = onClearSearch,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun QuotesStatusCard(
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
            stringResource(R.string.ui_sin_conexion_ultimos_precios_guardados_formatters_format, Formatters.formatQuoteTime(lastUpdatedAt))
        offline -> stringResource(R.string.ui_sin_conexion_sin_precios_guardados)
        refreshing -> stringResource(R.string.ui_actualizando_cotizaciones)
        lastUpdatedAt > 0L -> stringResource(R.string.ui_actualizado_formatters_formatquotetime_lastupdatedat, Formatters.formatQuoteTime(lastUpdatedAt))
        !canRefresh -> stringResource(R.string.ui_anade_un_isin_o_ticker_para_consultar_precios)
        else -> stringResource(R.string.ui_aun_sin_cotizaciones_online)
    }
    val mode = if (autoPriceUpdates) stringResource(R.string.ui_automatico) else stringResource(R.string.ui_manual)
    val statusLine = if (offline) status else stringResource(R.string.ui_status_mode, status, mode)
    val issues = buildList {
        if (pendingCount > 0) {
            add(if (pendingCount == 1) stringResource(R.string.ui_1_sin_cotizacion) else stringResource(R.string.ui_pendingcount_sin_cotizacion, pendingCount))
        }
        if (errorCount > 0) {
            add(if (errorCount == 1) stringResource(R.string.ui_1_con_error) else stringResource(R.string.ui_errorcount_con_error, errorCount))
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
                    text = stringResource(R.string.ui_cotizaciones_online),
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
internal fun PortfolioHero(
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
            text = stringResource(R.string.ui_valor_total),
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
                    pnl.signum() > 0 -> stringResource(R.string.ui_plusvalia_no_realizada)
                    pnl.signum() < 0 -> stringResource(R.string.ui_perdida_no_realizada)
                    else -> stringResource(R.string.ui_sin_cambios_latentes)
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
                    text = stringResource(R.string.ui_invertido),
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
                    text = stringResource(R.string.ui_resultado_latente),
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
internal fun PnlChip(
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
internal fun EmptyPortfolioCard(onAddAsset: () -> Unit) {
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
                text = stringResource(R.string.ui_tu_cartera_empieza_aqui),
                style = MaterialTheme.typography.headlineSmall,
                color = scheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.ui_empty_portfolio_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            FaroPrimaryButton(
                text = stringResource(R.string.ui_anadir_mi_primer_activo),
                onClick = onAddAsset,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Add,
            )
        }
    }
}
