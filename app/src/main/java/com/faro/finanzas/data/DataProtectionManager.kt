package com.faro.finanzas.data

import android.content.Context
import android.hardware.fingerprint.FingerprintManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Protects local user data at rest with a random AES-256 data key.
 *
 * - Password mode wraps the data key with PBKDF2-HMAC-SHA256 + AES-GCM.
 * - Biometric mode wraps the data key with a non-exportable Android Keystore key
 *   that requires fingerprint authentication for every use.
 *
 * Local data files are encrypted with the data key while the app is unlocked.
 * Locking clears the key from memory. Metadata (salt, wrapped key) lives in
 * `faro_lock.json` and contains no recoverable secret on its own.
 */
class DataProtectionManager(context: Context) : LocalFileProtection {
    private val appContext = context.applicationContext
    private val metadataFile = File(appContext.filesDir, METADATA_FILE_NAME)
    private val keyLock = Any()

    @Volatile
    private var dataKeyBytes: ByteArray? = null
    @Volatile
    private var writesSuspended = false
    private var metadata: ProtectionMetadata? = null
    private var pendingEnrollmentKey: ByteArray? = null

    private val _state = MutableStateFlow<ProtectionState>(ProtectionState.Unprotected)
    val state: StateFlow<ProtectionState> = _state.asStateFlow()

    init {
        val loaded = readMetadata()
        if (loaded.error != null) {
            _state.value = ProtectionState.Locked(method = null, error = loaded.error)
        } else if (loaded.metadata != null) {
            metadata = loaded.metadata
            val method = ProtectionMethod.valueOf(loaded.metadata.method)
            _state.value = ProtectionState.Locked(method)
        }
    }

    override val isProtected: Boolean
        get() = _state.value !is ProtectionState.Unprotected

    override val isLocked: Boolean
        get() = writesSuspended || _state.value is ProtectionState.Locked

    override fun dataKey(): ByteArray? = synchronized(keyLock) {
        if (writesSuspended) null else dataKeyBytes?.copyOf()
    }

    // ------------------------------------------------------------- Password

    suspend fun enablePasswordProtection(password: String): VaultResult {
        if (password.length < VaultCrypto.MIN_PASSWORD_LENGTH) {
            return VaultResult.Failure(
                "La contraseña debe tener al menos ${VaultCrypto.MIN_PASSWORD_LENGTH} caracteres.",
            )
        }
        if (_state.value !is ProtectionState.Unprotected) {
            return VaultResult.Failure("La protección de datos ya está activada.")
        }
        return withContext(Dispatchers.Default) {
            try {
                val random = SecureRandom()
                val salt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES, random)
                val dataKey = VaultCrypto.randomDataKey(random)
                val kek = VaultCrypto.deriveKey(password, salt, VaultCrypto.ITERATIONS)
                val wrapped = VaultCrypto.wrapDataKey(kek, dataKey, random)
                val next = ProtectionMetadata(
                    method = ProtectionMethod.PASSWORD.name,
                    iterations = VaultCrypto.ITERATIONS,
                    salt = ProtectionMetadataCodec.encodeBase64(salt),
                    wrappedKey = ProtectionMetadataCodec.encodeBase64(wrapped),
                )
                synchronized(keyLock) {
                    if (_state.value !is ProtectionState.Unprotected) {
                        return@withContext VaultResult.Failure("La protección de datos ya está activada.")
                    }
                    writeMetadata(next)
                    metadata = next
                    dataKeyBytes = dataKey
                    _state.value = ProtectionState.Unlocked(ProtectionMethod.PASSWORD)
                }
                VaultResult.Success
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo activar la protección con contraseña", e)
                VaultResult.Failure("No se pudo activar la protección con contraseña.")
            }
        }
    }

    suspend fun unlockWithPassword(password: String): VaultResult {
        if (password.isEmpty()) return VaultResult.Failure("Introduce la contraseña.")
        val current = synchronized(keyLock) {
            if (_state.value !is ProtectionState.Locked) {
                return VaultResult.Failure("La protección no está bloqueada.")
            }
            metadata
        } ?: return VaultResult.Failure("No se pudo leer la configuración de protección.")
        if (current.method != ProtectionMethod.PASSWORD.name) {
            return VaultResult.Failure("Esta protección usa la huella.")
        }
        return withContext(Dispatchers.Default) {
            try {
                val salt = ProtectionMetadataCodec.decodeBase64(current.salt)
                val wrapped = ProtectionMetadataCodec.decodeBase64(current.wrappedKey)
                val kek = VaultCrypto.deriveKey(password, salt, current.iterations)
                val dataKey = VaultCrypto.unwrapDataKey(kek, wrapped)
                synchronized(keyLock) {
                    if (_state.value !is ProtectionState.Locked) {
                        return@withContext VaultResult.Failure("La app ya está desbloqueada.")
                    }
                    dataKeyBytes = dataKey
                    _state.value = ProtectionState.Unlocked(ProtectionMethod.PASSWORD)
                }
                VaultResult.Success
            } catch (e: WrongVaultSecretException) {
                VaultResult.Failure("Contraseña incorrecta. Inténtalo de nuevo.")
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo desbloquear con contraseña", e)
                VaultResult.Failure("No se pudo desbloquear la app.")
            }
        }
    }

    suspend fun changePassword(newPassword: String): VaultResult {
        if (newPassword.length < VaultCrypto.MIN_PASSWORD_LENGTH) {
            return VaultResult.Failure(
                "La contraseña debe tener al menos ${VaultCrypto.MIN_PASSWORD_LENGTH} caracteres.",
            )
        }
        val dataKey = synchronized(keyLock) {
            val unlocked = _state.value as? ProtectionState.Unlocked
                ?: return VaultResult.Failure("Desbloquea la app antes de cambiar la contraseña.")
            if (unlocked.method != ProtectionMethod.PASSWORD) {
                return VaultResult.Failure("La protección actual no usa contraseña.")
            }
            dataKeyBytes?.copyOf()
        } ?: return VaultResult.Failure("No se pudo cambiar la contraseña.")
        return withContext(Dispatchers.Default) {
            try {
                val random = SecureRandom()
                val salt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES, random)
                val kek = VaultCrypto.deriveKey(newPassword, salt, VaultCrypto.ITERATIONS)
                val wrapped = VaultCrypto.wrapDataKey(kek, dataKey, random)
                val next = ProtectionMetadata(
                    method = ProtectionMethod.PASSWORD.name,
                    iterations = VaultCrypto.ITERATIONS,
                    salt = ProtectionMetadataCodec.encodeBase64(salt),
                    wrappedKey = ProtectionMetadataCodec.encodeBase64(wrapped),
                )
                synchronized(keyLock) {
                    if (_state.value !is ProtectionState.Unlocked) {
                        return@withContext VaultResult.Failure("La app está bloqueada.")
                    }
                    writeMetadata(next)
                    metadata = next
                }
                VaultResult.Success
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo cambiar la contraseña de protección", e)
                VaultResult.Failure("No se pudo cambiar la contraseña.")
            } finally {
                Arrays.fill(dataKey, 0)
            }
        }
    }

    // ------------------------------------------------------------ Biometric

    @Suppress("DEPRECATION")
    fun isBiometricAvailable(): Boolean {
        if (Build.VERSION.SDK_INT < BIOMETRIC_MIN_SDK) return false
        val fingerprint = appContext.getSystemService(FingerprintManager::class.java) ?: return false
        return runCatching {
            fingerprint.isHardwareDetected && fingerprint.hasEnrolledFingerprints()
        }.getOrDefault(false)
    }

    fun biometricUnavailableMessage(): String =
        if (Build.VERSION.SDK_INT < BIOMETRIC_MIN_SDK) {
            "La protección con huella requiere Android 9 o superior."
        } else {
            "Configura una huella en el sistema para poder proteger Faro con huella."
        }

    /**
     * Creates the Keystore key and an encrypting Cipher for the biometric setup.
     * The returned Cipher must be authorized through the system BiometricPrompt and
     * then passed to [finishBiometricEnrollment].
     */
    fun beginBiometricEnrollment(): Cipher? {
        synchronized(keyLock) {
            if (_state.value !is ProtectionState.Unprotected) return null
            if (!isBiometricAvailable()) return null
        }
        return try {
            val dataKey = VaultCrypto.randomDataKey()
            runCatching { deleteBiometricKey() }
            val key = createBiometricKey()
            val cipher = Cipher.getInstance(VaultCrypto.CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            synchronized(keyLock) {
                pendingEnrollmentKey?.let { Arrays.fill(it, 0) }
                pendingEnrollmentKey = dataKey
            }
            cipher
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo iniciar la protección con huella", e)
            runCatching { deleteBiometricKey() }
            null
        }
    }

    fun finishBiometricEnrollment(cipher: Cipher): VaultResult {
        val pending = synchronized(keyLock) {
            if (_state.value !is ProtectionState.Unprotected) return VaultResult.Failure("La protección de datos ya está activada.")
            pendingEnrollmentKey
        } ?: return VaultResult.Failure("No hay ninguna protección con huella pendiente.")
        return try {
            val ciphertext = cipher.doFinal(pending)
            val iv = cipher.iv
            if (iv == null || iv.size != VaultCrypto.IV_BYTES || ciphertext.isEmpty()) {
                cancelBiometricEnrollment()
                return VaultResult.Failure("No se pudo activar la protección con huella.")
            }
            val wrapped = VaultCrypto.encodeWrappedKey(iv, ciphertext)
            val next = ProtectionMetadata(
                method = ProtectionMethod.BIOMETRIC.name,
                iterations = 0,
                wrappedKey = ProtectionMetadataCodec.encodeBase64(wrapped),
            )
            synchronized(keyLock) {
                if (_state.value !is ProtectionState.Unprotected) {
                    return VaultResult.Failure("La protección de datos ya está activada.")
                }
                writeMetadata(next)
                metadata = next
                dataKeyBytes = pending
                pendingEnrollmentKey = null
                _state.value = ProtectionState.Unlocked(ProtectionMethod.BIOMETRIC)
            }
            VaultResult.Success
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo completar la protección con huella", e)
            cancelBiometricEnrollment()
            VaultResult.Failure("No se pudo activar la protección con huella.")
        }
    }

    fun cancelBiometricEnrollment() {
        val method = synchronized(keyLock) {
            pendingEnrollmentKey?.let { Arrays.fill(it, 0) }
            pendingEnrollmentKey = null
            (_state.value as? ProtectionState.Unlocked)?.method
        }
        if (method != ProtectionMethod.BIOMETRIC) {
            runCatching { deleteBiometricKey() }
        }
    }

    /** Returns a decrypting Cipher to be authorized with the system BiometricPrompt. */
    fun createBiometricUnlockCipher(): Cipher? {
        val current = synchronized(keyLock) {
            if (_state.value !is ProtectionState.Locked) return null
            metadata
        } ?: return null
        if (current.method != ProtectionMethod.BIOMETRIC.name) return null
        return try {
            val key = existingBiometricKey() ?: return null
            val wrapped = ProtectionMetadataCodec.decodeBase64(current.wrappedKey)
            val (iv, _) = VaultCrypto.decodeWrappedKey(wrapped)
            val cipher = Cipher.getInstance(VaultCrypto.CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(VaultCrypto.TAG_BITS, iv))
            cipher
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo preparar el desbloqueo con huella", e)
            null
        }
    }

    fun finishBiometricUnlock(cipher: Cipher): VaultResult {
        val current = synchronized(keyLock) {
            if (_state.value !is ProtectionState.Locked) {
                return VaultResult.Failure("La app no está bloqueada.")
            }
            metadata
        } ?: return VaultResult.Failure("No se pudo leer la configuración de protección.")
        if (current.method != ProtectionMethod.BIOMETRIC.name) {
            return VaultResult.Failure("Esta protección usa contraseña.")
        }
        return try {
            val wrapped = ProtectionMetadataCodec.decodeBase64(current.wrappedKey)
            val (_, ciphertext) = VaultCrypto.decodeWrappedKey(wrapped)
            val dataKey = cipher.doFinal(ciphertext)
            if (dataKey.size != VaultCrypto.KEY_BYTES) {
                return VaultResult.Failure("No se pudo desbloquear la app.")
            }
            synchronized(keyLock) {
                if (_state.value !is ProtectionState.Locked) {
                    return VaultResult.Failure("La app ya está desbloqueada.")
                }
                dataKeyBytes = dataKey
                _state.value = ProtectionState.Unlocked(ProtectionMethod.BIOMETRIC)
            }
            VaultResult.Success
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo desbloquear con huella", e)
            VaultResult.Failure("No se pudo desbloquear con la huella. Inténtalo de nuevo.")
        }
    }

    // -------------------------------------------------------- Lock / clear

    fun lock() {
        synchronized(keyLock) {
            if (writesSuspended) return
            val unlocked = _state.value as? ProtectionState.Unlocked ?: return
            dataKeyBytes?.let { Arrays.fill(it, 0) }
            dataKeyBytes = null
            _state.value = ProtectionState.Locked(unlocked.method)
        }
    }

    /**
     * Suspends data writes while the caller rewrites local files in plaintext.
     * The key stays in memory until [finishProtectionRemoval] succeeds, so a
     * failure can safely restore normal protected operation.
     */
    fun beginProtectionRemoval(): VaultResult {
        synchronized(keyLock) {
            if (_state.value !is ProtectionState.Unlocked) {
                return VaultResult.Failure("La protección no está activada.")
            }
            writesSuspended = true
            return VaultResult.Success
        }
    }

    fun abortProtectionRemoval() {
        writesSuspended = false
    }

    /**
     * Removes the protection metadata and Keystore key after the caller has
     * rewritten local files in plaintext. If deleting the metadata fails, normal
     * protected operation is restored and no data is lost.
     */
    fun finishProtectionRemoval(): VaultResult {
        synchronized(keyLock) {
            val unlocked = _state.value as? ProtectionState.Unlocked
                ?: return VaultResult.Failure("La protección no está activada.")
            if (!writesSuspended) {
                return VaultResult.Failure("No se pudo desactivar la protección.")
            }
            return try {
                if (metadataFile.exists() && !metadataFile.delete()) {
                    writesSuspended = false
                    return VaultResult.Failure("No se pudo desactivar la protección.")
                }
                if (unlocked.method == ProtectionMethod.BIOMETRIC) {
                    runCatching { deleteBiometricKey() }
                }
                dataKeyBytes?.let { Arrays.fill(it, 0) }
                dataKeyBytes = null
                metadata = null
                _state.value = ProtectionState.Unprotected
                writesSuspended = false
                VaultResult.Success
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo desactivar la protección", e)
                writesSuspended = false
                VaultResult.Failure("No se pudo desactivar la protección.")
            }
        }
    }

    // ------------------------------------------------------------ Metadata

    private data class MetadataRead(
        val metadata: ProtectionMetadata? = null,
        val error: String? = null,
    )

    private fun readMetadata(): MetadataRead {
        if (!metadataFile.exists()) return MetadataRead()
        return try {
            val text = metadataFile.readText(Charsets.UTF_8)
            MetadataRead(metadata = ProtectionMetadataCodec.decode(text))
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo leer la configuración de protección", e)
            runCatching {
                metadataFile.copyTo(File(appContext.filesDir, "$METADATA_FILE_NAME.corrupt.bak"), overwrite = true)
            }
            MetadataRead(error = "No se pudo leer la configuración de protección de datos.")
        }
    }

    private fun writeMetadata(meta: ProtectionMetadata) {
        val bytes = ProtectionMetadataCodec.encode(meta).toByteArray(Charsets.UTF_8)
        val tmp = File(appContext.filesDir, "$METADATA_FILE_NAME.tmp")
        FileOutputStream(tmp).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        if (!tmp.renameTo(metadataFile)) {
            tmp.copyTo(metadataFile, overwrite = true)
            tmp.delete()
        }
    }

    // ------------------------------------------------------------ Keystore

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingBiometricKey(): SecretKey? = runCatching {
        keyStore().getKey(BIOMETRIC_KEY_ALIAS, null) as? SecretKey
    }.getOrNull()

    private fun deleteBiometricKey() {
        keyStore().deleteEntry(BIOMETRIC_KEY_ALIAS)
    }

    private fun createBiometricKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            BIOMETRIC_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(-1)
        }
        generator.init(builder.build())
        return generator.generateKey()
    }

    private companion object {
        const val TAG = "DataProtectionManager"
        const val METADATA_FILE_NAME = "faro_lock.json"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val BIOMETRIC_KEY_ALIAS = "faro_data_protection_key_v1"
        const val BIOMETRIC_MIN_SDK = 28
    }
}
