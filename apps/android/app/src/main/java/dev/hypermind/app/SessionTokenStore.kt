package dev.hypermind.app

import android.content.Context
import android.util.AtomicFile
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

internal class SessionTokenStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, FILE_NAME))

    fun read(): String? {
        if (!file.baseFile.exists()) return null
        val encrypted = file.openRead().use { it.readBytes() }
        require(encrypted.size > IV_SIZE) { "Saved sign-in token is incomplete." }
        val iv = encrypted.copyOfRange(0, IV_SIZE)
        val ciphertext = encrypted.copyOfRange(IV_SIZE, encrypted.size)
        val plaintext = Cipher.getInstance(TRANSFORMATION).run {
            init(
                Cipher.DECRYPT_MODE,
                AndroidKeyStoreKeys.getOrCreateAesKey(KEY_ALIAS),
                GCMParameterSpec(TAG_BITS, iv),
            )
            doFinal(ciphertext)
        }
        return String(plaintext, Charsets.UTF_8).takeIf(String::isNotBlank)
            ?: throw IllegalStateException("Saved sign-in token is empty.")
    }

    fun save(token: String) {
        require(token.isNotBlank()) { "Sign-in token cannot be empty." }
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, AndroidKeyStoreKeys.getOrCreateAesKey(KEY_ALIAS))
        }
        val encrypted = cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val output = file.startWrite()
        try {
            output.write(encrypted)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    fun clear() {
        file.delete()
    }

    private companion object {
        const val FILE_NAME = "session-token.bin"
        const val KEY_ALIAS = "hypermind_session_token_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val TAG_BITS = 128
    }
}
