package com.faro.finanzas.drive

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task

/**
 * Google authorization without a backend: only short-lived access tokens are used,
 * requested on demand by AuthorizationClient. The Android OAuth client for this
 * package + signing SHA-1 must exist in Google Cloud (see README).
 */
class DriveAuthManager(context: Context) {
    private val appContext = context.applicationContext

    private fun buildRequest(): AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(
            listOf(
                Scope(SCOPE_DRIVE_FILE),
                Scope(SCOPE_OPENID),
                Scope(SCOPE_EMAIL),
            ),
        )
        .build()

    fun authorize(): Task<AuthorizationResult> =
        Identity.getAuthorizationClient(appContext).authorize(buildRequest())

    fun resultFromIntent(data: Intent?): AuthorizationResult =
        Identity.getAuthorizationClient(appContext).getAuthorizationResultFromIntent(data)

    fun clearToken(token: String) {
        runCatching {
            Identity.getAuthorizationClient(appContext)
                .clearToken(ClearTokenRequest.builder().setToken(token).build())
        }
    }

    companion object {
        const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
        const val SCOPE_OPENID = "openid"
        const val SCOPE_EMAIL = "email"
    }
}
