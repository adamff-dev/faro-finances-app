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
import androidx.compose.ui.graphics.Color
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
                        contentDescription = "Editar activo",
                        onClick = onEdit,
                    )
                    CircleIconButton(
                        icon = Icons.Rounded.DeleteOutline,
                        contentDescription = "Eliminar activo",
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
                        title = "Contabilizar en el total",
                        subtitle = if (asset.includeInTotals) {
                            "Incluido en el valor total y en la distribución de la cartera."
                        } else {
                            "Excluido del valor total y de la distribución de la cartera."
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
                            title = "Cotización online",
                            priceUnitLabel = CategoryCopy.priceUnitLabel(asset.category),
                            note = when {
                                !canRefresh -> QuoteEligibility.missingIdentifierMessage(asset.category)
                                !hasQuotePrice -> "Aún no hay cotización. Pulsa «Actualizar» para obtener el precio."
                                asset.priceUpdatedAt <= 0L ->
                                    "Precio guardado sin conexión. Pulsa «Actualizar» para consultar la cotización."
                                else -> "El valor actual se calcula con las participaciones o cantidad y esta cotización."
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
                                if (count == 1) "1 compra" else "$count compras"
                            } else {
                                if (count == 1) "1 aportación" else "$count aportaciones"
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
            title = "Eliminar activo",
            message = "Se eliminará «${asset.name}» y todo su historial de ${if (unitPriced) "compras" else "aportaciones"}. " +
                "Esta acción no se puede deshacer.",
            confirmLabel = "Eliminar",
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
                isLast && unitPriced -> "Eliminar activo"
                isLast -> "Eliminar activo"
                unitPriced -> "Eliminar compra"
                else -> "Eliminar aportación"
            },
            message = if (isLast) {
                "Esta es la única ${if (unitPriced) "compra" else "aportación"} de «${asset.name}». " +
                    "Al eliminarla se borrará también el activo completo."
            } else {
                "Se eliminará esta ${if (unitPriced) "compra" else "aportación"} del historial. " +
                    "El coste medio y la rentabilidad se recalcularán automáticamente."
            },
            confirmLabel = "Eliminar",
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

@Composable
private fun AssetHero(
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
            text = "Valor actual",
            style = MaterialTheme.typography.bodySmall,
            color = ext.heroMuted,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = if (pendingQuote) "Sin cotización" else Formatters.money(currentValue, currencyCode),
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
                        text = if (pendingQuote) "Pendiente" else Formatters.percent(shownPercent),
                        style = MaterialTheme.typography.labelLarge,
                        color = tone,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = if (pendingQuote) "Esperando cotización online" else "Rentabilidad latente",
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
                    text = "Invertido",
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
                    text = "Resultado latente",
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
private fun StatsCard(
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
            "Precio actual" to if (currentPrice.signum() > 0) {
                Formatters.price(currentPrice, currencyCode)
            } else {
                "Pendiente"
            },
        )
        add("Precio medio" to Formatters.price(averageCost, currencyCode))
        add("Invertido" to Formatters.money(totalCost, currencyCode))
        if (totalFees.signum() > 0) {
            add("Comisiones" to Formatters.money(totalFees, currencyCode))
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
private fun StatCell(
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
private fun PurchaseCard(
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
                    "${Formatters.quantity(purchase.quantity)} × ${Formatters.price(purchase.unitPrice, currencyCode)}"
                } else {
                    "Aportación de fondos"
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
                    text = "Comisión ${Formatters.money(purchase.fee, currencyCode)}",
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PurchaseEditorSheet(
    asset: Asset,
    editing: Purchase?,
    currencyCode: String,
    onDismiss: () -> Unit,
    onSave: (PurchaseDraft) -> Unit,
    onRequestDelete: (Purchase) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = scheme.outline) },
    ) {
        PurchaseForm(
            asset = asset,
            editing = editing,
            currencyCode = currencyCode,
            onCancel = onDismiss,
            onSave = onSave,
            onRequestDelete = onRequestDelete,
        )
    }
}

@Composable
private fun PurchaseForm(
    asset: Asset,
    editing: Purchase?,
    currencyCode: String,
    onCancel: () -> Unit,
    onSave: (PurchaseDraft) -> Unit,
    onRequestDelete: (Purchase) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val unitPriced = asset.category.isUnitPriced
    val key = editing?.id
    var quantityText by rememberSaveable(key) {
        mutableStateOf(editing?.quantity?.let { DecimalInput.formatForInput(it) } ?: "")
    }
    var unitPriceText by rememberSaveable(key) {
        mutableStateOf(editing?.unitPrice?.let { DecimalInput.formatForInput(it) } ?: "")
    }
    var feeText by rememberSaveable(key) {
        mutableStateOf(
            editing?.fee?.takeIf { it.signum() > 0 }?.let { DecimalInput.formatForInput(it) } ?: "",
        )
    }
    var dateIso by rememberSaveable(key) { mutableStateOf(editing?.date ?: LocalDate.now().toString()) }
    var note by rememberSaveable(key) { mutableStateOf(editing?.note ?: "") }

    var quantityError by remember { mutableStateOf<String?>(null) }
    var unitPriceError by remember { mutableStateOf<String?>(null) }
    var feeError by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var datePickerSeed by remember { mutableStateOf(LocalDate.now()) }

    val title = when {
        unitPriced && editing == null -> "Nueva compra"
        unitPriced -> "Editar compra"
        editing == null -> "Nueva aportación"
        else -> "Editar aportación"
    }

    fun validateAndSubmit() {
        val quantity = DecimalInput.parse(quantityText)
        quantityError = when {
            quantity == null -> "Escribe una cantidad válida."
            quantity.signum() <= 0 -> "Debe ser mayor que cero."
            !DecimalInput.fitsLimits(quantity) -> "Máximo 12 enteros y 8 decimales."
            else -> null
        }
        val unitPrice = if (unitPriced) DecimalInput.parse(unitPriceText) else BigDecimal.ONE
        unitPriceError = if (!unitPriced) null else when {
            unitPrice == null -> "Escribe un precio válido."
            unitPrice.signum() < 0 -> "No puede ser negativo."
            !DecimalInput.fitsLimits(unitPrice) -> "Máximo 12 enteros y 8 decimales."
            else -> null
        }
        val fee = if (unitPriced) {
            if (feeText.isBlank()) BigDecimal.ZERO else DecimalInput.parse(feeText)
        } else {
            BigDecimal.ZERO
        }
        feeError = if (!unitPriced) null else when {
            fee == null -> "Escribe una comisión válida."
            fee.signum() < 0 -> "No puede ser negativa."
            !DecimalInput.fitsLimits(fee) -> "Máximo 12 enteros y 8 decimales."
            else -> null
        }
        if (quantityError == null && unitPriceError == null && feeError == null &&
            quantity != null && unitPrice != null && fee != null
        ) {
            onSave(
                PurchaseDraft(
                    quantity = quantity,
                    unitPrice = unitPrice,
                    fee = fee,
                    date = dateIso,
                    note = note.trim().take(120),
                ),
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = asset.name,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(20.dp))
        FaroTextField(
            value = quantityText,
            onValueChange = {
                quantityText = sanitizeDecimalTyping(it)
                quantityError = null
            },
            label = CategoryCopy.quantityLabel(asset.category),
            placeholder = "0,00",
            error = quantityError,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Next,
            ),
        )
        if (unitPriced) {
            Spacer(Modifier.height(14.dp))
            FaroTextField(
                value = unitPriceText,
                onValueChange = {
                    unitPriceText = sanitizeDecimalTyping(it)
                    unitPriceError = null
                },
                label = CategoryCopy.purchasePriceLabel(asset.category),
                placeholder = "0,00",
                error = unitPriceError,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                ),
                trailingIcon = { CurrencySuffixText(currencyCode) },
            )
            Spacer(Modifier.height(14.dp))
            FaroTextField(
                value = feeText,
                onValueChange = {
                    feeText = sanitizeDecimalTyping(it)
                    feeError = null
                },
                label = "Comisión (opcional)",
                placeholder = "0,00",
                error = feeError,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                ),
                trailingIcon = { CurrencySuffixText(currencyCode) },
            )
        }
        Spacer(Modifier.height(14.dp))
        FaroDateField(
            label = "Fecha de ${CategoryCopy.purchaseWord(asset.category)}",
            value = Formatters.formatDate(dateIso),
            onClick = {
                datePickerSeed = runCatching { LocalDate.parse(dateIso) }.getOrDefault(LocalDate.now())
                showDatePicker = true
            },
        )
        Spacer(Modifier.height(14.dp))
        FaroTextField(
            value = note,
            onValueChange = { note = it.take(120) },
            label = "Nota (opcional)",
            placeholder = "Ej.: compra mensual, promoción…",
            singleLine = true,
        )
        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FaroSecondaryButton(
                text = "Cancelar",
                onClick = onCancel,
                modifier = Modifier.weight(1f),
            )
            FaroPrimaryButton(
                text = if (editing == null) "Añadir" else "Guardar",
                onClick = { validateAndSubmit() },
                modifier = Modifier.weight(1f),
            )
        }
        if (editing != null) {
            Spacer(Modifier.height(10.dp))
            FaroSecondaryButton(
                text = if (unitPriced) "Eliminar compra" else "Eliminar aportación",
                onClick = { onRequestDelete(editing) },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.DeleteOutline,
                contentColor = scheme.error,
            )
        }
    }

    if (showDatePicker) {
        FaroDatePickerDialog(
            initial = datePickerSeed,
            onDismiss = { showDatePicker = false },
            onSelect = { date ->
                dateIso = date.toString()
                showDatePicker = false
            },
        )
    }
}

@Composable
private fun CurrencySuffixText(code: String) {
    Text(
        text = Currencies.byCode(code).symbol,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(end = 14.dp),
    )
}

@Composable
private fun QuantityDialog(
    asset: Asset,
    currencyCode: String,
    onDismiss: () -> Unit,
    onConfirm: (BigDecimal) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val unitPriced = asset.category.isUnitPriced
    val currentQuantity = remember(asset) { PortfolioMath.totalQuantity(asset) }
    var text by rememberSaveable(asset.id) { mutableStateOf(DecimalInput.formatForInput(currentQuantity)) }
    var error by remember { mutableStateOf<String?>(null) }

    FaroDialog(
        title = CategoryCopy.editQuantityLabel(asset.category),
        subtitle = if (unitPriced) {
            "Cantidad total actual: ${Formatters.quantity(currentQuantity)}."
        } else {
            "Saldo actual: ${Formatters.money(currentQuantity, currencyCode)}."
        },
        onDismiss = onDismiss,
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            FaroTextField(
                value = text,
                onValueChange = {
                    text = sanitizeDecimalTyping(it)
                    error = null
                },
                label = CategoryCopy.quantityLabel(asset.category),
                placeholder = "0,00",
                error = error,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (unitPriced) {
                    "Si aumentas la cantidad, se añade un ajuste valorado al coste medio actual. " +
                        "Si la reduces, se descuentan primero las compras más recientes."
                } else {
                    "Si aumentas el saldo, se añade una aportación valorada al coste medio actual. " +
                        "Si lo reduces, se descuentan primero las aportaciones más recientes."
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FaroSecondaryButton(
                    text = "Cancelar",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                FaroPrimaryButton(
                    text = "Guardar",
                    onClick = {
                        val quantity = DecimalInput.parse(text)
                        error = when {
                            quantity == null -> "Escribe una cantidad válida."
                            quantity.signum() <= 0 ->
                                "Debe ser mayor que cero. Para vaciar el activo, elimínalo."
                            !DecimalInput.fitsLimits(quantity) -> "Máximo 12 enteros y 8 decimales."
                            else -> null
                        }
                        if (error == null && quantity != null) onConfirm(quantity)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
