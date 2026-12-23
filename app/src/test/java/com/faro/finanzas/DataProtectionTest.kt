package com.faro.finanzas

import com.faro.finanzas.data.LocalFileCodec
import com.faro.finanzas.data.LocalFileProtection
import com.faro.finanzas.data.PortfolioRepository
import com.faro.finanzas.data.ProtectionMetadata
import com.faro.finanzas.data.ProtectionMetadataCodec
import com.faro.finanzas.data.ProtectionMethod
import com.faro.finanzas.data.VaultCrypto
import com.faro.finanzas.data.VaultFormatException
import com.faro.finanzas.data.WrongVaultSecretException
import com.faro.finanzas.model.Asset
import com.faro.finanzas.model.AssetCategory
import com.faro.finanzas.quotes.QuoteCacheStore
import com.faro.finanzas.quotes.QuoteResult
import java.io.File
import java.math.BigDecimal
import java.nio.file.Files
import java.security.SecureRandom
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class VaultCryptoTest {
    private val random = SecureRandom()
    private val iterations = 1_000

    private fun derive(password: String, salt: ByteArray) =
        VaultCrypto.deriveKey(password, salt, iterations)

    private fun assertVaultFormat(block: () -> Unit) {
        try {
            block()
            fail("Se esperaba VaultFormatException")
        } catch (expected: VaultFormatException) {
            // Expected.
        }
    }

    @Test
    fun `password derived key wraps and unwraps the data key`() {
        val salt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES, random)
        val kek = derive("clave-segura-1", salt)
        val dataKey = VaultCrypto.randomDataKey(random)
        val wrapped = VaultCrypto.wrapDataKey(kek, dataKey, random)

        assertEquals(VaultCrypto.KEY_BYTES, dataKey.size)
        assertTrue(wrapped.size > VaultCrypto.IV_BYTES)
        val unwrapped = VaultCrypto.unwrapDataKey(derive("clave-segura-1", salt), wrapped)
        assertArrayEquals(dataKey, unwrapped)
    }

    @Test
    fun `wrong password or tampered wrapped key is rejected`() {
        val salt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES, random)
        val dataKey = VaultCrypto.randomDataKey(random)
        val wrapped = VaultCrypto.wrapDataKey(derive("clave-segura-1", salt), dataKey, random)

        try {
            VaultCrypto.unwrapDataKey(derive("otra-clave-distinta", salt), wrapped)
            fail("Se esperaba WrongVaultSecretException")
        } catch (expected: WrongVaultSecretException) {
            // Expected.
        }

        val tampered = wrapped.copyOf()
        tampered[tampered.lastIndex] = (tampered.last().toInt() xor 0x01).toByte()
        try {
            VaultCrypto.unwrapDataKey(derive("clave-segura-1", salt), tampered)
            fail("Se esperaba WrongVaultSecretException")
        } catch (expected: WrongVaultSecretException) {
            // Expected.
        }

        assertVaultFormat { VaultCrypto.decodeWrappedKey(ByteArray(VaultCrypto.IV_BYTES)) }
    }

    @Test
    fun `changing the password rewraps the same data key`() {
        val dataKey = VaultCrypto.randomDataKey(random)
        val oldSalt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES, random)
        val newSalt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES, random)
        val oldWrapped = VaultCrypto.wrapDataKey(derive("contraseña-antigua", oldSalt), dataKey, random)
        val newWrapped = VaultCrypto.wrapDataKey(derive("contraseña-nueva", newSalt), dataKey, random)

        try {
            VaultCrypto.unwrapDataKey(derive("contraseña-antigua", newSalt), newWrapped)
            fail("La contraseña antigua no debe abrir la nueva envoltura")
        } catch (expected: WrongVaultSecretException) {
            // Expected.
        }
        assertArrayEquals(
            dataKey,
            VaultCrypto.unwrapDataKey(derive("contraseña-nueva", newSalt), newWrapped),
        )
        assertFalse(oldWrapped.contentEquals(newWrapped))
    }

    @Test
    fun `files are encrypted with aes gcm and bound to their file name`() {
        val dataKey = VaultCrypto.randomDataKey(random)
        val plaintext = """{"assets":[{"name":"Cartera secreta"}]}""".toByteArray()
        val aad = VaultCrypto.fileAad("portfolio.json")
        val encrypted = VaultCrypto.encryptData(dataKey, plaintext, aad, random)

        assertTrue(VaultCrypto.isEncrypted(encrypted))
        assertFalse(encrypted.toString(Charsets.ISO_8859_1).contains("Cartera"))
        assertArrayEquals(plaintext, VaultCrypto.decryptData(dataKey, encrypted, aad))

        val encryptedAgain = VaultCrypto.encryptData(dataKey, plaintext, aad, random)
        assertFalse(encrypted.contentEquals(encryptedAgain))

        assertVaultFormat {
            VaultCrypto.decryptData(dataKey, encrypted, VaultCrypto.fileAad("quote_cache.json"))
        }
        assertVaultFormat {
            VaultCrypto.decryptData(VaultCrypto.randomDataKey(random), encrypted, aad)
        }
    }

    @Test
    fun `tampered or truncated encrypted files are rejected`() {
        val dataKey = VaultCrypto.randomDataKey(random)
        val plaintext = "datos privados".toByteArray()
        val aad = VaultCrypto.fileAad("portfolio.json")
        val encrypted = VaultCrypto.encryptData(dataKey, plaintext, aad, random)

        val tampered = encrypted.copyOf()
        tampered[tampered.lastIndex] = (tampered.last().toInt() xor 0x01).toByte()
        assertVaultFormat { VaultCrypto.decryptData(dataKey, tampered, aad) }

        val headerOnly = encrypted.copyOf(VaultCrypto.FILE_MAGIC.length + VaultCrypto.IV_BYTES)
        assertVaultFormat { VaultCrypto.decryptData(dataKey, headerOnly, aad) }
        assertVaultFormat { VaultCrypto.decryptData(dataKey, plaintext, aad) }
        assertFalse(VaultCrypto.isEncrypted(plaintext))
        assertFalse(VaultCrypto.isEncrypted(ByteArray(0)))
    }

    @Test
    fun `metadata codec round trips and rejects invalid protection metadata`() {
        val wrapped = VaultCrypto.encodeWrappedKey(
            VaultCrypto.randomBytes(VaultCrypto.IV_BYTES, random),
            VaultCrypto.randomBytes(48, random),
        )
        val meta = ProtectionMetadata(
            method = ProtectionMethod.PASSWORD.name,
            kdf = VaultCrypto.KDF,
            iterations = VaultCrypto.MIN_ITERATIONS,
            salt = ProtectionMetadataCodec.encodeBase64(
                VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES, random),
            ),
            wrappedKey = ProtectionMetadataCodec.encodeBase64(wrapped),
        )
        assertEquals(meta, ProtectionMetadataCodec.decode(ProtectionMetadataCodec.encode(meta)))
        assertEquals(
            "PASSWORD",
            ProtectionMetadataCodec.validate(meta.copy(method = "password")).method,
        )

        val invalid = listOf(
            meta.copy(version = 99),
            meta.copy(method = "pin"),
            meta.copy(kdf = "PBKDF2WithHmacSHA1"),
            meta.copy(iterations = 999),
            meta.copy(iterations = 2_000_001),
            meta.copy(salt = ""),
            meta.copy(salt = "%%%"),
            meta.copy(wrappedKey = ""),
            meta.copy(wrappedKey = ProtectionMetadataCodec.encodeBase64(ByteArray(4))),
            meta.copy(biometricWrappedKey = ProtectionMetadataCodec.encodeBase64(ByteArray(4))),
        )
        invalid.forEach { bad -> assertVaultFormat { ProtectionMetadataCodec.validate(bad) } }
        assertVaultFormat { ProtectionMetadataCodec.decode("no es json") }

        // v2 can wrap the data key with the biometric key alongside the password wrap.
        val withBiometric = meta.copy(
            biometricWrappedKey = ProtectionMetadataCodec.encodeBase64(
                VaultCrypto.randomBytes(48, random),
            ),
        )
        assertEquals(withBiometric, ProtectionMetadataCodec.decode(ProtectionMetadataCodec.encode(withBiometric)))

        // Legacy fingerprint-only metadata (v1) remains readable.
        val legacyBio = ProtectionMetadata(
            version = 1,
            method = ProtectionMethod.BIOMETRIC.name,
            iterations = 0,
            salt = "",
            wrappedKey = meta.wrappedKey,
        )
        assertEquals(legacyBio, ProtectionMetadataCodec.decode(ProtectionMetadataCodec.encode(legacyBio)))

        // New v2 metadata must always keep a password fallback.
        val invalidBioV2 = meta.copy(method = ProtectionMethod.BIOMETRIC.name, iterations = 0, salt = "")
        assertVaultFormat { ProtectionMetadataCodec.validate(invalidBioV2) }
    }
}

class LocalDataProtectionTest {
    private val tempDirs = mutableListOf<File>()

    private class FakeProtection(key: ByteArray) : LocalFileProtection {
        private val keyBytes = key.copyOf()
        override var isProtected: Boolean = true
        override var isLocked: Boolean = false

        override fun dataKey(): ByteArray? = if (isLocked) null else keyBytes.copyOf()
    }

    private fun newDir(): File {
        val dir = Files.createTempDirectory("faro-protection").toFile()
        tempDirs += dir
        return dir
    }

    private fun newCacheFile(): File = File(newDir(), "quote_cache.json")

    private fun quote(price: String, updatedAt: Long, source: String = "CoinGecko") = QuoteResult(
        price = BigDecimal(price),
        source = source,
        nativePrice = BigDecimal(price),
        nativeCurrency = "EUR",
        fetchedAt = updatedAt,
    )

    private fun encryptedAsset() = Asset(
        id = "a1",
        name = "Bitcoin",
        symbol = "BTC",
        category = AssetCategory.CRYPTO,
        currentPrice = BigDecimal("50000.25"),
    )

    @After
    fun tearDown() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun `quote cache is encrypted at rest and reloads after clearing memory`() {
        val file = newCacheFile()
        val key = VaultCrypto.randomDataKey()

        runBlocking {
            val store = QuoteCacheStore(file, protection = FakeProtection(key))
            store.putQuote("CRYPTO:BTC", "EUR", quote("50000", 1_000L))
            assertEquals(1, store.quotes.value.size)
        }

        val raw = file.readBytes()
        assertTrue(VaultCrypto.isEncrypted(raw))
        val rawText = raw.toString(Charsets.ISO_8859_1)
        assertFalse(rawText.contains("CRYPTO:BTC"))
        assertFalse(rawText.contains("CoinGecko"))

        runBlocking {
            val reopened = QuoteCacheStore(file, protection = FakeProtection(key))
            assertEquals("50000", reopened.getQuote("CRYPTO:BTC", "EUR")?.price?.toPlainString())
            reopened.clearMemory()
            assertTrue(reopened.quotes.value.isEmpty())
            reopened.reloadFromDisk()
            assertEquals("50000", reopened.getQuote("CRYPTO:BTC", "EUR")?.price?.toPlainString())
        }
    }

    @Test
    fun `locked quote cache reads nothing and ignores writes`() {
        val file = newCacheFile()
        runBlocking {
            QuoteCacheStore(file).putQuote("CRYPTO:BTC", "EUR", quote("50000", 1_000L))
        }
        val protection = FakeProtection(VaultCrypto.randomDataKey()).apply { isLocked = true }
        val lockedStore = QuoteCacheStore(file, protection = protection)

        assertTrue(lockedStore.quotes.value.isEmpty())
        assertNull(lockedStore.getQuote("CRYPTO:BTC", "EUR"))
        runBlocking {
            lockedStore.putQuote("CRYPTO:ETH", "EUR", quote("3000", 2_000L))
            assertNull(lockedStore.getQuote("CRYPTO:ETH", "EUR"))
            assertFalse(file.readText().contains("CRYPTO:ETH"))

            protection.isLocked = false
            lockedStore.reloadFromDisk()
            assertNotNull(lockedStore.getQuote("CRYPTO:BTC", "EUR"))
        }
    }

    @Test
    fun `quote cache migrates legacy plaintext to encrypted and back`() {
        val file = newCacheFile()
        runBlocking {
            QuoteCacheStore(file).putQuote("CRYPTO:BTC", "EUR", quote("50000", 1_000L))
        }
        assertFalse(VaultCrypto.isEncrypted(file.readBytes()))

        val protection = FakeProtection(VaultCrypto.randomDataKey())
        runBlocking {
            val store = QuoteCacheStore(file, protection = protection)
            assertNotNull(store.getQuote("CRYPTO:BTC", "EUR"))
            store.rewriteForCurrentProtection()
        }
        assertTrue(VaultCrypto.isEncrypted(file.readBytes()))

        runBlocking {
            val store = QuoteCacheStore(file, protection = protection)
            assertNotNull(store.getQuote("CRYPTO:BTC", "EUR"))
            // Simulates suspended writes during protection removal.
            protection.isLocked = true
            store.putQuote("CRYPTO:ETH", "EUR", quote("3000", 2_000L))
            assertNull(store.getQuote("CRYPTO:ETH", "EUR"))
            store.rewritePlaintext()
        }
        assertFalse(VaultCrypto.isEncrypted(file.readBytes()))
        val plain = QuoteCacheStore(file)
        assertNotNull(plain.getQuote("CRYPTO:BTC", "EUR"))
        assertNull(plain.getQuote("CRYPTO:ETH", "EUR"))
    }

    @Test
    fun `quote cache with a wrong key fails safely without losing the file`() {
        val file = newCacheFile()
        runBlocking {
            val store = QuoteCacheStore(file, protection = FakeProtection(VaultCrypto.randomDataKey()))
            store.putQuote("CRYPTO:BTC", "EUR", quote("50000", 1_000L))
        }
        val before = file.readBytes()

        val wrong = QuoteCacheStore(file, protection = FakeProtection(VaultCrypto.randomDataKey()))
        assertTrue(wrong.quotes.value.isEmpty())
        runBlocking {
            wrong.reloadFromDisk()
            assertTrue(wrong.quotes.value.isEmpty())
        }
        assertArrayEquals(before, file.readBytes())
    }

    @Test
    fun `portfolio is encrypted at rest and locked store does not expose data`() {
        val dir = newDir()
        val file = File(dir, "portfolio.json")
        val key = VaultCrypto.randomDataKey()
        val asset = encryptedAsset()

        runBlocking {
            PortfolioRepository(dir, FakeProtection(key)).replaceAll(listOf(asset))
        }
        val raw = file.readBytes()
        assertTrue(VaultCrypto.isEncrypted(raw))
        assertFalse(raw.toString(Charsets.ISO_8859_1).contains("Bitcoin"))

        runBlocking {
            val repo = PortfolioRepository(dir, FakeProtection(key))
            assertEquals(listOf(asset), repo.assets.value)
            repo.clearMemory()
            assertTrue(repo.assets.value.isEmpty())
            repo.reloadFromDisk()
            assertEquals(listOf(asset), repo.assets.value)
        }

        val protection = FakeProtection(key).apply { isLocked = true }
        val lockedRepo = PortfolioRepository(dir, protection)
        assertTrue(lockedRepo.assets.value.isEmpty())
        runBlocking {
            lockedRepo.upsert(asset.copy(name = "Cambiado"))
            lockedRepo.replaceAll(emptyList())
            assertNull(lockedRepo.mutateAsset(asset.id) { it.copy(name = "Otro") })
            assertTrue(lockedRepo.assets.value.isEmpty())

            protection.isLocked = false
            lockedRepo.reloadFromDisk()
            assertEquals(listOf(asset), lockedRepo.assets.value)

            // Simulation of protection removal: writes are suspended while plaintext is rewritten.
            protection.isLocked = true
            lockedRepo.rewritePlaintext()
        }
        assertFalse(VaultCrypto.isEncrypted(file.readBytes()))
        runBlocking {
            val plain = PortfolioRepository(dir)
            assertEquals(listOf(asset), plain.assets.value)

            // Legacy plaintext is readable while unlocked and gets re-encrypted.
            val migrated = PortfolioRepository(dir, FakeProtection(key))
            assertEquals(listOf(asset), migrated.assets.value)
            migrated.rewriteForCurrentProtection()
        }
        assertTrue(VaultCrypto.isEncrypted(file.readBytes()))
    }

    @Test
    fun `file codec refuses writes while locked and honours forced plaintext`() {
        val protection = FakeProtection(VaultCrypto.randomDataKey())
        val aad = VaultCrypto.fileAad("portfolio.json")
        val plain = "datos locales".toByteArray()

        val encrypted = LocalFileCodec.encodeForWrite(plain, aad, protection)
        assertTrue(VaultCrypto.isEncrypted(encrypted))
        assertArrayEquals(plain, LocalFileCodec.decodeForRead(encrypted, aad, protection))

        protection.isLocked = true
        assertNull(LocalFileCodec.decodeForRead(encrypted, aad, protection))
        assertNull(LocalFileCodec.decodeForRead(plain, aad, protection))
        try {
            LocalFileCodec.encodeForWrite(plain, aad, protection)
            fail("No se debe escribir mientras está bloqueado")
        } catch (expected: IllegalStateException) {
            // Expected.
        }
        assertArrayEquals(plain, LocalFileCodec.encodeForWrite(plain, aad, protection, forcePlain = true))

        protection.isLocked = false
        try {
            LocalFileCodec.decodeForRead(encrypted, VaultCrypto.fileAad("quote_cache.json"), protection)
            fail("El AAD debe estar ligado al nombre del archivo")
        } catch (expected: VaultFormatException) {
            // Expected.
        }

        assertArrayEquals(plain, LocalFileCodec.encodeForWrite(plain, aad, protection = null))
        assertArrayEquals(plain, LocalFileCodec.decodeForRead(plain, aad, protection = null))
    }

    @Test
    fun `portfolio writes schema version, batches mutations and recovers corrupt files`() = runBlocking {
        val dir = newDir()
        val main = File(dir, "portfolio.json")
        val repo = PortfolioRepository(dir)
        val first = encryptedAsset()
        val second = first.copy(id = "a2", name = "Ethereum", symbol = "ETH")
        repo.replaceAll(listOf(first, second))
        assertTrue(main.readText().contains("\"schemaVersion\": 1"))

        val updated = repo.mutateAssets(
            mapOf(
                first.id to { it.copy(name = "Bitcoin actualizado") },
                second.id to { it.copy(currentPrice = BigDecimal("2200")) },
            ),
        )
        assertEquals("Bitcoin actualizado", updated[first.id]?.name)
        assertEquals(BigDecimal("2200"), updated[second.id]?.currentPrice)
        val reloaded = PortfolioRepository(dir)
        assertEquals("Bitcoin actualizado", reloaded.assets.value[0].name)
        assertEquals(BigDecimal("2200"), reloaded.assets.value[1].currentPrice)

        main.writeText("{archivo dañado")
        val recovered = PortfolioRepository(dir)
        assertEquals("Bitcoin actualizado", recovered.assets.value[0].name)
        assertEquals(BigDecimal("2200"), recovered.assets.value[1].currentPrice)
        assertTrue(File(dir, "portfolio.corrupt.bak").exists())
    }

    @Test
    fun `portfolio without schema version remains readable`() = runBlocking {
        val dir = newDir()
        val main = File(dir, "portfolio.json")
        val repo = PortfolioRepository(dir)
        repo.replaceAll(listOf(encryptedAsset()))
        val original = main.readText()
        val stripped = original.replace(Regex("\"schemaVersion\"\\s*:\\s*1\\s*,?\\s*"), "")
        assertFalse(stripped.contains("schemaVersion"))
        main.writeText(stripped)
        File(dir, "portfolio.json.bak").delete()

        val loaded = PortfolioRepository(dir)
        assertEquals(listOf(encryptedAsset()), loaded.assets.value)
    }

    @Test
    fun `portfolio with unsupported schema version falls back safely`() = runBlocking {
        val dir = newDir()
        val main = File(dir, "portfolio.json")
        val repo = PortfolioRepository(dir)
        repo.replaceAll(listOf(encryptedAsset()))
        main.writeText(main.readText().replace("\"schemaVersion\": 1", "\"schemaVersion\": 99"))
        File(dir, "portfolio.json.bak").delete()

        val loaded = PortfolioRepository(dir)
        assertTrue(loaded.assets.value.isEmpty())
    }
}
