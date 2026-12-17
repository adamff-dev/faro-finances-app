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
    onEnableEncryption: (String) -> Unit,
    onDisableEncryption: () -> Unit,
    onChangePassword: (String) -> Unit,
    onDisconnectDrive: () -> Unit,
    onEnablePasswordProtection: (String) -> Unit,
    onBeginBiometricSetup: () -> Cipher?,
    onCompleteBiometricSetup: () -> Unit,
    onCancelBiometricSetup: () -> Unit,
    onBiometricSetupError: (String?) -> Unit,
    onLockNow: () -> Unit,
    onChangeProtectionPassword: (String) -> Unit,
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
    var showExportOptions by remember { mutableStateOf(false) }
    var showExportPassword by remember { mutableStateOf(false) }
    var drivePasswordDialog by remember { mutableStateOf<String?>(null) }
    var showDisableEncryptionConfirm by remember { mutableStateOf(false) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    var showProtectionPassword by remember { mutableStateOf(false) }
    var showChangeProtectionPassword by remember { mutableStateOf(false) }
    var showDisableProtectionConfirm by remember { mutableStateOf(false) }

    fun launchBiometricSetup() {
        val host = activity ?: return
        val cipher = onBeginBiometricSetup() ?: return
        showBiometricPrompt(
            activity = host,
            cipher = cipher,
            title = "Proteger Faro con huella",
            subtitle = "Confirma tu huella para cifrar tus datos locales.",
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
                            text = "TU ESPACIO",
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.4.sp),
                            color = scheme.secondary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Ajustes",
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
                    title = "Apariencia",
                    subtitle = "Elige cómo se ve Faro y en qué moneda se valora tu cartera.",
                )
            }

            item(key = "appearance-card") {
                FaroCard {
                    SettingRow(
                        icon = Icons.Rounded.Palette,
                        title = "Tema",
                        subtitle = settings.themeMode.label,
                        onClick = { showThemeDialog = true },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = scheme.outlineVariant,
                    )
                    SettingRow(
                        icon = Icons.Rounded.CurrencyExchange,
                        title = "Moneda principal",
                        subtitle = Currencies.label(settings.baseCurrency),
                        onClick = { showCurrencyDialog = true },
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Todos los activos se valoran en esta moneda. Al cambiarla, Faro convierte " +
                            "los importes guardados y las cotizaciones online.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            item(key = "quotes-title") {
                SectionTitle(
                    title = "Precios online",
                    subtitle = "ETF/ETC, fondos y cripto se valoran solos con fuentes gratuitas.",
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
                                text = "Cotizaciones automáticas",
                                style = MaterialTheme.typography.titleLarge,
                                color = scheme.onSurface,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Sin cuentas ni claves de API",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    ToggleRow(
                        title = "Actualizar al abrir la app",
                        subtitle = if (settings.autoPriceUpdates) {
                            "Al volver a Faro se muestran al instante los precios guardados y se " +
                                "renuevan en segundo plano a los pocos segundos si tienen más de un minuto."
                        } else {
                            "No se renuevan solas al abrir Faro; pulsa «Actualizar» en Cartera o en un activo."
                        },
                        checked = settings.autoPriceUpdates,
                        enabled = true,
                        onCheckedChange = onSetAutoPriceUpdates,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Fuentes gratuitas: CoinGecko para criptomonedas, justETF para ETF/ETC y " +
                            "Onvista para fondos. Los cambios de divisa usan open.er-api.com. " +
                            "Los últimos precios y tipos de cambio se guardan en una caché local " +
                            "para cargar al instante y funcionar sin conexión; si una consulta falla, " +
                            "Faro conserva el último precio guardado.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            item(key = "protection-title") {
                SectionTitle(
                    title = "Protección de datos",
                    subtitle = "Bloquea Faro con contraseña o huella y cifra tus datos locales.",
                )
            }

            item(key = "protection-card") {
                ProtectionCard(
                    protection = protection,
                    lockBusy = lockBusy,
                    biometricAvailable = biometricAvailable,
                    onRequestPasswordProtection = { showProtectionPassword = true },
                    onRequestBiometricProtection = { launchBiometricSetup() },
                    onLockNow = onLockNow,
                    onRequestChangePassword = { showChangeProtectionPassword = true },
                    onRequestDisable = { showDisableProtectionConfirm = true },
                )
            }

            item(key = "backup-title") {
                SectionTitle(
                    title = "Copias de seguridad",
                    subtitle = "Guarda tu cartera en un archivo o en tu Google Drive.",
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
                                text = "Copia en archivo",
                                style = MaterialTheme.typography.titleLarge,
                                color = scheme.onSurface,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "JSON legible o cifrado AES-256",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Exporta tu cartera a un archivo o restáurala desde una copia. " +
                            "Al importar se reemplazarán los activos actuales.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FaroPrimaryButton(
                            text = "Exportar",
                            onClick = { showExportOptions = true },
                            modifier = Modifier.weight(1f),
                            icon = Icons.Rounded.FileUpload,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                        )
                        FaroSecondaryButton(
                            text = "Importar",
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
                    title = "Acerca de",
                    subtitle = "Faro, finanzas personales con calma.",
                )
            }

            item(key = "about-card") {
                AboutCard()
            }
        }
    }

    if (showThemeDialog) {
        FaroDialog(
            title = "Tema",
            subtitle = "Elige cómo se ve Faro.",
            onDismiss = { showThemeDialog = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    OptionRow(
                        label = mode.label,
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
            title = "Moneda principal",
            subtitle = "Todos los activos se valoran en esta moneda.",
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
                        label = option.displayName,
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

    if (showExportOptions) {
        FaroDialog(
            title = "Exportar copia",
            subtitle = "Elige cómo quieres proteger el archivo.",
            onDismiss = { showExportOptions = false },
        ) {
            Column {
                ChoiceCard(
                    icon = Icons.Rounded.Description,
                    title = "Sin cifrar",
                    description = "Archivo JSON legible. Cualquiera que lo abra verá tu cartera.",
                    onClick = {
                        showExportOptions = false
                        launchCreateBackup(encrypted = false, password = null)
                    },
                )
                Spacer(Modifier.height(10.dp))
                ChoiceCard(
                    icon = Icons.Rounded.Lock,
                    title = "Cifrada con contraseña",
                    description = "AES-256-GCM. Solo con tu contraseña se puede importar.",
                    onClick = {
                        showExportOptions = false
                        showExportPassword = true
                    },
                )
                Spacer(Modifier.height(16.dp))
                FaroSecondaryButton(
                    text = "Cancelar",
                    onClick = { showExportOptions = false },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (showExportPassword) {
        PasswordCreateDialog(
            title = "Cifrar copia",
            subtitle = "Crea una contraseña para el archivo exportado.",
            confirmLabel = "Exportar",
            warning = "Si olvidas esta contraseña, la copia cifrada no se podrá recuperar. " +
                "Faro no la guarda en ningún sitio.",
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
            title = if (changing) "Cambiar contraseña" else "Cifrar copia en Drive",
            subtitle = if (changing) {
                "La copia de Drive se actualizará con la nueva contraseña."
            } else {
                "La copia se guardará cifrada con AES-256 en tu Google Drive."
            },
            confirmLabel = if (changing) "Guardar" else "Activar cifrado",
            warning = "Si olvidas esta contraseña, las copias cifradas guardadas en Drive no se podrán " +
                "recuperar. Faro no la envía a ningún servidor.",
            onConfirm = { password ->
                drivePasswordDialog = null
                if (changing) onChangePassword(password) else onEnableEncryption(password)
            },
            onDismiss = { drivePasswordDialog = null },
        )
    }

    if (showDisableEncryptionConfirm) {
        ConfirmDialog(
            title = "Desactivar cifrado",
            message = "Las próximas copias de Drive se guardarán sin cifrar y se borrará la contraseña " +
                "guardada en este dispositivo. La copia que ya está en Drive no se elimina.",
            confirmLabel = "Desactivar",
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
            title = "Desconectar Google Drive",
            message = "Se desactivará la copia automática y se borrará la contraseña de cifrado guardada " +
                "en este dispositivo. La copia que ya está en Drive no se elimina.",
            confirmLabel = "Desconectar",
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
            title = "Proteger Faro con contraseña",
            subtitle = "Crea la contraseña que se pedirá al abrir Faro y al volver desde segundo plano.",
            confirmLabel = "Activar",
            warning = "Si olvidas esta contraseña, no podrás desbloquear Faro ni recuperar tus datos " +
                "locales. Faro no la guarda en ningún sitio. Las copias de seguridad no se ven afectadas.",
            onConfirm = { password ->
                showProtectionPassword = false
                onEnablePasswordProtection(password)
            },
            onDismiss = { showProtectionPassword = false },
        )
    }

    if (showChangeProtectionPassword) {
        PasswordCreateDialog(
            title = "Cambiar contraseña de protección",
            subtitle = "La nueva contraseña se usará para desbloquear Faro en este dispositivo.",
            confirmLabel = "Guardar",
            warning = "Si olvidas la nueva contraseña, no podrás recuperar tus datos locales.",
            onConfirm = { password ->
                showChangeProtectionPassword = false
                onChangeProtectionPassword(password)
            },
            onDismiss = { showChangeProtectionPassword = false },
        )
    }

    if (showDisableProtectionConfirm) {
        ConfirmDialog(
            title = "Desactivar protección",
            message = "Faro dejará de pedir contraseña o huella al abrirse y tus datos locales se " +
                "guardarán sin cifrar en este dispositivo. Las copias de seguridad no cambian.",
            confirmLabel = "Desactivar",
            destructive = true,
            onConfirm = {
                showDisableProtectionConfirm = false
                onDisableProtection()
            },
            onDismiss = { showDisableProtectionConfirm = false },
        )
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column(modifier = Modifier.padding(top = 10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FeatureIconTile(icon: ImageVector, size: Int = 42) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.size(size.dp),
        shape = CircleShape,
        color = scheme.primaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size((size * 0.48f).dp),
            )
        }
    }
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(38.dp),
            shape = CircleShape,
            color = scheme.surfaceVariant,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.onSurface,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun OptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) scheme.primaryContainer else scheme.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) scheme.primary else scheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Seleccionado",
                    tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ChoiceCard(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
                color = scheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DriveCard(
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
                    text = "Google Drive",
                    style = MaterialTheme.typography.titleLarge,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (connected) "Copia manual y automática" else "Opcional · requiere conexión",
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
                            text = "Conectado",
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
                text = "Guarda una copia de tu cartera en tu cuenta de Google Drive y restáurala en " +
                    "cualquier momento. Faro solo accede al archivo de copia que crea.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            FaroPrimaryButton(
                text = if (needsAuth) "Reconectar Google Drive" else "Conectar Google Drive",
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
                        text = settings.driveEmail.ifBlank { "Cuenta de Google conectada" },
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Archivo: Faro-backup.json",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        Text(
            text = "Última copia",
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
                        text = if (settings.driveLastEncrypted) "Cifrada" else "Sin cifrar",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (settings.driveLastEncrypted) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Text(
                text = "Todavía no se ha hecho ninguna copia.",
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
                text = "Reconectar Google Drive",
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
                text = "Hacer copia",
                onClick = onBackupNow,
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.CloudUpload,
                enabled = !busy,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
            )
            FaroSecondaryButton(
                text = "Restaurar",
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
            title = "Copia automática diaria",
            subtitle = "Se actualiza cada día con conexión, aunque no abras la app.",
            checked = settings.driveAutoBackup,
            enabled = !busy,
            onCheckedChange = onSetAutoBackup,
        )
        ToggleRow(
            title = "Cifrar copia en Drive",
            subtitle = if (settings.driveEncrypt) {
                "La copia se guarda cifrada con tu contraseña."
            } else {
                "La copia se guarda como JSON legible."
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
                text = "Falta la contraseña de cifrado. Configúrala para que las copias automáticas funcionen.",
                tint = scheme.secondary,
                background = scheme.secondaryContainer.copy(alpha = 0.55f),
            )
            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = onRequestChangePassword,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Configurar contraseña",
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
                    text = "Cambiar contraseña de la copia",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (busy) scheme.onSurfaceVariant.copy(alpha = 0.5f) else scheme.primary,
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = "La contraseña se guarda protegida con el almacén de claves de Android para que " +
                "la copia automática funcione sin pedirla. Si la olvidas, las copias cifradas no se " +
                "podrán recuperar.",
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
                text = "Desconectar Google Drive",
                style = MaterialTheme.typography.labelLarge,
                color = if (busy) scheme.onSurfaceVariant.copy(alpha = 0.5f) else scheme.error,
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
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
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = scheme.onPrimary,
                checkedTrackColor = scheme.primary,
                checkedBorderColor = scheme.primary,
                uncheckedThumbColor = scheme.surface,
                uncheckedTrackColor = scheme.surfaceVariant,
                uncheckedBorderColor = scheme.outline,
                disabledCheckedTrackColor = scheme.outlineVariant,
                disabledUncheckedTrackColor = scheme.surfaceVariant,
                disabledUncheckedThumbColor = scheme.surface,
            ),
        )
    }
}

@Composable
private fun ProtectionCard(
    protection: ProtectionState,
    lockBusy: Boolean,
    biometricAvailable: Boolean,
    onRequestPasswordProtection: () -> Unit,
    onRequestBiometricProtection: () -> Unit,
    onLockNow: () -> Unit,
    onRequestChangePassword: () -> Unit,
    onRequestDisable: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val ext = faroExtendedColors()
    val unlocked = protection as? ProtectionState.Unlocked
    val protected = unlocked != null

    FaroCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FeatureIconTile(icon = if (protected) Icons.Rounded.Lock else Icons.Rounded.LockOpen)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Protección local",
                    style = MaterialTheme.typography.titleLarge,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when (unlocked?.method) {
                        ProtectionMethod.PASSWORD -> "Contraseña · datos cifrados AES-256"
                        ProtectionMethod.BIOMETRIC -> "Huella · datos cifrados AES-256"
                        null -> "Sin protección"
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
                            text = "Activa",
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
                text = "Bloquea Faro al abrirlo o al volver desde segundo plano y cifra tu cartera y " +
                    "los precios guardados en este dispositivo. Las copias de seguridad conservan " +
                    "su formato.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            FaroPrimaryButton(
                text = "Activar con contraseña",
                onClick = onRequestPasswordProtection,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Password,
                enabled = !lockBusy,
            )
            Spacer(Modifier.height(10.dp))
            FaroSecondaryButton(
                text = "Activar con huella",
                onClick = onRequestBiometricProtection,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Fingerprint,
                enabled = !lockBusy && biometricAvailable,
            )
            if (!biometricAvailable) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Configura una huella en los ajustes de Android (Android 9 o superior) " +
                        "para activar la protección con huella.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Al activarla, Faro guardará portfolio.json y la caché de cotizaciones cifrados " +
                    "con AES-256. La contraseña no se guarda en ningún servidor y no se puede recuperar.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = when (unlocked.method) {
                    ProtectionMethod.PASSWORD ->
                        "Se pedirá tu contraseña al abrir Faro y al volver desde segundo plano. " +
                            "Si la olvidas, no podrás recuperar tus datos locales."
                    ProtectionMethod.BIOMETRIC ->
                        "Se pedirá tu huella al abrir Faro y al volver desde segundo plano. La clave " +
                            "está ligada a este dispositivo; si borras los datos de Faro o cambias de " +
                            "dispositivo, no se podrá desbloquear."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            FaroPrimaryButton(
                text = "Bloquear ahora",
                onClick = onLockNow,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Lock,
                enabled = !lockBusy,
            )
            if (unlocked.method == ProtectionMethod.PASSWORD) {
                Spacer(Modifier.height(10.dp))
                FaroSecondaryButton(
                    text = "Cambiar contraseña",
                    onClick = onRequestChangePassword,
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.Password,
                    enabled = !lockBusy,
                )
            }
            Spacer(Modifier.height(6.dp))
            TextButton(
                onClick = onRequestDisable,
                modifier = Modifier.fillMaxWidth(),
                enabled = !lockBusy,
            ) {
                Text(
                    text = "Desactivar protección",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (lockBusy) scheme.onSurfaceVariant.copy(alpha = 0.5f) else scheme.error,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Los datos locales se guardan cifrados mientras la protección está activa. " +
                    "Las copias de seguridad (archivo y Drive) no se modifican y mantienen su " +
                    "propio cifrado opcional.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AboutCard() {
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
                    text = "Faro",
                    style = MaterialTheme.typography.headlineMedium,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Versión 1.0.0 · Finanzas personales",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "Una forma serena de ver tu patrimonio: efectivo, depósitos, fondos, ETF y cripto " +
                "en un solo lugar, con tu rentabilidad siempre clara.",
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
                text = "Tus datos viven solo en este dispositivo. Faro no tiene servidores propios ni " +
                    "analíticas; las copias solo salen cuando tú lo decides.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
