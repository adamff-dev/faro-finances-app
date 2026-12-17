package com.faro.finanzas.data

import android.content.Context
import android.util.Log
import com.faro.finanzas.model.Asset
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class PortfolioFile(val assets: List<Asset> = emptyList())

/**
 * Stores the portfolio as an atomic local file. Nothing leaves the device from here.
 * When data protection is active, the file is encrypted with the active data key.
 */
class PortfolioRepository internal constructor(
    private val filesDir: File,
    private val protection: LocalFileProtection? = null,
) {
    constructor(context: Context, protection: LocalFileProtection? = null) :
        this(context.applicationContext.filesDir, protection)

    private val file = File(filesDir, FILE_NAME)
    private val aad = VaultCrypto.fileAad(FILE_NAME)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        prettyPrint = true
    }
    private val mutex = Mutex()

    private val _assets = MutableStateFlow(
        if (protection?.isLocked == true) emptyList() else load(),
    )
    val assets: StateFlow<List<Asset>> = _assets.asStateFlow()

    /** Reloads the stored portfolio after unlocking the app. */
    suspend fun reloadFromDisk() = mutex.withLock {
        val next = if (protection?.isLocked == true) emptyList() else load()
        _assets.value = if (protection?.isLocked == true) emptyList() else next
    }

    /** Drops in-memory data while the app is locked. */
    suspend fun clearMemory() = mutex.withLock {
        _assets.value = emptyList()
    }

    /** Best-effort synchronous drop used when the ViewModel is destroyed. */
    fun clearMemoryNow() {
        _assets.value = emptyList()
    }

    private fun load(): List<Asset> {
        if (!file.exists()) return emptyList()
        return try {
            val raw = file.readBytes()
            val bytes = LocalFileCodec.decodeForRead(raw, aad, protection) ?: return emptyList()
            json.decodeFromString<PortfolioFile>(bytes.toString(Charsets.UTF_8)).assets
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo leer la cartera local", e)
            runCatching {
                file.copyTo(File(filesDir, "portfolio.corrupt.bak"), overwrite = true)
            }
            emptyList()
        }
    }

    suspend fun replaceAll(assets: List<Asset>) = mutex.withLock {
        if (protection?.isLocked == true) return@withLock
        write(assets)
        if (protection?.isLocked == true) return@withLock
        _assets.value = assets
    }

    /** Atomically transforms the latest stored portfolio (e.g. to re-denominate currency). */
    suspend fun transformAll(transform: (List<Asset>) -> List<Asset>) = mutate(transform)

    suspend fun upsert(asset: Asset) = mutate { current ->
        if (current.any { it.id == asset.id }) {
            current.map { if (it.id == asset.id) asset else it }
        } else {
            current + asset
        }
    }

    suspend fun delete(assetId: String) = mutate { current ->
        current.filterNot { it.id == assetId }
    }

    /** Applies [transform] to the latest version of one asset and returns the stored result. */
    suspend fun mutateAsset(assetId: String, transform: (Asset) -> Asset): Asset? = mutex.withLock {
        if (protection?.isLocked == true) return@withLock null
        val current = _assets.value.firstOrNull { it.id == assetId } ?: return@withLock null
        val updated = transform(current)
        val next = _assets.value.map { if (it.id == assetId) updated else it }
        write(next)
        if (protection?.isLocked == true) return@withLock null
        _assets.value = next
        updated
    }

    private suspend fun mutate(transform: (List<Asset>) -> List<Asset>) = mutex.withLock {
        if (protection?.isLocked == true) return@withLock
        val next = transform(_assets.value)
        write(next)
        if (protection?.isLocked == true) return@withLock
        _assets.value = next
    }

    /** Re-writes the current portfolio using the active protection (used on enable/unlock migration). */
    suspend fun rewriteForCurrentProtection() = mutex.withLock {
        write(_assets.value)
    }

    /** Re-writes the current portfolio as readable JSON (used before disabling protection). */
    suspend fun rewritePlaintext() = mutex.withLock {
        write(_assets.value, forcePlain = true)
    }

    private suspend fun write(assets: List<Asset>, forcePlain: Boolean = false) = withContext(Dispatchers.IO) {
        val content = json.encodeToString(PortfolioFile(assets = assets))
        val bytes = LocalFileCodec.encodeForWrite(
            plainBytes = content.toByteArray(Charsets.UTF_8),
            aad = aad,
            protection = protection,
            forcePlain = forcePlain,
        )
        val tmp = File(filesDir, "$FILE_NAME.tmp")
        FileOutputStream(tmp).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    private companion object {
        const val TAG = "PortfolioRepository"
        const val FILE_NAME = "portfolio.json"
    }
}
