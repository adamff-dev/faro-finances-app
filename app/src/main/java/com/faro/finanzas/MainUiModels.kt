package com.faro.finanzas

import android.content.IntentSender
import com.faro.finanzas.data.AppSettings
import com.faro.finanzas.data.ProtectionState
import com.faro.finanzas.model.Asset
import com.faro.finanzas.quotes.QuoteResult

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
    data class Message(
        val text: String,
        val actionLabel: String? = null,
        val onAction: (() -> Unit)? = null,
    ) : UiEvent
    data class LaunchDriveConsent(val intentSender: IntentSender) : UiEvent
}

internal data class LocalUiState(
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

internal sealed interface QuoteFetchOutcome {
    data class Success(val asset: Asset, val quote: QuoteResult) : QuoteFetchOutcome
    data object Skipped : QuoteFetchOutcome
    data class Failure(val asset: Asset, val message: String) : QuoteFetchOutcome
    data class NetworkFailure(val asset: Asset, val message: String) : QuoteFetchOutcome
}

    internal enum class PendingAuthAction { CONNECT, BACKUP, RESTORE }

    internal data class ImportUndoSnapshot(
        val assets: List<Asset>,
        val baseCurrency: String,
    )
