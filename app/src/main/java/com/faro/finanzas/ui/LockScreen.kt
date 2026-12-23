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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.faro.finanzas.data.ProtectionMethod
import com.faro.finanzas.data.ProtectionState
import com.faro.finanzas.ui.components.FaroMark
import com.faro.finanzas.ui.components.FaroPasswordField
import com.faro.finanzas.ui.components.FaroPrimaryButton
import com.faro.finanzas.ui.components.FaroSecondaryButton
import com.faro.finanzas.ui.components.InlineNotice
import javax.crypto.Cipher
import com.faro.finanzas.R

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
                text = stringResource(R.string.ui_cargando_tus_datos_cifrados),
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
            title = context.getString(R.string.ui_desbloquear_faro),
            subtitle = context.getString(R.string.ui_usa_tu_huella_para_acceder_a_tus_datos),
            onSuccess = onBiometricUnlocked,
            onCancel = onBiometricCancel,
            onError = onBiometricError,
        )
    }

    LaunchedEffect(state.method, state.biometricEnabled) {
        if (state.biometricEnabled && biometricAvailable) {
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
                text = stringResource(R.string.ui_faro_protegido),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp),
                color = scheme.secondary,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.ui_faro_esta_bloqueado),
                style = MaterialTheme.typography.headlineMedium,
                color = scheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = when {
                    state.legacyBiometricOnly ->
                        stringResource(R.string.ui_lock_legacy_biometric_hint)
                    state.biometricEnabled ->
                        stringResource(R.string.ui_usa_tu_huella_o_introduce_tu_contrasena_para_ver_tu_cart)
                    state.method == ProtectionMethod.PASSWORD ->
                        stringResource(R.string.ui_introduce_tu_contrasena_para_ver_tu_cartera_y_tus_precio)
                    state.method == ProtectionMethod.BIOMETRIC ->
                        stringResource(R.string.ui_usa_tu_huella_para_ver_tu_cartera_y_tus_precios_guardado)
                    else -> state.error ?: stringResource(R.string.ui_no_se_pudo_leer_la_configuracion_de_proteccion_de_datos)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(26.dp))

            val showPassword = state.method == ProtectionMethod.PASSWORD ||
                (state.biometricEnabled && !state.legacyBiometricOnly)
            val showBiometric = state.biometricEnabled && biometricAvailable
            if (showPassword) {
                FaroPasswordField(
                    value = password,
                    onValueChange = { password = it },
                    label = stringResource(R.string.label_password),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                )
                Spacer(Modifier.height(14.dp))
                FaroPrimaryButton(
                    text = stringResource(R.string.ui_desbloquear),
                    onClick = { onUnlockPassword(password) },
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.Lock,
                    loading = busy && !showBiometric,
                )
                if (showBiometric) {
                    Spacer(Modifier.height(10.dp))
                    FaroSecondaryButton(
                        text = stringResource(R.string.ui_desbloquear_con_huella),
                        onClick = { launchBiometricPrompt() },
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Rounded.Fingerprint,
                        enabled = !busy,
                    )
                }
            } else if (showBiometric) {
                FaroPrimaryButton(
                    text = stringResource(R.string.ui_desbloquear_con_huella),
                    onClick = { launchBiometricPrompt() },
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.Fingerprint,
                    loading = busy,
                )
            } else if (state.method != null) {
                InlineNotice(
                    icon = Icons.Rounded.Warning,
                    text = if (state.legacyBiometricOnly) {
                        stringResource(R.string.ui_lock_no_biometrics_legacy)
                    } else {
                        stringResource(R.string.ui_lock_no_biometrics)
                    },
                    tint = scheme.error,
                    background = scheme.errorContainer.copy(alpha = 0.5f),
                )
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
                    text = stringResource(R.string.ui_tus_datos_estan_cifrados_en_este_dispositivo),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
