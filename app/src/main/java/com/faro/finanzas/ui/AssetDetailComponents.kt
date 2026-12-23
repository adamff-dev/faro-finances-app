package com.faro.finanzas.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.faro.finanzas.domain.PortfolioMath
import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.model.Purchase
import com.faro.finanzas.model.PurchaseDraft
import com.faro.finanzas.quotes.QuoteEligibility
import com.faro.finanzas.ui.components.CategoryBadge
import com.faro.finanzas.ui.components.CircleIconButton
import com.faro.finanzas.ui.components.ConfirmDialog
import com.faro.finanzas.ui.components.FaroCard
import com.faro.finanzas.ui.components.FaroDateField
import com.faro.finanzas.ui.components.FaroDatePickerDialog
import com.faro.finanzas.ui.components.FaroDialog
import com.faro.finanzas.ui.components.FaroPrimaryButton
import com.faro.finanzas.ui.components.FaroSecondaryButton
import com.faro.finanzas.ui.components.FaroSwitchRow
import com.faro.finanzas.ui.components.FaroTextField
import com.faro.finanzas.ui.components.FaroTopBar
import com.faro.finanzas.ui.components.HeroSurface
import com.faro.finanzas.ui.theme.faroExtendedColors
import com.faro.finanzas.util.Currencies
import com.faro.finanzas.util.DecimalInput
import com.faro.finanzas.util.Formatters
import java.math.BigDecimal
import java.time.LocalDate
import com.faro.finanzas.R

@Composable
internal fun AssetHero(
    asset: Asset,
    currencyCode: String,
    currentValue: BigDecimal,
    totalCost: BigDecimal,
    pnl: BigDecimal,
    pnlPercent: BigDecimal?,
    pendingQuote: Boolean,
) {
    val ext = faroExtendedColors()
    val tone = when {
        pendingQuote -> ext.heroMuted
        pnl.signum() > 0 -> ext.onHeroPositive
        pnl.signum() < 0 -> ext.onHeroNegative
        else -> ext.heroMuted
    }
    val heroSymbol = asset.symbol.ifBlank { if (asset.category == AssetCategory.ETF) asset.isin else "" }
    val shownPnl = if (pendingQuote) BigDecimal.ZERO else pnl
    val shownPercent = if (pendingQuote) null else pnlPercent
    HeroSurface {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CategoryBadge(
                category = asset.category,
                tintOverride = ext.heroGold,
                background = ext.heroGold.copy(alpha = 0.16f),
                icon = asset.displayIcon,
            )
            if (heroSymbol.isNotBlank()) {
                Spacer(Modifier.width(10.dp))
                Text(
                    text = heroSymbol,
                    style = MaterialTheme.typography.labelLarge,
                    color = ext.heroMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = asset.name,
            style = MaterialTheme.typography.displaySmall.copy(fontSize = 32.sp),
            color = ext.heroText,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.ui_valor_actual),
            style = MaterialTheme.typography.bodySmall,
            color = ext.heroMuted,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = if (pendingQuote) stringResource(R.string.ui_sin_cotizacion) else Formatters.money(currentValue, currencyCode),
            style = if (pendingQuote) {
                MaterialTheme.typography.headlineMedium
            } else {
                MaterialTheme.typography.displayMedium
            },
            color = ext.heroText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(shape = CircleShape, color = tone.copy(alpha = 0.16f)) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = when {
                            shownPercent == null -> Icons.AutoMirrored.Rounded.TrendingFlat
                            shownPercent.signum() > 0 -> Icons.AutoMirrored.Rounded.TrendingUp
                            shownPercent.signum() < 0 -> Icons.AutoMirrored.Rounded.TrendingDown
                            else -> Icons.AutoMirrored.Rounded.TrendingFlat
                        },
                        contentDescription = null,
                        tint = tone,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (pendingQuote) stringResource(R.string.ui_pendiente) else Formatters.percent(shownPercent),
                        style = MaterialTheme.typography.labelLarge,
                        color = tone,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = if (pendingQuote) stringResource(R.string.ui_esperando_cotizacion_online) else stringResource(R.string.ui_rentabilidad_latente),
                style = MaterialTheme.typography.bodySmall,
                color = ext.heroMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(18.dp))
        HorizontalDivider(color = ext.heroMuted.copy(alpha = 0.16f))
        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.ui_invertido),
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.heroMuted,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = Formatters.money(totalCost, currencyCode),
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
                    text = if (pendingQuote) "—" else Formatters.money(shownPnl, currencyCode, signed = true),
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
internal fun StatsCard(
    category: AssetCategory,
    currencyCode: String,
    totalQuantity: BigDecimal,
    currentPrice: BigDecimal,
    averageCost: BigDecimal,
    totalCost: BigDecimal,
    totalFees: BigDecimal,
) {
    val scheme = MaterialTheme.colorScheme
    val stats: List<Pair<String, String>> = buildList {
        add(CategoryCopy.quantityStatLabel(category) to Formatters.quantity(totalQuantity))
        add(
            stringResource(R.string.ui_precio_actual) to if (currentPrice.signum() > 0) {
                Formatters.price(currentPrice, currencyCode)
            } else {
                stringResource(R.string.ui_pendiente)
            },
        )
        add(stringResource(R.string.ui_precio_medio) to Formatters.price(averageCost, currencyCode))
        add(stringResource(R.string.ui_invertido) to Formatters.money(totalCost, currencyCode))
        if (totalFees.signum() > 0) {
            add(stringResource(R.string.ui_comisiones) to Formatters.money(totalFees, currencyCode))
        }
    }
    FaroCard {
        stats.chunked(2).forEachIndexed { rowIndex, row ->
            if (rowIndex > 0) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = scheme.outlineVariant)
                Spacer(Modifier.height(14.dp))
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                StatCell(
                    label = row[0].first,
                    value = row[0].second,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(14.dp))
                if (row.size > 1) {
                    StatCell(
                        label = row[1].first,
                        value = row[1].second,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PurchaseCard(
    purchase: Purchase,
    unitPriced: Boolean,
    currencyCode: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val lotTotal = remember(purchase) {
        PortfolioMath.clean(purchase.quantity * purchase.unitPrice + purchase.fee)
    }
    FaroCard(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = Formatters.formatDate(purchase.date),
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = Formatters.money(lotTotal, currencyCode),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurface,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (unitPriced) {
                    stringResource(
                        R.string.ui_formatters_quantity_purchase_quantity_formatters_price_p,
                        Formatters.quantity(purchase.quantity),
                        Formatters.price(purchase.unitPrice, currencyCode),
                    )
                } else {
                    stringResource(R.string.ui_aportacion_de_fondos)
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (purchase.fee.signum() > 0) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        R.string.ui_comision_formatters_money_purchase_fee_currencycode,
                        Formatters.money(purchase.fee, currencyCode),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if (purchase.note.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = purchase.note,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
