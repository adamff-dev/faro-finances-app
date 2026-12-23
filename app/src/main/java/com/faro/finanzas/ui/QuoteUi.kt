package com.faro.finanzas.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.faro.finanzas.ui.components.FaroCard
import com.faro.finanzas.ui.components.InlineNotice
import com.faro.finanzas.util.Formatters
import java.math.BigDecimal
import com.faro.finanzas.R

/** Quote panel shared by the asset form and the asset detail screen. */
@Composable
internal fun QuoteCard(
    price: BigDecimal?,
    source: String,
    updatedAt: Long,
    currencyCode: String,
    loading: Boolean,
    error: String?,
    modifier: Modifier = Modifier,
    title: String? = null,
    priceUnitLabel: String? = null,
    nativePrice: BigDecimal? = null,
    nativeCurrency: String = "",
    note: String? = null,
    onRefresh: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val resolvedTitle = title ?: stringResource(R.string.ui_cotizacion_online)
    val resolvedPriceUnitLabel = priceUnitLabel ?: stringResource(R.string.ui_por_unidad)
    val hasPrice = price != null && price.signum() > 0
    FaroCard(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
    ) {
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
                    text = resolvedTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.size(2.dp))
                val subtitle = when {
                    updatedAt > 0L && source.isNotBlank() ->
                        stringResource(
                            R.string.ui_source_formatters_formatquotetime_updatedat,
                            source,
                            Formatters.formatQuoteTime(updatedAt),
                        )
                    updatedAt > 0L -> stringResource(
                        R.string.ui_actualizado_formatters_formatquotetime_updatedat,
                        Formatters.formatQuoteTime(updatedAt),
                    )
                    source.isNotBlank() -> source
                    loading -> stringResource(R.string.ui_consultando)
                    hasPrice -> stringResource(R.string.ui_precio_guardado_manualmente)
                    else -> stringResource(R.string.ui_precio_automatico)
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onRefresh != null) {
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = onRefresh,
                    enabled = !loading,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = scheme.primary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                            tint = scheme.primary,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (loading) stringResource(R.string.ui_consultando) else stringResource(R.string.ui_actualizar),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.size(12.dp))
        when {
            hasPrice -> {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = Formatters.price(price!!, currencyCode),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = resolvedPriceUnitLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 3.dp),
                        maxLines = 1,
                    )
                }
                if (nativePrice != null && nativePrice.signum() > 0 &&
                    nativeCurrency.isNotBlank() && nativeCurrency != currencyCode
                ) {
                    Spacer(Modifier.size(4.dp))
                    Text(
                        text = stringResource(
                            R.string.ui_cotizacion_original_formatters_price_nativeprice_nativec,
                            Formatters.price(nativePrice, nativeCurrency),
                            nativeCurrency,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (note != null && error == null) {
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            loading -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = scheme.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.ui_consultando_cotizacion),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            else -> {
                val text = note ?: stringResource(R.string.ui_se_consultara_automaticamente_al_guardar)
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }

        if (error != null) {
            Spacer(Modifier.size(10.dp))
            InlineNotice(
                icon = Icons.Rounded.Warning,
                text = error,
                tint = scheme.error,
                background = scheme.errorContainer.copy(alpha = 0.45f),
            )
        }
    }
}

/** Compact refresh action with a spinner for the portfolio quotes strip. */
@Composable
internal fun QuoteRefreshButton(
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.size(40.dp),
        shape = CircleShape,
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = scheme.primary,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.ui_actualizar_cotizaciones),
                    tint = if (enabled) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}
