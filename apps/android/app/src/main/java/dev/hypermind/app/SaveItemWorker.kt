package dev.hypermind.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.BackoffPolicy
import java.util.UUID
import java.util.concurrent.TimeUnit

class SaveItemWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result {
        val id = inputData.getString(KEY_SAVE_ID) ?: return Result.failure(failure("Missing queued save."))
        val store = EncryptedSaveStore(applicationContext)
        return try {
            val queued = store.get(id) ?: return Result.failure(failure("Queued save data is missing."))
            ApiClient(queued.apiUrl, queued.token).createItem(queued.teamId, queued.input)
            store.remove(id)
            Result.success(Data.Builder().putString(KEY_OUTCOME, OUTCOME_SAVED).build())
        } catch (error: ApiException) {
            when {
                error.alreadySaved -> {
                    store.remove(id)
                    Result.success(Data.Builder().putString(KEY_OUTCOME, OUTCOME_DUPLICATE).build())
                }
                error.statusCode == 401 -> {
                    store.remove(id)
                    Result.failure(failure("Session expired. Sign in again and re-save this item."))
                }
                error.statusCode == 0 || error.statusCode == 408 || error.statusCode == 429 || error.statusCode >= 500 -> {
                    if (runAttemptCount >= MAX_RETRIES) {
                        store.remove(id)
                        Result.failure(failure("Couldn't save after several retries. Check your connection and try again."))
                    } else {
                        Result.retry()
                    }
                }
                else -> {
                    store.remove(id)
                    Result.failure(failure(error.message ?: "Could not save this item."))
                }
            }
        } catch (error: Exception) {
            // Encryption/key-store failures cannot be fixed by a network retry.
            store.remove(id)
            Result.failure(failure(error.message ?: "Could not read the queued save."))
        }
    }

    private fun failure(message: String) = Data.Builder().putString(KEY_OUTCOME, OUTCOME_FAILED)
        .putString(KEY_MESSAGE, message).build()

    companion object {
        const val TAG_SAVE = "hypermind-save"
        const val KEY_SAVE_ID = "save_id"
        const val KEY_OUTCOME = "outcome"
        const val KEY_MESSAGE = "message"
        const val OUTCOME_SAVED = "saved"
        const val OUTCOME_DUPLICATE = "already_saved"
        const val OUTCOME_FAILED = "failed"
        private const val MAX_RETRIES = 9

        fun enqueue(context: Context, token: String, teamId: String, input: SaveInput): UUID {
            val id = UUID.randomUUID()
            val baseUrl = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_API_URL, null)
                ?: throw IllegalStateException("API address is missing. Connect again before saving.")
            EncryptedSaveStore(context).put(id.toString(), baseUrl, token, teamId, input)
            val request = OneTimeWorkRequestBuilder<SaveItemWorker>()
                .setInputData(Data.Builder().putString(KEY_SAVE_ID, id.toString()).build())
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(TAG_SAVE)
                .build()
            WorkManager.getInstance(context).enqueue(request)
            return request.id
        }

        const val PREFS = "hypermind_session"
        const val KEY_API_URL = "api_url"
        const val KEY_TEAM_ID = "team_id"
        const val KEY_LAST_SAVE_WORK_ID = "last_save_work_id"
    }
}
