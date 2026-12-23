package com.faro.finanzas.data

import android.content.Context
import androidx.core.content.edit

/** Persists progressive password lockout after repeated failed attempts. */
internal class ProtectionAttemptTracker(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var failedAttempts = prefs.getInt(KEY_FAILED_ATTEMPTS, 0)
    private var blockedUntil = prefs.getLong(KEY_BLOCKED_UNTIL, 0L)

    fun lockoutRemainingMs(now: Long = System.currentTimeMillis()): Long =
        (blockedUntil - now).coerceAtLeast(0L)

    fun lockoutMessage(remainingMs: Long): String {
        val seconds = ((remainingMs + 999) / 1000).coerceAtLeast(1)
        return "Demasiados intentos fallidos. Espera $seconds s antes de volver a intentarlo."
    }

    fun registerFailedAttempt(): String {
        failedAttempts += 1
        val delay = lockoutDelayMs(failedAttempts)
        if (delay > 0) {
            blockedUntil = System.currentTimeMillis() + delay
        }
        persist()
        return if (delay > 0) {
            "Contraseña incorrecta. Espera ${delay / 1000} s antes de volver a intentarlo."
        } else {
            "Contraseña incorrecta. Inténtalo de nuevo."
        }
    }

    fun clearFailedAttempts() {
        failedAttempts = 0
        blockedUntil = 0L
        prefs.edit(commit = true) { clear() }
    }

    private fun lockoutDelayMs(attempts: Int): Long {
        if (attempts < MAX_FREE_ATTEMPTS) return 0L
        val exponent = (attempts - MAX_FREE_ATTEMPTS).coerceAtMost(6)
        return (BASE_LOCKOUT_MS shl exponent).coerceAtMost(MAX_LOCKOUT_MS)
    }

    private fun persist() {
        prefs.edit(commit = true) {
            putInt(KEY_FAILED_ATTEMPTS, failedAttempts)
            putLong(KEY_BLOCKED_UNTIL, blockedUntil)
        }
    }

    private companion object {
        const val PREFS = "faro_lock_attempts"
        const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        const val KEY_BLOCKED_UNTIL = "blocked_until"
        const val MAX_FREE_ATTEMPTS = 3
        const val BASE_LOCKOUT_MS = 5_000L
        const val MAX_LOCKOUT_MS = 5 * 60_000L
    }
}
