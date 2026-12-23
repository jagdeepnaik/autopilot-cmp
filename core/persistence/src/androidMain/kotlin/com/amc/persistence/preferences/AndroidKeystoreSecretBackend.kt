package com.amc.persistence.preferences

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * One secret string kept by Android: a random AES-256-GCM key that never leaves the Android Keystore encrypts the value
 * into [file], in the app's private storage. The file holds the 12-byte IV, then the ciphertext and tag; it is written
 * to a temporary file and moved into place, so a half-written file is never read. Uninstalling the app removes both.
 *
 * @param alias the Keystore key's alias; an already-shipped value, so keep it.
 */
class AndroidKeystoreSecretBackend(private val file: File, private val alias: String) : SecretBackend {
    override fun read(): String? {
        if (!file.exists()) return null
        try {
            val bytes = file.readBytes()
            if (bytes.size <= IV_BYTES) throw IOException("Stored secret is damaged")
            val key = existingKey() ?: throw IOException("Keystore key is missing")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            return cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
        } catch (error: IOException) {
            throw error
        } catch (error: Exception) {
            // A wrong key or a changed file fails the GCM tag: report it as unreadable, never with its contents.
            throw IOException("Stored secret could not be read", error)
        }
    }

    override fun write(value: String) {
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: newKey())
            val sealed = cipher.iv + cipher.doFinal(value.encodeToByteArray())
            file.parentFile?.mkdirs()
            val temporary = File(file.parentFile, ".${file.name}.tmp")
            temporary.writeBytes(sealed)
            Files.move(
                temporary.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (error: IOException) {
            throw error
        } catch (error: Exception) {
            throw IOException("Secret could not be stored", error)
        }
    }

    override fun delete() {
        file.delete()
    }

    private fun existingKey(): SecretKey? {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        return (store.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }

    private fun newKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
