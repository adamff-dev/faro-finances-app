package com.faro.finanzas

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
import com.faro.finanzas.quotes.QuoteNetworkException
import com.faro.finanzas.quotes.QuoteResult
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

data class ImportDialogState(
    val visible: Boolean = false,
    val error: String? = null,
    val busy: Boolean = false,
)

data class RestoreDialogState(
    val visible: Boolean = false,
    val error: String? = null,
    val busy: Boolean = false,
)

data class ImportConfirmState(
    val visible: Boolean = false,
    val assetCount: Int = 0,
    val fromDrive: Boolean = false,
)

data class AppUiState(
    val assets: List<Asset> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val protection: ProtectionState = ProtectionState.Unprotected,
    val lockBusy: Boolean = false,
    val lockError: String? = null,
    val unlocking: Boolean = false,
    val biometricAvailable: Boolean = false,
    val driveConnecting: Boolean = false,
    val driveBusyMessage: String? = null,
    val importDialog: ImportDialogState = ImportDialogState(),
    val restoreDialog: RestoreDialogState = RestoreDialogState(),
    val importConfirm: ImportConfirmState = ImportConfirmState(),
    val quotesRefreshing: Boolean = false,
    val refreshingAssetIds: Set<String> = emptySet(),
    val quoteErrors: Map<String, String> = emptyMap(),
    val offline: Boolean = false,
)

sealed interface UiEvent {
    data class Message(val text: String) : UiEvent
    data class LaunchDriveConsent(val intentSender: IntentSender) : UiEvent
}

private data class LocalUiState(
    val lockBusy: Boolean = false,
    val lockError: String? = null,
    val unlocking: Boolean = false,
    val biometricAvailable: Boolean = false,
    val driveConnecting: Boolean = false,
    val driveBusyMessage: String? = null,
    val importDialog: ImportDialogState = ImportDialogState(),
    val restoreDialog: RestoreDialogState = RestoreDialogState(),
    val importConfirm: ImportConfirmState = ImportConfirmState(),
    val quotesRefreshing: Boolean = false,
    val refreshingAssetIds: Set<String> = emptySet(),
    val quoteErrors: Map<String, String> = emptyMap(),
    val offline: Boolean = false,
)

private sealed interface QuoteFetchOutcome {
    data object Success : QuoteFetchOutcome
    data object Skipped : QuoteFetchOutcome
    data class Failure(val message: String) : QuoteFetchOutcome
    data class NetworkFailure(val message: String) : QuoteFetchOutcome
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application = application
    private val container = (application as FaroApp).container
    private val portfolioRepository = container.portfolioRepository
    private val settingsRepository = container.settingsRepository
    private val secureStore = container.secureStore
    private val dataProtection = container.dataProtection
    private val driveSyncManager = container.driveSyncManager
    private val quoteCache = container.quoteCache
    private val quoteService = container.quoteService
    private val connectivityManager =
        app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private fun hasNetwork(): Boolean {
        val manager = connectivityManager ?: return true
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private val _local = MutableStateFlow(
        LocalUiState(
            offline = !hasNetwork(),
            biometricAvailable = dataProtection.isBiometricAvailable(),
        ),
    )
    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 12)
    val events = _events.asSharedFlow()

    val uiState: StateFlow<AppUiState> = combine(
        dataProtection.state,
        portfolioRepository.assets,
        settingsRepository.settings,
        quoteCache.quotes,
        _local,
    ) { protection, assets, settings, cachedQuotes, local ->
        val locked = protection is ProtectionState.Locked
        AppUiState(
            assets = if (locked) {
                emptyList()
            } else {
                QuoteCache.mergeAssets(assets, settings.baseCurrency, cachedQuotes)
            },
            settings = settings,
            protection = protection,
            lockBusy = local.lockBusy,
            lockError = local.lockError,
            unlocking = local.unlocking,
            biometricAvailable = local.biometricAvailable,
            driveConnecting = local.driveConnecting,
            driveBusyMessage = local.driveBusyMessage,
            importDialog = local.importDialog,
            restoreDialog = local.restoreDialog,
            importConfirm = local.importConfirm,
            quotesRefreshing = local.quotesRefreshing,
            refreshingAssetIds = local.refreshingAssetIds,
            quoteErrors = local.quoteErrors,
            offline = local.offline,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppUiState(
            assets = if (dataProtection.state.value is ProtectionState.Locked) {
                emptyList()
            } else {
                QuoteCache.mergeAssets(
                    portfolioRepository.assets.value,
                    settingsRepository.settings.value.baseCurrency,
                    quoteCache.quotes.value,
                )
            },
            settings = settingsRepository.settings.value,
            protection = dataProtection.state.value,
            biometricAvailable = _local.value.biometricAvailable,
            offline = _local.value.offline,
        ),
    )

    private enum class PendingAuthAction { CONNECT, BACKUP, RESTORE }

    private var pendingAuthAction: PendingAuthAction? = null
    private var pendingImportBytes: ByteArray? = null
    private var pendingRestoreBytes: ByteArray? = null
    private var pendingPlainPayload: BackupPayload? = null
    private var refreshQueued = false
    private var currencyChangeInFlight = false
    private var scheduledRefreshJob: Job? = null
    private var refreshAllJob: Job? = null
    private var deferredLockDepth = 0
    private var externalFlowDepth = 0
    private var pendingBiometricUnlockCipher: Cipher? = null
    private var pendingBiometricSetupCipher: Cipher? = null
    private var clearMemoryJob: Job? = null
    private var appInForeground = false
    private var backgroundPending = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handleNetworkChange(online = true)
        }

        override fun onLost(network: Network) {
            handleNetworkChange(online = hasNetwork())
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            handleNetworkChange(online = hasNetwork())
        }
    }

    init {
        runCatching { connectivityManager?.registerDefaultNetworkCallback(networkCallback) }
        if (!dataProtection.isLocked) hydrateAssetsFromCache()
    }

    private fun hydrateAssetsFromCache() {
        val merged = QuoteCache.mergeAssets(
            portfolioRepository.assets.value,
            settingsRepository.settings.value.baseCurrency,
            quoteCache.quotes.value,
        )
        if (merged == portfolioRepository.assets.value) return
        viewModelScope.launch {
            try {
                portfolioRepository.transformAll { current ->
                    QuoteCache.mergeAssets(
                        current,
                        settingsRepository.settings.value.baseCurrency,
                        quoteCache.quotes.value,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo aplicar la caché de cotizaciones", e)
            }
        }
    }

    private fun handleNetworkChange(online: Boolean) {
        if (dataProtection.isLocked) return
        val wasOffline = _local.value.offline
        if (!online) {
            if (!wasOffline) updateLocal { it.copy(offline = true) }
            scheduledRefreshJob?.cancel()
            return
        }
        if (!wasOffline) return
        updateLocal { it.copy(offline = false) }
        if (settingsRepository.settings.value.autoPriceUpdates &&
            portfolioRepository.assets.value.any { QuoteEligibility.supportsOnlineQuotes(it.category) }
        ) {
            scheduleAutoRefresh(force = true)
        }
    }

    private fun scheduleAutoRefresh(force: Boolean = false) {
        scheduledRefreshJob?.cancel()
        scheduledRefreshJob = viewModelScope.launch {
            delay(FOREGROUND_REFRESH_DELAY_MS)
            if (!hasNetwork()) {
                updateLocal { it.copy(offline = true) }
                return@launch
            }
            if (!settingsRepository.settings.value.autoPriceUpdates) return@launch
            val nowMs = System.currentTimeMillis()
            val stale = portfolioRepository.assets.value.any { asset ->
                QuoteEligibility.needsRefresh(asset, nowMs, AUTO_REFRESH_INTERVAL_MS)
            }
            if (force || stale) refreshAllPrices(showMessage = false)
        }
    }

    private fun updateLocal(transform: (LocalUiState) -> LocalUiState) {
        _local.update(transform)
    }

    override fun onCleared() {
        scheduledRefreshJob?.cancel()
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
        if (dataProtection.state.value is ProtectionState.Locked) {
            portfolioRepository.clearMemoryNow()
            quoteCache.clearMemoryNow()
        }
        super.onCleared()
    }

    private fun sendMessage(text: String) {
        _events.tryEmit(UiEvent.Message(text))
    }

    private fun launchDataOperation(failureMessage: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, failureMessage, e)
                sendMessage(failureMessage)
            }
        }
    }

    // ---------------------------------------------------------------- Settings

    fun setThemeMode(mode: ThemeMode) {
        settingsRepository.setThemeMode(mode)
    }

    fun setBaseCurrency(code: String) {
        if (code !in Currencies.codes) return
        val previous = settingsRepository.settings.value.baseCurrency
        if (previous == code || currencyChangeInFlight) return
        if (portfolioRepository.assets.value.isEmpty()) {
            settingsRepository.setBaseCurrency(code)
            return
        }
        currencyChangeInFlight = true
        viewModelScope.launch {
            try {
                val rate = quoteService.exchangeRate(previous, code)
                if (settingsRepository.settings.value.baseCurrency != previous) return@launch
                if (dataProtection.isLocked) return@launch
                val applied = withDeferredLock {
                    if (dataProtection.isLocked) return@withDeferredLock false
                    portfolioRepository.transformAll { assets ->
                        PortfolioMath.convertCurrency(assets, rate)
                    }
                    settingsRepository.setBaseCurrency(code)
                    true
                }
                if (!applied) return@launch
                sendMessage("Moneda principal: ${Currencies.label(code)}. Importes convertidos.")
                // Online prices are stored in the base currency, so they must be refreshed
                // after any currency change even when automatic updates are disabled.
                refreshAllPrices(showMessage = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sendMessage(
                    "No se pudo cambiar la moneda: " +
                        (e.message ?: "comprueba tu conexión a internet."),
                )
            } finally {
                currencyChangeInFlight = false
            }
        }
    }

    fun setAutoPriceUpdates(enabled: Boolean) {
        settingsRepository.setAutoPriceUpdates(enabled)
        if (enabled) {
            sendMessage("Actualización automática de precios activada.")
            refreshAllPrices(showMessage = false)
        } else {
            sendMessage("Actualización automática de precios desactivada.")
        }
    }

    // ------------------------------------------------------ Protección local

    /** Marks that an external system screen (SAF picker, Google consent...) is open. */
    fun beginExternalFlow() {
        externalFlowDepth++
    }

    fun endExternalFlow() {
        if (externalFlowDepth > 0) externalFlowDepth--
    }

    /** Locks protected data when Faro goes to the background (except during external flows). */
    fun onAppBackground() {
        appInForeground = false
        if (externalFlowDepth > 0) return
        if (_local.value.lockBusy || deferredLockDepth > 0) {
            backgroundPending = true
            return
        }
        lockNow()
    }

    fun lockNow() {
        if (_local.value.lockBusy) return
        backgroundPending = false
        if (dataProtection.state.value is ProtectionState.Unlocked) lockApp()
    }

    /** Locks once an in-flight protection operation finishes if Faro went to background meanwhile. */
    private fun settleBackgroundLock() {
        if (deferredLockDepth > 0) return
        if (!backgroundPending || appInForeground || externalFlowDepth > 0) {
            if (appInForeground) backgroundPending = false
            return
        }
        if (_local.value.lockBusy) return
        backgroundPending = false
        if (dataProtection.state.value is ProtectionState.Unlocked) lockApp()
    }

    /** Runs a short local data operation without auto-lock interrupting it midway. */
    private suspend fun <T> withDeferredLock(block: suspend () -> T): T {
        deferredLockDepth++
        try {
            return block()
        } finally {
            deferredLockDepth--
            settleBackgroundLock()
        }
    }

    private fun lockApp() {
        if (dataProtection.state.value !is ProtectionState.Unlocked) return
        dataProtection.lock()
        scheduledRefreshJob?.cancel()
        scheduledRefreshJob = null
        refreshAllJob?.cancel()
        refreshAllJob = null
        refreshQueued = false
        pendingImportBytes = null
        pendingRestoreBytes = null
        pendingPlainPayload = null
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

    fun unlockWithPassword(password: String) {
        if (_local.value.lockBusy) return
        if (password.isEmpty()) {
            updateLocal { it.copy(lockError = "Introduce la contraseña.") }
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

    fun beginBiometricUnlock(): Cipher? {
        if (_local.value.lockBusy) return null
        val cipher = dataProtection.createBiometricUnlockCipher()
        if (cipher == null) {
            updateLocal {
                it.copy(lockError = "No se pudo iniciar el desbloqueo con huella. Inténtalo de nuevo.")
            }
            return null
        }
        pendingBiometricUnlockCipher = cipher
        return cipher
    }

    fun completeBiometricUnlock() {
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

    fun cancelBiometricUnlock() {
        pendingBiometricUnlockCipher = null
    }

    fun onBiometricUnlockError(message: String? = null) {
        pendingBiometricUnlockCipher = null
        updateLocal {
            it.copy(
                lockBusy = false,
                unlocking = false,
                lockError = message?.takeIf { text -> text.isNotBlank() }
                    ?: "No se pudo verificar la huella. Inténtalo de nuevo.",
            )
        }
    }

    private suspend fun reloadAfterUnlock() {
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
            if (!migrated) Log.e(TAG, "No se pudieron cifrar todos los datos locales al desbloquear")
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
            Log.e(TAG, "No se pudieron cargar los datos locales", e)
            dataProtection.lock()
            portfolioRepository.clearMemoryNow()
            quoteCache.clearMemoryNow()
            updateLocal {
                it.copy(
                    lockBusy = false,
                    unlocking = false,
                    lockError = "No se pudieron cargar los datos locales.",
                )
            }
            settleBackgroundLock()
        }
    }

    fun enablePasswordProtection(password: String) {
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

    fun beginBiometricSetup(): Cipher? {
        if (_local.value.lockBusy) return null
        val cipher = dataProtection.beginBiometricEnrollment()
        if (cipher == null) {
            sendMessage(dataProtection.biometricUnavailableMessage())
            return null
        }
        pendingBiometricSetupCipher = cipher
        return cipher
    }

    fun completeBiometricSetup() {
        val cipher = pendingBiometricSetupCipher ?: return
        pendingBiometricSetupCipher = null
        when (val result = dataProtection.finishBiometricEnrollment(cipher)) {
            VaultResult.Success -> finishEnablingProtection()
            is VaultResult.Failure -> sendMessage(result.message)
        }
    }

    fun cancelBiometricSetup() {
        pendingBiometricSetupCipher = null
        dataProtection.cancelBiometricEnrollment()
    }

    fun onBiometricSetupError(message: String? = null) {
        pendingBiometricSetupCipher = null
        dataProtection.cancelBiometricEnrollment()
        sendMessage(
            message?.takeIf { it.isNotBlank() }
                ?: "No se pudo verificar la huella. La protección sigue desactivada.",
        )
    }

    private fun finishEnablingProtection() {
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
                    "Protección activada: los datos locales están cifrados."
                } else {
                    "Protección activada, pero no se pudieron cifrar todos los datos. Vuelve a intentarlo."
                },
            )
            settleBackgroundLock()
        }
    }

    fun changeProtectionPassword(password: String) {
        if (_local.value.lockBusy) return
        viewModelScope.launch {
            updateLocal { it.copy(lockBusy = true) }
            val result = dataProtection.changePassword(password)
            updateLocal { it.copy(lockBusy = false) }
            sendMessage(
                when (result) {
                    VaultResult.Success -> "Contraseña de protección actualizada."
                    is VaultResult.Failure -> result.message
                },
            )
            settleBackgroundLock()
        }
    }

    fun disableProtection() {
        if (_local.value.lockBusy) return
        viewModelScope.launch {
            updateLocal { it.copy(lockBusy = true) }
            if (dataProtection.beginProtectionRemoval() !is VaultResult.Success) {
                updateLocal { it.copy(lockBusy = false) }
                sendMessage("No se pudo desactivar la protección.")
                return@launch
            }
            try {
                withContext(Dispatchers.IO) {
                    portfolioRepository.rewritePlaintext()
                    quoteCache.rewritePlaintext()
                }
                when (val result = dataProtection.finishProtectionRemoval()) {
                    VaultResult.Success -> sendMessage("Protección desactivada. Los datos locales se guardan sin cifrar.")
                    is VaultResult.Failure -> {
                        dataProtection.abortProtectionRemoval()
                        sendMessage(result.message)
                    }
                }
            } catch (e: CancellationException) {
                dataProtection.abortProtectionRemoval()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo desactivar la protección", e)
                dataProtection.abortProtectionRemoval()
                sendMessage("No se pudo desactivar la protección. Inténtalo de nuevo.")
            } finally {
                updateLocal { it.copy(lockBusy = false) }
                settleBackgroundLock()
            }
        }
    }

    // -------------------------------------------------------- Online quotes

    /**
     * Called when the app comes to the foreground. Cached values are already on
     * screen; if automatic updates are enabled and the cache is stale, a refresh
     * starts in the background after a short delay so the cached view is instant.
     */
    fun onAppForeground() {
        appInForeground = true
        backgroundPending = false
        // An external picker/consent that returns to the foreground without delivering a
        // result must not keep auto-lock disabled forever.
        externalFlowDepth = 0
        refreshForegroundState()
    }

    private fun refreshForegroundState() {
        val biometricAvailable = dataProtection.isBiometricAvailable()
        if (_local.value.biometricAvailable != biometricAvailable) {
            updateLocal { it.copy(biometricAvailable = biometricAvailable) }
        }
        if (dataProtection.isLocked) return
        val online = hasNetwork()
        if (_local.value.offline != !online) {
            updateLocal { it.copy(offline = !online) }
        }
        if (!online) {
            scheduledRefreshJob?.cancel()
            return
        }
        if (!settingsRepository.settings.value.autoPriceUpdates) return
        if (_local.value.quotesRefreshing) return
        val nowMs = System.currentTimeMillis()
        val stale = portfolioRepository.assets.value.any { asset ->
            QuoteEligibility.needsRefresh(asset, nowMs, AUTO_REFRESH_INTERVAL_MS)
        }
        if (stale) scheduleAutoRefresh()
    }

    suspend fun lookupPrice(
        category: AssetCategory,
        name: String,
        symbol: String,
        isin: String,
    ): QuoteResult = quoteService.fetchDraftQuote(
        category = category,
        name = name,
        symbol = symbol,
        isin = isin,
        baseCurrency = settingsRepository.settings.value.baseCurrency,
        allowCacheFallback = true,
    )

    fun refreshAllPrices(showMessage: Boolean = true) {
        if (dataProtection.isLocked) return
        if (_local.value.quotesRefreshing) {
            refreshQueued = true
            return
        }
        if (!hasNetwork()) {
            updateLocal { if (it.offline) it else it.copy(offline = true) }
            if (showMessage) sendMessage("Sin conexión. Se muestran los últimos precios guardados.")
            return
        }
        val onlineAssets = portfolioRepository.assets.value.filter {
            QuoteEligibility.supportsOnlineQuotes(it.category)
        }
        val fetchable = onlineAssets.filter { QuoteEligibility.canUpdateOnline(it) }
        if (onlineAssets.isEmpty()) {
            if (showMessage) sendMessage("No hay activos con cotización online.")
            return
        }
        if (fetchable.isEmpty()) {
            if (showMessage) sendMessage("Añade un ISIN o ticker a tus activos para actualizar precios online.")
            return
        }
        val missingIdentifiers = onlineAssets.size - fetchable.size
        val ids = fetchable.map { it.id }.toSet()
        updateLocal { current ->
            current.copy(
                offline = false,
                quotesRefreshing = true,
                refreshingAssetIds = current.refreshingAssetIds + ids,
                quoteErrors = current.quoteErrors - ids,
            )
        }
        refreshAllJob = viewModelScope.launch {
            var success = 0
            var failures = 0
            var networkFailures = 0
            var firstError: String? = null
            try {
                val baseCurrency = settingsRepository.settings.value.baseCurrency
                val gate = Semaphore(4)
                val outcomes = coroutineScope {
                    fetchable.map { candidate ->
                        async {
                            gate.withPermit {
                                val current = portfolioRepository.assets.value
                                    .firstOrNull { it.id == candidate.id }
                                    ?: return@withPermit QuoteFetchOutcome.Skipped
                                if (!QuoteEligibility.canUpdateOnline(current)) {
                                    return@withPermit QuoteFetchOutcome.Skipped
                                }
                                try {
                                    val quote = quoteService.fetchAssetQuote(current, baseCurrency)
                                    portfolioRepository.mutateAsset(current.id) { latest ->
                                        if (latest.category == current.category &&
                                            latest.symbol == current.symbol &&
                                            latest.isin == current.isin
                                        ) {
                                            latest.copy(
                                                currentPrice = quote.price,
                                                priceUpdatedAt = quote.fetchedAt,
                                                priceSource = quote.source,
                                            )
                                        } else {
                                            latest
                                        }
                                    }
                                    updateLocal {
                                        it.copy(
                                            quoteErrors = it.quoteErrors - current.id,
                                            refreshingAssetIds = it.refreshingAssetIds - current.id,
                                        )
                                    }
                                    QuoteFetchOutcome.Success
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: QuoteNetworkException) {
                                    updateLocal {
                                        it.copy(
                                            refreshingAssetIds = it.refreshingAssetIds - current.id,
                                        )
                                    }
                                    QuoteFetchOutcome.NetworkFailure(
                                        e.message ?: "Sin conexión con el proveedor.",
                                    )
                                } catch (e: Exception) {
                                    val message = e.message ?: "No se pudo actualizar el precio."
                                    updateLocal {
                                        it.copy(
                                            quoteErrors = it.quoteErrors + (current.id to message),
                                            refreshingAssetIds = it.refreshingAssetIds - current.id,
                                        )
                                    }
                                    QuoteFetchOutcome.Failure(message)
                                }
                            }
                        }
                    }.awaitAll()
                }
                success = outcomes.count { it is QuoteFetchOutcome.Success }
                val failureMessages = outcomes.filterIsInstance<QuoteFetchOutcome.Failure>()
                val networkMessages = outcomes.filterIsInstance<QuoteFetchOutcome.NetworkFailure>()
                failures = failureMessages.size
                networkFailures = networkMessages.size
                firstError = failureMessages.firstOrNull()?.message ?: networkMessages.firstOrNull()?.message
                val offlineNow = when {
                    success > 0 -> false
                    networkFailures > 0 && failures == 0 -> true
                    else -> !hasNetwork()
                }
                updateLocal { it.copy(offline = offlineNow) }
            } finally {
                refreshAllJob = null
                if (!dataProtection.isLocked) {
                    updateLocal {
                        it.copy(
                            quotesRefreshing = false,
                            refreshingAssetIds = it.refreshingAssetIds - ids,
                        )
                    }
                }
            }
            if (showMessage) {
                val missingPart = if (missingIdentifiers > 0) {
                    " $missingIdentifiers sin ISIN o ticker."
                } else {
                    ""
                }
                when {
                    success > 0 && failures == 0 && networkFailures == 0 -> {
                        val label = if (success == 1) "1 precio actualizado." else "$success precios actualizados."
                        sendMessage(label + missingPart)
                    }

                    success > 0 && failures == 0 -> {
                        sendMessage("$success actualizados; $networkFailures sin conexión." + missingPart)
                    }

                    success == 0 && failures == 0 && networkFailures > 0 -> {
                        sendMessage("Sin conexión. Se muestran los últimos precios guardados.")
                    }

                    success == 0 -> sendMessage(firstError ?: "No se pudieron actualizar los precios.")
                    else -> sendMessage(
                        "$success actualizados; ${failures + networkFailures} sin actualizar." + missingPart,
                    )
                }
            }
            if (refreshQueued) {
                refreshQueued = false
                refreshAllPrices(showMessage = false)
            }
        }
    }

    fun refreshAssetQuote(assetId: String) {
        refreshAssetQuote(assetId, announce = true)
    }

    private fun refreshAssetQuote(assetId: String, announce: Boolean) {
        if (dataProtection.isLocked) return
        val local = _local.value
        if (assetId in local.refreshingAssetIds) return
        val asset = portfolioRepository.assets.value.firstOrNull { it.id == assetId } ?: return
        if (!QuoteEligibility.supportsOnlineQuotes(asset.category)) {
            if (announce) sendMessage("Este activo no tiene cotización online.")
            return
        }
        if (!QuoteEligibility.canUpdateOnline(asset)) {
            if (announce) sendMessage(QuoteEligibility.missingIdentifierMessage(asset.category))
            return
        }
        if (!hasNetwork()) {
            updateLocal { if (it.offline) it else it.copy(offline = true) }
            if (announce) sendMessage("Sin conexión. Se muestra el último precio guardado.")
            return
        }
        updateLocal {
            it.copy(
                offline = false,
                refreshingAssetIds = it.refreshingAssetIds + assetId,
                quoteErrors = it.quoteErrors - assetId,
            )
        }
        viewModelScope.launch {
            try {
                val baseCurrency = settingsRepository.settings.value.baseCurrency
                val quote = quoteService.fetchAssetQuote(asset, baseCurrency)
                val updated = portfolioRepository.mutateAsset(assetId) { current ->
                    if (current.category == asset.category &&
                        current.symbol == asset.symbol &&
                        current.isin == asset.isin
                    ) {
                        current.copy(
                            currentPrice = quote.price,
                            priceUpdatedAt = quote.fetchedAt,
                            priceSource = quote.source,
                        )
                    } else {
                        current
                    }
                }
                if (updated != null) {
                    updateLocal { it.copy(offline = false, quoteErrors = it.quoteErrors - assetId) }
                    if (announce) {
                        sendMessage(
                            "Precio actualizado: ${Formatters.price(quote.price, baseCurrency)} · ${quote.source}",
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: QuoteNetworkException) {
                updateLocal { it.copy(offline = true) }
                if (announce) sendMessage("Sin conexión. Se muestra el último precio guardado.")
            } catch (e: Exception) {
                val message = e.message ?: "No se pudo actualizar el precio."
                updateLocal { it.copy(quoteErrors = it.quoteErrors + (assetId to message)) }
                if (announce) sendMessage(message)
            } finally {
                updateLocal { it.copy(refreshingAssetIds = it.refreshingAssetIds - assetId) }
            }
        }
    }

    // ------------------------------------------------------------------ Assets

    fun createAsset(draft: AssetDraft) {
        viewModelScope.launch {
            try {
                val first = draft.initialPurchase ?: throw IllegalArgumentException("Falta la compra inicial")
                val online = QuoteEligibility.supportsOnlineQuotes(draft.category)
                val quoted = online && draft.currentPrice.signum() > 0 && draft.priceUpdatedAt > 0L
                val currentAssets = portfolioRepository.assets.value
                val manualOrderActive = currentAssets.any { it.sortOrder != null }
                val nextSortOrder = if (manualOrderActive) {
                    (currentAssets.mapNotNull { it.sortOrder }.maxOrNull() ?: -1) + 1
                } else {
                    null
                }
                val asset = Asset(
                    id = UUID.randomUUID().toString(),
                    name = draft.name.trim(),
                    symbol = draft.symbol.trim(),
                    category = draft.category,
                    currentPrice = when {
                        !draft.category.isUnitPriced -> PortfolioMath.ONE
                        quoted -> PortfolioMath.clean(draft.currentPrice)
                        online -> PortfolioMath.ZERO
                        else -> normalizedCurrentPrice(draft.category, draft.currentPrice)
                    },
                    purchases = listOf(newPurchase(draft.category, first)),
                    isin = if (draft.category == AssetCategory.ETF) draft.isin.trim() else "",
                    priceUpdatedAt = if (quoted) draft.priceUpdatedAt else 0L,
                    priceSource = if (quoted) draft.priceSource.trim().take(60) else "",
                    iconKey = AssetIcons.sanitize(draft.iconKey),
                    includeInTotals = draft.includeInTotals,
                    sortOrder = nextSortOrder,
                )
                portfolioRepository.upsert(asset)
                sendMessage("Activo añadido.")
                if (online && !quoted && QuoteEligibility.canUpdateOnline(asset)) {
                    refreshAssetQuote(asset.id, announce = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo crear el activo", e)
                sendMessage("No se pudo guardar el activo.")
            }
        }
    }

    fun updateAsset(assetId: String, draft: AssetDraft) {
        launchDataOperation("No se pudo guardar el activo.") {
            var needsQuoteRefresh = false
            val updated = portfolioRepository.mutateAsset(assetId) { asset ->
                val unitPriced = draft.category.isUnitPriced
                val online = QuoteEligibility.supportsOnlineQuotes(draft.category)
                val nextSymbol = draft.symbol.trim()
                val nextIsin = if (draft.category == AssetCategory.ETF) draft.isin.trim() else ""
                val sameIdentifier = QuoteEligibility.sameQuoteIdentity(
                    category = asset.category,
                    name = asset.name,
                    symbol = asset.symbol,
                    isin = asset.isin,
                    otherCategory = draft.category,
                    otherName = draft.name.trim(),
                    otherSymbol = nextSymbol,
                    otherIsin = nextIsin,
                )
                val quoted = online && draft.currentPrice.signum() > 0 && draft.priceUpdatedAt > 0L
                val nextPrice = when {
                    !unitPriced -> PortfolioMath.ONE
                    quoted -> PortfolioMath.clean(draft.currentPrice)
                    online && sameIdentifier && asset.currentPrice.signum() > 0 -> asset.currentPrice
                    online -> PortfolioMath.ZERO
                    else -> normalizedCurrentPrice(draft.category, draft.currentPrice)
                }
                val nextUpdatedAt = when {
                    !online -> 0L
                    quoted -> draft.priceUpdatedAt
                    sameIdentifier -> asset.priceUpdatedAt
                    else -> 0L
                }
                val nextSource = when {
                    !online -> ""
                    quoted -> draft.priceSource.trim().take(60)
                    sameIdentifier -> asset.priceSource
                    else -> ""
                }
                needsQuoteRefresh = online &&
                    QuoteEligibility.canUpdateOnline(
                        asset.copy(
                            category = draft.category,
                            symbol = nextSymbol,
                            isin = nextIsin,
                            currentPrice = nextPrice,
                        ),
                    ) &&
                    (nextPrice.signum() <= 0 || nextUpdatedAt <= 0L)
                asset.copy(
                    name = draft.name.trim(),
                    symbol = nextSymbol,
                    category = draft.category,
                    currentPrice = nextPrice,
                    purchases = if (unitPriced) {
                        asset.purchases
                    } else {
                        asset.purchases.map { it.copy(unitPrice = PortfolioMath.ONE, fee = PortfolioMath.ZERO) }
                    },
                    isin = nextIsin,
                    priceUpdatedAt = nextUpdatedAt,
                    priceSource = nextSource,
                    iconKey = AssetIcons.sanitize(draft.iconKey),
                    includeInTotals = draft.includeInTotals,
                )
            }
            if (updated != null) {
                updateLocal { it.copy(quoteErrors = it.quoteErrors - assetId) }
                sendMessage("Cambios guardados.")
                if (needsQuoteRefresh) refreshAssetQuote(updated.id, announce = false)
            }
        }
    }

    fun deleteAsset(assetId: String) {
        launchDataOperation("No se pudo eliminar el activo.") {
            portfolioRepository.delete(assetId)
            updateLocal {
                it.copy(
                    quoteErrors = it.quoteErrors - assetId,
                    refreshingAssetIds = it.refreshingAssetIds - assetId,
                )
            }
            sendMessage("Activo eliminado.")
        }
    }

    fun reorderAssets(orderedIds: List<String>) {
        if (orderedIds.isEmpty()) return
        launchDataOperation("No se pudo guardar el orden de los activos.") {
            val indexById = orderedIds.withIndex().associate { (index, id) -> id to index }
            portfolioRepository.transformAll { current ->
                current.map { asset ->
                    val position = indexById[asset.id]
                    if (position != null && asset.sortOrder != position) {
                        asset.copy(sortOrder = position)
                    } else {
                        asset
                    }
                }
            }
        }
    }

    fun setAssetIncludedInTotals(assetId: String, included: Boolean) {
        launchDataOperation("No se pudo actualizar el activo.") {
            val updated = portfolioRepository.mutateAsset(assetId) { asset ->
                asset.copy(includeInTotals = included)
            }
            if (updated != null) {
                sendMessage(
                    if (included) {
                        "Activo contabilizado en el total y la distribución."
                    } else {
                        "Activo excluido del total y la distribución."
                    },
                )
            }
        }
    }

    fun addPurchase(assetId: String, draft: PurchaseDraft) {
        launchDataOperation("No se pudo añadir el movimiento.") {
            var wasUnitPriced = true
            val updated = portfolioRepository.mutateAsset(assetId) { asset ->
                wasUnitPriced = asset.category.isUnitPriced
                PortfolioOps.addPurchase(asset, newPurchase(asset.category, draft))
            }
            if (updated != null) {
                sendMessage(if (wasUnitPriced) "Compra añadida." else "Aportación añadida.")
            }
        }
    }

    fun updatePurchase(assetId: String, purchaseId: String, draft: PurchaseDraft) {
        launchDataOperation("No se pudo actualizar el movimiento.") {
            var wasUnitPriced = true
            val updated = portfolioRepository.mutateAsset(assetId) { asset ->
                wasUnitPriced = asset.category.isUnitPriced
                val purchase = newPurchase(asset.category, draft).copy(id = purchaseId)
                PortfolioOps.updatePurchase(asset, purchase)
            }
            if (updated != null) {
                sendMessage(if (wasUnitPriced) "Compra actualizada." else "Aportación actualizada.")
            }
        }
    }

    fun deletePurchase(assetId: String, purchaseId: String) {
        launchDataOperation("No se pudo eliminar el movimiento.") {
            val current = portfolioRepository.assets.value.firstOrNull { it.id == assetId } ?: return@launchDataOperation
            val unitPriced = current.category.isUnitPriced
            if (current.purchases.size <= 1) {
                portfolioRepository.delete(assetId)
                sendMessage("Activo eliminado.")
            } else {
                val updated = portfolioRepository.mutateAsset(assetId) { asset ->
                    PortfolioOps.deletePurchase(asset, purchaseId)
                }
                if (updated != null) {
                    sendMessage(if (unitPriced) "Compra eliminada." else "Aportación eliminada.")
                }
            }
        }
    }

    fun setTotalQuantity(assetId: String, newQuantity: java.math.BigDecimal) {
        launchDataOperation("No se pudo actualizar la cantidad.") {
            val updated = portfolioRepository.mutateAsset(assetId) { asset ->
                PortfolioOps.adjustQuantity(asset, newQuantity, LocalDate.now())
            }
            if (updated != null) sendMessage("Cantidad actualizada.")
        }
    }

    private fun normalizedCurrentPrice(category: com.faro.finanzas.model.AssetCategory, value: java.math.BigDecimal) =
        if (category.isUnitPriced) PortfolioMath.clean(value) else PortfolioMath.ONE

    private fun newPurchase(category: com.faro.finanzas.model.AssetCategory, draft: PurchaseDraft): Purchase {
        val unitPriced = category.isUnitPriced
        return Purchase(
            id = UUID.randomUUID().toString(),
            quantity = PortfolioMath.clean(draft.quantity),
            unitPrice = if (unitPriced) PortfolioMath.clean(draft.unitPrice) else PortfolioMath.ONE,
            fee = if (unitPriced) PortfolioMath.clean(draft.fee) else PortfolioMath.ZERO,
            date = LocalDate.parse(draft.date).toString(),
            note = draft.note.trim().take(200),
        )
    }

    // -------------------------------------------------------- Export / Import

    fun exportToUri(uri: Uri, encrypt: Boolean, password: String?) {
        viewModelScope.launch {
            if (dataProtection.isLocked) {
                sendMessage("Desbloquea Faro para exportar la copia.")
                return@launch
            }
            try {
                val settings = settingsRepository.settings.value
                val assets = portfolioRepository.assets.value
                val createdAt = System.currentTimeMillis()
                val bytes = withContext(Dispatchers.Default) {
                    if (encrypt) {
                        val secret = password?.takeIf { it.isNotEmpty() }
                            ?: throw IllegalArgumentException("Falta la contraseña")
                        BackupCodec.encodeEncrypted(assets, settings.baseCurrency, secret, createdAt)
                    } else {
                        BackupCodec.encodePlain(assets, settings.baseCurrency, createdAt)
                    }
                }
                withContext(Dispatchers.IO) { BackupFiles.writeBytes(app, uri, bytes) }
                sendMessage(if (encrypt) "Copia cifrada exportada." else "Copia exportada.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo exportar la copia", e)
                sendMessage("No se pudo exportar la copia.")
            }
        }
    }

    fun prepareImport(uri: Uri) {
        viewModelScope.launch {
            if (dataProtection.isLocked) return@launch
            val bytes = try {
                withContext(Dispatchers.IO) { BackupFiles.readBytes(app, uri) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sendMessage(e.message ?: "No se pudo leer el archivo.")
                return@launch
            }
            if (dataProtection.isLocked) return@launch
            try {
                val payload = withContext(Dispatchers.Default) { BackupCodec.decode(bytes, null) }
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
                pendingImportBytes = bytes
                updateLocal { it.copy(importDialog = ImportDialogState(visible = true)) }
            } catch (e: BackupFormatException) {
                sendMessage(e.message ?: "El archivo no es una copia válida de Faro.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo importar la copia", e)
                sendMessage("No se pudo importar la copia.")
            }
        }
    }

    /** Applies a plain (unencrypted) backup after the person explicitly confirms the overwrite. */
    fun confirmPlainImport() {
        val payload = pendingPlainPayload
        pendingPlainPayload = null
        updateLocal { it.copy(importConfirm = ImportConfirmState()) }
        if (payload == null) return
        viewModelScope.launch {
            try {
                applyPayload(payload)
                sendMessage(importSuccessMessage(payload))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo aplicar la copia", e)
                sendMessage("No se pudo importar la copia.")
            }
        }
    }

    fun cancelPlainImport() {
        pendingPlainPayload = null
        updateLocal { it.copy(importConfirm = ImportConfirmState()) }
    }

    fun confirmImportPassword(password: String) {
        val local = _local.value
        if (!local.importDialog.visible || local.importDialog.busy) return
        val bytes = pendingImportBytes ?: return
        if (password.isEmpty()) {
            updateLocal { it.copy(importDialog = it.importDialog.copy(error = "Introduce la contraseña.")) }
            return
        }
        updateLocal { it.copy(importDialog = it.importDialog.copy(busy = true, error = null)) }
        viewModelScope.launch {
            try {
                val payload = withContext(Dispatchers.Default) { BackupCodec.decode(bytes, password) }
                applyPayload(payload)
                pendingImportBytes = null
                updateLocal { it.copy(importDialog = ImportDialogState()) }
                sendMessage(importSuccessMessage(payload))
            } catch (e: BackupWrongPasswordException) {
                updateLocal {
                    it.copy(
                        importDialog = it.importDialog.copy(
                            busy = false,
                            error = "Contraseña incorrecta. Inténtalo de nuevo.",
                        ),
                    )
                }
            } catch (e: BackupFormatException) {
                pendingImportBytes = null
                updateLocal { it.copy(importDialog = ImportDialogState()) }
                sendMessage(e.message ?: "La copia no es válida.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo descifrar la copia", e)
                updateLocal {
                    it.copy(
                        importDialog = it.importDialog.copy(
                            busy = false,
                            error = "No se pudo importar la copia.",
                        ),
                    )
                }
            }
        }
    }

    fun cancelImportPassword() {
        pendingImportBytes = null
        updateLocal { it.copy(importDialog = ImportDialogState()) }
    }

    private suspend fun applyPayload(payload: BackupPayload) {
        withDeferredLock {
            if (dataProtection.isLocked) throw IllegalStateException("La app está bloqueada.")
            val cachedAssets = QuoteCache.mergeAssets(
                payload.assets,
                payload.baseCurrency,
                quoteCache.quotes.value,
            )
            portfolioRepository.replaceAll(cachedAssets)
            settingsRepository.setBaseCurrency(payload.baseCurrency)
            updateLocal { it.copy(quoteErrors = emptyMap()) }
        }
        refreshForegroundState()
    }

    private fun importSuccessMessage(payload: BackupPayload): String {
        val count = payload.assets.size
        return if (count == 1) "Copia importada: 1 activo." else "Copia importada: $count activos."
    }

    // ------------------------------------------------------------ Google Drive

    fun connectDrive() {
        val local = _local.value
        if (local.driveConnecting || local.driveBusyMessage != null || pendingAuthAction != null) return
        startDriveAuthorization(PendingAuthAction.CONNECT)
    }

    fun backupToDriveNow() {
        val local = _local.value
        if (local.driveConnecting || local.driveBusyMessage != null || pendingAuthAction != null) return
        val settings = settingsRepository.settings.value
        if (!settings.driveConnected) {
            sendMessage("Conecta Google Drive primero.")
            return
        }
        if (settings.driveEncrypt && !settings.driveHasPassword) {
            sendMessage("Configura la contraseña de cifrado para las copias.")
            return
        }
        startDriveAuthorization(PendingAuthAction.BACKUP)
    }

    fun restoreFromDrive() {
        val local = _local.value
        if (local.driveConnecting || local.driveBusyMessage != null || pendingAuthAction != null) return
        if (!settingsRepository.settings.value.driveConnected) {
            sendMessage("Conecta Google Drive primero.")
            return
        }
        startDriveAuthorization(PendingAuthAction.RESTORE)
    }

    private fun startDriveAuthorization(action: PendingAuthAction) {
        pendingAuthAction = action
        beginExternalFlow()
        updateLocal { current ->
            when (action) {
                PendingAuthAction.CONNECT -> current.copy(driveConnecting = true)
                PendingAuthAction.BACKUP -> current.copy(driveBusyMessage = "Preparando copia...")
                PendingAuthAction.RESTORE -> current.copy(driveBusyMessage = "Conectando con Drive...")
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

    fun onDriveConsentResult(resultCode: Int, data: Intent?) {
        endExternalFlow()
        val action = pendingAuthAction
        pendingAuthAction = null
        if (action == null) {
            updateLocal { it.copy(driveConnecting = false, driveBusyMessage = null) }
            return
        }
        if (resultCode != Activity.RESULT_OK) {
            updateLocal { it.copy(driveConnecting = false, driveBusyMessage = null) }
            sendMessage("Autorización cancelada.")
            return
        }
        if (data == null) {
            updateLocal { it.copy(driveConnecting = false, driveBusyMessage = null) }
            sendMessage("No se pudo completar la autorización de Google Drive.")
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
            sendMessage("Google no devolvió acceso a Google Drive. Inténtalo de nuevo.")
            return
        }
        updateLocal { current ->
            when (action) {
                PendingAuthAction.CONNECT -> current.copy(driveConnecting = true, driveBusyMessage = null)
                PendingAuthAction.BACKUP -> current.copy(driveConnecting = false, driveBusyMessage = "Preparando copia...")
                PendingAuthAction.RESTORE -> current.copy(driveConnecting = false, driveBusyMessage = "Conectando con Drive...")
            }
        }
        handleDriveToken(action, token)
    }

    private fun handleDriveToken(action: PendingAuthAction, token: String) {
        viewModelScope.launch {
            try {
                if (action == PendingAuthAction.CONNECT) {
                    val email = runCatching { driveSyncManager.fetchEmail(token) }.getOrNull().orEmpty()
                    settingsRepository.markDriveConnected(email)
                    sendMessage("Google Drive conectado.")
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

    private suspend fun performBackup(token: String) {
        updateLocal { it.copy(driveBusyMessage = "Guardando copia en Drive...") }
        try {
            when (val outcome = driveSyncManager.uploadBackup(token)) {
                is DriveUploadOutcome.Success -> {
                    sendMessage(
                        if (outcome.encrypted) "Copia cifrada guardada en Google Drive."
                        else "Copia guardada en Google Drive.",
                    )
                }

                DriveUploadOutcome.NeedsAuth -> {
                    sendMessage("El acceso a Google Drive ha caducado. Vuelve a conectar tu cuenta.")
                }

                DriveUploadOutcome.MissingPassword -> {
                    settingsRepository.setDriveHasPassword(false)
                    sendMessage("Configura de nuevo la contraseña de cifrado para las copias.")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = when {
                e is IOException -> "No se pudo guardar la copia. Comprueba tu conexión."
                e is DriveAuthException && !e.message.isNullOrBlank() -> e.message!!
                else -> "No se pudo guardar la copia en Drive."
            }
            settingsRepository.recordDriveBackupIssue(DriveStatus.ERROR, message)
            sendMessage(message)
        } finally {
            updateLocal { it.copy(driveBusyMessage = null) }
        }
    }

    private suspend fun performRestoreDownload(token: String) {
        updateLocal { it.copy(driveBusyMessage = "Descargando copia de Drive...") }
        try {
            val downloaded = driveSyncManager.downloadLatest(token)
            if (downloaded == null) {
                sendMessage("No hay ninguna copia en Google Drive.")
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
                pendingRestoreBytes = downloaded.bytes
                updateLocal { it.copy(restoreDialog = RestoreDialogState(visible = true)) }
            } catch (e: BackupFormatException) {
                sendMessage(e.message ?: "La copia de Drive no es válida.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: DriveUnauthorizedException) {
            settingsRepository.recordDriveBackupIssue(
                DriveStatus.NEEDS_AUTH,
                "El acceso a Google Drive ha caducado. Vuelve a conectar tu cuenta.",
            )
            sendMessage("El acceso a Google Drive ha caducado. Vuelve a conectar tu cuenta.")
        } catch (e: Exception) {
            sendMessage(friendlyDriveError(e))
        } finally {
            updateLocal { it.copy(driveBusyMessage = null) }
        }
    }

    fun confirmDriveRestore(password: String) {
        val local = _local.value
        if (!local.restoreDialog.visible || local.restoreDialog.busy) return
        val bytes = pendingRestoreBytes ?: return
        if (password.isEmpty()) {
            updateLocal { it.copy(restoreDialog = it.restoreDialog.copy(error = "Introduce la contraseña.")) }
            return
        }
        updateLocal { it.copy(restoreDialog = it.restoreDialog.copy(busy = true, error = null)) }
        viewModelScope.launch {
            try {
                val payload = withContext(Dispatchers.Default) { BackupCodec.decode(bytes, password) }
                applyPayload(payload)
                pendingRestoreBytes = null
                updateLocal { it.copy(restoreDialog = RestoreDialogState()) }
                sendMessage(importSuccessMessage(payload))
            } catch (e: BackupWrongPasswordException) {
                updateLocal {
                    it.copy(
                        restoreDialog = it.restoreDialog.copy(
                            busy = false,
                            error = "Contraseña incorrecta. Inténtalo de nuevo.",
                        ),
                    )
                }
            } catch (e: BackupFormatException) {
                pendingRestoreBytes = null
                updateLocal { it.copy(restoreDialog = RestoreDialogState()) }
                sendMessage(e.message ?: "La copia de Drive no es válida.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo restaurar la copia de Drive", e)
                updateLocal {
                    it.copy(
                        restoreDialog = it.restoreDialog.copy(
                            busy = false,
                            error = "No se pudo restaurar la copia.",
                        ),
                    )
                }
            }
        }
    }

    fun cancelDriveRestorePassword() {
        pendingRestoreBytes = null
        updateLocal { it.copy(restoreDialog = RestoreDialogState()) }
    }

    fun setDriveAutoBackup(enabled: Boolean) {
        val settings = settingsRepository.settings.value
        if (enabled) {
            if (!settings.driveConnected) {
                sendMessage("Conecta Google Drive primero.")
                return
            }
            if (settings.driveEncrypt && !settings.driveHasPassword) {
                sendMessage("Configura la contraseña de cifrado para las copias.")
                return
            }
        }
        settingsRepository.setDriveAutoBackup(enabled)
        if (enabled) {
            DriveBackupScheduler.schedule(app)
            sendMessage("Copia automática activada: se actualizará cada día.")
            backupToDriveNow()
        } else {
            DriveBackupScheduler.cancel(app)
            sendMessage("Copia automática desactivada.")
        }
    }

    /** Turns encryption on with [password], stores it securely and refreshes the Drive copy right away. */
    fun enableDriveEncryption(password: String) {
        if (password.length < BackupCodec.MIN_PASSWORD_LENGTH) {
            sendMessage("La contraseña debe tener al menos ${BackupCodec.MIN_PASSWORD_LENGTH} caracteres.")
            return
        }
        if (!secureStore.saveDrivePassword(password)) {
            sendMessage("No se pudo guardar la contraseña de forma segura en este dispositivo.")
            return
        }
        settingsRepository.setDriveEncryption(enabled = true, hasPassword = true)
        sendMessage("Cifrado activado.")
        refreshDriveCopyAfterSecurityChange()
    }

    /** Replaces the stored backup password. Existing Drive copies are refreshed with the new one. */
    fun changeDrivePassword(password: String) {
        if (password.length < BackupCodec.MIN_PASSWORD_LENGTH) {
            sendMessage("La contraseña debe tener al menos ${BackupCodec.MIN_PASSWORD_LENGTH} caracteres.")
            return
        }
        if (!secureStore.saveDrivePassword(password)) {
            sendMessage("No se pudo guardar la contraseña de forma segura en este dispositivo.")
            return
        }
        settingsRepository.setDriveEncryption(enabled = true, hasPassword = true)
        sendMessage("Contraseña actualizada.")
        refreshDriveCopyAfterSecurityChange()
    }

    private fun refreshDriveCopyAfterSecurityChange() {
        val local = _local.value
        if (local.driveConnecting || local.driveBusyMessage != null || pendingAuthAction != null) {
            sendMessage("Se aplicará en la próxima copia de Drive.")
            return
        }
        if (settingsRepository.settings.value.driveConnected) {
            startDriveAuthorization(PendingAuthAction.BACKUP)
        }
    }

    fun disableDriveEncryption() {
        secureStore.clearDrivePassword()
        settingsRepository.setDriveEncryption(enabled = false, hasPassword = false)
        sendMessage("Cifrado desactivado. Las próximas copias se guardarán sin cifrar.")
    }

    fun disconnectDrive() {
        val local = _local.value
        if (local.driveConnecting || local.driveBusyMessage != null || pendingAuthAction != null) return
        DriveBackupScheduler.cancel(app)
        settingsRepository.clearDriveConnection()
        pendingRestoreBytes = null
        updateLocal { it.copy(restoreDialog = RestoreDialogState()) }
        sendMessage("Google Drive desconectado.")
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return MainViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }

    private companion object {
        const val TAG = "MainViewModel"
        const val AUTO_REFRESH_INTERVAL_MS = 60 * 1000L
        const val FOREGROUND_REFRESH_DELAY_MS = 1_500L
    }
}
