package com.faro.finanzas

import androidx.annotation.StringRes
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.faro.finanzas.backup.BackupCodec
import com.faro.finanzas.backup.BackupFiles
import com.faro.finanzas.backup.BackupFormatException
import com.faro.finanzas.backup.BackupPasswordRequiredException
import com.faro.finanzas.backup.BackupPayload
import com.faro.finanzas.backup.BackupWrongPasswordException
import com.faro.finanzas.data.AppSettings
import com.faro.finanzas.data.DriveStatus
import com.faro.finanzas.data.ProtectionState
import com.faro.finanzas.data.ThemeMode
import com.faro.finanzas.data.VaultResult
import com.faro.finanzas.domain.PortfolioMath
import com.faro.finanzas.domain.PortfolioOps
import com.faro.finanzas.drive.DriveAuthException
import com.faro.finanzas.drive.DriveAuthOutcome
import com.faro.finanzas.drive.DriveBackupScheduler
import com.faro.finanzas.drive.DriveSyncManager
import com.faro.finanzas.drive.DriveUnauthorizedException
import com.faro.finanzas.drive.DriveUploadOutcome
import com.faro.finanzas.drive.friendlyDriveError
import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.model.AssetDraft
import com.faro.finanzas.model.AssetIcons
import com.faro.finanzas.model.Purchase
import com.faro.finanzas.model.PurchaseDraft
import com.faro.finanzas.quotes.QuoteCache
import com.faro.finanzas.quotes.QuoteEligibility
import com.faro.finanzas.quotes.QuoteLookupResult
import com.faro.finanzas.quotes.QuoteNetworkException
import com.faro.finanzas.quotes.QuoteResult
import com.faro.finanzas.quotes.QuoteUpdate
import com.faro.finanzas.util.Currencies
import com.faro.finanzas.util.Formatters
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import javax.crypto.Cipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

fun MainViewModel.connectDrive() {
    val local = _local.value
    if (local.driveConnecting || local.driveBusyMessage != null || pendingAuthAction != null) return
    startDriveAuthorization(PendingAuthAction.CONNECT)
}

fun MainViewModel.backupToDriveNow() {
    val local = _local.value
    if (local.driveConnecting || local.driveBusyMessage != null || pendingAuthAction != null) return
    val settings = settingsRepository.settings.value
    if (!settings.driveConnected) {
        sendMessage(str(R.string.vm_conecta_google_drive_primero))
        return
    }
    if (settings.driveEncrypt && !settings.driveHasPassword) {
        sendMessage(str(R.string.vm_configura_la_contrasena_de_cifrado_para_las))
        return
    }
    startDriveAuthorization(PendingAuthAction.BACKUP)
}

fun MainViewModel.restoreFromDrive() {
    val local = _local.value
    if (local.driveConnecting || local.driveBusyMessage != null || pendingAuthAction != null) return
    if (!settingsRepository.settings.value.driveConnected) {
        sendMessage(str(R.string.vm_conecta_google_drive_primero))
        return
    }
    startDriveAuthorization(PendingAuthAction.RESTORE)
}

private fun MainViewModel.startDriveAuthorization(action: PendingAuthAction) {
    pendingAuthAction = action
    beginExternalFlow()
    updateLocal { current ->
        when (action) {
            PendingAuthAction.CONNECT -> current.copy(driveConnecting = true)
            PendingAuthAction.BACKUP -> current.copy(driveBusyMessage = str(R.string.vm_preparando_copia))
            PendingAuthAction.RESTORE -> current.copy(driveBusyMessage = str(R.string.vm_conectando_con_drive))
        }
    }
    viewModelScope.launch {
        try {
            when (val outcome = driveSyncManager.requestAuthorization()) {
                is DriveAuthOutcome.Consent -> {
                    // The consent Activity is about to open; pendingAuthAction stays set.
                    updateLocal { it.copy(driveConnecting = false, driveBusyMessage = null) }
                    _events.emit(UiEvent.LaunchDriveConsent(outcome.intentSender))
                }

                is DriveAuthOutcome.Token -> {
                    pendingAuthAction = null
                    endExternalFlow()
                    handleDriveToken(action, outcome.accessToken)
                }
            }
        } catch (e: CancellationException) {
            pendingAuthAction = null
            endExternalFlow()
            updateLocal { it.copy(driveConnecting = false, driveBusyMessage = null) }
            throw e
        } catch (e: Exception) {
            pendingAuthAction = null
            endExternalFlow()
            updateLocal { it.copy(driveConnecting = false, driveBusyMessage = null) }
            sendMessage(friendlyDriveError(e))
        }
    }
}

fun MainViewModel.onDriveConsentResult(resultCode: Int, data: Intent?) {
    endExternalFlow()
    val action = pendingAuthAction
    pendingAuthAction = null
    if (action == null) {
        updateLocal { it.copy(driveConnecting = false, driveBusyMessage = null) }
        return
    }
    if (resultCode != Activity.RESULT_OK) {
        updateLocal { it.copy(driveConnecting = false, driveBusyMessage = null) }
        sendMessage(str(R.string.vm_autorizacion_cancelada))
        return
    }
    if (data == null) {
        updateLocal { it.copy(driveConnecting = false, driveBusyMessage = null) }
        sendMessage(str(R.string.vm_no_se_pudo_completar_la_autorizacion_de))
        return
    }
    val result = try {
        driveSyncManager.resultFromIntent(data)
    } catch (e: Exception) {
        updateLocal { it.copy(driveConnecting = false, driveBusyMessage = null) }
        sendMessage(friendlyDriveError(e))
        return
    }
    val token = result.accessToken
    if (token.isNullOrBlank()) {
        updateLocal { it.copy(driveConnecting = false, driveBusyMessage = null) }
        sendMessage(str(R.string.vm_google_no_devolvio_acceso_a_google_drive))
        return
    }
    updateLocal { current ->
        when (action) {
            PendingAuthAction.CONNECT -> current.copy(driveConnecting = true, driveBusyMessage = null)
            PendingAuthAction.BACKUP -> current.copy(driveConnecting = false, driveBusyMessage = str(R.string.vm_preparando_copia))
            PendingAuthAction.RESTORE -> current.copy(driveConnecting = false, driveBusyMessage = str(R.string.vm_conectando_con_drive))
        }
    }
    handleDriveToken(action, token)
}

private fun MainViewModel.handleDriveToken(action: PendingAuthAction, token: String) {
    viewModelScope.launch {
        try {
            if (action == PendingAuthAction.CONNECT) {
                val email = runCatching { driveSyncManager.fetchEmail(token) }.getOrNull().orEmpty()
                settingsRepository.markDriveConnected(email)
                sendMessage(str(R.string.vm_google_drive_conectado))
            } else {
                val current = settingsRepository.settings.value
                if (!current.driveConnected || current.driveEmail.isBlank()) {
                    val email = runCatching { driveSyncManager.fetchEmail(token) }.getOrNull().orEmpty()
                    settingsRepository.markDriveConnected(email)
                } else if (current.driveLastStatus == DriveStatus.NEEDS_AUTH) {
                    settingsRepository.markDriveConnected(current.driveEmail)
                }
                when (action) {
                    PendingAuthAction.BACKUP -> performBackup(token)
                    PendingAuthAction.RESTORE -> performRestoreDownload(token)
                    PendingAuthAction.CONNECT -> Unit
                }
            }
        } finally {
            if (action == PendingAuthAction.CONNECT) {
                updateLocal { it.copy(driveConnecting = false) }
            }
        }
    }
}

private suspend fun MainViewModel.performBackup(token: String) {
    updateLocal { it.copy(driveBusyMessage = str(R.string.vm_guardando_copia_en_drive)) }
    try {
        when (val outcome = driveSyncManager.uploadBackup(token)) {
            is DriveUploadOutcome.Success -> {
                sendMessage(
                    if (outcome.encrypted) str(R.string.vm_copia_cifrada_guardada_en_google_drive)
                    else str(R.string.vm_copia_guardada_en_google_drive),
                )
            }

            DriveUploadOutcome.NeedsAuth -> {
                sendMessage(str(R.string.vm_el_acceso_a_google_drive_ha_caducado))
            }

            DriveUploadOutcome.MissingPassword -> {
                settingsRepository.setDriveHasPassword(false)
                sendMessage(str(R.string.vm_configura_de_nuevo_la_contrasena_de_cifrado))
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val message = when {
            e is IOException -> str(R.string.vm_no_se_pudo_guardar_la_copia_comprueba)
            e is DriveAuthException && !e.message.isNullOrBlank() -> e.message!!
            else -> str(R.string.vm_no_se_pudo_guardar_la_copia_en)
        }
        if (!dataProtection.isLocked) {
            settingsRepository.recordDriveBackupIssue(DriveStatus.ERROR, message)
            sendMessage(message)
        }
    } finally {
        if (!dataProtection.isLocked) {
            updateLocal { it.copy(driveBusyMessage = null) }
        }
    }
}

private suspend fun MainViewModel.performRestoreDownload(token: String) {
    updateLocal { it.copy(driveBusyMessage = str(R.string.vm_descargando_copia_de_drive)) }
    try {
        val downloaded = driveSyncManager.downloadLatest(token)
        if (downloaded == null) {
            sendMessage(str(R.string.vm_no_hay_ninguna_copia_en_google_drive))
            return
        }
        if (dataProtection.isLocked) return
        try {
            val payload = withContext(Dispatchers.Default) { BackupCodec.decode(downloaded.bytes, null) }
            if (dataProtection.isLocked) return
            pendingPlainPayload = payload
            updateLocal {
                it.copy(
                    importConfirm = ImportConfirmState(
                        visible = true,
                        assetCount = payload.assets.size,
                        fromDrive = true,
                    ),
                )
            }
        } catch (e: BackupPasswordRequiredException) {
            if (dataProtection.isLocked) {
                pendingRestoreBytes = null
                return
            }
            pendingRestoreBytes = downloaded.bytes
            updateLocal { it.copy(restoreDialog = RestoreDialogState(visible = true)) }
        } catch (e: BackupFormatException) {
            if (!dataProtection.isLocked) {
                sendMessage(e.message ?: str(R.string.vm_la_copia_de_drive_no_es_valida))
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: DriveUnauthorizedException) {
        if (!dataProtection.isLocked) {
            settingsRepository.recordDriveBackupIssue(
                DriveStatus.NEEDS_AUTH,
                str(R.string.vm_el_acceso_a_google_drive_ha_caducado),
            )
            sendMessage(str(R.string.vm_el_acceso_a_google_drive_ha_caducado))
        }
    } catch (e: Exception) {
        if (!dataProtection.isLocked) {
            sendMessage(friendlyDriveError(e))
        }
    } finally {
        if (!dataProtection.isLocked) {
            updateLocal { it.copy(driveBusyMessage = null) }
        }
    }
}

fun MainViewModel.confirmDriveRestore(password: String) {
    val local = _local.value
    if (!local.restoreDialog.visible || local.restoreDialog.busy) return
    val bytes = pendingRestoreBytes ?: return
    if (password.isEmpty()) {
        updateLocal { it.copy(restoreDialog = it.restoreDialog.copy(error = str(R.string.vm_introduce_la_contrasena))) }
        return
    }
    updateLocal { it.copy(restoreDialog = it.restoreDialog.copy(busy = true, error = null)) }
    viewModelScope.launch {
        try {
            val payload = withContext(Dispatchers.Default) { BackupCodec.decode(bytes, password) }
            if (dataProtection.isLocked) {
                pendingRestoreBytes = null
                return@launch
            }
            pendingRestoreBytes = null
            pendingPlainPayload = payload
            updateLocal {
                it.copy(
                    restoreDialog = RestoreDialogState(),
                    importConfirm = ImportConfirmState(
                        visible = true,
                        assetCount = payload.assets.size,
                        fromDrive = true,
                    ),
                )
            }
        } catch (e: BackupWrongPasswordException) {
            if (dataProtection.isLocked) {
                pendingRestoreBytes = null
                return@launch
            }
            updateLocal {
                it.copy(
                    restoreDialog = it.restoreDialog.copy(
                        busy = false,
                        error = str(R.string.vm_contrasena_incorrecta_intentalo_de_nuevo),
                    ),
                )
            }
        } catch (e: BackupFormatException) {
            pendingRestoreBytes = null
            if (dataProtection.isLocked) return@launch
            updateLocal { it.copy(restoreDialog = RestoreDialogState()) }
            sendMessage(e.message ?: str(R.string.vm_la_copia_de_drive_no_es_valida))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(MainViewModel.TAG, "No se pudo restaurar la copia de Drive", e)
            if (dataProtection.isLocked) {
                pendingRestoreBytes = null
                return@launch
            }
            updateLocal {
                it.copy(
                    restoreDialog = it.restoreDialog.copy(
                        busy = false,
                        error = str(R.string.vm_no_se_pudo_restaurar_la_copia),
                    ),
                )
            }
        }
    }
}

fun MainViewModel.cancelDriveRestorePassword() {
    pendingRestoreBytes = null
    updateLocal { it.copy(restoreDialog = RestoreDialogState()) }
}

fun MainViewModel.setDriveAutoBackup(enabled: Boolean) {
    val settings = settingsRepository.settings.value
    if (enabled) {
        if (!settings.driveConnected) {
            sendMessage(str(R.string.vm_conecta_google_drive_primero))
            return
        }
        if (settings.driveEncrypt && !settings.driveHasPassword) {
            sendMessage(str(R.string.vm_configura_la_contrasena_de_cifrado_para_las))
            return
        }
    }
    settingsRepository.setDriveAutoBackup(enabled)
    if (enabled) {
        DriveBackupScheduler.schedule(app)
        sendMessage(str(R.string.vm_copia_automatica_activada_se_actualizara_cada_dia))
        backupToDriveNow()
    } else {
        DriveBackupScheduler.cancel(app)
        sendMessage(str(R.string.vm_copia_automatica_desactivada))
    }
}

/** Turns encryption on with [password], stores it securely and refreshes the Drive copy right away. */
fun MainViewModel.enableDriveEncryption(password: String) {
    if (password.length < BackupCodec.MIN_PASSWORD_LENGTH) {
        sendMessage(str(R.string.vm_password_min_length, BackupCodec.MIN_PASSWORD_LENGTH))
        return
    }
    if (!secureStore.saveDrivePassword(password)) {
        sendMessage(str(R.string.vm_no_se_pudo_guardar_la_contrasena_de))
        return
    }
    settingsRepository.setDriveEncryption(enabled = true, hasPassword = true)
    sendMessage(str(R.string.vm_cifrado_activado))
    refreshDriveCopyAfterSecurityChange()
}

/** Replaces the stored backup password. Existing Drive copies are refreshed with the new one. */
fun MainViewModel.changeDrivePassword(password: String) {
    if (password.length < BackupCodec.MIN_PASSWORD_LENGTH) {
        sendMessage(str(R.string.vm_password_min_length, BackupCodec.MIN_PASSWORD_LENGTH))
        return
    }
    if (!secureStore.saveDrivePassword(password)) {
        sendMessage(str(R.string.vm_no_se_pudo_guardar_la_contrasena_de))
        return
    }
    settingsRepository.setDriveEncryption(enabled = true, hasPassword = true)
    sendMessage(str(R.string.vm_contrasena_actualizada))
    refreshDriveCopyAfterSecurityChange()
}

private fun MainViewModel.refreshDriveCopyAfterSecurityChange() {
    val local = _local.value
    if (local.driveConnecting || local.driveBusyMessage != null || pendingAuthAction != null) {
        sendMessage(str(R.string.vm_se_aplicara_en_la_proxima_copia_de))
        return
    }
    if (settingsRepository.settings.value.driveConnected) {
        startDriveAuthorization(PendingAuthAction.BACKUP)
    }
}

fun MainViewModel.disableDriveEncryption() {
    secureStore.clearDrivePassword()
    settingsRepository.setDriveEncryption(enabled = false, hasPassword = false)
    sendMessage(str(R.string.vm_cifrado_desactivado_las_proximas_copias_se_guardaran))
}

fun MainViewModel.disconnectDrive() {
    val local = _local.value
    if (local.driveConnecting || local.driveBusyMessage != null || pendingAuthAction != null) return
    DriveBackupScheduler.cancel(app)
    settingsRepository.clearDriveConnection()
    pendingRestoreBytes = null
    updateLocal { it.copy(restoreDialog = RestoreDialogState()) }
    sendMessage(str(R.string.vm_google_drive_desconectado))
}

