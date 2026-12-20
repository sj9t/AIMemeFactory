package com.aimemefactory.data.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.aimemefactory.data.rendering.FontRegistry
import com.aimemefactory.data.rendering.MemeTextRenderer
import com.aimemefactory.domain.media.SubtitleSegment
import com.aimemefactory.domain.media.SubtitleTimeline
import com.aimemefactory.domain.model.MemeLayer
import com.aimemefactory.domain.model.TextStyleSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Media3 Transformer pipeline for hardware-accelerated video trimming and timed Hindi/English
 * subtitle overlay burning.
 */
@OptIn(UnstableApi::class)
class Media3VideoProcessor(
    private val context: Context,
    private val fontRegistry: FontRegistry,
) {
    data class VideoMetadata(
        val durationMs: Long,
        val width: Int,
        val height: Int,
    )

    suspend fun inspectVideo(uri: Uri): VideoMetadata = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 5_000L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 720
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 1280
            VideoMetadata(durationMs = durationMs.coerceAtLeast(500L), width = w, height = h)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Extracts up to [count] representative keyframes across `[startMs, endMs]` for AI vision analysis.
     */
    suspend fun extractSampleFrames(
        uri: Uri,
        startMs: Long,
        endMs: Long,
        count: Int = 3,
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val safeStart = startMs.coerceAtLeast(0L)
        val safeEnd = endMs.coerceAtLeast(safeStart + 200L)
        val safeCount = count.coerceIn(1, 4)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val timestampsMs = if (safeCount == 1) {
                listOf((safeStart + safeEnd) / 2L)
            } else {
                List(safeCount) { i ->
                    safeStart + ((safeEnd - safeStart) * i) / (safeCount - 1)
                }
            }
            timestampsMs.mapNotNull { tMs ->
                retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
            }
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Trims [sourceUri] to `[startMs, endMs]`, overlays any timed [subtitles] using [MemeTextRenderer],
     * and writes an MP4 file into [outputFile].
     */
    suspend fun exportTrimmedVideo(
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        videoWidth: Int,
        videoHeight: Int,
        subtitles: List<SubtitleSegment>,
        outputFile: File,
        onProgress: (Int) -> Unit,
    ): File = withContext(Dispatchers.Main) {
        if (outputFile.exists()) outputFile.delete()
        outputFile.parentFile?.mkdirs()

        val safeStart = startMs.coerceAtLeast(0L)
        val safeEnd = endMs.coerceAtLeast(safeStart + 400L)

        val clippingConfig = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(safeStart)
            .setEndPositionMs(safeEnd)
            .build()

        val mediaItem = MediaItem.Builder()
            .setUri(sourceUri)
            .setClippingConfiguration(clippingConfig)
            .build()

        val videoEffects = if (subtitles.any { it.text.isNotBlank() }) {
            val overlay = TimedSubtitleBitmapOverlay(
                segments = subtitles,
                clipStartMs = safeStart,
                canvasW = videoWidth.coerceIn(360, 1080),
                canvasH = videoHeight.coerceIn(360, 1920),
                fontRegistry = fontRegistry,
            )
            listOf(OverlayEffect(listOf<TextureOverlay>(overlay)))
        } else {
            emptyList()
        }

        val editedMediaItem = EditedMediaItem.Builder(mediaItem)
            .setEffects(Effects(emptyList(), videoEffects))
            .build()

        suspendCancellableCoroutine { cont ->
            val mainHandler = Handler(Looper.getMainLooper())
            val progressHolder = ProgressHolder()
            var finished = false

            val transformer = Transformer.Builder(context)
                .addListener(
                    object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            finished = true
                            onProgress(100)
                            if (cont.isActive) cont.resume(outputFile)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            finished = true
                            if (cont.isActive) cont.resumeWithException(exportException)
                        }
                    },
                )
                .build()

            val poller = object : Runnable {
                override fun run() {
                    if (finished) return
                    val state = transformer.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(progressHolder.progress.coerceIn(0, 99))
                    }
                    mainHandler.postDelayed(this, 200L)
                }
            }

            transformer.start(editedMediaItem, outputFile.absolutePath)
            mainHandler.post(poller)

            cont.invokeOnCancellation {
                finished = true
                mainHandler.removeCallbacks(poller)
                transformer.cancel()
            }
        }
    }

    suspend fun saveVideoToGallery(mp4File: File, title: String): Uri = withContext(Dispatchers.IO) {
        val cleanName = title.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32).ifBlank { "meme_video" }
        val displayName = "${cleanName}_${System.currentTimeMillis()}.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AI Meme Factory")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val uri = resolver.insert(collection, values) ?: error("Unable to create MediaStore video entry")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(mp4File).use { input -> input.copyTo(out) }
            } ?: error("Unable to write exported MP4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }

    fun getShareUri(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    /**
     * Caches rendered subtitle bitmaps per active segment so Media3 OpenGL texture uploads
     * only re-draw when the subtitle cue changes.
     */
    private class TimedSubtitleBitmapOverlay(
        private val segments: List<SubtitleSegment>,
        private val clipStartMs: Long,
        private val canvasW: Int,
        private val canvasH: Int,
        private val fontRegistry: FontRegistry,
    ) : BitmapOverlay() {

        private val emptyBitmap: Bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
        }
        private var cachedSegmentKey: String? = null
        private var cachedBitmap: Bitmap = emptyBitmap

        override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings {
            return StaticOverlaySettings.Builder()
                .setBackgroundFrameAnchor(0f, 0f)
                .setOverlayFrameAnchor(0f, 0f)
                .build()
        }

        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            // Media3 Transformer resets clipped timeline presentationTimeUs starting near 0
            val absoluteVideoMs = clipStartMs + (presentationTimeUs / 1000L)
            val active = SubtitleTimeline.activeSegmentAt(segments, absoluteVideoMs)
                ?: return emptyBitmap

            val key = "${active.id}:${active.text}:${active.position}:${active.fontId}:${active.textColorArgb}"
            if (key == cachedSegmentKey) {
                return cachedBitmap
            }

            val bmp = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val layer = MemeLayer.TextLayer(
                id = active.id,
                x = 0.5f,
                y = active.position.normalizedY,
                text = active.text,
                style = TextStyleSpec(
                    fontId = active.fontId,
                    fontSizeFraction = 0.058f,
                    textColorArgb = active.textColorArgb,
                    strokeColorArgb = active.strokeColorArgb,
                    strokeWidthFraction = 0.11f,
                    backgroundColorArgb = if (active.hasBackgroundPill) 0xCC12141AL else null,
                ),
            )
            val tf = fontRegistry.getTypeface(active.fontId)
            MemeTextRenderer.drawTextLayer(canvas, layer, canvasW.toFloat(), canvasH.toFloat(), tf)

            if (cachedBitmap !== emptyBitmap) {
                cachedBitmap.recycle()
            }
            cachedSegmentKey = key
            cachedBitmap = bmp
            return bmp
        }
    }
}
