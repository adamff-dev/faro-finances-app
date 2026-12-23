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

class MainViewModel(application: Application) : AndroidViewModel(application) {
    internal val app: Application = application
    internal fun str(@StringRes resId: Int, vararg args: Any?): String =
        app.getString(resId, *args)
    private val container = (application as FaroApp).container
    internal val portfolioRepository = container.portfolioRepository
    internal val settingsRepository = container.settingsRepository
    internal val secureStore = container.secureStore
    internal val dataProtection = container.dataProtection
    internal val driveSyncManager = container.driveSyncManager
    internal val quoteCache = container.quoteCache
    internal val quoteService = container.quoteService
    internal val connectivityManager =
        app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    internal fun hasNetwork(): Boolean {
        val manager = connectivityManager ?: return true
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    internal val _local = MutableStateFlow(
        LocalUiState(
            offline = !hasNetwork(),
            biometricAvailable = dataProtection.isBiometricAvailable(),
        ),
    )
    internal val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 12)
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


    internal var pendingAuthAction: PendingAuthAction? = null
    internal var pendingImportBytes: ByteArray? = null
    internal var pendingRestoreBytes: ByteArray? = null
    internal var pendingPlainPayload: BackupPayload? = null
    internal var pendingImportUndo: ImportUndoSnapshot? = null
    internal var refreshQueued = false
    internal var currencyChangeInFlight = false
    internal var scheduledRefreshJob: Job? = null
    internal var refreshAllJob: Job? = null
    internal var deferredLockDepth = 0
    internal var externalFlowDepth = 0
    internal var pendingBiometricUnlockCipher: Cipher? = null
    internal var pendingBiometricSetupCipher: Cipher? = null
    internal var clearMemoryJob: Job? = null
    internal var lockRequested = false
    internal var appInForeground = false
    internal var backgroundPending = false
    internal var scheduledLockJob: Job? = null
    internal var backgroundedAtElapsedMs: Long = 0L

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

    internal fun hydrateAssetsFromCache() {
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

    internal fun handleNetworkChange(online: Boolean) {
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

    internal fun scheduleAutoRefresh(force: Boolean = false) {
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

    internal fun updateLocal(transform: (LocalUiState) -> LocalUiState) {
        _local.update(transform)
    }

    override fun onCleared() {
        scheduledLockJob?.cancel()
        scheduledLockJob = null
        backgroundedAtElapsedMs = 0L
        scheduledRefreshJob?.cancel()
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
        if (dataProtection.state.value is ProtectionState.Unlocked) {
            // The activity is gone; do not keep the data key alive in a lingering process.
            dataProtection.lock()
        }
        if (dataProtection.state.value is ProtectionState.Locked) {
            portfolioRepository.clearMemoryNow()
            quoteCache.clearMemoryNow()
        }
        super.onCleared()
    }

    internal fun sendMessage(
        text: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ) {
        _events.tryEmit(UiEvent.Message(text, actionLabel, onAction))
    }

    internal fun launchDataOperation(failureMessage: String, block: suspend () -> Unit) {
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
                sendMessage(str(R.string.vm_currency_changed, Currencies.label(code)))
                // Online prices are stored in the base currency, so they must be refreshed
                // after any currency change even when automatic updates are disabled.
                refreshAllPrices(showMessage = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sendMessage(
                    str(R.string.vm_no_se_pudo_cambiar_la_moneda) +
                        (e.message ?: str(R.string.vm_comprueba_tu_conexion_a_internet)),
                )
            } finally {
                currencyChangeInFlight = false
            }
        }
    }

    fun setAutoPriceUpdates(enabled: Boolean) {
        settingsRepository.setAutoPriceUpdates(enabled)
        if (enabled) {
            sendMessage(str(R.string.vm_actualizacion_automatica_de_precios_activada))
            refreshAllPrices(showMessage = false)
        } else {
            sendMessage(str(R.string.vm_actualizacion_automatica_de_precios_desactivada))
        }
    }

    fun setRelockTimeout(timeout: RelockTimeout) {
        settingsRepository.setRelockTimeout(timeout)
    }

    // ------------------------------------------------------ Protección local

    /** Marks that an external system screen (SAF picker, Google consent...) is open. */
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
        if (pendingAuthAction != null) {
            pendingAuthAction = null
            updateLocal { it.copy(driveConnecting = false, driveBusyMessage = null) }
        }
        if (lockOnForegroundIfExpired()) return
        cancelScheduledRelock()
        refreshForegroundState()
    }

    internal fun refreshForegroundState() {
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


    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return MainViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }

    internal companion object {
        internal const val TAG = "MainViewModel"
        internal const val AUTO_REFRESH_INTERVAL_MS = 5 * 60 * 1000L
        internal const val FOREGROUND_REFRESH_DELAY_MS = 1_500L
    }
}
