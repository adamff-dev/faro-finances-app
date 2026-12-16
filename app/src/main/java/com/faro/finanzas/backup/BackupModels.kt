package com.faro.finanzas.backup

import com.faro.finanzas.model.Asset
import kotlinx.serialization.Serializable

@Serializable
data class BackupPayload(
    val baseCurrency: String = "EUR",
    val assets: List<Asset> = emptyList(),
)

@Serializable
data class BackupDocument(
    val format: String,
    val version: Int,
    val createdAt: Long = 0L,
    val encrypted: Boolean = false,
    /** Present only in unencrypted backups. */
    val payload: BackupPayload? = null,
    /** Encryption metadata. Present only when [encrypted] is true. */
    val kdf: String? = null,
    val iterations: Int? = null,
    val salt: String? = null,
    val cipher: String? = null,
    val iv: String? = null,
    val ciphertext: String? = null,
)
