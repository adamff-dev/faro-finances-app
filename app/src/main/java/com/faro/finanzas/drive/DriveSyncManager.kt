package com.faro.finanzas.drive

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.faro.finanzas.backup.BackupCodec
import com.faro.finanzas.backup.BackupPayload
import com.faro.finanzas.data.DataProtectionManager
import com.faro.finanzas.data.DriveStatus
import com.faro.finanzas.data.PortfolioRepository
import com.faro.finanzas.data.SecureSecretStore
import com.faro.finanzas.data.SettingsRepository
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.common.api.ApiException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface DriveAuthOutcome {
    data class Token(val accessToken: String) : DriveAuthOutcome
    data class Consent(val intentSender: IntentSender) : DriveAuthOutcome
}

sealed interface DriveUploadOutcome {
    data class Success(val at: Long, val encrypted: Boolean) : DriveUploadOutcome
    data object NeedsAuth : DriveUploadOutcome
    data object MissingPassword : DriveUploadOutcome
}

sealed interface AutoBackupOutcome {
    data object Success : AutoBackupOutcome
    data object Skipped : AutoBackupOutcome
    data object NeedsAttention : AutoBackupOutcome
    data object Retry : AutoBackupOutcome
}

fun friendlyDriveError(error: Throwable): String = when (error) {
    is DriveApiException -> "Google Drive respondió con un error (${error.httpCode}). Inténtalo de nuevo."
    is DriveUnauthorizedException -> "El acceso a Google Drive ha caducado. Vuelve a conectar tu cuenta."
    is DriveAuthException -> error.message ?: "No se pudo conectar con Google Drive."
    is IOException -> "No se pudo conectar con Google Drive. Comprueba tu conexión."
    is ApiException -> friendlyGoogleAuthError(error)
    else -> error.message?.takeIf { it.isNotBlank() } ?: "No se pudo conectar con Google Drive."
}

/**
 * Shared Drive logic used both by the UI (interactive backups/restores) and by
 * the periodic WorkManager worker. It updates backup status in [SettingsRepository].
 */
class DriveSyncManager(
    context: Context,
    private val portfolioRepository: PortfolioRepository,
    private val settingsRepository: SettingsRepository,
    private val secureStore: SecureSecretStore,
    private val dataProtection: DataProtectionManager,
    private val auth: DriveAuthManager,
    private val api: DriveApi,
) {
    private val appContext = context.applicationContext

    /**
     * Asks for an access token silently. If Google requires user consent, returns
     * the [IntentSender] that the Activity must launch.
     */
    suspend fun requestAuthorization(): DriveAuthOutcome {
        val result: AuthorizationResult = withContext(Dispatchers.Main.immediate) { auth.authorize().awaitResult() }
        if (result.hasResolution()) {
            val intentSender = result.pendingIntent?.intentSender
                ?: throw DriveAuthException("No se pudo iniciar la autorización de Google Drive.")
            return DriveAuthOutcome.Consent(intentSender)
        }
        val token = result.accessToken
        if (token.isNullOrBlank()) {
            throw DriveAuthException("Google no devolvió acceso a Google Drive. Inténtalo de nuevo.")
        }
        return DriveAuthOutcome.Token(token)
    }

    fun resultFromIntent(data: Intent?): AuthorizationResult = auth.resultFromIntent(data)

    suspend fun fetchEmail(token: String): String? = api.fetchEmail(token)

    /** Encrypts (if enabled) the current portfolio and uploads it to the Drive backup file. */
    suspend fun uploadBackup(token: String): DriveUploadOutcome {
        // Read the snapshot first: locking clears the in-memory portfolio, and an
        // empty upload would overwrite a valid Drive backup with nothing.
        val assets = portfolioRepository.assets.value
        if (dataProtection.isLocked) {
            throw DriveAuthException("Desbloquea Faro para poder guardar la copia en Drive.")
        }
        val settings = settingsRepository.settings.value
        val encrypted = settings.driveEncrypt
        val payload = BackupPayload(
            baseCurrency = settings.baseCurrency,
            assets = assets,
        )
        val bytes: ByteArray? = withContext(Dispatchers.Default) {
            val createdAt = System.currentTimeMillis()
            if (encrypted) {
                val password = secureStore.getDrivePassword()
                if (password.isNullOrEmpty()) {
                    null
                } else {
                    BackupCodec.encodeEncrypted(payload.assets, payload.baseCurrency, password, createdAt)
                }
            } else {
                BackupCodec.encodePlain(payload.assets, payload.baseCurrency, createdAt)
            }
        }
        if (bytes == null) return DriveUploadOutcome.MissingPassword

        return try {
            api.uploadBackup(token, bytes)
            val at = System.currentTimeMillis()
            settingsRepository.recordDriveBackupSuccess(at, encrypted)
            DriveUploadOutcome.Success(at, encrypted)
        } catch (e: DriveUnauthorizedException) {
            auth.clearToken(token)
            settingsRepository.recordDriveBackupIssue(
                DriveStatus.NEEDS_AUTH,
                "El acceso a Google Drive ha caducado. Vuelve a conectar tu cuenta.",
            )
            DriveUploadOutcome.NeedsAuth
        }
    }

    suspend fun downloadLatest(token: String): DownloadedBackup? = api.downloadLatestBackup(token)

    /**
     * Background entry point. Never asks for user interaction: if consent is needed it
     * records a "needs auth" status so the UI can ask the person to reconnect.
     */
    suspend fun runAutoBackup(): AutoBackupOutcome {
        // Background work cannot unlock password- or fingerprint-protected data.
        if (dataProtection.isLocked) return AutoBackupOutcome.Skipped
        val settings = settingsRepository.settings.value
        if (!settings.driveConnected || !settings.driveAutoBackup) return AutoBackupOutcome.Skipped

        val authOutcome = try {
            requestAuthorization()
        } catch (e: Exception) {
            return when {
                e is ApiException && e.statusCode == 7 -> {
                    settingsRepository.recordDriveBackupIssue(
                        DriveStatus.ERROR,
                        "Sin conexión con Google Drive. Se reintentará automáticamente.",
                    )
                    AutoBackupOutcome.Retry
                }

                e is IOException -> {
                    settingsRepository.recordDriveBackupIssue(
                        DriveStatus.ERROR,
                        "Sin conexión con Google Drive. Se reintentará automáticamente.",
                    )
                    AutoBackupOutcome.Retry
                }

                e is ApiException && e.statusCode == 10 -> {
                    settingsRepository.recordDriveBackupIssue(DriveStatus.ERROR, friendlyGoogleAuthError(e))
                    AutoBackupOutcome.NeedsAttention
                }

                else -> {
                    settingsRepository.recordDriveBackupIssue(
                        DriveStatus.NEEDS_AUTH,
                        "Google Drive necesita que vuelvas a conectar tu cuenta en Faro.",
                    )
                    AutoBackupOutcome.NeedsAttention
                }
            }
        }

        return when (authOutcome) {
            is DriveAuthOutcome.Consent -> {
                settingsRepository.recordDriveBackupIssue(
                    DriveStatus.NEEDS_AUTH,
                    "Google Drive necesita que vuelvas a conectar tu cuenta en Faro.",
                )
                AutoBackupOutcome.NeedsAttention
            }

            is DriveAuthOutcome.Token -> {
                if (settings.driveEncrypt && secureStore.getDrivePassword().isNullOrEmpty()) {
                    settingsRepository.recordDriveBackupIssue(
                        DriveStatus.ERROR,
                        "Falta la contraseña de cifrado. Vuelve a configurarla en Ajustes.",
                    )
                    return AutoBackupOutcome.NeedsAttention
                }
                try {
                    when (uploadBackup(authOutcome.accessToken)) {
                        is DriveUploadOutcome.Success -> AutoBackupOutcome.Success
                        DriveUploadOutcome.NeedsAuth -> AutoBackupOutcome.NeedsAttention
                        DriveUploadOutcome.MissingPassword -> {
                            settingsRepository.recordDriveBackupIssue(
                                DriveStatus.ERROR,
                                "Falta la contraseña de cifrado. Vuelve a configurarla en Ajustes.",
                            )
                            AutoBackupOutcome.NeedsAttention
                        }
                    }
                } catch (e: IOException) {
                    settingsRepository.recordDriveBackupIssue(
                        DriveStatus.ERROR,
                        "No se pudo guardar la copia en Drive. Se reintentará automáticamente.",
                    )
                    AutoBackupOutcome.Retry
                } catch (e: Exception) {
                    settingsRepository.recordDriveBackupIssue(
                        DriveStatus.ERROR,
                        "No se pudo guardar la copia en Drive. Se reintentará mañana.",
                    )
                    AutoBackupOutcome.NeedsAttention
                }
            }
        }
    }
}
