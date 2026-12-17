package com.faro.finanzas.backup

import com.faro.finanzas.domain.IsinValidator
import com.faro.finanzas.domain.PortfolioMath
import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.model.AssetIcons
import com.faro.finanzas.model.Purchase
import com.faro.finanzas.util.Currencies
import com.faro.finanzas.util.DecimalInput
import java.math.BigDecimal
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.time.LocalDate
import java.util.Base64
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class BackupFormatException(message: String) : Exception(message)

class BackupPasswordRequiredException :
    Exception("Esta copia está cifrada. Introduce la contraseña para importarla.")

class BackupWrongPasswordException :
    Exception("Contraseña incorrecta o archivo dañado.")

/**
 * Creates and reads Faro backup files. Unencrypted backups are readable JSON;
 * encrypted backups wrap an AES-256-GCM ciphertext whose key is derived from
 * the password with PBKDF2-HMAC-SHA256.
 */
object BackupCodec {
    const val FORMAT = "faro-backup"
    const val VERSION = 1
    const val MAX_BACKUP_BYTES = 10 * 1024 * 1024
    const val EXPORT_ITERATIONS = 310_000
    const val MIN_PASSWORD_LENGTH = 8

    const val KDF = "PBKDF2WithHmacSHA256"
    const val CIPHER = "AES-256-GCM"
    const val MIN_ITERATIONS = 10_000
    const val MAX_ITERATIONS = 2_000_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val AAD = "faro-backup:v1"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val prettyJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        prettyPrint = true
    }

    fun encodePlain(assets: List<Asset>, baseCurrency: String, createdAt: Long): ByteArray {
        val payload = BackupPayload(baseCurrency = baseCurrency, assets = assets)
        val document = BackupDocument(
            format = FORMAT,
            version = VERSION,
            createdAt = createdAt,
            encrypted = false,
            payload = payload,
        )
        return prettyJson.encodeToString(document).toByteArray(Charsets.UTF_8)
    }

    fun encodeEncrypted(
        assets: List<Asset>,
        baseCurrency: String,
        password: String,
        createdAt: Long,
        random: SecureRandom = SecureRandom(),
    ): ByteArray {
        require(password.isNotEmpty()) { "La contraseña no puede estar vacía" }
        val payload = BackupPayload(baseCurrency = baseCurrency, assets = assets)
        val payloadBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)

        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val key = deriveKey(password, salt, EXPORT_ITERATIONS)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(AAD.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(payloadBytes)

        val document = BackupDocument(
            format = FORMAT,
            version = VERSION,
            createdAt = createdAt,
            encrypted = true,
            kdf = KDF,
            iterations = EXPORT_ITERATIONS,
            salt = Base64.getEncoder().encodeToString(salt),
            cipher = CIPHER,
            iv = Base64.getEncoder().encodeToString(iv),
            ciphertext = Base64.getEncoder().encodeToString(ciphertext),
        )
        return prettyJson.encodeToString(document).toByteArray(Charsets.UTF_8)
    }

    /**
     * @throws BackupPasswordRequiredException when the backup is encrypted and no password was given.
     * @throws BackupWrongPasswordException when the password cannot decrypt the ciphertext.
     * @throws BackupFormatException for any other malformed or unsupported backup.
     */
    fun decode(bytes: ByteArray, password: String? = null): BackupPayload {
        if (bytes.isEmpty()) throw BackupFormatException("El archivo está vacío.")
        if (bytes.size > MAX_BACKUP_BYTES) {
            throw BackupFormatException("El archivo es demasiado grande para ser una copia de Faro.")
        }
        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        if (text.isBlank()) throw BackupFormatException("El archivo está vacío.")

        val document = try {
            json.decodeFromString<BackupDocument>(text)
        } catch (e: SerializationException) {
            throw BackupFormatException("El archivo no es una copia válida de Faro.")
        } catch (e: IllegalArgumentException) {
            throw BackupFormatException("El archivo no es una copia válida de Faro.")
        }

        if (document.format != FORMAT) {
            throw BackupFormatException("El archivo no es una copia válida de Faro.")
        }
        if (document.version > VERSION) {
            throw BackupFormatException("La copia se creó con una versión más reciente de Faro.")
        }
        if (document.version < 1) {
            throw BackupFormatException("La versión de la copia no es compatible.")
        }

        val payload = if (document.encrypted) {
            decryptPayload(document, password)
        } else {
            document.payload ?: throw BackupFormatException("La copia no contiene datos.")
        }
        return validateAndSanitize(payload)
    }

    private fun decryptPayload(document: BackupDocument, password: String?): BackupPayload {
        if (password == null) throw BackupPasswordRequiredException()
        if (password.isEmpty()) throw BackupWrongPasswordException()

        val kdf = document.kdf
        val cipherName = document.cipher
        val iterations = document.iterations
        val saltText = document.salt
        val ivText = document.iv
        val ciphertextText = document.ciphertext
        if (kdf != KDF || cipherName != CIPHER || iterations == null ||
            saltText == null || ivText == null || ciphertextText == null
        ) {
            throw BackupFormatException("La copia cifrada está incompleta o dañada.")
        }
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) {
            throw BackupFormatException("La copia cifrada usa parámetros no compatibles.")
        }

        val salt = decodeBase64(saltText)
        val iv = decodeBase64(ivText)
        val ciphertext = decodeBase64(ciphertextText)
        if (salt.size < 8 || iv.size != IV_BYTES || ciphertext.isEmpty()) {
            throw BackupFormatException("La copia cifrada está dañada.")
        }

        val plainBytes = try {
            val key = deriveKey(password, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(AAD.toByteArray(Charsets.UTF_8))
            cipher.doFinal(ciphertext)
        } catch (e: AEADBadTagException) {
            throw BackupWrongPasswordException()
        } catch (e: GeneralSecurityException) {
            throw BackupFormatException("No se pudo descifrar la copia.")
        } catch (e: IllegalArgumentException) {
            throw BackupFormatException("La copia cifrada está dañada.")
        }

        return try {
            json.decodeFromString<BackupPayload>(plainBytes.toString(Charsets.UTF_8))
        } catch (e: SerializationException) {
            throw BackupFormatException("Los datos descifrados no tienen el formato esperado.")
        } catch (e: IllegalArgumentException) {
            throw BackupFormatException("Los datos descifrados no tienen el formato esperado.")
        }
    }

    private fun decodeBase64(text: String): ByteArray = try {
        Base64.getDecoder().decode(text.trim())
    } catch (e: IllegalArgumentException) {
        throw BackupFormatException("La copia cifrada está dañada.")
    }

    private fun deriveKey(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /** Validates every value and normalizes the payload so corrupted backups never reach the UI. */
    fun validateAndSanitize(payload: BackupPayload): BackupPayload {
        if (payload.baseCurrency !in Currencies.codes) {
            throw BackupFormatException("La copia usa una moneda principal no compatible.")
        }
        if (payload.assets.size > 50_000) {
            throw BackupFormatException("La copia contiene demasiados activos.")
        }

        val assetIds = mutableSetOf<String>()
        val purchaseIds = mutableSetOf<String>()

        val assets = payload.assets.map { asset ->
            val name = asset.name.trim()
            if (name.isEmpty()) {
                throw BackupFormatException("La copia contiene un activo sin nombre.")
            }
            if (name.length > 120) {
                throw BackupFormatException("El nombre de un activo es demasiado largo.")
            }
            val symbol = sanitizeSymbol(asset.category, asset.symbol)
            val unitPriced = asset.category.isUnitPriced
            val currentPrice = if (unitPriced) {
                amount(asset.currentPrice, "El precio actual de «$name» no es válido.")
            } else {
                PortfolioMath.ONE
            }

            if (asset.purchases.isEmpty()) {
                throw BackupFormatException("El activo «$name» no tiene ninguna compra.")
            }
            if (asset.purchases.size > 10_000) {
                throw BackupFormatException("El activo «$name» tiene demasiadas compras.")
            }

            val purchases = asset.purchases.map { purchase ->
                val quantity = amount(purchase.quantity, "La cantidad de «$name» no es válida.")
                if (quantity.signum() <= 0) {
                    throw BackupFormatException("La cantidad de «$name» debe ser mayor que cero.")
                }
                val unitPrice = if (unitPriced) {
                    amount(purchase.unitPrice, "El precio de compra de «$name» no es válido.")
                } else {
                    PortfolioMath.ONE
                }
                val fee = if (unitPriced) {
                    amount(purchase.fee, "La comisión de «$name» no es válida.")
                } else {
                    PortfolioMath.ZERO
                }
                val date = try {
                    LocalDate.parse(purchase.date).toString()
                } catch (e: Exception) {
                    throw BackupFormatException("La fecha de una compra de «$name» no es válida.")
                }
                val note = purchase.note.trim().take(200)
                val id = purchase.id.takeIf { it.isNotBlank() && it.length <= 100 && purchaseIds.add(it) }
                    ?: UUID.randomUUID().toString().also(purchaseIds::add)
                Purchase(
                    id = id,
                    quantity = quantity,
                    unitPrice = unitPrice,
                    fee = fee,
                    date = date,
                    note = note,
                )
            }

            val id = asset.id.takeIf { it.isNotBlank() && it.length <= 100 && assetIds.add(it) }
                ?: UUID.randomUUID().toString().also(assetIds::add)

            val isin = if (asset.category == AssetCategory.ETF) {
                IsinValidator.normalize(asset.isin).takeIf { IsinValidator.isValid(it) }.orEmpty()
            } else {
                ""
            }
            val priceUpdatedAt = if (unitPriced) asset.priceUpdatedAt.coerceAtLeast(0L) else 0L
            val priceSource = if (unitPriced && priceUpdatedAt > 0L) {
                asset.priceSource.trim().take(60)
            } else {
                ""
            }

            Asset(
                id = id,
                name = name,
                symbol = symbol,
                category = asset.category,
                currentPrice = currentPrice,
                purchases = purchases,
                isin = isin,
                priceUpdatedAt = priceUpdatedAt,
                priceSource = priceSource,
                iconKey = AssetIcons.sanitize(asset.iconKey),
                includeInTotals = asset.includeInTotals,
                sortOrder = asset.sortOrder?.takeIf { it >= 0 },
            )
        }

        return BackupPayload(baseCurrency = payload.baseCurrency, assets = assets)
    }

    private fun amount(value: BigDecimal, errorMessage: String): BigDecimal {
        if (!DecimalInput.fitsLimits(value)) throw BackupFormatException(errorMessage)
        return PortfolioMath.clean(value)
    }

    private fun sanitizeSymbol(category: AssetCategory, raw: String): String {
        val trimmed = raw.trim()
        return when (category) {
            AssetCategory.FUND -> IsinValidator.normalize(trimmed)
            AssetCategory.ETF, AssetCategory.CRYPTO -> trimmed.uppercase().take(24)
            AssetCategory.FIAT, AssetCategory.DEPOSIT, AssetCategory.OTHER -> trimmed.take(60)
        }
    }
}
