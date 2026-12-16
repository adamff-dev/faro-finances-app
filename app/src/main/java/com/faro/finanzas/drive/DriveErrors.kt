package com.faro.finanzas.drive

import com.google.android.gms.common.api.ApiException
import java.io.IOException

class DriveUnauthorizedException : IOException("El acceso a Google Drive ha caducado.")

class DriveApiException(val httpCode: Int, val apiMessage: String) : IOException(apiMessage)

class DriveAuthException(message: String) : Exception(message)

/** Translates Play Services / AuthorizationClient failures into useful Spanish messages. */
fun friendlyGoogleAuthError(error: Throwable): String {
    val code = (error as? ApiException)?.statusCode
    return when (code) {
        10, 28444 ->
            "Google Drive no está configurado para esta instalación (error 10). " +
                "Registra la app y su huella SHA-1 en Google Cloud; los pasos están en el README."
        7 ->
            "Sin conexión a internet. Revisa tu red e inténtalo de nuevo."
        12501, 16 ->
            "Autorización cancelada."
        12500 ->
            "No se pudo iniciar sesión con Google. Comprueba que hay una cuenta de Google en el dispositivo."
        4 ->
            "No hay ninguna cuenta de Google disponible en el dispositivo."
        17 ->
            "Google tardó demasiado en responder. Inténtalo de nuevo."
        else -> {
            if (code != null) {
                "No se pudo conectar con Google Drive (error $code)."
            } else {
                error.message?.takeIf { it.isNotBlank() } ?: "No se pudo conectar con Google Drive."
            }
        }
    }
}
