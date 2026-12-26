package com.github.melancholic.fintrace.core.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.system.Os
import android.system.OsConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val PROVIDER = "AndroidKeyStore"
private const val ALIAS = "fintrace.auth"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val IV_BYTES = 12
private const val TAG_BITS = 128

// AES-GCM under a key that never leaves the Keystore, in files no backup or transfer takes.
internal class KeystoreVault(
    context: Context,
) : Vault {
    private val directory = File(context.noBackupFilesDir, "auth")
    private val keys = KeyStore.getInstance(PROVIDER).apply { load(null) }

    override suspend fun read(name: String): String? = withContext(Dispatchers.IO) {
        try {
            val stored = File(directory, name).readBytes()
            val key = keys.getKey(ALIAS, null) as SecretKey? ?: return@withContext null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, stored, 0, IV_BYTES))
            cipher.updateAAD(name.encodeToByteArray())
            cipher.doFinal(stored, IV_BYTES, stored.size - IV_BYTES).decodeToString()
        } catch (_: Exception) {
            // No file, a lost key, a damaged file: all the same to the caller.
            null
        }
    }

    override suspend fun write(name: String, value: String) = withContext(Dispatchers.IO) {
        val cipher = encrypting()
        cipher.updateAAD(name.encodeToByteArray())
        val bytes = cipher.iv + cipher.doFinal(value.encodeToByteArray())

        directory.mkdirs()
        val next = File(directory, "$name.new")
        // Not AtomicFile, which only logs a write that did not reach the disk.
        FileOutputStream(next).use {
            it.write(bytes)
            it.fd.sync()
        }
        Files.move(next.toPath(), File(directory, name).toPath(), StandardCopyOption.ATOMIC_MOVE)
        syncDirectory()
    }

    override suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        listOf(File(directory, "$name.new"), File(directory, name)).forEach {
            if (!it.delete() && it.exists()) throw IOException("Cannot delete $name")
        }
        if (directory.exists()) syncDirectory()
    }

    // The rename itself has to survive a power cut: the old token is of no use once a new one was given.
    private fun syncDirectory() {
        val descriptor = Os.open(directory.path, OsConstants.O_RDONLY, 0)
        try {
            Os.fsync(descriptor)
        } finally {
            Os.close(descriptor)
        }
    }

    private fun encrypting(): Cipher = try {
        cipher()
    } catch (_: KeyPermanentlyInvalidatedException) {
        replaced()
    } catch (_: UnrecoverableKeyException) {
        replaced()
    }

    private fun replaced(): Cipher {
        keys.deleteEntry(ALIAS)
        return cipher()
    }

    private fun cipher(): Cipher {
        val key = keys.getKey(ALIAS, null) as SecretKey? ?: newKey()
        return Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
    }

    private fun newKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(spec)
            generateKey()
        }
    }
}
