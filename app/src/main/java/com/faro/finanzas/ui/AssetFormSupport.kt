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
internal fun shortCategoryLabel(category: AssetCategory): String = when (category) {
    AssetCategory.FIAT -> stringResource(R.string.category_fiat)
    AssetCategory.DEPOSIT -> stringResource(R.string.category_deposit)
    AssetCategory.ETF -> stringResource(R.string.category_etf)
    AssetCategory.CRYPTO -> stringResource(R.string.category_crypto)
    AssetCategory.FUND -> stringResource(R.string.category_fund_short)
    AssetCategory.OTHER -> stringResource(R.string.category_other)
}

internal fun sanitizeDecimalTyping(input: String, maxLength: Int = 20): String =
    input.filter { it.isDigit() || it == ',' || it == '.' }.take(maxLength)

internal data class FormQuoteState(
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

internal fun existingTickerForForm(existing: Asset?): String {
    if (existing == null) return ""
    if (existing.category == AssetCategory.ETF && existing.isin.isBlank()) {
        val asIsin = IsinValidator.normalize(existing.symbol)
        if (IsinValidator.isValid(asIsin)) return ""
    }
    return existing.symbol
}

internal fun existingIsinForForm(existing: Asset?): String {
    if (existing == null || existing.category != AssetCategory.ETF) return ""
    val stored = IsinValidator.normalize(existing.isin)
    if (IsinValidator.isValid(stored)) return stored
    val fromSymbol = IsinValidator.normalize(existing.symbol)
    return if (IsinValidator.isValid(fromSymbol)) fromSymbol else ""
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.3.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun CurrencyTrailing(code: String) {
    Text(
        text = Currencies.byCode(code).symbol,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(end = 14.dp),
    )
}
