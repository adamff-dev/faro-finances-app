package com.faro.finanzas.ui.theme

import android.annotation.SuppressLint
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.faro.finanzas.data.ThemeMode
import java.util.Locale

private val LocalFaroExtendedColors = staticCompositionLocalOf { LightFaroExtendedColors }

@Composable
fun faroExtendedColors(): FaroExtendedColors = LocalFaroExtendedColors.current

@Composable
fun shouldUseDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

private val FaroShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@SuppressLint("AppBundleLocaleChanges")
@Composable
fun FaroTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) FaroDarkColorScheme else FaroLightColorScheme
    val extendedColors = if (darkTheme) DarkFaroExtendedColors else LightFaroExtendedColors
    // Faro is a Spanish-only app: keep Material components (date picker, a11y labels)
    // in Spanish even when the device language is different.
    val configuration = LocalConfiguration.current
    val spanishConfiguration = remember(configuration) {
        Configuration(configuration).apply { setLocale(Locale.forLanguageTag("es-ES")) }
    }
    CompositionLocalProvider(
        LocalFaroExtendedColors provides extendedColors,
        LocalConfiguration provides spanishConfiguration,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = FaroTypography,
            shapes = FaroShapes,
            content = content,
        )
    }
}
