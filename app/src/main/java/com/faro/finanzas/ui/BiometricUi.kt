package com.faro.finanzas.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.faro.finanzas.R
import javax.crypto.Cipher

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Shows the platform biometric prompt for a Keystore-authorized Cipher.
 * The app is Spanish-only, so the fallback error message is Spanish too.
 */
fun showBiometricPrompt(
    activity: Activity,
    cipher: Cipher,
    title: String,
    subtitle: String,
    onSuccess: () -> Unit,
    onCancel: () -> Unit,
    onError: (String) -> Unit,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
        onError(activity.getString(R.string.ui_biometric_requires_android_9))
        return
    }
    val executor = ContextCompat.getMainExecutor(activity)
    var finished = false
    fun finishOnce(action: () -> Unit) {
        if (!finished) {
            finished = true
            action()
        }
    }
    val callback = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
            finishOnce(onSuccess)
        }

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
            when (errorCode) {
                BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
                BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
                -> finishOnce(onCancel)

                BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS -> finishOnce {
                    onError(activity.getString(R.string.ui_biometric_no_biometrics))
                }

                BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT,
                BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT,
                -> finishOnce {
                    onError(activity.getString(R.string.ui_biometric_lockout))
                }

                BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE,
                BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT,
                -> finishOnce {
                    onError(activity.getString(R.string.ui_biometric_hw_unavailable))
                }

                BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT -> finishOnce {
                    onError(activity.getString(R.string.ui_biometric_timeout))
                }

                else -> finishOnce {
                    onError(activity.getString(R.string.ui_biometric_failed))
                }
            }
        }
    }
    try {
        val builder = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButton(activity.getString(R.string.action_cancel), executor) { _, _ -> finishOnce(onCancel) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        }
        val prompt = builder.build()
        prompt.authenticate(
            BiometricPrompt.CryptoObject(cipher),
            CancellationSignal(),
            executor,
            callback,
        )
    } catch (e: Exception) {
        onError(activity.getString(R.string.ui_biometric_prompt_open_error))
    }
}
