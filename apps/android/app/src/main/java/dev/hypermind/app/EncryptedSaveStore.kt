package dev.hypermind.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Holds queued save requests encrypted at rest until WorkManager finishes them. */
class EncryptedSaveStore(context: Context) {
    private val directory = File(context.noBackupFilesDir, "queued-saves").apply { mkdirs() }

    fun put(id: String, apiUrl: String, token: String, teamId: String, input: SaveInput) {
        val payload = JSONObject()
            .put("api_url", apiUrl)
            .put("token", token)
            .put("team_id", teamId)
            .put("input", input.toJson())
            .toString()
            .toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, getOrCreateKey()) }
        val file = File(directory, "$id.bin")
        file.writeBytes(cipher.iv + cipher.doFinal(payload))
    }

    fun get(id: String): QueuedSave? {
        val bytes = File(directory, "$id.bin").takeIf(File::exists)?.readBytes() ?: return null
        require(bytes.size > IV_SIZE) { "Queued save data is incomplete." }
        val iv = bytes.copyOfRange(0, IV_SIZE)
        val ciphertext = bytes.copyOfRange(IV_SIZE, bytes.size)
        val plaintext = Cipher.getInstance(TRANSFORMATION).run {
            init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            doFinal(ciphertext)
        }
        val json = JSONObject(String(plaintext, Charsets.UTF_8))
        return QueuedSave(
            apiUrl = json.getString("api_url"),
            token = json.getString("token"),
            teamId = json.getString("team_id"),
            input = json.getJSONObject("input").toSaveInput(),
        )
    }

    fun remove(id: String) {
        File(directory, "$id.bin").delete()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generateKey()
        }
    }

    private fun SaveInput.toJson() = JSONObject().apply {
        put("url", url)
        put("text", text)
        put("note", note)
        put("shared_text", sharedText)
        put("tags", JSONArray(tags))
    }

    private fun JSONObject.toSaveInput(): SaveInput = SaveInput(
        url = optionalString("url"),
        text = optionalString("text"),
        note = optionalString("note"),
        sharedText = optionalString("shared_text"),
        tags = (optJSONArray("tags") ?: JSONArray()).let { array ->
            (0 until array.length()).mapNotNull(array::optString)
        },
    )

    companion object {
        private const val KEY_ALIAS = "hypermind_queued_save_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_SIZE = 12
    }
}

data class QueuedSave(
    val apiUrl: String,
    val token: String,
    val teamId: String,
    val input: SaveInput,
)
