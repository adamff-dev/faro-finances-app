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
fun AssetDetailScreen(
    asset: Asset?,
    currencyCode: String,
    quoteRefreshing: Boolean,
    quoteError: String?,
    onRefreshQuote: () -> Unit,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDeleteAsset: () -> Unit,
    onSetIncludedInTotals: (Boolean) -> Unit,
    onAddPurchase: (PurchaseDraft) -> Unit,
    onUpdatePurchase: (String, PurchaseDraft) -> Unit,
    onDeletePurchase: (String) -> Unit,
    onSetQuantity: (BigDecimal) -> Unit,
) {
    if (asset == null) {
        LaunchedEffect(Unit) { onBack() }
        Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }

    val scheme = MaterialTheme.colorScheme
    val unitPriced = asset.category.isUnitPriced
    val onlinePriced = QuoteEligibility.supportsOnlineQuotes(asset.category)
    val pendingQuote = QuoteEligibility.isPendingQuote(asset)
    val totalQuantity = remember(asset) { PortfolioMath.totalQuantity(asset) }
    val totalCost = remember(asset) { PortfolioMath.totalCost(asset) }
    val currentValue = remember(asset) { PortfolioMath.currentValue(asset) }
    val pnl = remember(asset) { PortfolioMath.unrealizedPnl(asset) }
    val pnlPercent = remember(asset) { PortfolioMath.unrealizedPnlPercent(asset) }
    val averageCost = remember(asset) { PortfolioMath.averageCost(asset, totalQuantity) }
    val totalFees = remember(asset) { PortfolioMath.totalFees(asset) }
    val sortedPurchases = remember(asset.purchases) {
        asset.purchases.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<Purchase>> { it.value.date }
                    .thenByDescending { it.index },
            )
            .map { it.value }
    }

    var showPurchaseSheet by rememberSaveable(asset.id) { mutableStateOf(false) }
    var editingPurchaseId by rememberSaveable(asset.id) { mutableStateOf<String?>(null) }
    var showQuantityDialog by rememberSaveable(asset.id) { mutableStateOf(false) }
    var showDeleteAssetDialog by rememberSaveable(asset.id) { mutableStateOf(false) }
    var pendingDeletePurchaseId by rememberSaveable(asset.id) { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            FaroTopBar(
                onBack = onBack,
                actions = {
                    CircleIconButton(
                        icon = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.ui_editar_activo),
                        onClick = onEdit,
                    )
                    CircleIconButton(
                        icon = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.ui_eliminar_activo),
                        onClick = { showDeleteAssetDialog = true },
                        contentColor = scheme.error,
                    )
                },
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "hero") {
                    AssetHero(
                        asset = asset,
                        currencyCode = currencyCode,
                        currentValue = currentValue,
                        totalCost = totalCost,
                        pnl = pnl,
                        pnlPercent = pnlPercent,
                        pendingQuote = pendingQuote,
                    )
                }

                item(key = "include-in-totals") {
                    FaroSwitchRow(
                        title = stringResource(R.string.ui_contabilizar_en_el_total),
                        subtitle = if (asset.includeInTotals) {
                            stringResource(R.string.ui_incluido_en_el_valor_total_y_en_la_distribucion_de_la_ca)
                        } else {
                            stringResource(R.string.ui_excluido_del_valor_total_y_de_la_distribucion_de_la_cart)
                        },
                        checked = asset.includeInTotals,
                        onCheckedChange = onSetIncludedInTotals,
                        icon = if (asset.includeInTotals) {
                            Icons.Rounded.Visibility
                        } else {
                            Icons.Rounded.VisibilityOff
                        },
                    )
                }

                if (onlinePriced) {
                    item(key = "quote") {
                        val hasQuotePrice = asset.currentPrice.signum() > 0
                        val canRefresh = QuoteEligibility.canUpdateOnline(asset)
                        QuoteCard(
                            price = asset.currentPrice.takeIf { it.signum() > 0 },
                            source = asset.priceSource,
                            updatedAt = asset.priceUpdatedAt,
                            currencyCode = currencyCode,
                            loading = quoteRefreshing,
                            error = quoteError,
                            title = stringResource(R.string.ui_cotizacion_online),
                            priceUnitLabel = CategoryCopy.priceUnitLabel(asset.category),
                            note = when {
                                !canRefresh -> QuoteEligibility.missingIdentifierMessage(asset.category)
                                !hasQuotePrice -> stringResource(R.string.ui_aun_no_hay_cotizacion_pulsa_actualizar_para_obtener_el_p)
                                asset.priceUpdatedAt <= 0L ->
                                    stringResource(R.string.ui_precio_guardado_sin_conexion_pulsa_actualizar_para_consu)
                                else -> stringResource(R.string.ui_el_valor_actual_se_calcula_con_las_participaciones_o_can)
                            },
                            onRefresh = if (canRefresh) onRefreshQuote else null,
                        )
                    }
                }

                item(key = "actions") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FaroPrimaryButton(
                            text = CategoryCopy.addPurchaseLabel(asset.category),
                            onClick = {
                                editingPurchaseId = null
                                showPurchaseSheet = true
                            },
                            modifier = Modifier.weight(1f),
                            icon = Icons.Rounded.Add,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                        )
                        FaroSecondaryButton(
                            text = CategoryCopy.editQuantityLabel(asset.category),
                            onClick = { showQuantityDialog = true },
                            modifier = Modifier.weight(1f),
                            icon = Icons.Rounded.Tune,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                        )
                    }
                }

                if (unitPriced) {
                    item(key = "stats") {
                        StatsCard(
                            category = asset.category,
                            currencyCode = currencyCode,
                            totalQuantity = totalQuantity,
                            currentPrice = asset.currentPrice,
                            averageCost = averageCost,
                            totalCost = totalCost,
                            totalFees = totalFees,
                        )
                    }
                }

                item(key = "purchases-header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = CategoryCopy.purchasesTitle(asset.category),
                            style = MaterialTheme.typography.headlineSmall,
                            color = scheme.onBackground,
                            modifier = Modifier.weight(1f),
                        )
                        val count = sortedPurchases.size
                        Text(
                            text = if (unitPriced) {
                                if (count == 1) stringResource(R.string.ui_1_compra) else stringResource(R.string.ui_count_compras, count)
                            } else {
                                if (count == 1) stringResource(R.string.ui_1_aportacion) else stringResource(R.string.ui_count_aportaciones, count)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }

                items(sortedPurchases, key = { it.id }) { purchase ->
                    PurchaseCard(
                        purchase = purchase,
                        unitPriced = unitPriced,
                        currencyCode = currencyCode,
                        onClick = {
                            editingPurchaseId = purchase.id
                            showPurchaseSheet = true
                        },
                    )
                }
            }
        }
    }

    if (showPurchaseSheet) {
        val editingPurchase = editingPurchaseId?.let { id -> asset.purchases.firstOrNull { it.id == id } }
        key(editingPurchase?.id ?: "new") {
            PurchaseEditorSheet(
                asset = asset,
                editing = editingPurchase,
                currencyCode = currencyCode,
                onDismiss = {
                    showPurchaseSheet = false
                    editingPurchaseId = null
                },
                onSave = { draft ->
                    if (editingPurchase == null) {
                        onAddPurchase(draft)
                    } else {
                        onUpdatePurchase(editingPurchase.id, draft)
                    }
                    showPurchaseSheet = false
                    editingPurchaseId = null
                },
                onRequestDelete = { purchase ->
                    showPurchaseSheet = false
                    editingPurchaseId = null
                    pendingDeletePurchaseId = purchase.id
                },
            )
        }
    }

    if (showQuantityDialog) {
        QuantityDialog(
            asset = asset,
            currencyCode = currencyCode,
            onDismiss = { showQuantityDialog = false },
            onConfirm = { quantity ->
                showQuantityDialog = false
                onSetQuantity(quantity)
            },
        )
    }

    if (showDeleteAssetDialog) {
        ConfirmDialog(
            title = stringResource(R.string.ui_eliminar_activo),
            message = stringResource(
                R.string.ui_delete_asset_message,
                asset.name,
                stringResource(if (unitPriced) R.string.ui_compras_lower else R.string.ui_aportaciones_lower),
            ),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                showDeleteAssetDialog = false
                onDeleteAsset()
            },
            onDismiss = { showDeleteAssetDialog = false },
        )
    }

    val pendingDeletePurchase = pendingDeletePurchaseId?.let { id -> asset.purchases.firstOrNull { it.id == id } }
    if (pendingDeletePurchase != null) {
        val isLast = asset.purchases.size <= 1
        ConfirmDialog(
            title = when {
                isLast && unitPriced -> stringResource(R.string.ui_eliminar_activo)
                isLast -> stringResource(R.string.ui_eliminar_activo)
                unitPriced -> stringResource(R.string.ui_eliminar_compra)
                else -> stringResource(R.string.ui_eliminar_aportacion)
            },
            message = if (isLast) {
                stringResource(
                    R.string.ui_delete_last_purchase_message,
                    stringResource(if (unitPriced) R.string.ui_compra else R.string.ui_aportacion),
                    asset.name,
                )
            } else {
                stringResource(
                    R.string.ui_delete_purchase_message,
                    stringResource(if (unitPriced) R.string.ui_compra else R.string.ui_aportacion),
                )
            },
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                pendingDeletePurchaseId = null
                onDeletePurchase(pendingDeletePurchase.id)
                if (isLast) onBack()
            },
            onDismiss = { pendingDeletePurchaseId = null },
        )
    }
}
