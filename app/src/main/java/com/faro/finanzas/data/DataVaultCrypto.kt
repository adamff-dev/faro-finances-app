package com.faro.finanzas.data

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class ProtectionMethod(val label: String) {
    PASSWORD("Contraseña"),
    BIOMETRIC("Huella"),
}

/** Read-only view of the local protection used by the encrypted data stores. */
interface LocalFileProtection {
    val isProtected: Boolean
    val isLocked: Boolean

    /** Returns the active data key when local files must be encrypted, or null otherwise. */
    fun dataKey(): ByteArray?
}

sealed interface ProtectionState {
    data object Unprotected : ProtectionState

    data class Locked(
        val method: ProtectionMethod?,
        val error: String? = null,
        /** True when a fingerprint can also unlock the app. */
        val biometricEnabled: Boolean = false,
        /** True for old fingerprint-only metadata that still needs a password fallback. */
        val legacyBiometricOnly: Boolean = false,
    ) : ProtectionState

    data class Unlocked(
        val method: ProtectionMethod,
        /** True when a fingerprint can also unlock the app. */
        val biometricEnabled: Boolean = false,
        /** True for old fingerprint-only metadata until a password is configured. */
        val needsPasswordSetup: Boolean = false,
    ) : ProtectionState
}

sealed interface VaultResult {
    data object Success : VaultResult
    data class Failure(val message: String) : VaultResult
}

class WrongVaultSecretException : Exception("Contraseña incorrecta.")

class VaultFormatException(message: String) : Exception(message)

@Serializable
data class ProtectionMetadata(
    val version: Int = VaultCrypto.VERSION,
    val method: String = ProtectionMethod.PASSWORD.name,
    val kdf: String = VaultCrypto.KDF,
    val iterations: Int = VaultCrypto.ITERATIONS,
    val salt: String = "",
    /** Data key wrapped with the password-derived key (or the biometric key in v1). */
    val wrappedKey: String = "",
    /**
     * Additional wrap of the data key with the Android Keystore biometric key.
     * Only present when fingerprint unlock is enabled alongside a password.
     */
    val biometricWrappedKey: String = "",
) {
    val hasBiometricWrap: Boolean
        get() = biometricWrappedKey.isNotBlank() ||
            (version == 1 && method.equals(ProtectionMethod.BIOMETRIC.name, ignoreCase = true))
}

/**
 * Pure cryptographic helpers for local data protection:
 * - a random AES-256 data key encrypts local files with AES-GCM;
 * - with a password, the data key is wrapped by a PBKDF2-derived key;
 * - with biometrics, the data key is wrapped by an Android Keystore key that
 *   requires user authentication for every use.
 */
object VaultCrypto {
    const val VERSION = 2
    const val KDF = "PBKDF2WithHmacSHA256"
    const val CIPHER = "AES/GCM/NoPadding"

    /** Current PBKDF2 work factor. Old metadata keeps its own value and is upgraded on unlock. */
    const val ITERATIONS = 600_000
    const val MIN_PASSWORD_LENGTH = 8
    const val MIN_ITERATIONS = 10_000
    const val MAX_ITERATIONS = 2_000_000
    const val KEY_BYTES = 32
    const val SALT_BYTES = 16
    const val IV_BYTES = 12
    const val TAG_BITS = 128
    const val FILE_MAGIC = "FAROENC1"
    const val WRAP_AAD = "faro-local:v1:dek"
    private const val AAD_PREFIX = "faro-local:v1:"

    private val magicBytes = FILE_MAGIC.toByteArray(Charsets.US_ASCII)

    fun fileAad(fileName: String): String = "$AAD_PREFIX$fileName"

    fun randomBytes(size: Int, random: SecureRandom = SecureRandom()): ByteArray =
        ByteArray(size).also(random::nextBytes)

    fun randomDataKey(random: SecureRandom = SecureRandom()): ByteArray =
        randomBytes(KEY_BYTES, random)

    fun deriveKey(password: String, salt: ByteArray, iterations: Int = ITERATIONS): SecretKey {
        require(password.isNotEmpty()) { "La contraseña no puede estar vacía." }
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BYTES * 8)
        return try {
            val raw = SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
            SecretKeySpec(raw, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun wrapDataKey(
        kek: SecretKey,
        dataKey: ByteArray,
        random: SecureRandom = SecureRandom(),
    ): ByteArray {
        val iv = randomBytes(IV_BYTES, random)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, kek, GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(WRAP_AAD.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(dataKey)
        return encodeWrappedKey(iv, ciphertext)
    }

    fun unwrapDataKey(kek: SecretKey, wrapped: ByteArray): ByteArray {
        val (iv, ciphertext) = decodeWrappedKey(wrapped)
        return try {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, kek, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(WRAP_AAD.toByteArray(Charsets.UTF_8))
            cipher.doFinal(ciphertext)
        } catch (e: AEADBadTagException) {
            throw WrongVaultSecretException()
        } catch (e: GeneralSecurityException) {
            throw VaultFormatException("No se pudo descifrar la clave de datos.")
        }
    }

    fun isEncrypted(data: ByteArray): Boolean =
        data.size >= magicBytes.size && magicBytes.indices.all { data[it] == magicBytes[it] }

    fun encryptData(
        dataKey: ByteArray,
        plaintext: ByteArray,
        aad: String,
        random: SecureRandom = SecureRandom(),
    ): ByteArray {
        val iv = randomBytes(IV_BYTES, random)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(dataKey, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext)
        return magicBytes + iv + ciphertext
    }

    fun decryptData(dataKey: ByteArray, encrypted: ByteArray, aad: String): ByteArray {
        if (!isEncrypted(encrypted)) throw VaultFormatException("El archivo no está cifrado.")
        if (encrypted.size <= magicBytes.size + IV_BYTES) {
            throw VaultFormatException("El archivo cifrado está dañado.")
        }
        val iv = encrypted.copyOfRange(magicBytes.size, magicBytes.size + IV_BYTES)
        val ciphertext = encrypted.copyOfRange(magicBytes.size + IV_BYTES, encrypted.size)
        return try {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(dataKey, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            cipher.doFinal(ciphertext)
        } catch (e: AEADBadTagException) {
            throw VaultFormatException("No se pudo descifrar el archivo de datos.")
        } catch (e: GeneralSecurityException) {
            throw VaultFormatException("No se pudo descifrar el archivo de datos.")
        }
    }

    fun encodeWrappedKey(iv: ByteArray, ciphertext: ByteArray): ByteArray = iv + ciphertext

    fun decodeWrappedKey(wrapped: ByteArray): Pair<ByteArray, ByteArray> {
        if (wrapped.size <= IV_BYTES) throw VaultFormatException("La clave protegida está dañada.")
        return wrapped.copyOfRange(0, IV_BYTES) to wrapped.copyOfRange(IV_BYTES, wrapped.size)
    }
}

/** JSON codec and validation for the small local protection metadata file. */
object ProtectionMetadataCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun encode(metadata: ProtectionMetadata): String = json.encodeToString(metadata)

    fun decode(text: String): ProtectionMetadata {
        val raw = try {
            json.decodeFromString<ProtectionMetadata>(text)
        } catch (e: SerializationException) {
            throw VaultFormatException("La configuración de protección no es válida.")
        } catch (e: IllegalArgumentException) {
            throw VaultFormatException("La configuración de protección no es válida.")
        }
        return validate(raw)
    }

    fun validate(metadata: ProtectionMetadata): ProtectionMetadata {
        if (metadata.version !in 1..VaultCrypto.VERSION) {
            throw VaultFormatException("La versión de protección no es compatible.")
        }
        val method = ProtectionMethod.entries.firstOrNull {
            it.name.equals(metadata.method, ignoreCase = true)
        } ?: throw VaultFormatException("El método de protección no es válido.")
        val wrapped = decodeBase64(metadata.wrappedKey)
        VaultCrypto.decodeWrappedKey(wrapped)
        if (metadata.version == 1 && method == ProtectionMethod.BIOMETRIC) {
            // Legacy fingerprint-only format: the single wrapped key is the biometric wrap.
            return metadata.copy(method = method.name, version = 1)
        }
        if (metadata.version == 1 || method == ProtectionMethod.PASSWORD) {
            if (metadata.kdf != VaultCrypto.KDF) {
                throw VaultFormatException("La derivación de clave no es compatible.")
            }
            if (metadata.iterations !in VaultCrypto.MIN_ITERATIONS..VaultCrypto.MAX_ITERATIONS) {
                throw VaultFormatException("Los parámetros de protección no son válidos.")
            }
            val salt = decodeBase64(metadata.salt)
            if (salt.size < 8) throw VaultFormatException("La sal de protección no es válida.")
        }
        if (method == ProtectionMethod.BIOMETRIC && metadata.version >= 2) {
            throw VaultFormatException("La protección con huella necesita una contraseña de respaldo.")
        }
        if (metadata.biometricWrappedKey.isNotBlank()) {
            val biometric = decodeBase64(metadata.biometricWrappedKey)
            VaultCrypto.decodeWrappedKey(biometric)
        }
        return metadata.copy(method = method.name)
    }

    fun decodeBase64(text: String): ByteArray = try {
        Base64.getDecoder().decode(text)
    } catch (e: IllegalArgumentException) {
        throw VaultFormatException("Los datos de protección están dañados.")
    }

    fun encodeBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
}

/** Shared file-level rules so the portfolio and the quote cache encrypt identically. */
object LocalFileCodec {
    fun encodeForWrite(
        plainBytes: ByteArray,
        aad: String,
        protection: LocalFileProtection?,
        forcePlain: Boolean = false,
    ): ByteArray {
        if (forcePlain || protection?.isProtected != true) return plainBytes
        if (protection.isLocked) throw IllegalStateException("Los datos están bloqueados.")
        val key = protection.dataKey() ?: throw IllegalStateException("Los datos están bloqueados.")
        return VaultCrypto.encryptData(key, plainBytes, aad)
    }

    /**
     * Returns plaintext bytes, or null when the file is encrypted and the key is not
     * available yet (locked or unavailable protection).
     */
    fun decodeForRead(
        rawBytes: ByteArray,
        aad: String,
        protection: LocalFileProtection?,
    ): ByteArray? {
        if (!VaultCrypto.isEncrypted(rawBytes)) {
            return if (protection?.isLocked == true) null else rawBytes
        }
        val key = protection?.dataKey() ?: return null
        return VaultCrypto.decryptData(key, rawBytes, aad)
    }
}
