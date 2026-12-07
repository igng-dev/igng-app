package net.igng.ink.core.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlin.math.roundToInt
import net.igng.ink.core.model.InkDownloadStatus
import net.igng.ink.core.model.InkDownloadTaskState

/**
 * Background WorkManager worker driving [InkOfflineDownloadManager.runPendingQueue] so large
 * manga / novel downloads keep running reliably across screen-lock and app backgrounding.
 *
 * Uses `FOREGROUND_SERVICE_TYPE_DATA_SYNC` on API 29+ and degrades gracefully if Android 12+
 * foreground promotion or Android 13+ notification permission is unavailable.
 */
class InkOfflineDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private var lastNotificationUpdateMs = 0L

    override suspend fun doWork(): Result {
        val manager = InkOfflineDownloadManager.currentActiveInstance() ?: return Result.success()
        ensureNotificationChannel()

        val initial = manager.tasks.value.values.firstOrNull { it.isActive }
        if (initial != null) {
            promoteForegroundSafely(initial)
        }

        return try {
            manager.runPendingQueue(
                onProgress = { state ->
                    val now = System.currentTimeMillis()
                    if (now - lastNotificationUpdateMs >= 650L || state.isTerminal) {
                        lastNotificationUpdateMs = now
                        promoteForegroundSafely(state)
                    }
                },
            )
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        ensureNotificationChannel()
        val active = InkOfflineDownloadManager.currentActiveInstance()
            ?.tasks?.value?.values?.firstOrNull { it.isActive }
        return buildForegroundInfo(active)
    }

    private suspend fun promoteForegroundSafely(state: InkDownloadTaskState) {
        runCatching {
            setForeground(buildForegroundInfo(state))
        }
    }

    private fun buildForegroundInfo(state: InkDownloadTaskState?): ForegroundInfo {
        val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse("igngink://open/downloads")).apply {
            setPackage(applicationContext.packageName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            1001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = when (state?.status) {
            InkDownloadStatus.PREPARING -> "准备离线下载 · ${state.workTitle}"
            InkDownloadStatus.DOWNLOADING -> "正在下载 · ${state.workTitle}"
            InkDownloadStatus.WAITING_WIFI -> "等待 Wi-Fi · ${state.workTitle}"
            InkDownloadStatus.COMPLETED -> "下载完成 · ${state.workTitle}"
            else -> "IGNG Ink 离线下载"
        }

        val percent = ((state?.progressFraction ?: 0f) * 100f).roundToInt().coerceIn(0, 100)
        val contentText = if (state != null && state.totalTargetCount > 0) {
            buildString {
                append("${state.doneCount}/${state.totalTargetCount} 章")
                if (state.totalMediaCount > 0) {
                    append(" · 图片 ${state.completedMediaCount}/${state.totalMediaCount}")
                }
            }
        } else {
            "正在同步离线内容…"
        }

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ink_download_notif)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(state?.isActive == true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)
            .setProgress(100, percent, state == null || state.status == InkDownloadStatus.PREPARING)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "离线下载进度",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "显示小说与漫画离线下载到本机的进度"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        const val UNIQUE_WORK_NAME = "igng_ink_offline_download_queue"
        const val CHANNEL_ID = "igng_ink_offline_downloads"
        const val NOTIFICATION_ID = 42081

        fun enqueue(
            context: Context,
            requireUnmetered: Boolean,
            replacePending: Boolean = false,
        ) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (requireUnmetered) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true)
                .build()

            val request = OneTimeWorkRequestBuilder<InkOfflineDownloadWorker>()
                .setConstraints(constraints)
                .apply {
                    if (!requireUnmetered) {
                        setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    }
                }
                .build()

            val policy = if (replacePending) {
                ExistingWorkPolicy.REPLACE
            } else {
                ExistingWorkPolicy.APPEND_OR_REPLACE
            }

            runCatching {
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    UNIQUE_WORK_NAME,
                    policy,
                    request,
                )
            }
        }
    }
}
