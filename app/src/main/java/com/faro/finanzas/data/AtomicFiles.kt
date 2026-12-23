package com.faro.finanzas.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Small atomic-write helper shared by local data files:
 * write and fsync a sibling temporary file, then move it over the target.
 * Falls back to a plain rename/copy only when the filesystem cannot do an atomic move.
 */
internal object AtomicFiles {
    fun write(file: File, bytes: ByteArray) {
        val target = file.absoluteFile
        val dir = target.parentFile ?: throw IOException("No se pudo preparar el destino.")
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
            throw IOException("No se pudo preparar el directorio de datos.")
        }
        val tmp = File(dir, "${target.name}.tmp")
        try {
            FileOutputStream(tmp).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            moveIntoPlace(tmp, target)
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            throw e
        }
    }

    private fun moveIntoPlace(tmp: File, target: File) {
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
            return
        } catch (e: AtomicMoveNotSupportedException) {
            // Try a normal replace below.
        } catch (e: UnsupportedOperationException) {
            // Try a normal replace below.
        } catch (e: IOException) {
            // Some Android filesystems reject atomic flags; fall back safely.
        }
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
            return
        } catch (e: IOException) {
            // Last resort: replace through a rename/copy.
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }
}
