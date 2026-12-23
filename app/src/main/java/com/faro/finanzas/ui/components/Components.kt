package com.faro.finanzas.ui.components

import android.annotation.SuppressLint
import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.ui.icon
import com.faro.finanzas.ui.tint
import com.faro.finanzas.ui.theme.faroExtendedColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import com.faro.finanzas.R
import com.faro.finanzas.ui.categoryLabel

@Composable
fun FaroCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val color = MaterialTheme.colorScheme.surface
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = color,
            border = border,
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = color,
            border = border,
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
}

/** The dark gradient card used for the portfolio total and asset headline. */
@Composable
fun HeroSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val ext = faroExtendedColors()
    val shape = RoundedCornerShape(28.dp)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = Color.Transparent,
        border = if (ext.heroBorder != Color.Transparent) BorderStroke(1.dp, ext.heroBorder) else null,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawBehind {
                        drawRoundRect(
                            brush = Brush.linearGradient(
                                colors = listOf(ext.heroStart, ext.heroEnd),
                                start = Offset.Zero,
                                end = Offset(size.width, size.height),
                            ),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(28.dp.toPx(), 28.dp.toPx()),
                        )
                    },
            )
            // Soft beacon glow in the upper right corner.
            Canvas(modifier = Modifier.matchParentSize()) {
                val cx = size.width - 20.dp.toPx()
                val cy = 6.dp.toPx()
                drawCircle(
                    color = ext.heroGold.copy(alpha = 0.07f),
                    radius = 140.dp.toPx(),
                    center = Offset(cx, cy),
                )
                drawCircle(
                    color = ext.heroGold.copy(alpha = 0.09f),
                    radius = 86.dp.toPx(),
                    center = Offset(cx, cy),
                )
                drawCircle(
                    color = ext.heroGold.copy(alpha = 0.55f),
                    radius = 5.dp.toPx(),
                    center = Offset(size.width - 34.dp.toPx(), 34.dp.toPx()),
                )
                drawCircle(
                    color = ext.heroGold.copy(alpha = 0.22f),
                    radius = 15.dp.toPx(),
                    center = Offset(size.width - 34.dp.toPx(), 34.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2.dp.toPx()),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                content = content,
            )
        }
    }
}

@Composable
fun FaroPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    loading: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        enabled = enabled && !loading,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = MaterialTheme.colorScheme.outlineVariant,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        contentPadding = contentPadding,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun FaroSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = contentColor,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        contentPadding = contentPadding,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun CircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    showBorder: Boolean = true,
    enabled: Boolean = true,
    size: Dp = 44.dp,
    iconSize: Dp = 21.dp,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(size),
        enabled = enabled,
        shape = CircleShape,
        color = containerColor,
        border = if (showBorder) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) contentColor else contentColor.copy(alpha = 0.38f),
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
fun FaroTopBar(
    onBack: () -> Unit,
    title: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CircleIconButton(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = stringResource(R.string.action_back),
            onClick = onBack,
        )
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        actions()
    }
}

@Composable
fun FaroTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    error: String? = null,
    helper: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    minLines: Int = 1,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val scheme = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (error != null) scheme.error else if (enabled) scheme.onSurfaceVariant else scheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        },
        placeholder = placeholder?.let {
            {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.55f),
                )
            }
        },
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        supportingText = if (error != null || helper != null) {
            {
                Text(
                    text = error ?: helper.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (error != null) scheme.error else scheme.onSurfaceVariant,
                )
            }
        } else {
            null
        },
        isError = error != null,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = scheme.primary,
            unfocusedBorderColor = scheme.outline,
            disabledBorderColor = scheme.outlineVariant,
            errorBorderColor = scheme.error,
            focusedContainerColor = scheme.surface,
            unfocusedContainerColor = scheme.surface,
            disabledContainerColor = scheme.surfaceVariant,
            errorContainerColor = scheme.surface,
            cursorColor = scheme.primary,
            focusedLabelColor = scheme.primary,
            unfocusedLabelColor = scheme.onSurfaceVariant,
            focusedTextColor = scheme.onSurface,
            unfocusedTextColor = scheme.onSurface,
            errorTextColor = scheme.onSurface,
            focusedSupportingTextColor = scheme.onSurfaceVariant,
            unfocusedSupportingTextColor = scheme.onSurfaceVariant,
            errorSupportingTextColor = scheme.error,
            focusedPlaceholderColor = scheme.onSurfaceVariant,
            unfocusedPlaceholderColor = scheme.onSurfaceVariant,
            errorCursorColor = scheme.error,
            errorTrailingIconColor = scheme.error,
            errorLeadingIconColor = scheme.error,
        ),
    )
}

@Composable
fun FaroPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    helper: String? = null,
    enabled: Boolean = true,
) {
    var visible by remember { mutableStateOf(false) }
    FaroTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        modifier = modifier,
        enabled = enabled,
        error = error,
        helper = helper,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (visible) stringResource(R.string.ui_ocultar_contrasena) else stringResource(R.string.ui_mostrar_contrasena),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
fun CategoryBadge(
    category: AssetCategory,
    modifier: Modifier = Modifier,
    tintOverride: Color? = null,
    label: String? = null,
    background: Color? = null,
    icon: ImageVector = category.icon,
) {
    val tint = tintOverride ?: category.tint()
    val resolvedLabel = label ?: categoryLabel(category)
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = background ?: tint.copy(alpha = 0.14f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = resolvedLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = tint,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun CategoryIconTile(
    category: AssetCategory,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    iconSize: Dp = 20.dp,
    icon: ImageVector = category.icon,
) {
    val tint = category.tint()
    Surface(
        modifier = modifier.size(size),
        shape = CircleShape,
        color = tint.copy(alpha = 0.14f),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/** Rounded settings row with a title, explanation and a Material switch. */
@Composable
fun FaroSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.size(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = scheme.onPrimary,
                    checkedTrackColor = scheme.primary,
                    uncheckedThumbColor = scheme.outline,
                    uncheckedTrackColor = scheme.surfaceVariant,
                    uncheckedBorderColor = scheme.outline,
                ),
            )
        }
    }
}

@Composable
fun FaroMark(modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val background = Color(0xFF123F36)
    val beam = Color(0xFFE9C37B)
    val tower = Color(0xFFF7F1E3)
    Canvas(modifier = modifier.size(size)) {
        val f = this.size.minDimension / 108f
        drawCircle(color = background)
        drawCircle(color = beam, radius = 8.5f * f, center = Offset(54f * f, 36f * f))
        drawCircle(color = Color(0xFFFBF6EA).copy(alpha = 0.75f), radius = 2.1f * f, center = Offset(51.6f * f, 33.9f * f))
        val body = Path().apply {
            moveTo(48.2f * f, 44.5f * f)
            lineTo(59.8f * f, 44.5f * f)
            lineTo(64.2f * f, 72.5f * f)
            quadraticTo(64.5f * f, 74.5f * f, 62.5f * f, 74.5f * f)
            lineTo(45.5f * f, 74.5f * f)
            quadraticTo(43.5f * f, 74.5f * f, 43.8f * f, 72.5f * f)
            close()
        }
        drawPath(body, tower)
        val stripe1 = Path().apply {
            moveTo(46.9f * f, 51.5f * f)
            lineTo(61.1f * f, 51.5f * f)
            lineTo(61.9f * f, 56.3f * f)
            lineTo(46.1f * f, 56.3f * f)
            close()
        }
        val stripe2 = Path().apply {
            moveTo(45.2f * f, 62.3f * f)
            lineTo(62.8f * f, 62.3f * f)
            lineTo(63.7f * f, 67.3f * f)
            lineTo(44.3f * f, 67.3f * f)
            close()
        }
        drawPath(stripe1, background)
        drawPath(stripe2, background)
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String? = null,
    destructive: Boolean = false,
) {
    val resolvedDismissLabel = dismissLabel ?: stringResource(R.string.action_cancel)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(28.dp),
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = resolvedDismissLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

/** Styled dialog shell used for password prompts and small forms. */
@Composable
fun FaroDialog(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    dismissible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = { if (dismissible) onDismiss() }) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (subtitle != null) {
                            Spacer(Modifier.size(6.dp))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (dismissible) {
                        Spacer(Modifier.width(8.dp))
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_close),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.size(18.dp))
                content()
            }
        }
    }
}

@SuppressLint("AppBundleLocaleChanges")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaroDatePickerDialog(
    initial: LocalDate,
    onDismiss: () -> Unit,
    onSelect: (LocalDate) -> Unit,
) {
    // Faro is Spanish-only, so the calendar must be Spanish even on non-Spanish devices.
    // The state, dialog window and picker all need to see the Spanish configuration.
    val configuration = LocalConfiguration.current
    val spanishConfiguration = remember(configuration) {
        Configuration(configuration).apply { setLocale(Locale.forLanguageTag("es-ES")) }
    }
    CompositionLocalProvider(LocalConfiguration provides spanishConfiguration) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        val scheme = MaterialTheme.colorScheme
        DatePickerDialog(
            onDismissRequest = onDismiss,
            colors = DatePickerDefaults.colors(containerColor = scheme.surface),
            confirmButton = {
                TextButton(
                    onClick = {
                        val millis = state.selectedDateMillis
                        if (millis != null) {
                            onSelect(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                        } else {
                            onDismiss()
                        }
                    },
                ) {
                    Text(stringResource(R.string.action_accept), style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                }
            },
        ) {
            // Dialog content is composed in its own window, so re-provide the Spanish
            // configuration here as well.
            CompositionLocalProvider(LocalConfiguration provides spanishConfiguration) {
                DatePicker(
                    state = state,
                    title = {
                        Text(
                            text = stringResource(R.string.ui_selecciona_una_fecha),
                            modifier = Modifier.padding(start = 24.dp, top = 16.dp, end = 12.dp),
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                        )
                    },
                    showModeToggle = false,
                    colors = DatePickerDefaults.colors(
                        containerColor = scheme.surface,
                        titleContentColor = scheme.onSurface,
                        headlineContentColor = scheme.onSurface,
                        weekdayContentColor = scheme.onSurfaceVariant,
                        subheadContentColor = scheme.onSurface,
                        navigationContentColor = scheme.onSurface,
                        yearContentColor = scheme.onSurface,
                        currentYearContentColor = scheme.primary,
                        selectedYearContentColor = scheme.onPrimary,
                        selectedYearContainerColor = scheme.primary,
                        dayContentColor = scheme.onSurface,
                        selectedDayContentColor = scheme.onPrimary,
                        selectedDayContainerColor = scheme.primary,
                        todayContentColor = scheme.primary,
                        todayDateBorderColor = scheme.primary,
                        dividerColor = scheme.outlineVariant,
                    ),
                )
            }
        }
    }
}

@Composable
fun FaroDateField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.DateRange,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(2.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurface,
                )
            }
        }
    }
}

/** Prompts for the password of an encrypted backup (import or Drive restore). */
@Composable
fun PasswordPromptDialog(
    title: String,
    subtitle: String,
    confirmLabel: String,
    error: String?,
    busy: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    FaroDialog(
        title = title,
        subtitle = subtitle,
        onDismiss = onDismiss,
        dismissible = !busy,
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            FaroPasswordField(
                value = password,
                onValueChange = { password = it },
                label = stringResource(R.string.label_password),
                error = error,
                enabled = !busy,
            )
            Spacer(Modifier.size(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FaroSecondaryButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                )
                FaroPrimaryButton(
                    text = confirmLabel,
                    onClick = { onConfirm(password) },
                    modifier = Modifier.weight(1f),
                    loading = busy,
                )
            }
        }
    }
}

/** Creates a password with confirmation and an optional irreversibility warning. */
@Composable
fun PasswordCreateDialog(
    title: String,
    subtitle: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    warning: String? = null,
    helper: String? = null,
    minLength: Int = 8,
) {
    val context = LocalContext.current
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    FaroDialog(
        title = title,
        subtitle = subtitle,
        onDismiss = onDismiss,
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            FaroPasswordField(
                value = password,
                onValueChange = {
                    password = it
                    error = null
                },
                label = stringResource(R.string.label_password),
                helper = helper ?: stringResource(R.string.ui_minimo_8_caracteres),
            )
            Spacer(Modifier.size(12.dp))
            FaroPasswordField(
                value = repeat,
                onValueChange = {
                    repeat = it
                    error = null
                },
                label = stringResource(R.string.ui_repite_la_contrasena),
                error = error,
            )
            if (warning != null) {
                Spacer(Modifier.size(12.dp))
                InlineNotice(
                    icon = Icons.Rounded.Lock,
                    text = warning,
                    tint = MaterialTheme.colorScheme.secondary,
                    background = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                )
            }
            Spacer(Modifier.size(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FaroSecondaryButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                FaroPrimaryButton(
                    text = confirmLabel,
                    onClick = {
                        error = when {
                            password.length < minLength ->
                                context.getString(R.string.ui_usa_al_menos_minlength_caracteres, minLength)
                            password != repeat -> context.getString(R.string.ui_las_contrasenas_no_coinciden)
                            else -> null
                        }
                        if (error == null) onConfirm(password)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** Centered informational line with icon, used for inline notices and empty states. */
@Composable
fun InlineNotice(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    background: Color = MaterialTheme.colorScheme.surfaceVariant,
    textAlign: TextAlign = TextAlign.Start,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = background,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = textAlign,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
