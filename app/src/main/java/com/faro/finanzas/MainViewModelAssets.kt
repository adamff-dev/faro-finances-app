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

fun MainViewModel.createAsset(draft: AssetDraft) {
    viewModelScope.launch {
        try {
            val first = draft.initialPurchase ?: throw IllegalArgumentException(str(R.string.vm_falta_la_compra_inicial))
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
            sendMessage(str(R.string.vm_activo_anadido))
            if (online && !quoted && QuoteEligibility.canUpdateOnline(asset)) {
                refreshAssetQuote(asset.id, announce = false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(MainViewModel.TAG, "No se pudo crear el activo", e)
            sendMessage(str(R.string.vm_no_se_pudo_guardar_el_activo))
        }
    }
}

fun MainViewModel.updateAsset(assetId: String, draft: AssetDraft) {
    launchDataOperation(str(R.string.vm_no_se_pudo_guardar_el_activo)) {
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
            sendMessage(str(R.string.vm_cambios_guardados))
            if (needsQuoteRefresh) refreshAssetQuote(updated.id, announce = false)
        }
    }
}

fun MainViewModel.deleteAsset(assetId: String) {
    launchDataOperation(str(R.string.vm_no_se_pudo_eliminar_el_activo)) {
        portfolioRepository.delete(assetId)
        updateLocal {
            it.copy(
                quoteErrors = it.quoteErrors - assetId,
                refreshingAssetIds = it.refreshingAssetIds - assetId,
            )
        }
        sendMessage(str(R.string.vm_activo_eliminado))
    }
}

fun MainViewModel.reorderAssets(orderedIds: List<String>) {
    if (orderedIds.isEmpty()) return
    launchDataOperation(str(R.string.vm_no_se_pudo_guardar_el_orden_de)) {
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

fun MainViewModel.setAssetIncludedInTotals(assetId: String, included: Boolean) {
    launchDataOperation(str(R.string.vm_no_se_pudo_actualizar_el_activo)) {
        val updated = portfolioRepository.mutateAsset(assetId) { asset ->
            asset.copy(includeInTotals = included)
        }
        if (updated != null) {
            sendMessage(
                if (included) {
                    str(R.string.vm_activo_contabilizado_en_el_total_y_la)
                } else {
                    str(R.string.vm_activo_excluido_del_total_y_la_distribucion)
                },
            )
        }
    }
}

fun MainViewModel.addPurchase(assetId: String, draft: PurchaseDraft) {
    launchDataOperation(str(R.string.vm_no_se_pudo_anadir_el_movimiento)) {
        var wasUnitPriced = true
        val updated = portfolioRepository.mutateAsset(assetId) { asset ->
            wasUnitPriced = asset.category.isUnitPriced
            PortfolioOps.addPurchase(asset, newPurchase(asset.category, draft))
        }
        if (updated != null) {
            sendMessage(if (wasUnitPriced) str(R.string.vm_compra_anadida) else str(R.string.vm_aportacion_anadida))
        }
    }
}

fun MainViewModel.updatePurchase(assetId: String, purchaseId: String, draft: PurchaseDraft) {
    launchDataOperation(str(R.string.vm_no_se_pudo_actualizar_el_movimiento)) {
        var wasUnitPriced = true
        val updated = portfolioRepository.mutateAsset(assetId) { asset ->
            wasUnitPriced = asset.category.isUnitPriced
            val purchase = newPurchase(asset.category, draft).copy(id = purchaseId)
            PortfolioOps.updatePurchase(asset, purchase)
        }
        if (updated != null) {
            sendMessage(if (wasUnitPriced) str(R.string.vm_compra_actualizada) else str(R.string.vm_aportacion_actualizada))
        }
    }
}

fun MainViewModel.deletePurchase(assetId: String, purchaseId: String) {
    launchDataOperation(str(R.string.vm_no_se_pudo_eliminar_el_movimiento)) {
        val current = portfolioRepository.assets.value.firstOrNull { it.id == assetId } ?: return@launchDataOperation
        val unitPriced = current.category.isUnitPriced
        if (current.purchases.size <= 1) {
            portfolioRepository.delete(assetId)
            sendMessage(str(R.string.vm_activo_eliminado))
        } else {
            val updated = portfolioRepository.mutateAsset(assetId) { asset ->
                PortfolioOps.deletePurchase(asset, purchaseId)
            }
            if (updated != null) {
                sendMessage(if (unitPriced) str(R.string.vm_compra_eliminada) else str(R.string.vm_aportacion_eliminada))
            }
        }
    }
}

fun MainViewModel.setTotalQuantity(assetId: String, newQuantity: java.math.BigDecimal) {
    launchDataOperation(str(R.string.vm_no_se_pudo_actualizar_la_cantidad)) {
        val updated = portfolioRepository.mutateAsset(assetId) { asset ->
            PortfolioOps.adjustQuantity(asset, newQuantity, LocalDate.now())
        }
        if (updated != null) sendMessage(str(R.string.vm_cantidad_actualizada))
    }
}

private fun MainViewModel.normalizedCurrentPrice(category: com.faro.finanzas.model.AssetCategory, value: java.math.BigDecimal) =
    if (category.isUnitPriced) PortfolioMath.clean(value) else PortfolioMath.ONE

private fun MainViewModel.newPurchase(category: com.faro.finanzas.model.AssetCategory, draft: PurchaseDraft): Purchase {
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

