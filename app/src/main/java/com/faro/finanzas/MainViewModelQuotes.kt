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

suspend fun MainViewModel.lookupPrice(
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

fun MainViewModel.refreshAllPrices(showMessage: Boolean = true) {
    if (dataProtection.isLocked) return
    if (_local.value.quotesRefreshing) {
        refreshQueued = true
        return
    }
    if (!hasNetwork()) {
        updateLocal { if (it.offline) it else it.copy(offline = true) }
        if (showMessage) sendMessage(str(R.string.vm_sin_conexion_se_muestran_los_ultimos_precios))
        return
    }
    val onlineAssets = portfolioRepository.assets.value.filter {
        QuoteEligibility.supportsOnlineQuotes(it.category)
    }
    val fetchable = onlineAssets.filter { QuoteEligibility.canUpdateOnline(it) }
    if (onlineAssets.isEmpty()) {
        if (showMessage) sendMessage(str(R.string.vm_no_hay_activos_con_cotizacion_online))
        return
    }
    if (fetchable.isEmpty()) {
        if (showMessage) sendMessage(str(R.string.vm_anade_un_isin_o_ticker_a_tus))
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
            val cryptoAssets = fetchable.filter { it.category == AssetCategory.CRYPTO }
            val otherAssets = fetchable.filter { it.category != AssetCategory.CRYPTO }
            val outcomes = mutableListOf<QuoteFetchOutcome>()

            if (cryptoAssets.isNotEmpty()) {
                val cryptoResults = quoteService.fetchCryptoQuotes(
                    assets = cryptoAssets,
                    baseCurrency = baseCurrency,
                    persistCache = false,
                )
                cryptoAssets.forEach { asset ->
                    when (val result = cryptoResults[asset.id]) {
                        is QuoteLookupResult.Success ->
                            outcomes += QuoteFetchOutcome.Success(asset, result.quote)

                        is QuoteLookupResult.Failure -> {
                            val error = result.error
                            outcomes += if (error is QuoteNetworkException) {
                                QuoteFetchOutcome.NetworkFailure(
                                    asset,
                                    error.message ?: str(R.string.vm_sin_conexion_con_el_proveedor),
                                )
                            } else {
                                QuoteFetchOutcome.Failure(
                                    asset,
                                    error.message ?: str(R.string.vm_no_se_pudo_actualizar_el_precio),
                                )
                            }
                        }

                        null -> outcomes += QuoteFetchOutcome.Failure(
                            asset,
                            str(R.string.vm_no_se_pudo_actualizar_el_precio),
                        )
                    }
                }
            }

            if (otherAssets.isNotEmpty()) {
                val gate = Semaphore(4)
                outcomes += coroutineScope {
                    otherAssets.map { candidate ->
                        async {
                            gate.withPermit {
                                val current = portfolioRepository.assets.value
                                    .firstOrNull { it.id == candidate.id }
                                    ?: return@withPermit QuoteFetchOutcome.Skipped
                                if (!QuoteEligibility.canUpdateOnline(current)) {
                                    return@withPermit QuoteFetchOutcome.Skipped
                                }
                                try {
                                    val quote = quoteService.fetchAssetQuote(
                                        current,
                                        baseCurrency,
                                        persistCache = false,
                                    )
                                    QuoteFetchOutcome.Success(current, quote)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: QuoteNetworkException) {
                                    QuoteFetchOutcome.NetworkFailure(
                                        current,
                                        e.message ?: str(R.string.vm_sin_conexion_con_el_proveedor),
                                    )
                                } catch (e: Exception) {
                                    QuoteFetchOutcome.Failure(
                                        current,
                                        e.message ?: str(R.string.vm_no_se_pudo_actualizar_el_precio),
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }
            }

            val successes = outcomes.filterIsInstance<QuoteFetchOutcome.Success>()
            val fetchedFailures = outcomes.filterIsInstance<QuoteFetchOutcome.Failure>()
            val networkMessages = outcomes.filterIsInstance<QuoteFetchOutcome.NetworkFailure>()
            if (successes.isNotEmpty()) {
                try {
                    quoteService.storeQuotes(
                        successes.map { QuoteUpdate(it.asset, it.quote) },
                        baseCurrency,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(MainViewModel.TAG, "No se pudo guardar la caché de cotizaciones", e)
                }
            }

            val applyFailures = mutableMapOf<String, String>()
            if (successes.isNotEmpty()) {
                val transforms = successes.associate { outcome ->
                    val fetched = outcome.asset
                    val quote = outcome.quote
                    fetched.id to { latest: Asset ->
                        if (latest.category == fetched.category &&
                            latest.symbol == fetched.symbol &&
                            latest.isin == fetched.isin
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
                }
                try {
                    portfolioRepository.mutateAssets(transforms)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val message = e.message ?: str(R.string.vm_no_se_pudo_guardar_la_cartera)
                    successes.forEach { applyFailures[it.asset.id] = message }
                    Log.e(MainViewModel.TAG, "No se pudieron guardar las cotizaciones", e)
                }
            }

            val failureMessages = fetchedFailures + applyFailures.map { (id, message) ->
                QuoteFetchOutcome.Failure(
                    successes.first { it.asset.id == id }.asset,
                    message,
                )
            }
            success = successes.size - applyFailures.size
            failures = failureMessages.size
            networkFailures = networkMessages.size
            val successIds = successes
                .filter { it.asset.id !in applyFailures }
                .map { it.asset.id }
                .toSet()
            val errorById = failureMessages.associate { it.asset.id to it.message }
            if (!dataProtection.isLocked && (successIds.isNotEmpty() || errorById.isNotEmpty())) {
                updateLocal { state ->
                    state.copy(
                        quoteErrors = (state.quoteErrors - successIds) + errorById,
                    )
                }
            }
            firstError = failureMessages.firstOrNull()?.message ?: networkMessages.firstOrNull()?.message
            val offlineNow = when {
                success > 0 -> false
                networkFailures > 0 && failures == 0 -> true
                else -> !hasNetwork()
            }
            if (!dataProtection.isLocked) {
                updateLocal { it.copy(offline = offlineNow) }
            }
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
        if (!dataProtection.isLocked && showMessage) {
            val missingPart = if (missingIdentifiers > 0) {
                " " + str(R.string.vm_missing_identifiers, missingIdentifiers)
            } else {
                ""
            }
            when {
                success > 0 && failures == 0 && networkFailures == 0 -> {
                    val label = if (success == 1) str(R.string.vm_1_precio_actualizado) else str(R.string.vm_prices_updated_count, success)
                    sendMessage(label + missingPart)
                }

                success > 0 && failures == 0 -> {
                    sendMessage(str(R.string.vm_prices_updated_with_offline, success, networkFailures) + missingPart)
                }

                success == 0 && failures == 0 && networkFailures > 0 -> {
                    sendMessage(str(R.string.vm_sin_conexion_se_muestran_los_ultimos_precios))
                }

                success == 0 -> sendMessage(firstError ?: str(R.string.vm_no_se_pudieron_actualizar_los_precios))
                else -> sendMessage(
                    str(R.string.vm_prices_updated_with_failures, success, failures + networkFailures) + missingPart,
                )
            }
        }
        if (refreshQueued && !dataProtection.isLocked) {
            refreshQueued = false
            refreshAllPrices(showMessage = false)
        }
    }
}

fun MainViewModel.refreshAssetQuote(assetId: String) {
    refreshAssetQuote(assetId, announce = true)
}

internal fun MainViewModel.refreshAssetQuote(assetId: String, announce: Boolean) {
    if (dataProtection.isLocked) return
    val local = _local.value
    if (assetId in local.refreshingAssetIds) return
    val asset = portfolioRepository.assets.value.firstOrNull { it.id == assetId } ?: return
    if (!QuoteEligibility.supportsOnlineQuotes(asset.category)) {
        if (announce) sendMessage(str(R.string.vm_este_activo_no_tiene_cotizacion_online))
        return
    }
    if (!QuoteEligibility.canUpdateOnline(asset)) {
        if (announce) sendMessage(QuoteEligibility.missingIdentifierMessage(asset.category))
        return
    }
    if (!hasNetwork()) {
        updateLocal { if (it.offline) it else it.copy(offline = true) }
        if (announce) sendMessage(str(R.string.vm_sin_conexion_se_muestra_el_ultimo_precio))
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
            if (dataProtection.isLocked) return@launch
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
            if (updated != null && !dataProtection.isLocked) {
                updateLocal { it.copy(offline = false, quoteErrors = it.quoteErrors - assetId) }
                if (announce) {
                    sendMessage(
                        str(
                            R.string.vm_price_updated,
                            Formatters.price(quote.price, baseCurrency),
                            quote.source,
                        ),
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: QuoteNetworkException) {
            if (!dataProtection.isLocked) {
                updateLocal { it.copy(offline = true) }
                if (announce) sendMessage(str(R.string.vm_sin_conexion_se_muestra_el_ultimo_precio))
            }
        } catch (e: Exception) {
            val message = e.message ?: str(R.string.vm_no_se_pudo_actualizar_el_precio)
            if (!dataProtection.isLocked) {
                updateLocal { it.copy(quoteErrors = it.quoteErrors + (assetId to message)) }
                if (announce) sendMessage(message)
            }
        } finally {
            if (!dataProtection.isLocked) {
                updateLocal { it.copy(refreshingAssetIds = it.refreshingAssetIds - assetId) }
            }
        }
    }
}

// ------------------------------------------------------------------ Assets

