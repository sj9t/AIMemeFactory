package com.aimemefactory.data.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.aimemefactory.domain.model.ExportFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Exports rendered meme bitmaps to device gallery (`MediaStore`) and provides temporary
 * `FileProvider` URIs for system Share sheets.
 */
class MediaExporter(
    private val context: Context,
) {
    suspend fun saveToGallery(
        bitmap: Bitmap,
        fileNameBase: String,
        format: ExportFormat,
        quality: Int,
    ): Uri = withContext(Dispatchers.IO) {
        val sanitized = fileNameBase.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(40).ifBlank { "meme" }
        val displayName = "${sanitized}_${System.currentTimeMillis()}.${format.extension}"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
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

        val uri = resolver.insert(collection, values)
            ?: error("Unable to create MediaStore entry for export")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                compressBitmap(bitmap, format, quality, out)
            } ?: error("Failed to open output stream for $uri")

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

    suspend fun prepareShareUri(
        bitmap: Bitmap,
        fileNameBase: String,
        format: ExportFormat,
        quality: Int,
    ): Uri = withContext(Dispatchers.IO) {
        val shareDir = File(context.cacheDir, "shared_memes").apply { mkdirs() }
        // Clean previous temporary shares
        shareDir.listFiles()?.forEach { it.delete() }

        val sanitized = fileNameBase.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(40).ifBlank { "meme" }
        val file = File(shareDir, "${sanitized}.${format.extension}")
        FileOutputStream(file).use { out ->
            compressBitmap(bitmap, format, quality, out)
        }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    private fun compressBitmap(
        bitmap: Bitmap,
        format: ExportFormat,
        quality: Int,
        outputStream: java.io.OutputStream,
    ) {
        val safeQuality = quality.coerceIn(10, 100)
        val compressFormat = when (format) {
            ExportFormat.PNG -> Bitmap.CompressFormat.PNG
            ExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
            ExportFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
        }
        bitmap.compress(compressFormat, safeQuality, outputStream)
    }
}
