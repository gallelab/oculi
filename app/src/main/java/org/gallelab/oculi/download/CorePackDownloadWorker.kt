package org.gallelab.oculi.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import org.gallelab.oculi.R
import org.gallelab.oculi.data.ManifestLoadResult
import org.gallelab.oculi.data.ManifestRepository
import java.io.File

class CorePackDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private val manifestRepository = ManifestRepository(appContext.assets)
    private val source: ModelSource = HuggingFaceSource()

    override suspend fun doWork(): Result {
        val tierId = inputData.getString(KEY_TIER) ?: ModelTier.BASIC.id
        val tier = ModelTier.fromId(tierId)

        val manifest = when (val loaded = manifestRepository.loadManifest()) {
            is ManifestLoadResult.Loaded -> loaded.manifest
            is ManifestLoadResult.Missing -> {
                return Result.failure(workDataOf(KEY_ERROR to "MANIFEST_MISSING: ${loaded.reason}"))
            }
            is ManifestLoadResult.Error -> {
                return Result.failure(workDataOf(KEY_ERROR to "MANIFEST_ERROR: ${loaded.message}"))
            }
        }

        val files = manifest.filesForTier(tier)
        if (files.isEmpty()) {
            return Result.failure(workDataOf(KEY_ERROR to "NO_FILES_FOR_TIER:${tier.id}"))
        }

        val modelsRoot = CorePackManager.modelsRootDir(applicationContext)
        val remainingBytes = files.sumOf { entry ->
            val dest = File(modelsRoot, entry.path)
            if (dest.exists() && dest.length() == entry.sizeBytes) 0L else entry.sizeBytes
        }

        if (!StorageChecker.hasEnoughSpace(modelsRoot, remainingBytes)) {
            return Result.failure(
                workDataOf(
                    KEY_ERROR to "INSUFFICIENT_STORAGE",
                    KEY_TOTAL_BYTES to remainingBytes,
                )
            )
        }

        val totalBytes = files.sumOf { it.sizeBytes }.coerceAtLeast(1L)
        var completedBytesBeforeCurrent = 0L

        ensureNotificationChannel()
        setForeground(createForegroundInfo(files.first().id, 0, files.size, 0))

        for ((index, entry) in files.withIndex()) {
            val dest = File(modelsRoot, entry.path)
            try {
                source.downloadFile(entry, dest) { progress ->
                    val overall = (completedBytesBeforeCurrent + progress.bytesDownloaded)
                        .coerceAtMost(totalBytes)
                    val percent = ((overall * 100L) / totalBytes).toInt().coerceIn(0, 100)
                    setProgressAsync(
                        workDataOf(
                            KEY_CURRENT_FILE to entry.id,
                            KEY_COMPLETED_FILES to index,
                            KEY_TOTAL_FILES to files.size,
                            KEY_BYTES_DOWNLOADED to overall,
                            KEY_TOTAL_BYTES to totalBytes,
                            KEY_PERCENT to percent,
                        )
                    )
                }
            } catch (ex: ChecksumMismatchException) {
                return Result.retry()
            } catch (ex: HttpDownloadException) {
                return if (ex.code in 500..599 || ex.code == 429) {
                    Result.retry()
                } else {
                    Result.failure(workDataOf(KEY_ERROR to (ex.message ?: "HTTP_${ex.code}")))
                }
            } catch (ex: Exception) {
                return if (runAttemptCount < MAX_RETRIES) {
                    Result.retry()
                } else {
                    Result.failure(workDataOf(KEY_ERROR to (ex.message ?: "DOWNLOAD_FAILED")))
                }
            }

            completedBytesBeforeCurrent += entry.sizeBytes
            val percent = ((completedBytesBeforeCurrent * 100L) / totalBytes).toInt().coerceIn(0, 100)
            setForeground(createForegroundInfo(entry.id, index + 1, files.size, percent))
            setProgress(
                workDataOf(
                    KEY_CURRENT_FILE to entry.id,
                    KEY_COMPLETED_FILES to (index + 1),
                    KEY_TOTAL_FILES to files.size,
                    KEY_BYTES_DOWNLOADED to completedBytesBeforeCurrent,
                    KEY_TOTAL_BYTES to totalBytes,
                    KEY_PERCENT to percent,
                )
            )
        }

        return Result.success(
            workDataOf(
                KEY_TIER to tier.id,
                KEY_COMPLETED_FILES to files.size,
                KEY_TOTAL_FILES to files.size,
                KEY_BYTES_DOWNLOADED to totalBytes,
                KEY_TOTAL_BYTES to totalBytes,
                KEY_PERCENT to 100,
            )
        )
    }

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.packs_download_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
    }

    private fun createForegroundInfo(
        fileId: String,
        completedFiles: Int,
        totalFiles: Int,
        percent: Int,
    ): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.packs_download_notif_title))
            .setContentText(
                applicationContext.getString(
                    R.string.packs_download_notif_progress,
                    fileId,
                    completedFiles,
                    totalFiles,
                )
            )
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setSilent(true)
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

    companion object {
        const val UNIQUE_WORK_NAME = "oculi_core_pack_download"
        const val KEY_TIER = "tier"
        const val KEY_CURRENT_FILE = "current_file"
        const val KEY_COMPLETED_FILES = "completed_files"
        const val KEY_TOTAL_FILES = "total_files"
        const val KEY_BYTES_DOWNLOADED = "bytes_downloaded"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_PERCENT = "percent"
        const val KEY_ERROR = "error"

        private const val CHANNEL_ID = "oculi_downloads"
        private const val NOTIFICATION_ID = 1001
        private const val MAX_RETRIES = 3
    }
}
