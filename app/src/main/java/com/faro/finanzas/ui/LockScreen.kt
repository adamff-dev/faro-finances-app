package com.faro.finanzas.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.faro.finanzas.data.ProtectionMethod
import com.faro.finanzas.data.ProtectionState
import com.faro.finanzas.ui.components.FaroMark
import com.faro.finanzas.ui.components.FaroPasswordField
import com.faro.finanzas.ui.components.FaroPrimaryButton
import com.faro.finanzas.ui.components.InlineNotice
import javax.crypto.Cipher

/**
 * Shown briefly after a successful unlock while encrypted files are read into memory,
 * so the empty portfolio is never flashed on screen.
 */
@Composable
fun UnlockingScreen() {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FaroMark(size = 64.dp)
            Spacer(Modifier.height(22.dp))
            CircularProgressIndicator(color = scheme.primary)
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Cargando tus datos cifrados…",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Blocking screen shown while local data is encrypted and locked. Nothing from the
 * portfolio or the quote cache is composed or read until the person unlocks.
 */
@Composable
fun LockScreen(
    state: ProtectionState.Locked,
    busy: Boolean,
    error: String?,
    biometricAvailable: Boolean,
    onUnlockPassword: (String) -> Unit,
    onBeginBiometricUnlock: () -> Cipher?,
    onBiometricUnlocked: () -> Unit,
    onBiometricCancel: () -> Unit,
    onBiometricError: (String?) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var password by remember { mutableStateOf("") }

    fun launchBiometricPrompt() {
        if (busy) return
        val host = activity ?: return
        val cipher = onBeginBiometricUnlock() ?: return
        showBiometricPrompt(
            activity = host,
            cipher = cipher,
            title = "Desbloquear Faro",
            subtitle = "Usa tu huella para acceder a tus datos.",
            onSuccess = onBiometricUnlocked,
            onCancel = onBiometricCancel,
            onError = onBiometricError,
        )
    }

    LaunchedEffect(state.method) {
        if (state.method == ProtectionMethod.BIOMETRIC && biometricAvailable) {
            launchBiometricPrompt()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            FaroMark(size = 64.dp)
            Spacer(Modifier.height(22.dp))
            Text(
                text = "FARO PROTEGIDO",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp),
                color = scheme.secondary,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Faro está bloqueado",
                style = MaterialTheme.typography.headlineMedium,
                color = scheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = when (state.method) {
                    ProtectionMethod.PASSWORD -> "Introduce tu contraseña para ver tu cartera y tus precios guardados."
                    ProtectionMethod.BIOMETRIC -> "Usa tu huella para ver tu cartera y tus precios guardados."
                    null -> state.error ?: "No se pudo leer la configuración de protección de datos."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(26.dp))

            when (state.method) {
                ProtectionMethod.PASSWORD -> {
                    FaroPasswordField(
                        value = password,
                        onValueChange = { password = it },
                        label = "Contraseña",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    )
                    Spacer(Modifier.height(14.dp))
                    FaroPrimaryButton(
                        text = "Desbloquear",
                        onClick = { onUnlockPassword(password) },
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Rounded.Lock,
                        loading = busy,
                    )
                }

                ProtectionMethod.BIOMETRIC -> {
                    if (biometricAvailable) {
                        FaroPrimaryButton(
                            text = "Desbloquear con huella",
                            onClick = { launchBiometricPrompt() },
                            modifier = Modifier.fillMaxWidth(),
                            icon = Icons.Rounded.Fingerprint,
                            loading = busy,
                        )
                    } else {
                        InlineNotice(
                            icon = Icons.Rounded.Warning,
                            text = "No hay huellas configuradas en este dispositivo. Vuelve a configurarlas " +
                                "en los ajustes de Android para desbloquear Faro.",
                            tint = scheme.error,
                            background = scheme.errorContainer.copy(alpha = 0.5f),
                        )
                    }
                }

                null -> Unit
            }

            if (error != null && error != state.error) {
                Spacer(Modifier.height(14.dp))
                InlineNotice(
                    icon = Icons.Rounded.Warning,
                    text = error,
                    tint = scheme.error,
                    background = scheme.errorContainer.copy(alpha = 0.5f),
                )
            }

            Spacer(Modifier.height(28.dp))
            Surface(
                shape = CircleShape,
                color = scheme.surfaceVariant.copy(alpha = 0.7f),
            ) {
                Text(
                    text = "Tus datos están cifrados en este dispositivo.",
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
