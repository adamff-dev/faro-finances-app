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

private data class PendingExport(val encrypt: Boolean, val password: String?)

@Composable
fun SettingsScreen(
    settings: AppSettings,
    protection: ProtectionState,
    lockBusy: Boolean,
    biometricAvailable: Boolean,
    driveConnecting: Boolean,
    driveBusyMessage: String?,
    onThemeMode: (ThemeMode) -> Unit,
    onCurrency: (String) -> Unit,
    onExport: (Uri, Boolean, String?) -> Unit,
    onImport: (Uri) -> Unit,
    onConnectDrive: () -> Unit,
    onBackupNow: () -> Unit,
    onRestore: () -> Unit,
    onSetAutoBackup: (Boolean) -> Unit,
    onSetAutoPriceUpdates: (Boolean) -> Unit,
    onRelockTimeout: (RelockTimeout) -> Unit,
    onEnableEncryption: (String) -> Unit,
    onDisableEncryption: () -> Unit,
    onChangePassword: (String) -> Unit,
    onDisconnectDrive: () -> Unit,
    onEnablePasswordProtection: (String) -> Unit,
    onBeginBiometricSetup: () -> Cipher?,
    onCompleteBiometricSetup: () -> Unit,
    onCancelBiometricSetup: () -> Unit,
    onBiometricSetupError: (String?) -> Unit,
    onDisableBiometricUnlock: () -> Unit,
    onLockNow: () -> Unit,
    onChangeProtectionPassword: (String) -> Unit,
    onSetLegacyPassword: (String) -> Unit,
    onDisableProtection: () -> Unit,
    onBeginExternalFlow: () -> Unit,
    onEndExternalFlow: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var pendingExport by remember { mutableStateOf<PendingExport?>(null) }
    val createBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        onEndExternalFlow()
        val pending = pendingExport
        pendingExport = null
        if (uri != null && pending != null) {
            onExport(uri, pending.encrypt, pending.password)
        }
    }
    val openBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        onEndExternalFlow()
        if (uri != null) onImport(uri)
    }
    fun launchCreateBackup(encrypted: Boolean, password: String?) {
        pendingExport = PendingExport(encrypt = encrypted, password = password)
        onBeginExternalFlow()
        try {
            createBackupLauncher.launch(BackupFiles.suggestedFileName(encrypted = encrypted))
        } catch (e: Exception) {
            pendingExport = null
            onEndExternalFlow()
        }
    }
    fun launchOpenBackup() {
        onBeginExternalFlow()
        try {
            openBackupLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
        } catch (e: Exception) {
            onEndExternalFlow()
        }
    }

    var showThemeDialog by remember { mutableStateOf(false) }
    var showCurrencyDialog by remember { mutableStateOf(false) }
    var showRelockTimeoutDialog by remember { mutableStateOf(false) }
    var showExportOptions by remember { mutableStateOf(false) }
    var showExportPassword by remember { mutableStateOf(false) }
    var drivePasswordDialog by remember { mutableStateOf<String?>(null) }
    var showDisableEncryptionConfirm by remember { mutableStateOf(false) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    var showProtectionPassword by remember { mutableStateOf(false) }
    var showChangeProtectionPassword by remember { mutableStateOf(false) }
    var showLegacyPassword by remember { mutableStateOf(false) }
    var showDisableBiometricConfirm by remember { mutableStateOf(false) }
    var showDisableProtectionConfirm by remember { mutableStateOf(false) }

    fun launchBiometricSetup() {
        val host = activity ?: return
        val cipher = onBeginBiometricSetup() ?: return
        showBiometricPrompt(
            activity = host,
            cipher = cipher,
            title = context.getString(R.string.ui_activar_huella_en_faro),
            subtitle = context.getString(R.string.ui_confirma_tu_huella_la_contrasena_seguira_siendo_el_metod),
            onSuccess = onCompleteBiometricSetup,
            onCancel = onCancelBiometricSetup,
            onError = onBiometricSetupError,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 116.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.ui_tu_espacio),
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.4.sp),
                            color = scheme.secondary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.nav_settings),
                            style = MaterialTheme.typography.displayMedium,
                            color = scheme.onBackground,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    FaroMark(size = 46.dp)
                }
            }

            item(key = "appearance-title") {
                SectionTitle(
                    title = stringResource(R.string.ui_apariencia),
                    subtitle = stringResource(R.string.ui_elige_como_se_ve_faro_y_en_que_moneda_se_valora_tu_carte),
                )
            }

            item(key = "appearance-card") {
                FaroCard {
                    SettingRow(
                        icon = Icons.Rounded.Palette,
                        title = stringResource(R.string.ui_tema),
                        subtitle = themeModeLabel(settings.themeMode),
                        onClick = { showThemeDialog = true },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = scheme.outlineVariant,
                    )
                    SettingRow(
                        icon = Icons.Rounded.CurrencyExchange,
                        title = stringResource(R.string.ui_moneda_principal),
                        subtitle = stringResource(
                            R.string.ui_currency_with_code,
                            currencyName(settings.baseCurrency),
                            settings.baseCurrency,
                        ),
                        onClick = { showCurrencyDialog = true },
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.ui_currency_change_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            item(key = "quotes-title") {
                SectionTitle(
                    title = stringResource(R.string.ui_precios_online),
                    subtitle = stringResource(R.string.ui_etf_etc_fondos_y_cripto_se_valoran_solos_con_fuentes_gra),
                )
            }

            item(key = "quotes-card") {
                FaroCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FeatureIconTile(icon = Icons.Rounded.Public)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.ui_cotizaciones_automaticas),
                                style = MaterialTheme.typography.titleLarge,
                                color = scheme.onSurface,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.ui_sin_cuentas_ni_claves_de_api),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    ToggleRow(
                        title = stringResource(R.string.ui_actualizar_al_abrir_la_app),
                        subtitle = if (settings.autoPriceUpdates) {
                            stringResource(R.string.ui_auto_refresh_enabled_hint)
                        } else {
                            stringResource(R.string.ui_no_se_renuevan_solas_al_abrir_faro_pulsa_actualizar_en_c)
                        },
                        checked = settings.autoPriceUpdates,
                        enabled = true,
                        onCheckedChange = onSetAutoPriceUpdates,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.ui_quotes_sources_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            item(key = "protection-title") {
                SectionTitle(
                    title = stringResource(R.string.ui_proteccion_de_datos),
                    subtitle = stringResource(R.string.ui_bloquea_faro_con_contrasena_o_huella_y_cifra_tus_datos_l),
                )
            }

            item(key = "protection-card") {
                ProtectionCard(
                    protection = protection,
                    lockBusy = lockBusy,
                    biometricAvailable = biometricAvailable,
                    relockTimeout = settings.relockTimeout,
                    onRequestRelockTimeout = { showRelockTimeoutDialog = true },
                    onRequestPasswordProtection = { showProtectionPassword = true },
                    onRequestBiometricSetup = { launchBiometricSetup() },
                    onRequestDisableBiometric = { showDisableBiometricConfirm = true },
                    onLockNow = onLockNow,
                    onRequestChangePassword = { showChangeProtectionPassword = true },
                    onRequestLegacyPassword = { showLegacyPassword = true },
                    onRequestDisable = { showDisableProtectionConfirm = true },
                )
            }

            item(key = "backup-title") {
                SectionTitle(
                    title = stringResource(R.string.ui_copias_de_seguridad),
                    subtitle = stringResource(R.string.ui_guarda_tu_cartera_en_un_archivo_o_en_tu_google_drive),
                )
            }

            item(key = "local-backup") {
                FaroCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FeatureIconTile(icon = Icons.Rounded.Description)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.ui_copia_en_archivo),
                                style = MaterialTheme.typography.titleLarge,
                                color = scheme.onSurface,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.ui_json_legible_o_cifrado_aes_256),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.ui_backup_export_import_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FaroPrimaryButton(
                            text = stringResource(R.string.action_export),
                            onClick = { showExportOptions = true },
                            modifier = Modifier.weight(1f),
                            icon = Icons.Rounded.FileUpload,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                        )
                        FaroSecondaryButton(
                            text = stringResource(R.string.action_import),
                            onClick = { launchOpenBackup() },
                            modifier = Modifier.weight(1f),
                            icon = Icons.Rounded.FileDownload,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                        )
                    }
                }
            }

            item(key = "drive-card") {
                DriveCard(
                    settings = settings,
                    driveConnecting = driveConnecting,
                    driveBusyMessage = driveBusyMessage,
                    onConnectDrive = onConnectDrive,
                    onBackupNow = onBackupNow,
                    onRestore = onRestore,
                    onSetAutoBackup = onSetAutoBackup,
                    onRequestEnableEncryption = { drivePasswordDialog = "enable" },
                    onRequestDisableEncryption = { showDisableEncryptionConfirm = true },
                    onRequestChangePassword = { drivePasswordDialog = "change" },
                    onRequestDisconnect = { showDisconnectConfirm = true },
                )
            }

            item(key = "about-title") {
                SectionTitle(
                    title = stringResource(R.string.ui_acerca_de),
                    subtitle = stringResource(R.string.ui_faro_finanzas_personales_con_calma),
                )
            }

            item(key = "about-card") {
                AboutCard()
            }
        }
    }

    if (showThemeDialog) {
        FaroDialog(
            title = stringResource(R.string.ui_tema),
            subtitle = stringResource(R.string.ui_elige_como_se_ve_faro),
            onDismiss = { showThemeDialog = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    OptionRow(
                        label = themeModeLabel(mode),
                        selected = settings.themeMode == mode,
                        onClick = {
                            onThemeMode(mode)
                            showThemeDialog = false
                        },
                    )
                }
            }
        }
    }

    if (showCurrencyDialog) {
        FaroDialog(
            title = stringResource(R.string.ui_moneda_principal),
            subtitle = stringResource(R.string.ui_todos_los_activos_se_valoran_en_esta_moneda),
            onDismiss = { showCurrencyDialog = false },
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Currencies.all.forEach { option ->
                    OptionRow(
                        label = currencyName(option.code),
                        trailing = option.code,
                        selected = settings.baseCurrency == option.code,
                        onClick = {
                            onCurrency(option.code)
                            showCurrencyDialog = false
                        },
                    )
                }
            }
        }
    }

    if (showRelockTimeoutDialog) {
        FaroDialog(
            title = stringResource(R.string.ui_rebloqueo_al_salir),
            subtitle = stringResource(R.string.ui_rebloqueo_al_salir_hint),
            onDismiss = { showRelockTimeoutDialog = false },
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RelockTimeout.entries.forEach { option ->
                    OptionRow(
                        label = relockTimeoutLabel(option),
                        selected = settings.relockTimeout == option,
                        onClick = {
                            onRelockTimeout(option)
                            showRelockTimeoutDialog = false
                        },
                    )
                }
            }
        }
    }

    if (showExportOptions) {
        FaroDialog(
            title = stringResource(R.string.ui_exportar_copia),
            subtitle = stringResource(R.string.ui_elige_como_quieres_proteger_el_archivo),
            onDismiss = { showExportOptions = false },
        ) {
            Column {
                ChoiceCard(
                    icon = Icons.Rounded.Description,
                    title = stringResource(R.string.ui_sin_cifrar),
                    description = stringResource(R.string.ui_archivo_json_legible_cualquiera_que_lo_abra_vera_tu_cart),
                    onClick = {
                        showExportOptions = false
                        launchCreateBackup(encrypted = false, password = null)
                    },
                )
                Spacer(Modifier.height(10.dp))
                ChoiceCard(
                    icon = Icons.Rounded.Lock,
                    title = stringResource(R.string.ui_cifrada_con_contrasena),
                    description = stringResource(R.string.ui_aes_256_gcm_solo_con_tu_contrasena_se_puede_importar),
                    onClick = {
                        showExportOptions = false
                        showExportPassword = true
                    },
                )
                Spacer(Modifier.height(16.dp))
                FaroSecondaryButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = { showExportOptions = false },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (showExportPassword) {
        PasswordCreateDialog(
            title = stringResource(R.string.ui_cifrar_copia),
            subtitle = stringResource(R.string.ui_crea_una_contrasena_para_el_archivo_exportado),
            confirmLabel = stringResource(R.string.action_export),
            warning = stringResource(R.string.ui_export_encrypted_warning),
            onConfirm = { password ->
                showExportPassword = false
                launchCreateBackup(encrypted = true, password = password)
            },
            onDismiss = { showExportPassword = false },
        )
    }

    val passwordDialogMode = drivePasswordDialog
    if (passwordDialogMode != null) {
        val changing = passwordDialogMode == "change"
        PasswordCreateDialog(
            title = if (changing) stringResource(R.string.ui_cambiar_contrasena) else stringResource(R.string.ui_cifrar_copia_en_drive),
            subtitle = if (changing) {
                stringResource(R.string.ui_la_copia_de_drive_se_actualizara_con_la_nueva_contrasena)
            } else {
                stringResource(R.string.ui_la_copia_se_guardara_cifrada_con_aes_256_en_tu_google_dr)
            },
            confirmLabel = if (changing) stringResource(R.string.action_save) else stringResource(R.string.ui_activar_cifrado),
            warning = stringResource(R.string.ui_drive_encrypted_warning),
            onConfirm = { password ->
                drivePasswordDialog = null
                if (changing) onChangePassword(password) else onEnableEncryption(password)
            },
            onDismiss = { drivePasswordDialog = null },
        )
    }

    if (showDisableEncryptionConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.ui_desactivar_cifrado),
            message = stringResource(R.string.ui_disable_drive_encryption_confirm),
            confirmLabel = stringResource(R.string.action_disable),
            destructive = true,
            onConfirm = {
                showDisableEncryptionConfirm = false
                onDisableEncryption()
            },
            onDismiss = { showDisableEncryptionConfirm = false },
        )
    }

    if (showDisconnectConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.ui_desconectar_google_drive),
            message = stringResource(R.string.ui_disconnect_drive_confirm),
            confirmLabel = stringResource(R.string.ui_desconectar),
            destructive = true,
            onConfirm = {
                showDisconnectConfirm = false
                onDisconnectDrive()
            },
            onDismiss = { showDisconnectConfirm = false },
        )
    }

    if (showProtectionPassword) {
        PasswordCreateDialog(
            title = stringResource(R.string.ui_proteger_faro_con_contrasena),
            subtitle = stringResource(R.string.ui_crea_la_contrasena_que_se_pedira_al_abrir_faro_y_al_volv),
            confirmLabel = stringResource(R.string.ui_activar),
            warning = stringResource(R.string.ui_enable_protection_warning),
            onConfirm = { password ->
                showProtectionPassword = false
                onEnablePasswordProtection(password)
            },
            onDismiss = { showProtectionPassword = false },
        )
    }

    if (showChangeProtectionPassword) {
        PasswordCreateDialog(
            title = stringResource(R.string.ui_cambiar_contrasena_de_proteccion),
            subtitle = stringResource(R.string.ui_la_nueva_contrasena_se_usara_para_desbloquear_faro_en_es),
            confirmLabel = stringResource(R.string.action_save),
            warning = stringResource(R.string.ui_si_olvidas_la_nueva_contrasena_no_podras_recuperar_tus_d),
            onConfirm = { password ->
                showChangeProtectionPassword = false
                onChangeProtectionPassword(password)
            },
            onDismiss = { showChangeProtectionPassword = false },
        )
    }

    if (showLegacyPassword) {
        PasswordCreateDialog(
            title = stringResource(R.string.ui_anadir_contrasena_de_respaldo),
            subtitle = stringResource(R.string.ui_legacy_protection_subtitle),
            confirmLabel = stringResource(R.string.action_save),
            warning = stringResource(R.string.ui_legacy_protection_warning),
            onConfirm = { password ->
                showLegacyPassword = false
                onSetLegacyPassword(password)
            },
            onDismiss = { showLegacyPassword = false },
        )
    }

    if (showDisableBiometricConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.ui_desactivar_desbloqueo_con_huella),
            message = stringResource(R.string.ui_disable_biometric_confirm),
            confirmLabel = stringResource(R.string.ui_desactivar_huella),
            destructive = true,
            onConfirm = {
                showDisableBiometricConfirm = false
                onDisableBiometricUnlock()
            },
            onDismiss = { showDisableBiometricConfirm = false },
        )
    }

    if (showDisableProtectionConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.ui_desactivar_proteccion),
            message = stringResource(R.string.ui_disable_protection_confirm),
            confirmLabel = stringResource(R.string.action_disable),
            destructive = true,
            onConfirm = {
                showDisableProtectionConfirm = false
                onDisableProtection()
            },
            onDismiss = { showDisableProtectionConfirm = false },
        )
    }
}
