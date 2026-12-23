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
import android.os.SystemClock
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
import com.faro.finanzas.data.RelockPolicy
import com.faro.finanzas.data.RelockTimeout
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
import kotlinx.coroutines.NonCancellable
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

fun MainViewModel.beginExternalFlow() {
    externalFlowDepth++
}

fun MainViewModel.endExternalFlow() {
    if (externalFlowDepth > 0) externalFlowDepth--
}

internal fun MainViewModel.cancelScheduledRelock() {
    scheduledLockJob?.cancel()
    scheduledLockJob = null
    backgroundedAtElapsedMs = 0L
}

/** Locks protected data when Faro goes to the background (except during external flows). */
fun MainViewModel.onAppBackground() {
    appInForeground = false
    if (externalFlowDepth > 0) return
    val timeout = settingsRepository.settings.value.relockTimeout
    if (timeout == RelockTimeout.IMMEDIATELY) {
        cancelScheduledRelock()
        if (_local.value.lockBusy || deferredLockDepth > 0) {
            backgroundPending = true
            return
        }
        lockNow()
        return
    }
    if (dataProtection.state.value !is ProtectionState.Unlocked) return
    scheduledLockJob?.cancel()
    backgroundPending = false
    backgroundedAtElapsedMs = SystemClock.elapsedRealtime()
    scheduledLockJob = viewModelScope.launch {
        delay(timeout.delayMs)
        scheduledLockJob = null
        backgroundedAtElapsedMs = 0L
        if (!appInForeground && externalFlowDepth == 0 &&
            dataProtection.state.value is ProtectionState.Unlocked
        ) {
            lockNow()
        }
    }
}

/** Locks on return if the configured background grace period has elapsed. */
internal fun MainViewModel.lockOnForegroundIfExpired(): Boolean {
    if (dataProtection.state.value !is ProtectionState.Unlocked) {
        cancelScheduledRelock()
        return false
    }
    val expired = RelockPolicy.shouldLockOnReturn(
        settingsRepository.settings.value.relockTimeout,
        backgroundedAtElapsedMs,
        SystemClock.elapsedRealtime(),
    )
    if (!expired) return false
    cancelScheduledRelock()
    lockNow()
    return true
}

fun MainViewModel.lockNow() {
    if (dataProtection.state.value !is ProtectionState.Unlocked) return
    cancelScheduledRelock()
    if (_local.value.lockBusy || deferredLockDepth > 0) {
        lockRequested = true
        return
    }
    backgroundPending = false
    lockRequested = false
    lockApp()
}

/** Locks once an in-flight protection operation finishes if Faro went to background meanwhile. */
private fun MainViewModel.settleBackgroundLock() {
    if (deferredLockDepth > 0 || _local.value.lockBusy) return
    val explicit = lockRequested
    val auto = backgroundPending && !appInForeground && externalFlowDepth == 0
    if (!explicit && !auto) {
        if (appInForeground) backgroundPending = false
        return
    }
    lockRequested = false
    backgroundPending = false
    if (dataProtection.state.value is ProtectionState.Unlocked) lockApp()
}

/** Runs a short local data operation without auto-lock interrupting it midway. */
internal suspend fun <T> MainViewModel.withDeferredLock(block: suspend () -> T): T {
    deferredLockDepth++
    try {
        return block()
    } finally {
        deferredLockDepth--
        settleBackgroundLock()
    }
}

private fun MainViewModel.lockApp() {
    if (dataProtection.state.value !is ProtectionState.Unlocked) return
    lockRequested = false
    backgroundPending = false
    cancelScheduledRelock()
    dataProtection.lock()
    scheduledRefreshJob?.cancel()
    scheduledRefreshJob = null
    refreshAllJob?.cancel()
    refreshAllJob = null
    refreshQueued = false
    pendingImportBytes = null
    pendingRestoreBytes = null
    pendingPlainPayload = null
    pendingImportUndo = null
    pendingBiometricUnlockCipher = null
    pendingBiometricSetupCipher = null
    clearMemoryJob?.cancel()
    clearMemoryJob = viewModelScope.launch(Dispatchers.IO) {
        portfolioRepository.clearMemory()
        quoteCache.clearMemory()
    }
    _local.value = LocalUiState(
        offline = !hasNetwork(),
        biometricAvailable = dataProtection.isBiometricAvailable(),
    )
}

fun MainViewModel.unlockWithPassword(password: String) {
    if (_local.value.lockBusy) return
    if (password.isEmpty()) {
        updateLocal { it.copy(lockError = str(R.string.vm_introduce_la_contrasena)) }
        return
    }
    updateLocal { it.copy(lockBusy = true, unlocking = true, lockError = null) }
    viewModelScope.launch {
        when (val result = dataProtection.unlockWithPassword(password)) {
            VaultResult.Success -> reloadAfterUnlock()
            is VaultResult.Failure -> {
                updateLocal { it.copy(lockBusy = false, unlocking = false, lockError = result.message) }
                settleBackgroundLock()
            }
        }
    }
}

fun MainViewModel.beginBiometricUnlock(): Cipher? {
    if (_local.value.lockBusy) return null
    val cipher = dataProtection.createBiometricUnlockCipher()
    if (cipher == null) {
        updateLocal {
            it.copy(lockError = str(R.string.vm_no_se_pudo_iniciar_el_desbloqueo_con))
        }
        return null
    }
    pendingBiometricUnlockCipher = cipher
    return cipher
}

fun MainViewModel.completeBiometricUnlock() {
    val cipher = pendingBiometricUnlockCipher ?: return
    pendingBiometricUnlockCipher = null
    updateLocal { it.copy(lockBusy = true, unlocking = true, lockError = null) }
    when (val result = dataProtection.finishBiometricUnlock(cipher)) {
        VaultResult.Success -> viewModelScope.launch { reloadAfterUnlock() }
        is VaultResult.Failure -> {
            updateLocal { it.copy(lockBusy = false, unlocking = false, lockError = result.message) }
        }
    }
}

fun MainViewModel.cancelBiometricUnlock() {
    pendingBiometricUnlockCipher = null
}

fun MainViewModel.onBiometricUnlockError(message: String? = null) {
    pendingBiometricUnlockCipher = null
    updateLocal {
        it.copy(
            lockBusy = false,
            unlocking = false,
            lockError = message?.takeIf { text -> text.isNotBlank() }
                ?: str(R.string.ui_biometric_failed),
        )
    }
}

private suspend fun MainViewModel.reloadAfterUnlock() {
    try {
        clearMemoryJob?.join()
        clearMemoryJob = null
        withContext(Dispatchers.IO) {
            portfolioRepository.reloadFromDisk()
            quoteCache.reloadFromDisk()
        }
        val migrated = withContext(Dispatchers.IO) {
            runCatching {
                portfolioRepository.rewriteForCurrentProtection()
                quoteCache.rewriteForCurrentProtection()
            }.isSuccess
        }
        if (!migrated) Log.e(MainViewModel.TAG, "No se pudieron cifrar todos los datos locales al desbloquear")
        updateLocal {
            it.copy(
                lockBusy = false,
                lockError = null,
                unlocking = false,
                biometricAvailable = dataProtection.isBiometricAvailable(),
            )
        }
        hydrateAssetsFromCache()
        refreshForegroundState()
        settleBackgroundLock()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(MainViewModel.TAG, "No se pudieron cargar los datos locales", e)
        lockApp()
        updateLocal {
            it.copy(
                lockBusy = false,
                unlocking = false,
                lockError = str(R.string.vm_no_se_pudieron_cargar_los_datos_locales),
            )
        }
        settleBackgroundLock()
    }
}

fun MainViewModel.enablePasswordProtection(password: String) {
    if (_local.value.lockBusy) return
    updateLocal { it.copy(lockBusy = true, lockError = null) }
    viewModelScope.launch {
        when (val result = dataProtection.enablePasswordProtection(password)) {
            VaultResult.Success -> finishEnablingProtection()
            is VaultResult.Failure -> {
                updateLocal { it.copy(lockBusy = false) }
                sendMessage(result.message)
                settleBackgroundLock()
            }
        }
    }
}

fun MainViewModel.beginBiometricSetup(): Cipher? {
    if (_local.value.lockBusy) return null
    val cipher = dataProtection.beginBiometricEnrollment()
    if (cipher == null) {
        sendMessage(dataProtection.biometricUnavailableMessage())
        return null
    }
    pendingBiometricSetupCipher = cipher
    return cipher
}

fun MainViewModel.completeBiometricSetup() {
    val cipher = pendingBiometricSetupCipher ?: return
    pendingBiometricSetupCipher = null
    when (val result = dataProtection.finishBiometricEnrollment(cipher)) {
        VaultResult.Success -> {
            updateLocal { it.copy(lockBusy = false, lockError = null) }
            sendMessage(str(R.string.vm_desbloqueo_con_huella_activado_la_contrasena_sigue))
            settleBackgroundLock()
        }
        is VaultResult.Failure -> sendMessage(result.message)
    }
}

fun MainViewModel.cancelBiometricSetup() {
    pendingBiometricSetupCipher = null
    dataProtection.cancelBiometricEnrollment()
}

fun MainViewModel.onBiometricSetupError(message: String? = null) {
    pendingBiometricSetupCipher = null
    dataProtection.cancelBiometricEnrollment()
    sendMessage(
        message?.takeIf { it.isNotBlank() }
            ?: str(R.string.vm_no_se_pudo_verificar_la_huella_la),
    )
}

fun MainViewModel.disableBiometricUnlock() {
    if (_local.value.lockBusy) return
    when (val result = dataProtection.disableBiometricUnlock()) {
        VaultResult.Success -> sendMessage(str(R.string.vm_desbloqueo_con_huella_desactivado))
        is VaultResult.Failure -> sendMessage(result.message)
    }
}

/** Adds the password fallback required by old fingerprint-only protection. */
fun MainViewModel.setLegacyProtectionPassword(password: String) {
    if (_local.value.lockBusy) return
    updateLocal { it.copy(lockBusy = true, lockError = null) }
    viewModelScope.launch {
        when (val result = dataProtection.setPasswordForLegacyProtection(password)) {
            VaultResult.Success -> {
                updateLocal { it.copy(lockBusy = false, lockError = null) }
                sendMessage(str(R.string.vm_contrasena_de_respaldo_anadida_ya_puedes_desbloquear))
            }
            is VaultResult.Failure -> {
                updateLocal { it.copy(lockBusy = false, lockError = result.message) }
                sendMessage(result.message)
            }
        }
        settleBackgroundLock()
    }
}

private fun MainViewModel.finishEnablingProtection() {
    viewModelScope.launch {
        updateLocal { it.copy(lockBusy = true) }
        val rewritten = withContext(Dispatchers.IO) {
            runCatching {
                portfolioRepository.rewriteForCurrentProtection()
                quoteCache.rewriteForCurrentProtection()
            }.isSuccess
        }
        updateLocal { it.copy(lockBusy = false) }
        sendMessage(
            if (rewritten) {
                str(R.string.vm_proteccion_activada_los_datos_locales_estan_cifrados)
            } else {
                str(R.string.vm_proteccion_activada_pero_no_se_pudieron_cifrar)
            },
        )
        settleBackgroundLock()
    }
}

fun MainViewModel.changeProtectionPassword(password: String) {
    if (_local.value.lockBusy) return
    viewModelScope.launch {
        updateLocal { it.copy(lockBusy = true) }
        val result = dataProtection.changePassword(password)
        updateLocal { it.copy(lockBusy = false) }
        sendMessage(
            when (result) {
                VaultResult.Success -> str(R.string.vm_contrasena_de_proteccion_actualizada)
                is VaultResult.Failure -> result.message
            },
        )
        settleBackgroundLock()
    }
}

fun MainViewModel.disableProtection() {
    if (_local.value.lockBusy) return
    viewModelScope.launch {
        updateLocal { it.copy(lockBusy = true) }
        if (dataProtection.beginProtectionRemoval() !is VaultResult.Success) {
            updateLocal { it.copy(lockBusy = false) }
            sendMessage(str(R.string.vm_no_se_pudo_desactivar_la_proteccion))
            settleBackgroundLock()
            return@launch
        }
        try {
            withContext(Dispatchers.IO) {
                portfolioRepository.rewritePlaintext()
                quoteCache.rewritePlaintext()
            }
            when (val result = dataProtection.finishProtectionRemoval()) {
                VaultResult.Success -> sendMessage(str(R.string.vm_proteccion_desactivada_los_datos_locales_se_guardan))
                is VaultResult.Failure -> {
                    dataProtection.abortProtectionRemoval()
                    restoreEncryptedFilesAfterFailedRemoval()
                    sendMessage(result.message)
                }
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                dataProtection.abortProtectionRemoval()
                restoreEncryptedFilesAfterFailedRemoval()
            }
            throw e
        } catch (e: Exception) {
            Log.e(MainViewModel.TAG, "No se pudo desactivar la protección", e)
            dataProtection.abortProtectionRemoval()
            restoreEncryptedFilesAfterFailedRemoval()
            sendMessage(str(R.string.vm_no_se_pudo_desactivar_la_proteccion_intentalo))
        } finally {
            updateLocal { it.copy(lockBusy = false) }
            settleBackgroundLock()
        }
    }
}

/**
 * If disabling protection fails after one file was already written in plaintext,
 * re-encrypt both files with the still-active data key before resuming normal use.
 */
private suspend fun MainViewModel.restoreEncryptedFilesAfterFailedRemoval() {
    withContext(Dispatchers.IO) {
        runCatching { portfolioRepository.rewriteForCurrentProtection() }
            .onFailure {
                Log.e(MainViewModel.TAG, "No se pudo volver a cifrar la cartera tras fallar la desactivación", it)
            }
        runCatching { quoteCache.rewriteForCurrentProtection() }
            .onFailure {
                Log.e(MainViewModel.TAG, "No se pudo volver a cifrar la caché tras fallar la desactivación", it)
            }
    }
}

