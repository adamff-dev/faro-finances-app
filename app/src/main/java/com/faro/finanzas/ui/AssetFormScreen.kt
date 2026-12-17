package com.faro.finanzas.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.faro.finanzas.domain.IsinValidator
import com.faro.finanzas.domain.PortfolioMath
import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.model.AssetDraft
import com.faro.finanzas.model.AssetIconOption
import com.faro.finanzas.model.AssetIcons
import com.faro.finanzas.model.PurchaseDraft
import com.faro.finanzas.quotes.QuoteEligibility
import com.faro.finanzas.quotes.QuoteResult
import com.faro.finanzas.ui.components.FaroDateField
import com.faro.finanzas.ui.components.FaroDatePickerDialog
import com.faro.finanzas.ui.components.FaroPrimaryButton
import com.faro.finanzas.ui.components.FaroSwitchRow
import com.faro.finanzas.ui.components.FaroTextField
import com.faro.finanzas.ui.components.FaroTopBar
import com.faro.finanzas.ui.components.InlineNotice
import com.faro.finanzas.util.Currencies
import com.faro.finanzas.util.DecimalInput
import com.faro.finanzas.util.Formatters
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal fun shortCategoryLabel(category: AssetCategory): String = when (category) {
    AssetCategory.FIAT -> "Fiat"
    AssetCategory.DEPOSIT -> "Depósitos"
    AssetCategory.ETF -> "ETF / ETC"
    AssetCategory.CRYPTO -> "Cripto"
    AssetCategory.FUND -> "Fondos"
    AssetCategory.OTHER -> "Otros"
}

internal fun sanitizeDecimalTyping(input: String, maxLength: Int = 20): String =
    input.filter { it.isDigit() || it == ',' || it == '.' }.take(maxLength)

private data class FormQuoteState(
    val key: String? = null,
    val price: BigDecimal? = null,
    val source: String = "",
    val updatedAt: Long = 0L,
    val nativePrice: BigDecimal? = null,
    val nativeCurrency: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val fromCache: Boolean = false,
)

private fun existingTickerForForm(existing: Asset?): String {
    if (existing == null) return ""
    if (existing.category == AssetCategory.ETF && existing.isin.isBlank()) {
        val asIsin = IsinValidator.normalize(existing.symbol)
        if (IsinValidator.isValid(asIsin)) return ""
    }
    return existing.symbol
}

private fun existingIsinForForm(existing: Asset?): String {
    if (existing == null || existing.category != AssetCategory.ETF) return ""
    val stored = IsinValidator.normalize(existing.isin)
    if (IsinValidator.isValid(stored)) return stored
    val fromSymbol = IsinValidator.normalize(existing.symbol)
    return if (IsinValidator.isValid(fromSymbol)) fromSymbol else ""
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.3.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun CurrencyTrailing(code: String) {
    Text(
        text = Currencies.byCode(code).symbol,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(end = 14.dp),
    )
}

@Composable
fun AssetFormScreen(
    existing: Asset?,
    currencyCode: String,
    onBack: () -> Unit,
    onLookupPrice: suspend (AssetCategory, String, String, String) -> QuoteResult,
    onSave: (AssetDraft) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val key = existing?.id
    var name by rememberSaveable(key) { mutableStateOf(existing?.name ?: "") }
    var symbol by rememberSaveable(key) { mutableStateOf(existingTickerForForm(existing)) }
    var isinText by rememberSaveable(key) { mutableStateOf(existingIsinForForm(existing)) }
    var categoryName by rememberSaveable(key) { mutableStateOf((existing?.category ?: AssetCategory.ETF).name) }
    val category = AssetCategory.entries.firstOrNull { it.name == categoryName } ?: AssetCategory.ETF
    var iconKey by rememberSaveable(key) { mutableStateOf(existing?.iconKey ?: AssetIcons.DEFAULT_KEY) }
    var includeInTotals by rememberSaveable(key) { mutableStateOf(existing?.includeInTotals ?: true) }
    var priceText by rememberSaveable(key) {
        mutableStateOf(
            existing?.takeIf { it.category == AssetCategory.OTHER }
                ?.currentPrice
                ?.let { DecimalInput.formatForInput(it) }
                ?: "",
        )
    }

    var quantityText by rememberSaveable { mutableStateOf("") }
    var unitPriceText by rememberSaveable { mutableStateOf("") }
    var feeText by rememberSaveable { mutableStateOf("") }
    var initialDateIso by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var initialNote by rememberSaveable { mutableStateOf("") }

    var nameError by remember { mutableStateOf<String?>(null) }
    var symbolError by remember { mutableStateOf<String?>(null) }
    var isinError by remember { mutableStateOf<String?>(null) }
    var priceError by remember { mutableStateOf<String?>(null) }
    var quantityError by remember { mutableStateOf<String?>(null) }
    var unitPriceError by remember { mutableStateOf<String?>(null) }
    var feeError by remember { mutableStateOf<String?>(null) }

    var showDatePicker by remember { mutableStateOf(false) }
    var datePickerSeed by remember { mutableStateOf(LocalDate.now()) }

    val isNew = existing == null
    val unitPriced = category.isUnitPriced
    val onlinePriced = QuoteEligibility.supportsOnlineQuotes(category)

    val normalizedSymbol = when (category) {
        AssetCategory.FUND -> IsinValidator.normalize(symbol)
        AssetCategory.ETF, AssetCategory.CRYPTO -> symbol.trim().uppercase()
        AssetCategory.FIAT, AssetCategory.DEPOSIT, AssetCategory.OTHER -> symbol.trim()
    }
    val normalizedIsin = if (category == AssetCategory.ETF) IsinValidator.normalize(isinText) else ""
    val currentQuoteKey = if (onlinePriced) {
        QuoteEligibility.quoteKey(category, name = name.trim(), symbol = normalizedSymbol, isin = normalizedIsin)
    } else {
        null
    }
    val existingQuoteKey = existing?.let {
        QuoteEligibility.quoteKey(it.category, it.name, it.symbol, it.isin)
    }
    val sameIdentifier = existing != null && QuoteEligibility.sameQuoteIdentity(
        category = existing.category,
        name = existing.name,
        symbol = existing.symbol,
        isin = existing.isin,
        otherCategory = category,
        otherName = name.trim(),
        otherSymbol = normalizedSymbol,
        otherIsin = normalizedIsin,
    )

    val initialQuote = existing?.takeIf {
        QuoteEligibility.supportsOnlineQuotes(it.category) &&
            it.priceUpdatedAt > 0L && it.currentPrice.signum() > 0
    }
    var quoteState by remember(key) {
        mutableStateOf(
            FormQuoteState(
                key = if (initialQuote != null) existingQuoteKey else null,
                price = initialQuote?.currentPrice,
                source = initialQuote?.priceSource.orEmpty(),
                updatedAt = initialQuote?.priceUpdatedAt ?: 0L,
            ),
        )
    }
    var quoteAttempt by remember(key) { mutableStateOf(0) }
    var retryNonce by remember(key) { mutableStateOf(0) }

    LaunchedEffect(categoryName, currentQuoteKey, retryNonce) {
        val requestKey = currentQuoteKey
        if (!onlinePriced || requestKey == null) {
            quoteState = if (quoteState.key == requestKey) {
                quoteState.copy(loading = false, error = null)
            } else {
                FormQuoteState()
            }
            return@LaunchedEffect
        }
        val attempt = ++quoteAttempt
        val base = if (quoteState.key == requestKey) quoteState else FormQuoteState(key = requestKey)
        quoteState = base.copy(loading = true, error = null)
        try {
            delay(450)
            val result = onLookupPrice(category, name.trim(), normalizedSymbol, normalizedIsin)
            if (attempt == quoteAttempt && currentQuoteKey == requestKey) {
                quoteState = FormQuoteState(
                    key = requestKey,
                    price = result.price,
                    source = result.source,
                    updatedAt = result.fetchedAt,
                    nativePrice = result.nativePrice,
                    nativeCurrency = result.nativeCurrency,
                    loading = false,
                    error = null,
                    fromCache = result.fromCache,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (attempt == quoteAttempt && currentQuoteKey == requestKey) {
                quoteState = base.copy(
                    key = requestKey,
                    loading = false,
                    error = e.message ?: "No se pudo consultar la cotización.",
                )
            }
        }
    }

    val quoteLoadingForCurrent = onlinePriced && currentQuoteKey != null &&
        (quoteState.loading || quoteState.key != currentQuoteKey)
    val fetchedQuote = quoteState.takeIf { it.key == currentQuoteKey }
    val existingFallback = existing?.takeIf { sameIdentifier && it.currentPrice.signum() > 0 }
    val fetchedHasPrice = fetchedQuote?.price?.signum()?.let { it > 0 } == true
    val displayPrice = if (fetchedHasPrice) fetchedQuote?.price else existingFallback?.currentPrice
    val displaySource = when {
        fetchedHasPrice -> fetchedQuote?.source.orEmpty()
        existingFallback != null -> existingFallback.priceSource.ifBlank { "Precio guardado (sin actualizar)" }
        else -> ""
    }
    val displayUpdatedAt = if (fetchedHasPrice) {
        fetchedQuote?.updatedAt ?: 0L
    } else {
        existingFallback?.priceUpdatedAt ?: 0L
    }
    val displayNativePrice = if (fetchedHasPrice) fetchedQuote?.nativePrice else null
    val displayNativeCurrency = if (fetchedHasPrice) fetchedQuote?.nativeCurrency.orEmpty() else ""
    val displayError = fetchedQuote?.error

    fun validateAndSave() {
        val trimmedName = name.trim()
        nameError = when {
            trimmedName.isEmpty() -> "Escribe un nombre."
            trimmedName.length > 80 -> "Máximo 80 caracteres."
            else -> null
        }

        isinError = if (category != AssetCategory.ETF) {
            null
        } else when {
            normalizedIsin.isEmpty() && isNew -> "Introduce el ISIN del ETF/ETC."
            normalizedIsin.isEmpty() -> null
            !IsinValidator.isValid(normalizedIsin) ->
                "ISIN no válido: revisa los 12 caracteres y el dígito de control."
            else -> null
        }
        symbolError = when {
            category == AssetCategory.FUND && normalizedSymbol.isEmpty() -> "Introduce el ISIN del fondo."
            category == AssetCategory.FUND && !IsinValidator.isValid(normalizedSymbol) ->
                "ISIN no válido: revisa los 12 caracteres y el dígito de control."
            category == AssetCategory.CRYPTO && normalizedSymbol.isEmpty() && isNew ->
                "Introduce el ticker (por ejemplo, BTC)."
            else -> null
        }

        val manualPrice = if (category == AssetCategory.OTHER) DecimalInput.parse(priceText) else null
        priceError = if (category != AssetCategory.OTHER) {
            null
        } else when {
            manualPrice == null -> "Escribe un precio válido."
            manualPrice.signum() < 0 -> "No puede ser negativo."
            !DecimalInput.fitsLimits(manualPrice) -> "Máximo 12 enteros y 8 decimales."
            else -> null
        }

        val onlineQuoteForDraft: Triple<BigDecimal, Long, String>? = when {
            !onlinePriced -> null
            fetchedHasPrice && fetchedQuote?.price != null ->
                Triple(fetchedQuote.price, fetchedQuote.updatedAt, fetchedQuote.source)
            existingFallback != null ->
                Triple(existingFallback.currentPrice, existingFallback.priceUpdatedAt, existingFallback.priceSource)
            else -> null
        }

        var initialDraft: PurchaseDraft? = null
        if (isNew) {
            val quantity = DecimalInput.parse(quantityText)
            quantityError = when {
                quantity == null -> "Escribe una cantidad válida."
                quantity.signum() <= 0 -> "Debe ser mayor que cero."
                !DecimalInput.fitsLimits(quantity) -> "Máximo 12 enteros y 8 decimales."
                else -> null
            }
            val rawUnitPrice = if (unitPriceText.isBlank()) null else DecimalInput.parse(unitPriceText)
            val unitPrice = when {
                !unitPriced -> BigDecimal.ONE
                rawUnitPrice != null -> rawUnitPrice
                unitPriceText.isBlank() && onlinePriced -> onlineQuoteForDraft?.first
                else -> null
            }
            unitPriceError = if (!unitPriced) {
                null
            } else when {
                unitPrice == null && unitPriceText.isBlank() && onlinePriced ->
                    "No hay cotización disponible; escribe el precio de compra o reintenta la consulta."
                unitPrice == null -> "Escribe un precio de compra válido."
                unitPrice.signum() < 0 -> "No puede ser negativo."
                !DecimalInput.fitsLimits(unitPrice) -> "Máximo 12 enteros y 8 decimales."
                else -> null
            }
            val fee = if (unitPriced) {
                if (feeText.isBlank()) BigDecimal.ZERO else DecimalInput.parse(feeText)
            } else {
                BigDecimal.ZERO
            }
            feeError = if (!unitPriced) {
                null
            } else when {
                fee == null -> "Escribe una comisión válida."
                fee.signum() < 0 -> "No puede ser negativa."
                !DecimalInput.fitsLimits(fee) -> "Máximo 12 enteros y 8 decimales."
                else -> null
            }
            if (quantityError == null && unitPriceError == null && feeError == null &&
                quantity != null && unitPrice != null && fee != null
            ) {
                initialDraft = PurchaseDraft(
                    quantity = quantity,
                    unitPrice = unitPrice,
                    fee = fee,
                    date = initialDateIso,
                    note = initialNote.trim().take(120),
                )
            }
        }

        val draftPrice = when {
            !unitPriced -> BigDecimal.ONE
            onlinePriced -> onlineQuoteForDraft?.first ?: BigDecimal.ZERO
            else -> manualPrice ?: BigDecimal.ONE
        }

        val valid = nameError == null && symbolError == null && isinError == null && priceError == null &&
            (!isNew || (quantityError == null && unitPriceError == null && feeError == null && initialDraft != null))
        if (valid) {
            onSave(
                AssetDraft(
                    name = trimmedName,
                    symbol = normalizedSymbol,
                    category = category,
                    currentPrice = draftPrice,
                    initialPurchase = initialDraft,
                    isin = normalizedIsin,
                    priceUpdatedAt = if (onlinePriced) onlineQuoteForDraft?.second ?: 0L else 0L,
                    priceSource = if (onlinePriced) onlineQuoteForDraft?.third.orEmpty() else "",
                    iconKey = AssetIcons.sanitize(iconKey),
                    includeInTotals = includeInTotals,
                ),
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        FaroTopBar(
            onBack = onBack,
            title = if (isNew) "Nuevo activo" else "Editar activo",
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (isNew) "Añade un activo" else "Edita el activo",
                style = MaterialTheme.typography.displaySmall,
                color = scheme.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    isNew && onlinePriced -> when (category) {
                        AssetCategory.ETF -> "Indica cuántas participaciones del ETF/ETC tienes y Faro consultará el precio online automáticamente."
                        AssetCategory.FUND -> "Indica cuántas participaciones del fondo tienes y Faro consultará el valor liquidativo online."
                        AssetCategory.CRYPTO -> "Indica qué cantidad de criptomonedas tienes y Faro consultará el precio online."
                        else -> ""
                    }
                    isNew -> "Elige su clase y registra tu primera compra o aportación. " +
                        "Podrás añadir más movimientos cuando quieras."
                    onlinePriced -> "Actualiza los datos generales y las participaciones o cantidad. " +
                        "El precio actual se obtiene automáticamente de la cotización online."
                    unitPriced -> "Actualiza los datos generales y el precio actual para ver tu rentabilidad al día."
                    else -> "Actualiza los datos generales del activo. Para cambiar el saldo, usa «Editar saldo» en su detalle."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))

            SectionLabel("CLASE DE ACTIVO")
            Spacer(Modifier.height(10.dp))
            val rows = AssetCategory.entries.chunked(3)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { rowCategories ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowCategories.forEach { option ->
                            CategoryOptionTile(
                                category = option,
                                selected = option == category,
                                onClick = {
                                    categoryName = option.name
                                    symbolError = null
                                    isinError = null
                                    priceError = null
                                    quantityError = null
                                    unitPriceError = null
                                    feeError = null
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(3 - rowCategories.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            Spacer(Modifier.height(22.dp))

            FaroTextField(
                value = name,
                onValueChange = {
                    name = it.take(80)
                    nameError = null
                },
                label = "Nombre",
                placeholder = CategoryCopy.namePlaceholder(category),
                error = nameError,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Next,
                ),
            )
            Spacer(Modifier.height(14.dp))
            FaroTextField(
                value = symbol,
                onValueChange = { raw ->
                    symbol = when (category) {
                        AssetCategory.FUND -> IsinValidator.normalize(raw)
                        AssetCategory.ETF, AssetCategory.CRYPTO -> raw.uppercase().take(24)
                        else -> raw.take(60)
                    }
                    symbolError = null
                },
                label = CategoryCopy.symbolLabel(category),
                placeholder = CategoryCopy.symbolPlaceholder(category),
                helper = CategoryCopy.symbolHint(category),
                error = symbolError,
                keyboardOptions = KeyboardOptions(
                    capitalization = if (category == AssetCategory.FIAT || category == AssetCategory.DEPOSIT || category == AssetCategory.OTHER) {
                        KeyboardCapitalization.Words
                    } else {
                        KeyboardCapitalization.Characters
                    },
                    autoCorrectEnabled = category == AssetCategory.FIAT || category == AssetCategory.DEPOSIT || category == AssetCategory.OTHER,
                    imeAction = ImeAction.Next,
                ),
            )
            if (category == AssetCategory.ETF) {
                Spacer(Modifier.height(14.dp))
                FaroTextField(
                    value = isinText,
                    onValueChange = { raw ->
                        isinText = IsinValidator.normalize(raw)
                        isinError = null
                    },
                    label = "ISIN",
                    placeholder = "IE00B4L5Y983",
                    helper = "12 caracteres. Se usa para consultar la cotización online.",
                    error = isinError,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next,
                    ),
                )
            }
            Spacer(Modifier.height(14.dp))

            if (onlinePriced) {
                QuoteCard(
                    price = displayPrice,
                    source = displaySource,
                    updatedAt = displayUpdatedAt,
                    currencyCode = currencyCode,
                    loading = quoteLoadingForCurrent,
                    error = displayError,
                    title = "Cotización online",
                    priceUnitLabel = CategoryCopy.priceUnitLabel(category),
                    nativePrice = displayNativePrice,
                    nativeCurrency = displayNativeCurrency,
                    note = when {
                        currentQuoteKey == null -> QuoteEligibility.missingIdentifierMessage(category)
                        fetchedQuote?.fromCache == true &&
                            fetchedQuote?.error == null -> "Sin conexión: usando la última cotización guardada."
                        else -> null
                    },
                    onRefresh = if (currentQuoteKey != null) {
                        { retryNonce++ }
                    } else {
                        null
                    },
                )
            } else if (unitPriced) {
                FaroTextField(
                    value = priceText,
                    onValueChange = {
                        priceText = sanitizeDecimalTyping(it)
                        priceError = null
                    },
                    label = "Precio actual",
                    placeholder = "0,00",
                    helper = "Valor de una unidad hoy, en ${Currencies.byCode(currencyCode).code}.",
                    error = priceError,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = if (isNew) ImeAction.Next else ImeAction.Done,
                    ),
                    trailingIcon = { CurrencyTrailing(currencyCode) },
                )
            } else {
                InlineNotice(
                    icon = Icons.Rounded.Info,
                    text = "El efectivo y los depósitos se valoran 1:1 en tu moneda principal " +
                        "(${Currencies.byCode(currencyCode).code}). Solo necesitas indicar su saldo.",
                )
            }

            Spacer(Modifier.height(24.dp))
            SectionLabel("ICONO")
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Elige un icono para identificar el activo. El primero usa el icono de su clase.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            AssetIconPickerGrid(
                category = category,
                selectedKey = AssetIcons.sanitize(iconKey),
                onSelect = { iconKey = it },
            )
            Spacer(Modifier.height(20.dp))
            FaroSwitchRow(
                title = "Contabilizar en el total",
                subtitle = if (includeInTotals) {
                    "Su valor suma en el total, la rentabilidad y la distribución de la cartera."
                } else {
                    "Se muestra en la lista, pero no suma en el total ni en la distribución."
                },
                checked = includeInTotals,
                onCheckedChange = { includeInTotals = it },
                icon = if (includeInTotals) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
            )

            if (isNew) {
                Spacer(Modifier.height(28.dp))
                SectionLabel("PRIMERA ${if (unitPriced) "COMPRA" else "APORTACIÓN"}")
                Spacer(Modifier.height(12.dp))
                FaroTextField(
                    value = quantityText,
                    onValueChange = {
                        quantityText = sanitizeDecimalTyping(it)
                        quantityError = null
                    },
                    label = CategoryCopy.quantityLabel(category),
                    placeholder = "0,00",
                    helper = CategoryCopy.initialQuantityHint(category),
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
                        label = CategoryCopy.purchasePriceLabel(category),
                        placeholder = "0,00",
                        helper = if (onlinePriced) {
                            val quotePrice = displayPrice?.takeIf { it.signum() > 0 }
                            if (quotePrice != null) {
                                "Opcional. Si lo dejas vacío, se usa la cotización actual (${Formatters.price(quotePrice, currencyCode)})."
                            } else {
                                "Opcional. Si lo dejas vacío, se usará la cotización online."
                            }
                        } else {
                            "Se usa para calcular tu coste medio."
                        },
                        error = unitPriceError,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        trailingIcon = { CurrencyTrailing(currencyCode) },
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
                        trailingIcon = { CurrencyTrailing(currencyCode) },
                    )
                }
                Spacer(Modifier.height(14.dp))
                FaroDateField(
                    label = "Fecha de ${CategoryCopy.purchaseWord(category)}",
                    value = Formatters.formatDate(initialDateIso),
                    onClick = {
                        datePickerSeed = runCatching { LocalDate.parse(initialDateIso) }.getOrDefault(LocalDate.now())
                        showDatePicker = true
                    },
                )
                Spacer(Modifier.height(14.dp))
                FaroTextField(
                    value = initialNote,
                    onValueChange = { initialNote = it.take(120) },
                    label = "Nota (opcional)",
                    placeholder = "Ej.: compra mensual, promoción…",
                    singleLine = true,
                )
            } else {
                Spacer(Modifier.height(22.dp))
                InlineNotice(
                    icon = Icons.Rounded.Info,
                    text = "Las ${if (unitPriced) "compras" else "aportaciones"} ya registradas no se " +
                        "modifican desde aquí. Puedes añadirlas, editarlas o eliminarlas desde el detalle del activo.",
                )
            }

            Spacer(Modifier.height(28.dp))
            FaroPrimaryButton(
                text = when {
                    quoteLoadingForCurrent -> "Consultando cotización…"
                    isNew -> "Guardar activo"
                    else -> "Guardar cambios"
                },
                onClick = { validateAndSave() },
                enabled = !quoteLoadingForCurrent,
                loading = quoteLoadingForCurrent,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Check,
            )
            Spacer(Modifier.height(28.dp))
        }
    }

    if (showDatePicker) {
        FaroDatePickerDialog(
            initial = datePickerSeed,
            onDismiss = { showDatePicker = false },
            onSelect = { date ->
                initialDateIso = date.toString()
                showDatePicker = false
            },
        )
    }
}

@Composable
private fun AssetIconPickerGrid(
    category: AssetCategory,
    selectedKey: String,
    onSelect: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val choices = listOf(AssetIconOption(AssetIcons.DEFAULT_KEY, "Por defecto")) + AssetIcons.options
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.chunked(5).forEach { rowOptions ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowOptions.forEach { option ->
                    val selected = option.key == selectedKey
                    val icon = assetIconVector(option.key) ?: category.icon
                    Surface(
                        onClick = { onSelect(option.key) },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) scheme.primaryContainer else scheme.surface,
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) scheme.primary else scheme.outlineVariant,
                        ),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = option.label,
                                tint = if (selected) scheme.primary else category.tint(),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
                repeat(5 - rowOptions.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
        Text(
            text = if (selectedKey.isEmpty()) {
                "Icono por defecto (${shortCategoryLabel(category)})"
            } else {
                "Icono: ${AssetIcons.label(selectedKey) ?: "Personalizado"}"
            },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CategoryOptionTile(
    category: AssetCategory,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val tint = category.tint()
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) scheme.primaryContainer else scheme.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) scheme.primary else scheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 13.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = if (selected) scheme.primary else tint,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = shortCategoryLabel(category),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}
