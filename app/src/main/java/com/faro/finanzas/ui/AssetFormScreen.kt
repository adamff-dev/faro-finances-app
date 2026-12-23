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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import com.faro.finanzas.R

@Composable
fun AssetFormScreen(
    existing: Asset?,
    currencyCode: String,
    onBack: () -> Unit,
    onLookupPrice: suspend (AssetCategory, String, String, String) -> QuoteResult,
    onSave: (AssetDraft) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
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
    var quoteAttempt by remember(key) { mutableIntStateOf(0) }
    var retryNonce by remember(key) { mutableIntStateOf(0) }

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
                    error = e.message ?: context.getString(R.string.ui_no_se_pudo_consultar_la_cotizacion),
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
        existingFallback != null -> existingFallback.priceSource.ifBlank { stringResource(R.string.ui_precio_guardado_sin_actualizar) }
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
            trimmedName.isEmpty() -> context.getString(R.string.ui_escribe_un_nombre)
            trimmedName.length > 80 -> context.getString(R.string.ui_maximo_80_caracteres)
            else -> null
        }

        isinError = if (category != AssetCategory.ETF) {
            null
        } else when {
            normalizedIsin.isEmpty() && isNew -> context.getString(R.string.ui_introduce_el_isin_del_etf_etc)
            normalizedIsin.isEmpty() -> null
            !IsinValidator.isValid(normalizedIsin) ->
                context.getString(R.string.ui_isin_no_valido_revisa_los_12_caracteres_y_el_digito_de_c)
            else -> null
        }
        symbolError = when {
            category == AssetCategory.FUND && normalizedSymbol.isEmpty() -> context.getString(R.string.ui_introduce_el_isin_del_fondo)
            category == AssetCategory.FUND && !IsinValidator.isValid(normalizedSymbol) ->
                context.getString(R.string.ui_isin_no_valido_revisa_los_12_caracteres_y_el_digito_de_c)
            category == AssetCategory.CRYPTO && normalizedSymbol.isEmpty() && isNew ->
                context.getString(R.string.ui_introduce_el_ticker_por_ejemplo_btc)
            else -> null
        }

        val manualPrice = if (category == AssetCategory.OTHER) DecimalInput.parse(priceText) else null
        priceError = if (category != AssetCategory.OTHER) {
            null
        } else when {
            manualPrice == null -> context.getString(R.string.ui_escribe_un_precio_valido)
            manualPrice.signum() < 0 -> context.getString(R.string.ui_no_puede_ser_negativo)
            !DecimalInput.fitsLimits(manualPrice) -> context.getString(R.string.ui_maximo_12_enteros_y_8_decimales)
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
                quantity == null -> context.getString(R.string.ui_escribe_una_cantidad_valida)
                quantity.signum() <= 0 -> context.getString(R.string.ui_debe_ser_mayor_que_cero)
                !DecimalInput.fitsLimits(quantity) -> context.getString(R.string.ui_maximo_12_enteros_y_8_decimales)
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
                    context.getString(R.string.ui_no_hay_cotizacion_disponible_escribe_el_precio_de_compra)
                unitPrice == null -> context.getString(R.string.ui_escribe_un_precio_de_compra_valido)
                unitPrice.signum() < 0 -> context.getString(R.string.ui_no_puede_ser_negativo)
                !DecimalInput.fitsLimits(unitPrice) -> context.getString(R.string.ui_maximo_12_enteros_y_8_decimales)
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
                fee == null -> context.getString(R.string.ui_escribe_una_comision_valida)
                fee.signum() < 0 -> context.getString(R.string.ui_no_puede_ser_negativa)
                !DecimalInput.fitsLimits(fee) -> context.getString(R.string.ui_maximo_12_enteros_y_8_decimales)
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
            title = if (isNew) stringResource(R.string.ui_nuevo_activo) else stringResource(R.string.ui_editar_activo),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (isNew) stringResource(R.string.ui_anade_un_activo) else stringResource(R.string.ui_edita_el_activo),
                style = MaterialTheme.typography.displaySmall,
                color = scheme.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    isNew && onlinePriced -> when (category) {
                        AssetCategory.ETF -> stringResource(R.string.ui_indica_cuantas_participaciones_del_etf_etc_tienes_y_faro)
                        AssetCategory.FUND -> stringResource(R.string.ui_indica_cuantas_participaciones_del_fondo_tienes_y_faro_c)
                        AssetCategory.CRYPTO -> stringResource(R.string.ui_indica_que_cantidad_de_criptomonedas_tienes_y_faro_consu)
                        else -> ""
                    }
                    isNew -> stringResource(R.string.ui_form_new_asset_description)
                    onlinePriced -> stringResource(R.string.ui_form_edit_asset_description_online)
                    unitPriced -> stringResource(R.string.ui_actualiza_los_datos_generales_y_el_precio_actual_para_ve)
                    else -> stringResource(R.string.ui_actualiza_los_datos_generales_del_activo_para_cambiar_el)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))

            SectionLabel(stringResource(R.string.ui_clase_de_activo))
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
                label = stringResource(R.string.ui_nombre),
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
                    label = stringResource(R.string.ui_isin),
                    placeholder = stringResource(R.string.ui_ie00b4l5y983),
                    helper = stringResource(R.string.ui_12_caracteres_se_usa_para_consultar_la_cotizacion_online),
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
                    title = stringResource(R.string.ui_cotizacion_online),
                    priceUnitLabel = CategoryCopy.priceUnitLabel(category),
                    nativePrice = displayNativePrice,
                    nativeCurrency = displayNativeCurrency,
                    note = when {
                        currentQuoteKey == null -> QuoteEligibility.missingIdentifierMessage(category)
                        fetchedQuote?.fromCache == true &&
                            fetchedQuote?.error == null -> stringResource(R.string.ui_sin_conexion_usando_la_ultima_cotizacion_guardada)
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
                    label = stringResource(R.string.ui_precio_actual),
                    placeholder = "0,00",
                    helper = stringResource(R.string.ui_valor_de_una_unidad_hoy_en_currencies_bycode_currencycod, Currencies.byCode(currencyCode).code),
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
                    text = stringResource(R.string.ui_cash_deposit_notice, Currencies.byCode(currencyCode).code),
                )
            }

            Spacer(Modifier.height(24.dp))
            SectionLabel(stringResource(R.string.ui_icono))
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.ui_elige_un_icono_para_identificar_el_activo_el_primero_usa),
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
                title = stringResource(R.string.ui_contabilizar_en_el_total),
                subtitle = if (includeInTotals) {
                    stringResource(R.string.ui_su_valor_suma_en_el_total_la_rentabilidad_y_la_distribuc)
                } else {
                    stringResource(R.string.ui_se_muestra_en_la_lista_pero_no_suma_en_el_total_ni_en_la)
                },
                checked = includeInTotals,
                onCheckedChange = { includeInTotals = it },
                icon = if (includeInTotals) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
            )

            if (isNew) {
                Spacer(Modifier.height(28.dp))
                SectionLabel(if (unitPriced) stringResource(R.string.ui_primera_compra) else stringResource(R.string.ui_primera_aportacion))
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
                                stringResource(R.string.ui_opcional_si_lo_dejas_vacio_se_usa_la_cotizacion_actual_f, Formatters.price(quotePrice, currencyCode))
                            } else {
                                stringResource(R.string.ui_opcional_si_lo_dejas_vacio_se_usara_la_cotizacion_online)
                            }
                        } else {
                            stringResource(R.string.ui_se_usa_para_calcular_tu_coste_medio)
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
                        label = stringResource(R.string.ui_comision_opcional),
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
                    label = stringResource(R.string.ui_fecha_de_categorycopy_purchaseword_category, CategoryCopy.purchaseWord(category)),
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
                    label = stringResource(R.string.ui_nota_opcional),
                    placeholder = stringResource(R.string.ui_ej_compra_mensual_promocion),
                    singleLine = true,
                )
            } else {
                Spacer(Modifier.height(22.dp))
                InlineNotice(
                    icon = Icons.Rounded.Info,
                    text = stringResource(if (unitPriced) R.string.ui_form_existing_purchases_notice else R.string.ui_form_existing_contributions_notice),
                )
            }

            Spacer(Modifier.height(28.dp))
            FaroPrimaryButton(
                text = when {
                    quoteLoadingForCurrent -> stringResource(R.string.ui_consultando_cotizacion)
                    isNew -> stringResource(R.string.ui_guardar_activo)
                    else -> stringResource(R.string.ui_guardar_cambios)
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
