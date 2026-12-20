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
 * Resumable WorkManager worker that downloads a quantized Qwen2.5-1.5B GGUF file into
 * `filesDir/models/`, checks free storage, supports HTTP Range resume via `.part` files,
 * and verifies SHA-256 before finalizing.
 */
class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val quantId = inputData.getString(KEY_QUANT_ID) ?: return@withContext Result.failure(
            workDataOf(KEY_ERROR to "Missing quantization ID"),
        )
        val quant = ModelQuantization.entries.firstOrNull { it.id == quantId }
            ?: return@withContext Result.failure(workDataOf(KEY_ERROR to "Unknown quantization: $quantId"))

        ensureNotificationChannel()
        setForeground(createForegroundInfo(quant.displayName, 0))

        val modelsDir = File(applicationContext.filesDir, "models").apply { mkdirs() }
        val finalFile = File(modelsDir, quant.fileName)
        val partFile = File(modelsDir, "${quant.fileName}.part")

        if (finalFile.exists()) {
            if (ChecksumVerifier.verifySha256(finalFile, quant.sha256)) {
                return@withContext Result.success(
                    workDataOf(
                        KEY_QUANT_ID to quant.id,
                        KEY_STATE to STATE_READY,
                        KEY_PROGRESS to 100,
                    ),
                )
            } else {
                finalFile.delete()
            }
        }

        // Verify free storage before starting or resuming
        val existingPartBytes = if (partFile.exists()) partFile.length() else 0L
        val remainingNeeded = (quant.expectedSizeBytes - existingPartBytes).coerceAtLeast(0L)
        val availableBytes = StatFs(modelsDir.absolutePath).availableBytes
        if (availableBytes < remainingNeeded + SAFETY_MARGIN_BYTES) {
            return@withContext Result.failure(
                workDataOf(
                    KEY_ERROR to "Not enough storage. Need ${(remainingNeeded / (1024 * 1024))} MB free.",
                ),
            )
        }

        var connection: HttpURLConnection? = null
        try {
            connection = openFollowingRedirects(quant.downloadUrl, existingPartBytes)
            val code = connection.responseCode

            val resumeAccepted = code == HttpURLConnection.HTTP_PARTIAL && existingPartBytes > 0L
            if (!resumeAccepted && code !in 200..299) {
                if (code == 416 && partFile.exists()) {
                    // Existing .part is >= server length; verify or restart
                    partFile.delete()
                }
                return@withContext Result.retry()
            }

            var downloaded = if (resumeAccepted) existingPartBytes else 0L
            val contentLength = connection.contentLengthLong
            val totalBytes = if (resumeAccepted && contentLength > 0L) {
                downloaded + contentLength
            } else if (contentLength > 0L) {
                contentLength
            } else {
                quant.expectedSizeBytes
            }

            val buffer = ByteArray(64 * 1024)
            var lastNotifyMs = 0L

            connection.inputStream.use { input ->
                FileOutputStream(partFile, resumeAccepted).use { output ->
                    while (true) {
                        if (isStopped) {
                            return@withContext Result.failure(workDataOf(KEY_ERROR to "Download cancelled"))
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastNotifyMs >= 450L) {
                            lastNotifyMs = now
                            val pct = ((downloaded * 100L) / totalBytes.coerceAtLeast(1L)).toInt().coerceIn(0, 99)
                            setProgress(
                                workDataOf(
                                    KEY_QUANT_ID to quant.id,
                                    KEY_STATE to STATE_DOWNLOADING,
                                    KEY_PROGRESS to pct,
                                    KEY_DOWNLOADED_BYTES to downloaded,
                                    KEY_TOTAL_BYTES to totalBytes,
                                ),
                            )
                            setForeground(createForegroundInfo(quant.displayName, pct))
                        }
                    }
                }
            }

            setProgress(
                workDataOf(
                    KEY_QUANT_ID to quant.id,
                    KEY_STATE to STATE_VERIFYING,
                    KEY_PROGRESS to 100,
                    KEY_DOWNLOADED_BYTES to downloaded,
                    KEY_TOTAL_BYTES to totalBytes,
                ),
            )
            setForeground(createForegroundInfo("Verifying SHA-256...", 100))

            if (!ChecksumVerifier.verifySha256(partFile, quant.sha256)) {
                partFile.delete()
                return@withContext Result.failure(
                    workDataOf(KEY_ERROR to "SHA-256 checksum mismatch; deleted corrupted download."),
                )
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            Result.success(
                workDataOf(
                    KEY_QUANT_ID to quant.id,
                    KEY_STATE to STATE_READY,
                    KEY_PROGRESS to 100,
                ),
            )
        } catch (t: Throwable) {
            if (runAttemptCount < 3 && !isStopped) {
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
