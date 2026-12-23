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

fun MainViewModel.exportToUri(uri: Uri, encrypt: Boolean, password: String?) {
    viewModelScope.launch {
        if (dataProtection.isLocked) {
            sendMessage(str(R.string.vm_desbloquea_faro_para_exportar_la_copia))
            return@launch
        }
        try {
            val settings = settingsRepository.settings.value
            val assets = portfolioRepository.assets.value
            val createdAt = System.currentTimeMillis()
            val bytes = withContext(Dispatchers.Default) {
                if (encrypt) {
                    val secret = password?.takeIf { it.isNotEmpty() }
                        ?: throw IllegalArgumentException(str(R.string.vm_falta_la_contrasena))
                    BackupCodec.encodeEncrypted(assets, settings.baseCurrency, secret, createdAt)
                } else {
                    BackupCodec.encodePlain(assets, settings.baseCurrency, createdAt)
                }
            }
            withContext(Dispatchers.IO) { BackupFiles.writeBytes(app, uri, bytes) }
            sendMessage(if (encrypt) str(R.string.vm_copia_cifrada_exportada) else str(R.string.vm_copia_exportada))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(MainViewModel.TAG, "No se pudo exportar la copia", e)
            sendMessage(str(R.string.vm_no_se_pudo_exportar_la_copia))
        }
    }
}

fun MainViewModel.prepareImport(uri: Uri) {
    viewModelScope.launch {
        if (dataProtection.isLocked) return@launch
        val bytes = try {
            withContext(Dispatchers.IO) { BackupFiles.readBytes(app, uri) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sendMessage(e.message ?: str(R.string.vm_no_se_pudo_leer_el_archivo))
            return@launch
        }
        if (dataProtection.isLocked) return@launch
        try {
            val payload = withContext(Dispatchers.Default) { BackupCodec.decode(bytes, null) }
            if (dataProtection.isLocked) return@launch
            pendingPlainPayload = payload
            updateLocal {
                it.copy(
                    importConfirm = ImportConfirmState(
                        visible = true,
                        assetCount = payload.assets.size,
                        fromDrive = false,
                    ),
                )
            }
        } catch (e: BackupPasswordRequiredException) {
            if (dataProtection.isLocked) {
                pendingImportBytes = null
                return@launch
            }
            pendingImportBytes = bytes
            updateLocal { it.copy(importDialog = ImportDialogState(visible = true)) }
        } catch (e: BackupFormatException) {
            if (dataProtection.isLocked) {
                pendingImportBytes = null
                return@launch
            }
            sendMessage(e.message ?: str(R.string.vm_el_archivo_no_es_una_copia_valida))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(MainViewModel.TAG, "No se pudo importar la copia", e)
            if (!dataProtection.isLocked) {
                sendMessage(str(R.string.vm_no_se_pudo_importar_la_copia))
            }
        }
    }
}

/** Applies a plain (unencrypted) backup after the person explicitly confirms the overwrite. */
fun MainViewModel.confirmPlainImport() {
    val payload = pendingPlainPayload
    pendingPlainPayload = null
    updateLocal { it.copy(importConfirm = ImportConfirmState()) }
    if (payload == null) return
    viewModelScope.launch {
        try {
            applyPayload(payload, allowUndo = true)
            sendMessage(
                text = importSuccessMessage(payload),
                actionLabel = str(R.string.vm_deshacer),
                onAction = ::undoLastImport,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(MainViewModel.TAG, "No se pudo aplicar la copia", e)
            if (!dataProtection.isLocked) {
                sendMessage(str(R.string.vm_no_se_pudo_importar_la_copia))
            }
        }
    }
}

fun MainViewModel.cancelPlainImport() {
    pendingPlainPayload = null
    updateLocal { it.copy(importConfirm = ImportConfirmState()) }
}

fun MainViewModel.confirmImportPassword(password: String) {
    val local = _local.value
    if (!local.importDialog.visible || local.importDialog.busy) return
    val bytes = pendingImportBytes ?: return
    if (password.isEmpty()) {
        updateLocal { it.copy(importDialog = it.importDialog.copy(error = str(R.string.vm_introduce_la_contrasena))) }
        return
    }
    updateLocal { it.copy(importDialog = it.importDialog.copy(busy = true, error = null)) }
    viewModelScope.launch {
        try {
            val payload = withContext(Dispatchers.Default) { BackupCodec.decode(bytes, password) }
            if (dataProtection.isLocked) {
                pendingImportBytes = null
                return@launch
            }
            pendingImportBytes = null
            pendingPlainPayload = payload
            updateLocal {
                it.copy(
                    importDialog = ImportDialogState(),
                    importConfirm = ImportConfirmState(
                        visible = true,
                        assetCount = payload.assets.size,
                        fromDrive = false,
                    ),
                )
            }
        } catch (e: BackupWrongPasswordException) {
            if (dataProtection.isLocked) {
                pendingImportBytes = null
                return@launch
            }
            updateLocal {
                it.copy(
                    importDialog = it.importDialog.copy(
                        busy = false,
                        error = str(R.string.vm_contrasena_incorrecta_intentalo_de_nuevo),
                    ),
                )
            }
        } catch (e: BackupFormatException) {
            pendingImportBytes = null
            if (dataProtection.isLocked) return@launch
            updateLocal { it.copy(importDialog = ImportDialogState()) }
            sendMessage(e.message ?: str(R.string.vm_la_copia_no_es_valida))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(MainViewModel.TAG, "No se pudo descifrar la copia", e)
            if (dataProtection.isLocked) {
                pendingImportBytes = null
                return@launch
            }
            updateLocal {
                it.copy(
                    importDialog = it.importDialog.copy(
                        busy = false,
                        error = str(R.string.vm_no_se_pudo_importar_la_copia),
                    ),
                )
            }
        }
    }
}

fun MainViewModel.cancelImportPassword() {
    pendingImportBytes = null
    updateLocal { it.copy(importDialog = ImportDialogState()) }
}

private suspend fun MainViewModel.applyPayload(payload: BackupPayload, allowUndo: Boolean = false) {
    withDeferredLock {
        if (dataProtection.isLocked) throw IllegalStateException(str(R.string.vm_la_app_esta_bloqueada))
        val previous = if (allowUndo) {
            ImportUndoSnapshot(
                assets = portfolioRepository.assets.value,
                baseCurrency = settingsRepository.settings.value.baseCurrency,
            )
        } else {
            null
        }
        val cachedAssets = QuoteCache.mergeAssets(
            payload.assets,
            payload.baseCurrency,
            quoteCache.quotes.value,
        )
        portfolioRepository.replaceAll(cachedAssets)
        settingsRepository.setBaseCurrency(payload.baseCurrency)
        if (!dataProtection.isLocked) {
            if (allowUndo) pendingImportUndo = previous
            updateLocal { it.copy(quoteErrors = emptyMap()) }
        }
    }
    if (!dataProtection.isLocked) refreshForegroundState()
}

/** Restores the portfolio that was replaced by the last import while the app stays unlocked. */
fun MainViewModel.undoLastImport() {
    val snapshot = pendingImportUndo ?: return
    pendingImportUndo = null
    if (dataProtection.isLocked) return
    viewModelScope.launch {
        try {
            withDeferredLock {
                if (dataProtection.isLocked) return@withDeferredLock
                portfolioRepository.replaceAll(snapshot.assets)
                settingsRepository.setBaseCurrency(snapshot.baseCurrency)
                updateLocal { it.copy(quoteErrors = emptyMap()) }
            }
            if (dataProtection.isLocked) return@launch
            refreshForegroundState()
            sendMessage(str(R.string.vm_importacion_deshecha_tu_cartera_anterior_esta_restaurada))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(MainViewModel.TAG, "No se pudo deshacer la importación", e)
            if (!dataProtection.isLocked) {
                sendMessage(str(R.string.vm_no_se_pudo_deshacer_la_importacion))
            }
        }
    }
}

private fun MainViewModel.importSuccessMessage(payload: BackupPayload): String {
    val count = payload.assets.size
    return if (count == 1) str(R.string.vm_copia_importada_1_activo) else str(R.string.vm_imported_assets_count, count)
}

// ------------------------------------------------------------ Google Drive

