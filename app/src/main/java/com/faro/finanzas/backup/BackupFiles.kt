package com.faro.finanzas.backup

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Helpers for reading and writing backup files through the Storage Access Framework. */
object BackupFiles {
    fun readBytes(context: Context, uri: Uri, maxBytes: Int = BackupCodec.MAX_BACKUP_BYTES): ByteArray {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("No se pudo abrir el archivo.")
        input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw IOException("El archivo es demasiado grande para ser una copia de Faro.")
                }
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        }
    }

    fun writeBytes(context: Context, uri: Uri, bytes: ByteArray) {
        val output = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("No se pudo abrir el archivo de destino.")
        output.use { stream ->
            stream.write(bytes)
            stream.flush()
        }
    }

    fun displayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    fun suggestedFileName(encrypted: Boolean, now: LocalDateTime = LocalDateTime.now()): String {
        val stamp = now.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
        return if (encrypted) {
            "faro-copia-cifrada-$stamp.json"
        } else {
            "faro-copia-$stamp.json"
        }
    }
}
