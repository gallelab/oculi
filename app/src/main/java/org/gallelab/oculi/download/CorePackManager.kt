package org.gallelab.oculi.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.gallelab.oculi.data.ManifestFileEntry
import org.gallelab.oculi.data.ModelsManifest
import java.io.File

data class LocalPackStatus(
    val tier: ModelTier,
    val totalFiles: Int,
    val downloadedFiles: Int,
    val totalBytes: Long,
    val downloadedBytes: Long,
) {
    val isComplete: Boolean
        get() = totalFiles > 0 && downloadedFiles == totalFiles
}

data class DownloadWorkStatus(
    val isRunning: Boolean = false,
    val isEnqueued: Boolean = false,
    val state: WorkInfo.State? = null,
    val currentFile: String = "",
    val completedFiles: Int = 0,
    val totalFiles: Int = 0,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val percent: Int = 0,
    val error: String? = null,
)

class CorePackManager(private val context: Context) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    fun modelsRoot(): File = modelsRootDir(context)

    fun resolveFile(entry: ManifestFileEntry): File =
        File(modelsRoot(), entry.path)

    fun resolveById(manifest: ModelsManifest, fileId: String): File? {
        val entry = manifest.findById(fileId) ?: return null
        val file = resolveFile(entry)
        return if (file.exists() && file.length() == entry.sizeBytes) file else null
    }

    fun inspectLocalPack(manifest: ModelsManifest, tier: ModelTier): LocalPackStatus {
        val entries = manifest.filesForTier(tier)
        var downloadedCount = 0
        var downloadedBytes = 0L
        val totalBytes = entries.sumOf { it.sizeBytes }

        for (entry in entries) {
            val file = resolveFile(entry)
            if (file.exists() && file.length() == entry.sizeBytes) {
                downloadedCount++
                downloadedBytes += entry.sizeBytes
            }
        }
        return LocalPackStatus(
            tier = tier,
            totalFiles = entries.size,
            downloadedFiles = downloadedCount,
            totalBytes = totalBytes,
            downloadedBytes = downloadedBytes,
        )
    }

    fun enqueueDownload(tier: ModelTier, wifiOnly: Boolean = true) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            )
            .setRequiresStorageNotLow(true)
            .build()

        val request = OneTimeWorkRequestBuilder<CorePackDownloadWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(CorePackDownloadWorker.KEY_TIER to tier.id))
            .build()

        workManager.enqueueUniqueWork(
            CorePackDownloadWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancelDownload() {
        workManager.cancelUniqueWork(CorePackDownloadWorker.UNIQUE_WORK_NAME)
    }

    fun observeDownloadStatus(): Flow<DownloadWorkStatus> =
        workManager.getWorkInfosForUniqueWorkFlow(CorePackDownloadWorker.UNIQUE_WORK_NAME)
            .map { infos ->
                val info = infos.firstOrNull() ?: return@map DownloadWorkStatus()
                val data = if (info.state == WorkInfo.State.SUCCEEDED) info.outputData else info.progress
                DownloadWorkStatus(
                    isRunning = info.state == WorkInfo.State.RUNNING,
                    isEnqueued = info.state == WorkInfo.State.ENQUEUED,
                    state = info.state,
                    currentFile = data.getString(CorePackDownloadWorker.KEY_CURRENT_FILE) ?: "",
                    completedFiles = data.getInt(CorePackDownloadWorker.KEY_COMPLETED_FILES, 0),
                    totalFiles = data.getInt(CorePackDownloadWorker.KEY_TOTAL_FILES, 0),
                    bytesDownloaded = data.getLong(CorePackDownloadWorker.KEY_BYTES_DOWNLOADED, 0L),
                    totalBytes = data.getLong(CorePackDownloadWorker.KEY_TOTAL_BYTES, 0L),
                    percent = data.getInt(CorePackDownloadWorker.KEY_PERCENT, 0),
                    error = info.outputData.getString(CorePackDownloadWorker.KEY_ERROR),
                )
            }

    companion object {
        fun modelsRootDir(context: Context): File =
            File(context.noBackupFilesDir, "models").apply { mkdirs() }
    }
}
