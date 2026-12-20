package com.aimemefactory.data.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.aimemefactory.data.rendering.FontRegistry
import com.aimemefactory.data.rendering.MemeTextRenderer
import com.aimemefactory.domain.media.GifExportConfig
import com.aimemefactory.domain.media.SubtitleSegment
import com.aimemefactory.domain.media.SubtitleTimeline
import com.aimemefactory.domain.model.MemeLayer
import com.aimemefactory.domain.model.TextStyleSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Samples trimmed video frames with [MediaMetadataRetriever], composites active Hindi/English
 * timed subtitles via [MemeTextRenderer], and encodes an animated GIF89a using [AnimatedGifEncoder].
 */
class GifExportEngine(
    private val context: Context,
    private val fontRegistry: FontRegistry,
) {
    suspend fun exportGif(
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        subtitles: List<SubtitleSegment>,
        config: GifExportConfig,
        outputFile: File,
        onProgress: (Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        if (outputFile.exists()) outputFile.delete()
        outputFile.parentFile?.mkdirs()

        val safeStart = startMs.coerceAtLeast(0L)
        val safeEnd = endMs.coerceAtLeast(safeStart + 400L)
        val durationMs = safeEnd - safeStart
        val fps = config.fps.coerceIn(4, 18)
        val frameStepMs = (1000L / fps).coerceAtLeast(50L)
        val totalFrames = ((durationMs / frameStepMs).toInt() + 1).coerceIn(2, 180)

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, sourceUri)
            val firstRaw = retriever.getFrameAtTime(
                safeStart * 1000L,
                MediaMetadataRetriever.OPTION_CLOSEST,
            ) ?: error("Unable to extract video frames for GIF")

            val targetW = config.maxWidthPx.coerceIn(240, 640)
            val targetH = ((targetW.toFloat() * firstRaw.height) / firstRaw.width.coerceAtLeast(1))
                .toInt()
                .coerceAtLeast(160)
            firstRaw.recycle()

            val pixelBuffer = IntArray(targetW * targetH)
            BufferedOutputStream(FileOutputStream(outputFile)).use { out ->
                val encoder = AnimatedGifEncoder(out, targetW, targetH)
                encoder.start()

                for (i in 0 until totalFrames) {
                    val timeMs = (safeStart + i * frameStepMs).coerceAtMost(safeEnd)
                    val rawFrame = retriever.getFrameAtTime(
                        timeMs * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                    )
                    if (rawFrame != null) {
                        val scaled = Bitmap.createScaledBitmap(rawFrame, targetW, targetH, true)
                        if (scaled !== rawFrame) rawFrame.recycle()

                        val mutableFrame = if (scaled.isMutable) {
                            scaled
                        } else {
                            scaled.copy(Bitmap.Config.ARGB_8888, true).also { scaled.recycle() }
                        }

                        val activeSub = SubtitleTimeline.activeSegmentAt(subtitles, timeMs)
                        if (activeSub != null) {
                            val canvas = Canvas(mutableFrame)
                            val layer = MemeLayer.TextLayer(
                                id = activeSub.id,
                                x = 0.5f,
                                y = activeSub.position.normalizedY,
                                text = activeSub.text,
                                style = TextStyleSpec(
                                    fontId = activeSub.fontId,
                                    fontSizeFraction = 0.068f,
                                    textColorArgb = activeSub.textColorArgb,
                                    strokeColorArgb = activeSub.strokeColorArgb,
                                    strokeWidthFraction = 0.11f,
                                    backgroundColorArgb = if (activeSub.hasBackgroundPill) 0xCC12141AL else null,
                                ),
                            )
                            val tf = fontRegistry.getTypeface(activeSub.fontId)
                            MemeTextRenderer.drawTextLayer(canvas, layer, targetW.toFloat(), targetH.toFloat(), tf)
                        }

                        mutableFrame.getPixels(pixelBuffer, 0, targetW, 0, 0, targetW, targetH)
                        mutableFrame.recycle()
                        encoder.addFrame(pixelBuffer, frameStepMs.toInt())
                    }

                    onProgress(((i + 1) * 100) / totalFrames)
                }

                encoder.finish()
            }
            outputFile
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun saveGifToGallery(gifFile: File, title: String): Uri = withContext(Dispatchers.IO) {
        val cleanName = title.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32).ifBlank { "meme_gif" }
        val displayName = "${cleanName}_${System.currentTimeMillis()}.gif"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/gif")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/AI Meme Factory")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val uri = resolver.insert(collection, values) ?: error("Unable to create MediaStore GIF entry")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(gifFile).use { input -> input.copyTo(out) }
            } ?: error("Unable to write exported GIF")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }
}
