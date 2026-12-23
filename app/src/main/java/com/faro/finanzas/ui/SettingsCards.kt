package com.faro.finanzas.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.faro.finanzas.backup.BackupFiles
import com.faro.finanzas.data.AppSettings
import com.faro.finanzas.data.DriveStatus
import com.faro.finanzas.data.ProtectionMethod
import com.faro.finanzas.data.ProtectionState
import com.faro.finanzas.data.RelockTimeout
import com.faro.finanzas.data.ThemeMode
import com.faro.finanzas.ui.components.ConfirmDialog
import com.faro.finanzas.ui.components.FaroCard
import com.faro.finanzas.ui.components.FaroDialog
import com.faro.finanzas.ui.components.FaroMark
import com.faro.finanzas.ui.components.FaroPrimaryButton
import com.faro.finanzas.ui.components.FaroSecondaryButton
import com.faro.finanzas.ui.components.InlineNotice
import com.faro.finanzas.ui.components.PasswordCreateDialog
import com.faro.finanzas.ui.theme.faroExtendedColors
import com.faro.finanzas.util.Currencies
import com.faro.finanzas.util.Formatters
import javax.crypto.Cipher
import com.faro.finanzas.R

@Composable
internal fun DriveCard(
    settings: AppSettings,
    driveConnecting: Boolean,
    driveBusyMessage: String?,
    onConnectDrive: () -> Unit,
    onBackupNow: () -> Unit,
    onRestore: () -> Unit,
    onSetAutoBackup: (Boolean) -> Unit,
    onRequestEnableEncryption: () -> Unit,
    onRequestDisableEncryption: () -> Unit,
    onRequestChangePassword: () -> Unit,
    onRequestDisconnect: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val ext = faroExtendedColors()
    val connected = settings.driveConnected
    val busy = driveConnecting || driveBusyMessage != null
    val needsAuth = settings.driveLastStatus == DriveStatus.NEEDS_AUTH
    val hasError = settings.driveLastStatus == DriveStatus.ERROR && settings.driveLastMessage.isNotBlank()
    val hasAuthIssue = needsAuth && settings.driveLastMessage.isNotBlank()

    FaroCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FeatureIconTile(icon = if (connected) Icons.Rounded.CloudDone else Icons.Rounded.Cloud)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.ui_google_drive),
                    style = MaterialTheme.typography.titleLarge,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (connected) stringResource(R.string.ui_copia_manual_y_automatica) else stringResource(R.string.ui_opcional_requiere_conexion),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (connected) {
                Surface(
                    shape = CircleShape,
                    color = ext.positive.copy(alpha = 0.12f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(ext.positive),
                        )
                        Text(
                            text = stringResource(R.string.ui_conectado),
                            style = MaterialTheme.typography.labelMedium,
                            color = ext.positive,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        if (!connected) {
            Text(
                text = stringResource(R.string.ui_drive_intro_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            FaroPrimaryButton(
                text = if (needsAuth) stringResource(R.string.ui_reconectar_google_drive) else stringResource(R.string.ui_conectar_google_drive),
                onClick = onConnectDrive,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Cloud,
                loading = driveConnecting,
            )
            return@FaroCard
        }

        // Connected account.
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = scheme.surfaceVariant,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudDone,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = settings.driveEmail.ifBlank { stringResource(R.string.ui_cuenta_de_google_conectada) },
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.ui_archivo_faro_backup_json),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        Text(
            text = stringResource(R.string.ui_ultima_copia),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(3.dp))
        if (settings.driveLastBackupAt > 0L) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = Formatters.formatBackupTime(settings.driveLastBackupAt),
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = CircleShape,
                    color = if (settings.driveLastEncrypted) scheme.primaryContainer else scheme.surfaceVariant,
                ) {
                    Text(
                        text = if (settings.driveLastEncrypted) stringResource(R.string.ui_cifrada) else stringResource(R.string.ui_sin_cifrar),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (settings.driveLastEncrypted) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Text(
                text = stringResource(R.string.ui_todavia_no_se_ha_hecho_ninguna_copia),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
        }

        if (hasAuthIssue) {
            Spacer(Modifier.height(12.dp))
            InlineNotice(
                icon = Icons.Rounded.Warning,
                text = settings.driveLastMessage,
                tint = scheme.secondary,
                background = scheme.secondaryContainer.copy(alpha = 0.55f),
            )
            Spacer(Modifier.height(10.dp))
            FaroSecondaryButton(
                text = stringResource(R.string.ui_reconectar_google_drive),
                onClick = onConnectDrive,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Refresh,
                enabled = !busy,
            )
        } else if (hasError) {
            Spacer(Modifier.height(12.dp))
            InlineNotice(
                icon = Icons.Rounded.Warning,
                text = settings.driveLastMessage,
                tint = scheme.error,
                background = scheme.errorContainer.copy(alpha = 0.5f),
            )
        }

        if (driveBusyMessage != null) {
            Spacer(Modifier.height(12.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = scheme.primaryContainer.copy(alpha = 0.65f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = scheme.primary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = driveBusyMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurface,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FaroPrimaryButton(
                text = stringResource(R.string.ui_hacer_copia),
                onClick = onBackupNow,
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.CloudUpload,
                enabled = !busy,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
            )
            FaroSecondaryButton(
                text = stringResource(R.string.action_restore),
                onClick = onRestore,
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.CloudDownload,
                enabled = !busy,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
            )
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = scheme.outlineVariant)
        Spacer(Modifier.height(8.dp))

        ToggleRow(
            title = stringResource(R.string.ui_copia_automatica_diaria),
            subtitle = stringResource(R.string.ui_se_actualiza_cada_dia_con_conexion_aunque_no_abras_la_ap),
            checked = settings.driveAutoBackup,
            enabled = !busy,
            onCheckedChange = onSetAutoBackup,
        )
        ToggleRow(
            title = stringResource(R.string.ui_cifrar_copia_en_drive),
            subtitle = if (settings.driveEncrypt) {
                stringResource(R.string.ui_la_copia_se_guarda_cifrada_con_tu_contrasena)
            } else {
                stringResource(R.string.ui_la_copia_se_guarda_como_json_legible)
            },
            checked = settings.driveEncrypt,
            enabled = !busy,
            onCheckedChange = { enabled ->
                if (enabled) onRequestEnableEncryption() else onRequestDisableEncryption()
            },
        )

        if (settings.driveEncrypt && !settings.driveHasPassword) {
            Spacer(Modifier.height(6.dp))
            InlineNotice(
                icon = Icons.Rounded.Warning,
                text = stringResource(R.string.ui_falta_la_contrasena_de_cifrado_configurala_para_que_las),
                tint = scheme.secondary,
                background = scheme.secondaryContainer.copy(alpha = 0.55f),
            )
            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = onRequestChangePassword,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.ui_configurar_contrasena),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.primary,
                )
            }
        } else if (settings.driveEncrypt) {
            Spacer(Modifier.height(2.dp))
            TextButton(
                onClick = onRequestChangePassword,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = if (busy) scheme.onSurfaceVariant.copy(alpha = 0.5f) else scheme.primary,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.ui_cambiar_contrasena_de_la_copia),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (busy) scheme.onSurfaceVariant.copy(alpha = 0.5f) else scheme.primary,
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.ui_drive_password_storage_hint),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = scheme.outlineVariant)
        Spacer(Modifier.height(4.dp))
        TextButton(
            onClick = onRequestDisconnect,
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
        ) {
            Text(
                text = stringResource(R.string.ui_desconectar_google_drive),
                style = MaterialTheme.typography.labelLarge,
                color = if (busy) scheme.onSurfaceVariant.copy(alpha = 0.5f) else scheme.error,
            )
        }
    }
}


@Composable
internal fun ProtectionCard(
    protection: ProtectionState,
    lockBusy: Boolean,
    biometricAvailable: Boolean,
    relockTimeout: RelockTimeout,
    onRequestRelockTimeout: () -> Unit,
    onRequestPasswordProtection: () -> Unit,
    onRequestBiometricSetup: () -> Unit,
    onRequestDisableBiometric: () -> Unit,
    onLockNow: () -> Unit,
    onRequestChangePassword: () -> Unit,
    onRequestLegacyPassword: () -> Unit,
    onRequestDisable: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val ext = faroExtendedColors()
    val unlocked = protection as? ProtectionState.Unlocked
    val protected = unlocked != null
    val legacyBiometric = unlocked?.needsPasswordSetup == true
    val biometricEnabled = unlocked?.biometricEnabled == true

    FaroCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FeatureIconTile(icon = if (protected) Icons.Rounded.Lock else Icons.Rounded.LockOpen)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.ui_proteccion_local),
                    style = MaterialTheme.typography.titleLarge,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when {
                        legacyBiometric -> stringResource(R.string.ui_huella_sin_contrasena_de_respaldo_aes_256)
                        biometricEnabled -> stringResource(R.string.ui_contrasena_huella_datos_cifrados_aes_256)
                        unlocked?.method == ProtectionMethod.PASSWORD -> stringResource(R.string.ui_contrasena_datos_cifrados_aes_256)
                        unlocked?.method == ProtectionMethod.BIOMETRIC -> stringResource(R.string.ui_huella_datos_cifrados_aes_256)
                        else -> stringResource(R.string.ui_sin_proteccion)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (lockBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = scheme.primary,
                )
            } else if (protected) {
                Surface(
                    shape = CircleShape,
                    color = ext.positive.copy(alpha = 0.12f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(ext.positive),
                        )
                        Text(
                            text = stringResource(R.string.ui_activa),
                            style = MaterialTheme.typography.labelMedium,
                            color = ext.positive,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        if (!protected) {
            Text(
                text = stringResource(R.string.ui_protection_intro_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            FaroPrimaryButton(
                text = stringResource(R.string.ui_activar_proteccion_con_contrasena),
                onClick = onRequestPasswordProtection,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Password,
                enabled = !lockBusy,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.ui_protection_aes_hint),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = when {
                    legacyBiometric -> stringResource(R.string.ui_protection_legacy_active_hint)
                    biometricEnabled -> stringResource(R.string.ui_protection_biometric_active_hint)
                    else -> stringResource(R.string.ui_protection_password_active_hint)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = scheme.outlineVariant)
            Spacer(Modifier.height(4.dp))
            SettingRow(
                icon = Icons.Rounded.Lock,
                title = stringResource(R.string.ui_rebloqueo_al_salir),
                subtitle = relockTimeoutLabel(relockTimeout),
                onClick = onRequestRelockTimeout,
                enabled = !lockBusy,
            )
            Text(
                text = stringResource(R.string.ui_rebloqueo_al_salir_hint),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            FaroPrimaryButton(
                text = stringResource(R.string.ui_bloquear_ahora),
                onClick = onLockNow,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Lock,
                enabled = !lockBusy,
            )
            if (legacyBiometric) {
                Spacer(Modifier.height(10.dp))
                FaroSecondaryButton(
                    text = stringResource(R.string.ui_anadir_contrasena_de_respaldo),
                    onClick = onRequestLegacyPassword,
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.Password,
                    enabled = !lockBusy,
                )
            } else {
                Spacer(Modifier.height(10.dp))
                FaroSecondaryButton(
                    text = stringResource(R.string.ui_cambiar_contrasena),
                    onClick = onRequestChangePassword,
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.Password,
                    enabled = !lockBusy,
                )
                if (biometricAvailable) {
                    Spacer(Modifier.height(10.dp))
                    FaroSecondaryButton(
                        text = if (biometricEnabled) stringResource(R.string.ui_desactivar_desbloqueo_con_huella) else stringResource(R.string.ui_anadir_huella),
                        onClick = if (biometricEnabled) onRequestDisableBiometric else onRequestBiometricSetup,
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Rounded.Fingerprint,
                        enabled = !lockBusy,
                    )
                } else if (!biometricEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.ui_biometric_setup_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            TextButton(
                onClick = onRequestDisable,
                modifier = Modifier.fillMaxWidth(),
                enabled = !lockBusy,
            ) {
                Text(
                    text = stringResource(R.string.ui_desactivar_proteccion),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (lockBusy) scheme.onSurfaceVariant.copy(alpha = 0.5f) else scheme.error,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.ui_protection_data_hint),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun AboutCard() {
    val scheme = MaterialTheme.colorScheme
    FaroCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FaroMark(size = 50.dp)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.ui_faro),
                    style = MaterialTheme.typography.headlineMedium,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.ui_version_1_0_0_finanzas_personales),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.ui_about_description),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = scheme.outlineVariant)
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = scheme.secondary,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.ui_about_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
