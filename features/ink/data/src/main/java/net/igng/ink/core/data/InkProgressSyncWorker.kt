package net.igng.ink.core.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Background WorkManager worker that drains all dirty offline reading progress and queued
 * bookmarks automatically as soon as network connectivity returns — even after the user closes
 * the reader or locks their screen.
 */
class InkProgressSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = activeContainerRef.get() ?: return Result.success()
        if (container.activeUserIdOrNull() == null) return Result.success()
        val progressOk = container.syncPendingLocalProgress(includeGuestHistory = false)
        val bookmarksOk = container.syncPendingLocalBookmarks()
        return if (progressOk && bookmarksOk) Result.success() else Result.retry()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "igng_ink_progress_sync_v2"
        private val activeContainerRef = AtomicReference<InkAppContainer?>(null)

        fun bindContainer(container: InkAppContainer) {
            activeContainerRef.set(container)
        }

        fun enqueue(context: Context) {
            runCatching {
                val request = OneTimeWorkRequestBuilder<InkProgressSyncWorker>()
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    )
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.SECONDS)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    UNIQUE_WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    request,
                )
            }
        }
    }
}
