package com.aimemefactory.data.ai

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.aimemefactory.domain.ai.ModelQuantization
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Resumable WorkManager worker that downloads a quantized GGUF model (and its `mmproj`
 * multimodal projector when `quant.isVisionModel` is true) into `filesDir/models/`, checks
 * free storage, supports HTTP Range resume via `.part` files, and verifies SHA-256 checksums.
 */
class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private data class ArtifactSpec(
        val url: String,
        val fileName: String,
        val expectedBytes: Long,
        val sha256: String,
    )

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val quantId = inputData.getString(KEY_QUANT_ID) ?: return@withContext Result.failure(
            workDataOf(KEY_ERROR to "Missing quantization ID"),
        )
        val quant = ModelQuantization.entries.firstOrNull { it.id == quantId }
            ?: return@withContext Result.failure(workDataOf(KEY_ERROR to "Unknown quantization: $quantId"))

        ensureNotificationChannel()
        setForeground(createForegroundInfo(quant.displayName, 0))

        val modelsDir = File(applicationContext.filesDir, "models").apply { mkdirs() }
        val artifacts = buildList {
            add(ArtifactSpec(quant.downloadUrl, quant.fileName, quant.expectedSizeBytes, quant.sha256))
            if (quant.isVisionModel) {
                add(
                    ArtifactSpec(
                        url = quant.mmprojDownloadUrl!!,
                        fileName = quant.mmprojFileName!!,
                        expectedBytes = quant.mmprojExpectedSizeBytes,
                        sha256 = quant.mmprojSha256!!,
                    ),
                )
            }
        }

        // Check combined free storage needed for any unfinalized files
        var neededBytes = 0L
        artifacts.forEach { spec ->
            val finalFile = File(modelsDir, spec.fileName)
            val partFile = File(modelsDir, "${spec.fileName}.part")
            if (finalFile.exists() && ChecksumVerifier.verifySha256(finalFile, spec.sha256)) {
                return@forEach
            }
            val partLen = if (partFile.exists()) partFile.length() else 0L
            neededBytes += (spec.expectedBytes - partLen).coerceAtLeast(0L)
        }
        val availableBytes = StatFs(modelsDir.absolutePath).availableBytes
        if (availableBytes < neededBytes + SAFETY_MARGIN_BYTES) {
            return@withContext Result.failure(
                workDataOf(KEY_ERROR to "Not enough storage. Need ${(neededBytes / (1024 * 1024))} MB free."),
            )
        }

        val totalExpectedBytes = quant.totalExpectedBytes
        var completedPrefixBytes = 0L

        for (spec in artifacts) {
            val outcome = downloadAndVerifyArtifact(
                quant = quant,
                spec = spec,
                modelsDir = modelsDir,
                completedPrefixBytes = completedPrefixBytes,
                totalExpectedBytes = totalExpectedBytes,
            )
            if (outcome != null) {
                return@withContext outcome
            }
            completedPrefixBytes += spec.expectedBytes
        }

        Result.success(
            workDataOf(
                KEY_QUANT_ID to quant.id,
                KEY_STATE to STATE_READY,
                KEY_PROGRESS to 100,
            ),
        )
    }

    /**
     * Returns null when the artifact is downloaded and verified cleanly, or a non-null WorkManager
     * [Result] when cancelled, retrying, or failed.
     */
    private suspend fun downloadAndVerifyArtifact(
        quant: ModelQuantization,
        spec: ArtifactSpec,
        modelsDir: File,
        completedPrefixBytes: Long,
        totalExpectedBytes: Long,
    ): Result? {
        val finalFile = File(modelsDir, spec.fileName)
        val partFile = File(modelsDir, "${spec.fileName}.part")

        if (finalFile.exists()) {
            if (ChecksumVerifier.verifySha256(finalFile, spec.sha256)) {
                return null
            }
            finalFile.delete()
        }

        val existingPartBytes = if (partFile.exists()) partFile.length() else 0L
        var connection: HttpURLConnection? = null
        try {
            connection = openFollowingRedirects(spec.url, existingPartBytes)
            val code = connection.responseCode

            val resumeAccepted = code == HttpURLConnection.HTTP_PARTIAL && existingPartBytes > 0L
            if (!resumeAccepted && code !in 200..299) {
                if (code == 416 && partFile.exists()) {
                    partFile.delete()
                }
                return Result.retry()
            }

            var fileDownloaded = if (resumeAccepted) existingPartBytes else 0L
            val buffer = ByteArray(64 * 1024)
            var lastNotifyMs = 0L

            connection.inputStream.use { input ->
                FileOutputStream(partFile, resumeAccepted).use { output ->
                    while (true) {
                        if (isStopped) {
                            return Result.failure(workDataOf(KEY_ERROR to "Download cancelled"))
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        fileDownloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastNotifyMs >= 450L) {
                            lastNotifyMs = now
                            val combined = completedPrefixBytes + fileDownloaded
                            val pct = ((combined * 100L) / totalExpectedBytes.coerceAtLeast(1L)).toInt().coerceIn(0, 99)
                            setProgress(
                                workDataOf(
                                    KEY_QUANT_ID to quant.id,
                                    KEY_STATE to STATE_DOWNLOADING,
                                    KEY_PROGRESS to pct,
                                    KEY_DOWNLOADED_BYTES to combined,
                                    KEY_TOTAL_BYTES to totalExpectedBytes,
                                ),
                            )
                            setForeground(createForegroundInfo(quant.displayName, pct))
                        }
                    }
                }
            }

            val combinedDone = completedPrefixBytes + fileDownloaded
            val verifyPct = ((combinedDone * 100L) / totalExpectedBytes.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
            setProgress(
                workDataOf(
                    KEY_QUANT_ID to quant.id,
                    KEY_STATE to STATE_VERIFYING,
                    KEY_PROGRESS to verifyPct,
                    KEY_DOWNLOADED_BYTES to combinedDone,
                    KEY_TOTAL_BYTES to totalExpectedBytes,
                ),
            )
            setForeground(createForegroundInfo("Verifying ${spec.fileName}...", verifyPct))

            if (!ChecksumVerifier.verifySha256(partFile, spec.sha256)) {
                partFile.delete()
                return Result.failure(
                    workDataOf(KEY_ERROR to "SHA-256 mismatch for ${spec.fileName}; deleted corrupted download."),
                )
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            return null
        } catch (t: Throwable) {
            return if (runAttemptCount < 3 && !isStopped) {
                Result.retry()
            } else {
                Result.failure(workDataOf(KEY_ERROR to (t.message ?: "Download failed")))
            }
        } finally {
            connection?.disconnect()
        }
    }

    private fun openFollowingRedirects(startUrl: String, rangeStartBytes: Long): HttpURLConnection {
        var currentUrl = startUrl
        repeat(5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "AIMemeFactory-Android/1.0")
                if (rangeStartBytes > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStartBytes-")
                }
            }
            val status = conn.responseCode
            if (status in listOf(301, 302, 303, 307, 308)) {
                val next = conn.getHeaderField("Location")
                conn.disconnect()
                if (next.isNullOrBlank()) return conn
                currentUrl = URL(URL(currentUrl), next).toString()
            } else {
                return conn
            }
        }
        error("Too many redirects while downloading model")
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "AI Model Downloads",
                NotificationManager.IMPORTANCE_LOW,
            )
            mgr.createNotificationChannel(channel)
        }
    }

    private fun createForegroundInfo(title: String, progress: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("AI Meme Factory")
            .setContentText("Downloading $title ($progress%)")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(100, progress, progress == 0)
            .setOngoing(true)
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
        const val WORK_NAME = "qwen_model_download"
        const val CHANNEL_ID = "ai_model_downloads"
        private const val NOTIFICATION_ID = 2001
        private const val SAFETY_MARGIN_BYTES = 128L * 1024L * 1024L

        const val KEY_QUANT_ID = "quant_id"
        const val KEY_STATE = "state"
        const val KEY_PROGRESS = "progress"
        const val KEY_DOWNLOADED_BYTES = "downloaded_bytes"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_ERROR = "error"

        const val STATE_DOWNLOADING = "downloading"
        const val STATE_VERIFYING = "verifying"
        const val STATE_READY = "ready"
    }
}
