package com.clearscanner.app.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.clearscanner.app.data.repository.TrashRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Periodic job that permanently deletes documents soft-deleted more than the retention window ago. */
@HiltWorker
class TrashPurgeWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val trashRepository: TrashRepository
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            trashRepository.purgeExpired()
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "trash_purge_worker"
    }
}
