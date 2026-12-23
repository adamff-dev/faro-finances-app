package com.faro.finanzas.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.faro.finanzas.util.Currencies
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) {
    SYSTEM("Sistema"),
    LIGHT("Claro"),
    DARK("Oscuro"),
}

object DriveStatus {
    const val IDLE = ""
    const val SUCCESS = "success"
    const val NEEDS_AUTH = "needs_auth"
    const val ERROR = "error"
}

/** Time Faro may stay unlocked in the background before locking again. */
enum class RelockTimeout(val delayMs: Long) {
    IMMEDIATELY(0L),
    ONE_MINUTE(60_000L),
    FIVE_MINUTES(5 * 60_000L),
    FIFTEEN_MINUTES(15 * 60_000L),
    THIRTY_MINUTES(30 * 60_000L),
    ONE_HOUR(60 * 60_000L),
    FOUR_HOURS(4 * 60 * 60_000L),
}

object RelockPolicy {
    /** Whether a session backgrounded at [backgroundedAtMs] has exceeded [timeout] by [nowMs]. */
    fun shouldLockOnReturn(timeout: RelockTimeout, backgroundedAtMs: Long, nowMs: Long): Boolean {
        if (backgroundedAtMs <= 0L) return false
        return nowMs - backgroundedAtMs >= timeout.delayMs
    }
}

data class AppSettings(
    val baseCurrency: String = "EUR",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val driveConnected: Boolean = false,
    val driveEmail: String = "",
    val driveAutoBackup: Boolean = false,
    val driveEncrypt: Boolean = false,
    val driveHasPassword: Boolean = false,
    val driveLastBackupAt: Long = 0L,
    val driveLastStatus: String = DriveStatus.IDLE,
    val driveLastMessage: String = "",
    val driveLastEncrypted: Boolean = false,
    val autoPriceUpdates: Boolean = true,
    val relockTimeout: RelockTimeout = RelockTimeout.IMMEDIATELY,
)

/** Small preferences store backed by SharedPreferences, exposed as a StateFlow. */
class SettingsRepository(
    context: Context,
    private val secureStore: SecureSecretStore,
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings {
        val currency = prefs.getString(KEY_CURRENCY, "EUR") ?: "EUR"
        val theme = prefs.getString(KEY_THEME, ThemeMode.SYSTEM.name)
            ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.SYSTEM
        val relockTimeout = prefs.getString(KEY_RELOCK_TIMEOUT, RelockTimeout.IMMEDIATELY.name)
            ?.let { name -> RelockTimeout.entries.firstOrNull { it.name == name } }
            ?: RelockTimeout.IMMEDIATELY
        val encrypt = prefs.getBoolean(KEY_DRIVE_ENCRYPT, false)
        val storedPassword = secureStore.getDrivePassword()
        return AppSettings(
            baseCurrency = currency.takeIf { it in Currencies.codes } ?: "EUR",
            themeMode = theme,
            driveConnected = prefs.getBoolean(KEY_DRIVE_CONNECTED, false),
            driveEmail = prefs.getString(KEY_DRIVE_EMAIL, "") ?: "",
            driveAutoBackup = prefs.getBoolean(KEY_DRIVE_AUTO, false),
            driveEncrypt = encrypt,
            // The presence of a readable secret is the source of truth.
            driveHasPassword = storedPassword != null,
            driveLastBackupAt = prefs.getLong(KEY_DRIVE_LAST_AT, 0L),
            driveLastStatus = prefs.getString(KEY_DRIVE_LAST_STATUS, DriveStatus.IDLE) ?: DriveStatus.IDLE,
            driveLastMessage = prefs.getString(KEY_DRIVE_LAST_MESSAGE, "") ?: "",
            driveLastEncrypted = prefs.getBoolean(KEY_DRIVE_LAST_ENCRYPTED, false),
            autoPriceUpdates = prefs.getBoolean(KEY_AUTO_PRICES, true),
            relockTimeout = relockTimeout,
        )
    }

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        if (next == _settings.value) return
        _settings.value = next
        persist(next)
    }

    private fun persist(settings: AppSettings) {
        prefs.edit {
            putString(KEY_CURRENCY, settings.baseCurrency)
            putString(KEY_THEME, settings.themeMode.name)
            putBoolean(KEY_DRIVE_CONNECTED, settings.driveConnected)
            putString(KEY_DRIVE_EMAIL, settings.driveEmail)
            putBoolean(KEY_DRIVE_AUTO, settings.driveAutoBackup)
            putBoolean(KEY_DRIVE_ENCRYPT, settings.driveEncrypt)
            putLong(KEY_DRIVE_LAST_AT, settings.driveLastBackupAt)
            putString(KEY_DRIVE_LAST_STATUS, settings.driveLastStatus)
            putString(KEY_DRIVE_LAST_MESSAGE, settings.driveLastMessage)
            putBoolean(KEY_DRIVE_LAST_ENCRYPTED, settings.driveLastEncrypted)
            putBoolean(KEY_AUTO_PRICES, settings.autoPriceUpdates)
            putString(KEY_RELOCK_TIMEOUT, settings.relockTimeout.name)
        }
    }

    fun setBaseCurrency(code: String) {
        if (code !in Currencies.codes) return
        update { it.copy(baseCurrency = code) }
    }

    fun setThemeMode(mode: ThemeMode) {
        update { it.copy(themeMode = mode) }
    }

    fun setAutoPriceUpdates(enabled: Boolean) {
        update { it.copy(autoPriceUpdates = enabled) }
    }

    fun setRelockTimeout(timeout: RelockTimeout) {
        update { it.copy(relockTimeout = timeout) }
    }

    fun markDriveConnected(email: String) {
        update { current ->
            current.copy(
                driveConnected = true,
                driveEmail = email.ifBlank { current.driveEmail },
                driveLastStatus = if (current.driveLastStatus == DriveStatus.NEEDS_AUTH) DriveStatus.IDLE else current.driveLastStatus,
                driveLastMessage = if (current.driveLastStatus == DriveStatus.NEEDS_AUTH) "" else current.driveLastMessage,
            )
        }
    }

    fun setDriveAutoBackup(enabled: Boolean) {
        update { it.copy(driveAutoBackup = enabled) }
    }

    fun setDriveEncryption(enabled: Boolean, hasPassword: Boolean) {
        update { it.copy(driveEncrypt = enabled, driveHasPassword = hasPassword) }
    }

    fun setDriveHasPassword(hasPassword: Boolean) {
        update { it.copy(driveHasPassword = hasPassword) }
    }

    fun recordDriveBackupSuccess(at: Long, encrypted: Boolean) {
        update {
            it.copy(
                driveLastBackupAt = at,
                driveLastStatus = DriveStatus.SUCCESS,
                driveLastMessage = "",
                driveLastEncrypted = encrypted,
            )
        }
    }

    fun recordDriveBackupIssue(status: String, message: String) {
        update { it.copy(driveLastStatus = status, driveLastMessage = message) }
    }

    fun clearDriveConnection() {
        secureStore.clearDrivePassword()
        update {
            it.copy(
                driveConnected = false,
                driveEmail = "",
                driveAutoBackup = false,
                driveEncrypt = false,
                driveHasPassword = false,
                driveLastBackupAt = 0L,
                driveLastStatus = DriveStatus.IDLE,
                driveLastMessage = "",
                driveLastEncrypted = false,
            )
        }
    }

    private companion object {
        const val PREFS_NAME = "faro_settings"
        const val KEY_CURRENCY = "base_currency"
        const val KEY_THEME = "theme_mode"
        const val KEY_DRIVE_CONNECTED = "drive_connected"
        const val KEY_DRIVE_EMAIL = "drive_email"
        const val KEY_DRIVE_AUTO = "drive_auto"
        const val KEY_DRIVE_ENCRYPT = "drive_encrypt"
        const val KEY_DRIVE_LAST_AT = "drive_last_at"
        const val KEY_DRIVE_LAST_STATUS = "drive_last_status"
        const val KEY_DRIVE_LAST_MESSAGE = "drive_last_message"
        const val KEY_DRIVE_LAST_ENCRYPTED = "drive_last_encrypted"
        const val KEY_AUTO_PRICES = "auto_price_updates"
        const val KEY_RELOCK_TIMEOUT = "relock_timeout"
    }
}
