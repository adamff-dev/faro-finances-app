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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PurchaseEditorSheet(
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
internal fun PurchaseForm(
    asset: Asset,
    editing: Purchase?,
    currencyCode: String,
    onCancel: () -> Unit,
    onSave: (PurchaseDraft) -> Unit,
    onRequestDelete: (Purchase) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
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
        unitPriced && editing == null -> stringResource(R.string.ui_nueva_compra)
        unitPriced -> stringResource(R.string.ui_editar_compra)
        editing == null -> stringResource(R.string.ui_nueva_aportacion)
        else -> stringResource(R.string.ui_editar_aportacion)
    }

    fun validateAndSubmit() {
        val quantity = DecimalInput.parse(quantityText)
        quantityError = when {
            quantity == null -> context.getString(R.string.ui_escribe_una_cantidad_valida)
            quantity.signum() <= 0 -> context.getString(R.string.ui_debe_ser_mayor_que_cero)
            !DecimalInput.fitsLimits(quantity) -> context.getString(R.string.ui_maximo_12_enteros_y_8_decimales)
            else -> null
        }
        val unitPrice = if (unitPriced) DecimalInput.parse(unitPriceText) else BigDecimal.ONE
        unitPriceError = if (!unitPriced) null else when {
            unitPrice == null -> context.getString(R.string.ui_escribe_un_precio_valido)
            unitPrice.signum() < 0 -> context.getString(R.string.ui_no_puede_ser_negativo)
            !DecimalInput.fitsLimits(unitPrice) -> context.getString(R.string.ui_maximo_12_enteros_y_8_decimales)
            else -> null
        }
        val fee = if (unitPriced) {
            if (feeText.isBlank()) BigDecimal.ZERO else DecimalInput.parse(feeText)
        } else {
            BigDecimal.ZERO
        }
        feeError = if (!unitPriced) null else when {
            fee == null -> context.getString(R.string.ui_escribe_una_comision_valida)
            fee.signum() < 0 -> context.getString(R.string.ui_no_puede_ser_negativa)
            !DecimalInput.fitsLimits(fee) -> context.getString(R.string.ui_maximo_12_enteros_y_8_decimales)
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
                label = stringResource(R.string.ui_comision_opcional),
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
            label = stringResource(
                R.string.ui_fecha_de_categorycopy_purchaseword_asset_category,
                CategoryCopy.purchaseWord(asset.category),
            ),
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
            label = stringResource(R.string.ui_nota_opcional),
            placeholder = stringResource(R.string.ui_ej_compra_mensual_promocion),
            singleLine = true,
        )
        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FaroSecondaryButton(
                text = stringResource(R.string.action_cancel),
                onClick = onCancel,
                modifier = Modifier.weight(1f),
            )
            FaroPrimaryButton(
                text = if (editing == null) stringResource(R.string.ui_anadir) else stringResource(R.string.action_save),
                onClick = { validateAndSubmit() },
                modifier = Modifier.weight(1f),
            )
        }
        if (editing != null) {
            Spacer(Modifier.height(10.dp))
            FaroSecondaryButton(
                text = if (unitPriced) stringResource(R.string.ui_eliminar_compra) else stringResource(R.string.ui_eliminar_aportacion),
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
internal fun CurrencySuffixText(code: String) {
    Text(
        text = Currencies.byCode(code).symbol,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(end = 14.dp),
    )
}

@Composable
internal fun QuantityDialog(
    asset: Asset,
    currencyCode: String,
    onDismiss: () -> Unit,
    onConfirm: (BigDecimal) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val unitPriced = asset.category.isUnitPriced
    val currentQuantity = remember(asset) { PortfolioMath.totalQuantity(asset) }
    var text by rememberSaveable(asset.id) { mutableStateOf(DecimalInput.formatForInput(currentQuantity)) }
    var error by remember { mutableStateOf<String?>(null) }

    FaroDialog(
        title = CategoryCopy.editQuantityLabel(asset.category),
        subtitle = if (unitPriced) {
            stringResource(
                R.string.ui_cantidad_total_actual_formatters_quantity_currentquantit,
                Formatters.quantity(currentQuantity),
            )
        } else {
            stringResource(
                R.string.ui_saldo_actual_formatters_money_currentquantity_currencyco,
                Formatters.money(currentQuantity, currencyCode),
            )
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
                    stringResource(R.string.ui_quantity_dialog_hint_unit)
                } else {
                    stringResource(R.string.ui_quantity_dialog_hint_saldo)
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
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                FaroPrimaryButton(
                    text = stringResource(R.string.action_save),
                    onClick = {
                        val quantity = DecimalInput.parse(text)
                        error = when {
                            quantity == null -> context.getString(R.string.ui_escribe_una_cantidad_valida)
                            quantity.signum() <= 0 ->
                                context.getString(R.string.ui_debe_ser_mayor_que_cero_para_vaciar_el_activo_eliminalo)
                            !DecimalInput.fitsLimits(quantity) -> context.getString(R.string.ui_maximo_12_enteros_y_8_decimales)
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
