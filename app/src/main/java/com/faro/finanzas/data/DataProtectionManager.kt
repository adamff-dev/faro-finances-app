package com.faro.finanzas.data

import android.content.Context
import android.hardware.fingerprint.FingerprintManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.File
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
 * - Fingerprint unlock is an optional second wrap with a non-exportable Android
 *   Keystore key. A password is always required, so a lost or invalidated
 *   fingerprint can never lock the person out of their data.
 *
 * Local data files are encrypted with the data key while the app is unlocked.
 * Locking clears the key from memory. Metadata (salt, wrapped keys) lives in
 * `faro_lock.json` and contains no recoverable secret on its own.
 */
class DataProtectionManager(context: Context) : LocalFileProtection {
    private val appContext = context.applicationContext
    private val metadataFile = File(appContext.filesDir, METADATA_FILE_NAME)
    private val attempts = ProtectionAttemptTracker(appContext)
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
            _state.value = lockedState(loaded.metadata)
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
            var dataKey: ByteArray? = null
            var transferred = false
            try {
                val random = SecureRandom()
                val salt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES, random)
                val key = VaultCrypto.randomDataKey(random)
                dataKey = key
                val kek = VaultCrypto.deriveKey(password, salt, VaultCrypto.ITERATIONS)
                val wrapped = VaultCrypto.wrapDataKey(kek, key, random)
                val next = ProtectionMetadata(
                    version = VaultCrypto.VERSION,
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
                    runCatching { BiometricKeyStore.deleteBiometricKey() }
                    metadata = next
                    dataKeyBytes = key
                    transferred = true
                    attempts.clearFailedAttempts()
                    _state.value = ProtectionState.Unlocked(
                        method = ProtectionMethod.PASSWORD,
                        biometricEnabled = false,
                    )
                }
                VaultResult.Success
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo activar la protección con contraseña", e)
                VaultResult.Failure("No se pudo activar la protección con contraseña.")
            } finally {
                if (!transferred) dataKey?.let { Arrays.fill(it, 0) }
            }
        }
    }

    suspend fun unlockWithPassword(password: String): VaultResult {
        if (password.isEmpty()) return VaultResult.Failure("Introduce la contraseña.")
        val remaining = attempts.lockoutRemainingMs()
        if (remaining > 0) {
            return VaultResult.Failure(attempts.lockoutMessage(remaining))
        }
        val current = synchronized(keyLock) {
            if (_state.value !is ProtectionState.Locked) {
                return VaultResult.Failure("La protección no está bloqueada.")
            }
            metadata
        } ?: return VaultResult.Failure("No se pudo leer la configuración de protección.")
        if (current.method != ProtectionMethod.PASSWORD.name) {
            return VaultResult.Failure(
                "Esta protección no tiene contraseña de respaldo. Desbloquea con la huella y " +
                    "añade una contraseña desde Ajustes.",
            )
        }
        return withContext(Dispatchers.Default) {
            var dataKey: ByteArray? = null
            var transferred = false
            try {
                val salt = ProtectionMetadataCodec.decodeBase64(current.salt)
                val wrapped = ProtectionMetadataCodec.decodeBase64(current.wrappedKey)
                val kek = VaultCrypto.deriveKey(password, salt, current.iterations)
                val key = VaultCrypto.unwrapDataKey(kek, wrapped)
                dataKey = key
                upgradePasswordMetadata(current, key, password)
                synchronized(keyLock) {
                    if (_state.value !is ProtectionState.Locked) {
                        return@withContext VaultResult.Failure("La app ya está desbloqueada.")
                    }
                    dataKeyBytes = key
                    transferred = true
                    attempts.clearFailedAttempts()
                    _state.value = ProtectionState.Unlocked(
                        method = ProtectionMethod.PASSWORD,
                        biometricEnabled = current.hasBiometricWrap,
                    )
                }
                VaultResult.Success
            } catch (e: WrongVaultSecretException) {
                VaultResult.Failure(attempts.registerFailedAttempt())
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo desbloquear con contraseña", e)
                VaultResult.Failure("No se pudo desbloquear la app.")
            } finally {
                if (!transferred) dataKey?.let { Arrays.fill(it, 0) }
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
            if (unlocked.needsPasswordSetup || metadata?.method != ProtectionMethod.PASSWORD.name) {
                return VaultResult.Failure("Añade una contraseña de respaldo antes de cambiarla.")
            }
            dataKeyBytes?.copyOf()
        } ?: return VaultResult.Failure("No se pudo cambiar la contraseña.")
        return withContext(Dispatchers.Default) {
            try {
                val current = synchronized(keyLock) { metadata }
                    ?: return@withContext VaultResult.Failure("No se pudo cambiar la contraseña.")
                val random = SecureRandom()
                val salt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES, random)
                val kek = VaultCrypto.deriveKey(newPassword, salt, VaultCrypto.ITERATIONS)
                val wrapped = VaultCrypto.wrapDataKey(kek, dataKey, random)
                val next = current.copy(
                    version = VaultCrypto.VERSION,
                    method = ProtectionMethod.PASSWORD.name,
                    kdf = VaultCrypto.KDF,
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
                    _state.value = ProtectionState.Unlocked(
                        method = ProtectionMethod.PASSWORD,
                        biometricEnabled = next.hasBiometricWrap,
                    )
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

    /** Upgrades a legacy fingerprint-only protection with a password fallback. */
    suspend fun setPasswordForLegacyProtection(password: String): VaultResult {
        if (password.length < VaultCrypto.MIN_PASSWORD_LENGTH) {
            return VaultResult.Failure(
                "La contraseña debe tener al menos ${VaultCrypto.MIN_PASSWORD_LENGTH} caracteres.",
            )
        }
        val dataKey = synchronized(keyLock) {
            val unlocked = _state.value as? ProtectionState.Unlocked
                ?: return VaultResult.Failure("Desbloquea la app antes de añadir la contraseña.")
            if (!unlocked.needsPasswordSetup) {
                return VaultResult.Failure("La protección ya tiene una contraseña de respaldo.")
            }
            dataKeyBytes?.copyOf()
        } ?: return VaultResult.Failure("No se pudo añadir la contraseña de respaldo.")
        return withContext(Dispatchers.Default) {
            try {
                val current = synchronized(keyLock) { metadata }
                    ?: return@withContext VaultResult.Failure("No se pudo leer la configuración de protección.")
                val random = SecureRandom()
                val salt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES, random)
                val kek = VaultCrypto.deriveKey(password, salt, VaultCrypto.ITERATIONS)
                val wrapped = VaultCrypto.wrapDataKey(kek, dataKey, random)
                val biometricWrap = current.biometricWrappedKey.ifBlank {
                    if (current.method == ProtectionMethod.BIOMETRIC.name) current.wrappedKey else ""
                }
                val next = ProtectionMetadata(
                    version = VaultCrypto.VERSION,
                    method = ProtectionMethod.PASSWORD.name,
                    iterations = VaultCrypto.ITERATIONS,
                    salt = ProtectionMetadataCodec.encodeBase64(salt),
                    wrappedKey = ProtectionMetadataCodec.encodeBase64(wrapped),
                    biometricWrappedKey = biometricWrap,
                )
                synchronized(keyLock) {
                    if (_state.value !is ProtectionState.Unlocked) {
                        return@withContext VaultResult.Failure("La app está bloqueada.")
                    }
                    writeMetadata(next)
                    metadata = next
                    attempts.clearFailedAttempts()
                    _state.value = ProtectionState.Unlocked(
                        method = ProtectionMethod.PASSWORD,
                        biometricEnabled = next.hasBiometricWrap,
                    )
                }
                VaultResult.Success
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo añadir la contraseña de respaldo", e)
                VaultResult.Failure("No se pudo añadir la contraseña de respaldo.")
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
     * Creates the Keystore key and an encrypting Cipher to add fingerprint unlock
     * to an already password-protected session.
     */
    fun beginBiometricEnrollment(): Cipher? {
        synchronized(keyLock) {
            val unlocked = _state.value as? ProtectionState.Unlocked ?: return null
            if (unlocked.needsPasswordSetup) return null
            if (metadata?.method != ProtectionMethod.PASSWORD.name) return null
            if (metadata?.hasBiometricWrap == true) return null
            if (!isBiometricAvailable()) return null
        }
        var dataKey: ByteArray? = null
        var stored = false
        return try {
            dataKey = synchronized(keyLock) { dataKeyBytes?.copyOf() } ?: return null
            runCatching { BiometricKeyStore.deleteBiometricKey() }
            val key = BiometricKeyStore.createBiometricKey()
            val cipher = Cipher.getInstance(VaultCrypto.CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val accepted = synchronized(keyLock) {
                val unlocked = _state.value as? ProtectionState.Unlocked
                if (unlocked == null || unlocked.needsPasswordSetup ||
                    metadata?.method != ProtectionMethod.PASSWORD.name ||
                    metadata?.hasBiometricWrap == true
                ) {
                    false
                } else {
                    pendingEnrollmentKey?.let { Arrays.fill(it, 0) }
                    pendingEnrollmentKey = dataKey
                    stored = true
                    true
                }
            }
            if (!accepted) {
                runCatching { BiometricKeyStore.deleteBiometricKey() }
                return null
            }
            cipher
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo iniciar la protección con huella", e)
            runCatching { BiometricKeyStore.deleteBiometricKey() }
            null
        } finally {
            if (!stored) dataKey?.let { Arrays.fill(it, 0) }
        }
    }

    fun finishBiometricEnrollment(cipher: Cipher): VaultResult {
        val pending = synchronized(keyLock) {
            val unlocked = _state.value as? ProtectionState.Unlocked
                ?: return VaultResult.Failure("Desbloquea la app antes de activar la huella.")
            if (unlocked.needsPasswordSetup) {
                return VaultResult.Failure("Añade primero una contraseña de respaldo.")
            }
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
            synchronized(keyLock) {
                val unlocked = _state.value as? ProtectionState.Unlocked
                    ?: return VaultResult.Failure("La app está bloqueada.")
                val current = metadata
                    ?: return VaultResult.Failure("No se pudo leer la configuración de protección.")
                val next = current.copy(
                    version = VaultCrypto.VERSION,
                    biometricWrappedKey = ProtectionMetadataCodec.encodeBase64(wrapped),
                )
                writeMetadata(next)
                metadata = next
                pendingEnrollmentKey = null
                _state.value = unlocked.copy(biometricEnabled = true)
            }
            VaultResult.Success
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo completar la protección con huella", e)
            cancelBiometricEnrollment()
            VaultResult.Failure("No se pudo activar la protección con huella.")
        } finally {
            Arrays.fill(pending, 0)
        }
    }

    fun cancelBiometricEnrollment() {
        synchronized(keyLock) {
            pendingEnrollmentKey?.let { Arrays.fill(it, 0) }
            pendingEnrollmentKey = null
            if (metadata?.hasBiometricWrap != true) {
                runCatching { BiometricKeyStore.deleteBiometricKey() }
            }
        }
    }

    /** Removes fingerprint unlock while keeping the password fallback. */
    fun disableBiometricUnlock(): VaultResult {
        synchronized(keyLock) {
            val unlocked = _state.value as? ProtectionState.Unlocked
                ?: return VaultResult.Failure("Desbloquea la app antes de desactivar la huella.")
            val current = metadata
                ?: return VaultResult.Failure("No se pudo leer la configuración de protección.")
            if (!current.hasBiometricWrap) {
                return VaultResult.Failure("La huella no está activada.")
            }
            if (current.method != ProtectionMethod.PASSWORD.name) {
                return VaultResult.Failure(
                    "Añade primero una contraseña de respaldo; sin ella no quedaría forma de " +
                        "desbloquear Faro.",
                )
            }
            return try {
                val next = current.copy(
                    version = VaultCrypto.VERSION,
                    biometricWrappedKey = "",
                )
                writeMetadata(next)
                metadata = next
                runCatching { BiometricKeyStore.deleteBiometricKey() }
                _state.value = unlocked.copy(
                    method = ProtectionMethod.PASSWORD,
                    biometricEnabled = false,
                    needsPasswordSetup = false,
                )
                VaultResult.Success
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo desactivar la huella", e)
                VaultResult.Failure("No se pudo desactivar la huella.")
            }
        }
    }

    /** Returns a decrypting Cipher to be authorized with the system BiometricPrompt. */
    fun createBiometricUnlockCipher(): Cipher? {
        val current = synchronized(keyLock) {
            if (_state.value !is ProtectionState.Locked) return null
            metadata
        } ?: return null
        val wrapText = current.biometricWrapOrNull() ?: return null
        return try {
            val key = BiometricKeyStore.existingBiometricKey() ?: return null
            val wrapped = ProtectionMetadataCodec.decodeBase64(wrapText)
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
        val wrapText = current.biometricWrapOrNull()
            ?: return VaultResult.Failure("La huella no está activada.")
        var dataKey: ByteArray? = null
        var transferred = false
        return try {
            val wrapped = ProtectionMetadataCodec.decodeBase64(wrapText)
            val (_, ciphertext) = VaultCrypto.decodeWrappedKey(wrapped)
            val key = cipher.doFinal(ciphertext)
            dataKey = key
            if (key.size != VaultCrypto.KEY_BYTES) {
                return VaultResult.Failure("No se pudo desbloquear la app.")
            }
            val legacy = current.version == 1 && current.method == ProtectionMethod.BIOMETRIC.name
            synchronized(keyLock) {
                if (_state.value !is ProtectionState.Locked) {
                    return VaultResult.Failure("La app ya está desbloqueada.")
                }
                dataKeyBytes = key
                transferred = true
                attempts.clearFailedAttempts()
                _state.value = ProtectionState.Unlocked(
                    method = ProtectionMethod.BIOMETRIC,
                    biometricEnabled = true,
                    needsPasswordSetup = legacy,
                )
            }
            VaultResult.Success
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo desbloquear con huella", e)
            VaultResult.Failure(
                "No se pudo desbloquear con la huella. " +
                    if (current.method == ProtectionMethod.PASSWORD.name) {
                        "Introduce tu contraseña."
                    } else {
                        "Vuelve a configurar la huella en el sistema."
                    },
            )
        } finally {
            if (!transferred) dataKey?.let { Arrays.fill(it, 0) }
        }
    }

    // -------------------------------------------------------- Lock / clear

    fun lock() {
        synchronized(keyLock) {
            if (writesSuspended) return
            val unlocked = _state.value as? ProtectionState.Unlocked ?: return
            dataKeyBytes?.let { Arrays.fill(it, 0) }
            dataKeyBytes = null
            pendingEnrollmentKey?.let { Arrays.fill(it, 0) }
            pendingEnrollmentKey = null
            val current = metadata
            if (current?.hasBiometricWrap != true) {
                runCatching { BiometricKeyStore.deleteBiometricKey() }
            }
            _state.value = ProtectionState.Locked(
                method = if (current?.method == ProtectionMethod.PASSWORD.name) {
                    ProtectionMethod.PASSWORD
                } else {
                    ProtectionMethod.BIOMETRIC
                },
                biometricEnabled = current?.hasBiometricWrap == true,
                legacyBiometricOnly = current?.let {
                    it.version == 1 && it.method == ProtectionMethod.BIOMETRIC.name
                } == true,
            )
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
            if (_state.value !is ProtectionState.Unlocked) {
                return VaultResult.Failure("La protección no está activada.")
            }
            if (!writesSuspended) {
                return VaultResult.Failure("No se pudo desactivar la protección.")
            }
            val hadPendingEnrollment = pendingEnrollmentKey != null
            return try {
                if (metadataFile.exists() && !metadataFile.delete()) {
                    writesSuspended = false
                    return VaultResult.Failure("No se pudo desactivar la protección.")
                }
                pendingEnrollmentKey?.let { Arrays.fill(it, 0) }
                pendingEnrollmentKey = null
                if (metadata?.hasBiometricWrap == true || hadPendingEnrollment) {
                    runCatching { BiometricKeyStore.deleteBiometricKey() }
                }
                dataKeyBytes?.let { Arrays.fill(it, 0) }
                dataKeyBytes = null
                metadata = null
                runCatching { attempts.clearFailedAttempts() }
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

    private fun lockedState(meta: ProtectionMetadata): ProtectionState.Locked {
        val method = ProtectionMethod.entries.firstOrNull { it.name == meta.method }
            ?: ProtectionMethod.PASSWORD
        val legacy = meta.version == 1 && method == ProtectionMethod.BIOMETRIC
        return ProtectionState.Locked(
            method = if (method == ProtectionMethod.PASSWORD) {
                ProtectionMethod.PASSWORD
            } else {
                ProtectionMethod.BIOMETRIC
            },
            biometricEnabled = meta.hasBiometricWrap,
            legacyBiometricOnly = legacy,
        )
    }

    private fun ProtectionMetadata.biometricWrapOrNull(): String? =
        biometricWrappedKey.ifBlank {
            if (version == 1 && method == ProtectionMethod.BIOMETRIC.name) wrappedKey else ""
        }.takeIf { it.isNotBlank() }

    private fun upgradePasswordMetadata(
        current: ProtectionMetadata,
        dataKey: ByteArray,
        password: String,
    ) {
        if (current.version >= VaultCrypto.VERSION && current.iterations >= VaultCrypto.ITERATIONS) {
            return
        }
        try {
            val random = SecureRandom()
            val salt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES, random)
            val kek = VaultCrypto.deriveKey(password, salt, VaultCrypto.ITERATIONS)
            val wrapped = VaultCrypto.wrapDataKey(kek, dataKey, random)
            val next = current.copy(
                version = VaultCrypto.VERSION,
                kdf = VaultCrypto.KDF,
                iterations = VaultCrypto.ITERATIONS,
                salt = ProtectionMetadataCodec.encodeBase64(salt),
                wrappedKey = ProtectionMetadataCodec.encodeBase64(wrapped),
            )
            synchronized(keyLock) {
                writeMetadata(next)
                metadata = next
            }
        } catch (e: Exception) {
            // A failed migration must never prevent unlocking with valid credentials.
            Log.e(TAG, "No se pudo actualizar el coste de derivación de la contraseña", e)
        }
    }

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
        AtomicFiles.write(metadataFile, bytes)
    }

    private companion object {
        const val TAG = "DataProtectionManager"
        const val METADATA_FILE_NAME = "faro_lock.json"
        const val BIOMETRIC_MIN_SDK = 28
    }
}
