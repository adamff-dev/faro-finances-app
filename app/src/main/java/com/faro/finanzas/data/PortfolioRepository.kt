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

/** Stores the portfolio as an atomic local JSON file. Nothing leaves the device from here. */
class PortfolioRepository(context: Context) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "portfolio.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        prettyPrint = true
    }
    private val mutex = Mutex()

    private val _assets = MutableStateFlow(load())
    val assets: StateFlow<List<Asset>> = _assets.asStateFlow()

    private fun load(): List<Asset> {
        if (!file.exists()) return emptyList()
        return try {
            json.decodeFromString<PortfolioFile>(file.readText(Charsets.UTF_8)).assets
        } catch (e: Exception) {
            Log.e("PortfolioRepository", "No se pudo leer la cartera local", e)
            runCatching {
                file.copyTo(File(appContext.filesDir, "portfolio.corrupt.bak"), overwrite = true)
            }
            emptyList()
        }
    }

    suspend fun replaceAll(assets: List<Asset>) = mutex.withLock {
        write(assets)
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
        val current = _assets.value.firstOrNull { it.id == assetId } ?: return@withLock null
        val updated = transform(current)
        val next = _assets.value.map { if (it.id == assetId) updated else it }
        write(next)
        _assets.value = next
        updated
    }

    private suspend fun mutate(transform: (List<Asset>) -> List<Asset>) = mutex.withLock {
        val next = transform(_assets.value)
        write(next)
        _assets.value = next
    }

    private suspend fun write(assets: List<Asset>) = withContext(Dispatchers.IO) {
        val content = json.encodeToString(PortfolioFile(assets = assets))
        val tmp = File(appContext.filesDir, "portfolio.json.tmp")
        FileOutputStream(tmp).use { output ->
            output.write(content.toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }
}
