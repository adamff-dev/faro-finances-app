package com.faro.finanzas.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.IntentSender
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.faro.finanzas.MainViewModel
import com.faro.finanzas.addPurchase
import com.faro.finanzas.backupToDriveNow
import com.faro.finanzas.beginBiometricSetup
import com.faro.finanzas.beginBiometricUnlock
import com.faro.finanzas.beginExternalFlow
import com.faro.finanzas.cancelBiometricSetup
import com.faro.finanzas.cancelBiometricUnlock
import com.faro.finanzas.cancelDriveRestorePassword
import com.faro.finanzas.cancelImportPassword
import com.faro.finanzas.cancelPlainImport
import com.faro.finanzas.changeDrivePassword
import com.faro.finanzas.changeProtectionPassword
import com.faro.finanzas.completeBiometricSetup
import com.faro.finanzas.completeBiometricUnlock
import com.faro.finanzas.confirmDriveRestore
import com.faro.finanzas.confirmImportPassword
import com.faro.finanzas.confirmPlainImport
import com.faro.finanzas.connectDrive
import com.faro.finanzas.createAsset
import com.faro.finanzas.deleteAsset
import com.faro.finanzas.deletePurchase
import com.faro.finanzas.disableBiometricUnlock
import com.faro.finanzas.disableDriveEncryption
import com.faro.finanzas.disableProtection
import com.faro.finanzas.disconnectDrive
import com.faro.finanzas.enableDriveEncryption
import com.faro.finanzas.enablePasswordProtection
import com.faro.finanzas.endExternalFlow
import com.faro.finanzas.exportToUri
import com.faro.finanzas.lockNow
import com.faro.finanzas.lookupPrice
import com.faro.finanzas.onBiometricSetupError
import com.faro.finanzas.onBiometricUnlockError
import com.faro.finanzas.onDriveConsentResult
import com.faro.finanzas.prepareImport
import com.faro.finanzas.refreshAllPrices
import com.faro.finanzas.refreshAssetQuote
import com.faro.finanzas.reorderAssets
import com.faro.finanzas.restoreFromDrive
import com.faro.finanzas.setAssetIncludedInTotals
import com.faro.finanzas.setDriveAutoBackup
import com.faro.finanzas.setLegacyProtectionPassword
import com.faro.finanzas.setTotalQuantity
import com.faro.finanzas.undoLastImport
import com.faro.finanzas.unlockWithPassword
import com.faro.finanzas.updateAsset
import com.faro.finanzas.updatePurchase
import com.faro.finanzas.UiEvent
import com.faro.finanzas.data.ProtectionState
import com.faro.finanzas.ui.components.ConfirmDialog
import com.faro.finanzas.ui.components.PasswordCreateDialog
import com.faro.finanzas.ui.components.PasswordPromptDialog
import com.faro.finanzas.ui.theme.FaroTheme
import com.faro.finanzas.ui.theme.shouldUseDarkTheme
import com.faro.finanzas.R

@Composable
fun FaroRoot(viewModel: MainViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val darkTheme = shouldUseDarkTheme(uiState.settings.themeMode)
    FaroTheme(darkTheme = darkTheme) {
        val scheme = MaterialTheme.colorScheme
        val context = LocalContext.current
        val activity = remember(context) { context.findActivity() }
        SideEffect {
            activity?.let { host ->
                WindowCompat.getInsetsController(host.window, host.window.decorView).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }

        val locked = uiState.protection as? ProtectionState.Locked
        if (locked != null) {
            LockScreen(
                state = locked,
                busy = uiState.lockBusy,
                error = uiState.lockError,
                biometricAvailable = uiState.biometricAvailable,
                onUnlockPassword = viewModel::unlockWithPassword,
                onBeginBiometricUnlock = viewModel::beginBiometricUnlock,
                onBiometricUnlocked = viewModel::completeBiometricUnlock,
                onBiometricCancel = viewModel::cancelBiometricUnlock,
                onBiometricError = viewModel::onBiometricUnlockError,
            )
            return@FaroTheme
        }
        if (uiState.unlocking) {
            UnlockingScreen()
            return@FaroTheme
        }

        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route
        val showDock = currentRoute == "portfolio" || currentRoute == "settings" || currentRoute == null
        val snackbarHostState = remember { SnackbarHostState() }

        val consentLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult(),
        ) { result ->
            viewModel.onDriveConsentResult(result.resultCode, result.data)
        }

        LaunchedEffect(viewModel) {
            viewModel.events.collect { event ->
                when (event) {
                    is UiEvent.Message -> {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        val result = snackbarHostState.showSnackbar(
                            message = event.text,
                            actionLabel = event.actionLabel,
                            duration = if (event.actionLabel != null) {
                                SnackbarDuration.Long
                            } else {
                                SnackbarDuration.Short
                            },
                        )
                        if (result == SnackbarResult.ActionPerformed) event.onAction?.invoke()
                    }

                    is UiEvent.LaunchDriveConsent -> {
                        try {
                            consentLauncher.launch(launchConsentRequest(event.intentSender))
                        } catch (e: Exception) {
                            viewModel.onDriveConsentResult(Activity.RESULT_CANCELED, null)
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(
                                message = context.getString(R.string.ui_no_se_pudo_abrir_la_autorizacion_de_google),
                                duration = SnackbarDuration.Short,
                            )
                        }
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxSize().background(scheme.background)) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = scheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    ) { data ->
                        FaroSnackbar(data)
                    }
                },
                bottomBar = {
                    if (showDock) {
                        FaroBottomDock(
                            currentRoute = currentRoute ?: "portfolio",
                            onSelect = { target ->
                                if (currentRoute != target) {
                                    navController.navigate(target) {
                                        popUpTo("portfolio") { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                        )
                    }
                },
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = "portfolio",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = innerPadding.calculateBottomPadding()),
                ) {
                    composable("portfolio") {
                        PortfolioScreen(
                            assets = uiState.assets,
                            currencyCode = uiState.settings.baseCurrency,
                            quotesRefreshing = uiState.quotesRefreshing,
                            refreshingAssetIds = uiState.refreshingAssetIds,
                            quoteErrors = uiState.quoteErrors,
                            autoPriceUpdates = uiState.settings.autoPriceUpdates,
                            offline = uiState.offline,
                            onRefreshAll = { viewModel.refreshAllPrices() },
                            onAddAsset = { navController.navigate("new-asset") },
                            onOpenAsset = { id -> navController.navigate("asset/$id") },
                            onReorderAssets = viewModel::reorderAssets,
                        )
                    }

                    composable("settings") {
                        SettingsScreen(
                            settings = uiState.settings,
                            protection = uiState.protection,
                            lockBusy = uiState.lockBusy,
                            biometricAvailable = uiState.biometricAvailable,
                            driveConnecting = uiState.driveConnecting,
                            driveBusyMessage = uiState.driveBusyMessage,
                            onThemeMode = viewModel::setThemeMode,
                            onCurrency = viewModel::setBaseCurrency,
                            onExport = viewModel::exportToUri,
                            onImport = viewModel::prepareImport,
                            onConnectDrive = viewModel::connectDrive,
                            onBackupNow = viewModel::backupToDriveNow,
                            onRestore = viewModel::restoreFromDrive,
                            onSetAutoBackup = viewModel::setDriveAutoBackup,
                            onSetAutoPriceUpdates = viewModel::setAutoPriceUpdates,
                            onRelockTimeout = viewModel::setRelockTimeout,
                            onEnableEncryption = viewModel::enableDriveEncryption,
                            onDisableEncryption = viewModel::disableDriveEncryption,
                            onChangePassword = viewModel::changeDrivePassword,
                            onDisconnectDrive = viewModel::disconnectDrive,
                            onEnablePasswordProtection = viewModel::enablePasswordProtection,
                            onBeginBiometricSetup = viewModel::beginBiometricSetup,
                            onCompleteBiometricSetup = viewModel::completeBiometricSetup,
                            onCancelBiometricSetup = viewModel::cancelBiometricSetup,
                            onBiometricSetupError = viewModel::onBiometricSetupError,
                            onDisableBiometricUnlock = viewModel::disableBiometricUnlock,
                            onLockNow = viewModel::lockNow,
                            onChangeProtectionPassword = viewModel::changeProtectionPassword,
                            onSetLegacyPassword = viewModel::setLegacyProtectionPassword,
                            onDisableProtection = viewModel::disableProtection,
                            onBeginExternalFlow = viewModel::beginExternalFlow,
                            onEndExternalFlow = viewModel::endExternalFlow,
                        )
                    }

                    composable("new-asset") {
                        AssetFormScreen(
                            existing = null,
                            currencyCode = uiState.settings.baseCurrency,
                            onBack = { navController.popBackStack() },
                            onLookupPrice = viewModel::lookupPrice,
                            onSave = { draft ->
                                viewModel.createAsset(draft)
                                navController.popBackStack()
                            },
                        )
                    }

                    composable(
                        route = "asset/{assetId}",
                        arguments = listOf(navArgument("assetId") { type = NavType.StringType }),
                    ) { entry ->
                        val assetId = entry.arguments?.getString("assetId").orEmpty()
                        val asset = uiState.assets.firstOrNull { it.id == assetId }
                        AssetDetailScreen(
                            asset = asset,
                            currencyCode = uiState.settings.baseCurrency,
                            quoteRefreshing = assetId in uiState.refreshingAssetIds,
                            quoteError = uiState.quoteErrors[assetId],
                            onRefreshQuote = { viewModel.refreshAssetQuote(assetId) },
                            onBack = { navController.popBackStack() },
                            onEdit = { navController.navigate("edit-asset/$assetId") },
                            onDeleteAsset = {
                                viewModel.deleteAsset(assetId)
                                navController.popBackStack()
                            },
                            onSetIncludedInTotals = { included ->
                                viewModel.setAssetIncludedInTotals(assetId, included)
                            },
                            onAddPurchase = { draft -> viewModel.addPurchase(assetId, draft) },
                            onUpdatePurchase = { purchaseId, draft ->
                                viewModel.updatePurchase(assetId, purchaseId, draft)
                            },
                            onDeletePurchase = { purchaseId ->
                                viewModel.deletePurchase(assetId, purchaseId)
                            },
                            onSetQuantity = { quantity ->
                                viewModel.setTotalQuantity(assetId, quantity)
                            },
                        )
                    }

                    composable(
                        route = "edit-asset/{assetId}",
                        arguments = listOf(navArgument("assetId") { type = NavType.StringType }),
                    ) { entry ->
                        val assetId = entry.arguments?.getString("assetId").orEmpty()
                        val asset = uiState.assets.firstOrNull { it.id == assetId }
                        AssetFormScreen(
                            existing = asset,
                            currencyCode = uiState.settings.baseCurrency,
                            onBack = { navController.popBackStack() },
                            onLookupPrice = viewModel::lookupPrice,
                            onSave = { draft ->
                                viewModel.updateAsset(assetId, draft)
                                navController.popBackStack()
                            },
                        )
                    }
                }
            }
        }

        if (uiState.importDialog.visible) {
            PasswordPromptDialog(
                title = stringResource(R.string.ui_copia_cifrada),
                subtitle = stringResource(R.string.ui_import_encrypted_prompt_subtitle),
                confirmLabel = stringResource(R.string.action_import),
                error = uiState.importDialog.error,
                busy = uiState.importDialog.busy,
                onConfirm = viewModel::confirmImportPassword,
                onDismiss = viewModel::cancelImportPassword,
            )
        }

        if (uiState.restoreDialog.visible) {
            PasswordPromptDialog(
                title = stringResource(R.string.ui_copia_de_drive_cifrada),
                subtitle = stringResource(R.string.ui_drive_restore_encrypted_prompt_subtitle),
                confirmLabel = stringResource(R.string.action_restore),
                error = uiState.restoreDialog.error,
                busy = uiState.restoreDialog.busy,
                onConfirm = viewModel::confirmDriveRestore,
                onDismiss = viewModel::cancelDriveRestorePassword,
            )
        }

        if (uiState.importConfirm.visible) {
            val incoming = uiState.importConfirm.assetCount
            val current = uiState.assets.size
            val incomingLabel = if (incoming == 1) {
                stringResource(R.string.ui_1_activo)
            } else {
                stringResource(R.string.ui_incoming_activos, incoming)
            }
            val currentLabel = if (current == 1) {
                stringResource(R.string.ui_1_activo)
            } else {
                stringResource(R.string.ui_current_activos, current)
            }
            val fromDrive = uiState.importConfirm.fromDrive
            ConfirmDialog(
                title = if (fromDrive) stringResource(R.string.ui_restaurar_copia_de_drive) else stringResource(R.string.ui_importar_copia),
                message = if (current == 0) {
                    stringResource(R.string.ui_import_confirm_empty_message, incomingLabel)
                } else {
                    stringResource(R.string.ui_import_confirm_replace_message, incomingLabel, currentLabel)
                },
                confirmLabel = if (fromDrive) stringResource(R.string.action_restore) else stringResource(R.string.action_import),
                destructive = true,
                onConfirm = viewModel::confirmPlainImport,
                onDismiss = viewModel::cancelPlainImport,
            )
        }

        val unlockedProtection = uiState.protection as? ProtectionState.Unlocked
        if (unlockedProtection?.needsPasswordSetup == true) {
            PasswordCreateDialog(
                title = stringResource(R.string.ui_anade_una_contrasena_de_respaldo),
                subtitle = stringResource(R.string.ui_legacy_dialog_subtitle),
                confirmLabel = stringResource(R.string.ui_guardar_contrasena),
                warning = stringResource(R.string.ui_legacy_dialog_warning),
                onConfirm = viewModel::setLegacyProtectionPassword,
                onDismiss = viewModel::lockNow,
            )
        }
    }
}

private fun launchConsentRequest(intentSender: IntentSender): IntentSenderRequest =
    IntentSenderRequest.Builder(intentSender).build()

@Composable
private fun FaroSnackbar(data: SnackbarData) {
    Snackbar(
        snackbarData = data,
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        actionColor = MaterialTheme.colorScheme.inversePrimary,
    )
}

@Composable
private fun FaroBottomDock(
    currentRoute: String,
    onSelect: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Transparent)
            .navigationBarsPadding()
            .padding(horizontal = 36.dp, vertical = 10.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape,
            color = scheme.surface,
            border = BorderStroke(1.dp, scheme.outlineVariant),
            shadowElevation = 10.dp,
        ) {
            Row(
                modifier = Modifier
                    .padding(6.dp)
                    .height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DockItem(
                    label = stringResource(R.string.nav_portfolio),
                    icon = Icons.Rounded.PieChart,
                    selected = currentRoute == "portfolio",
                    onClick = { onSelect("portfolio") },
                    modifier = Modifier.weight(1f),
                )
                DockItem(
                    label = stringResource(R.string.nav_settings),
                    icon = Icons.Rounded.Tune,
                    selected = currentRoute == "settings",
                    onClick = { onSelect("settings") },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DockItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxSize(),
        shape = CircleShape,
        color = if (selected) scheme.primary else Color.Transparent,
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(19.dp),
            )
            Box(modifier = Modifier.size(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

