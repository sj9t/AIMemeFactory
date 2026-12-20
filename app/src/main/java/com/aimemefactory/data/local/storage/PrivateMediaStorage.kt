package com.aimemefactory.data.local.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Manages app-private media storage (`filesDir/media/`) so user images never leave
 * private storage without explicit export/share actions.
 */
class PrivateMediaStorage(
    private val context: Context,
) {
    val mediaRootDir: File
        get() = File(context.filesDir, "media").apply { mkdirs() }

    fun resolveRelativeFile(relativePath: String): File {
        val target = File(mediaRootDir, relativePath)
        val rootCanonical = mediaRootDir.canonicalFile
        val targetCanonical = target.canonicalFile
        require(
            targetCanonical == rootCanonical ||
                targetCanonical.path.startsWith(rootCanonical.path + File.separator),
        ) {
            "Invalid relative media path: $relativePath"
        }
        return target
    }

    suspend fun importBaseImage(projectId: String, sourceUri: Uri): ImportedImageResult =
        importScaledImage(
            sourceUri = sourceUri,
            relativeDir = "projects/$projectId",
            fileName = "base_${UUID.randomUUID().toString().take(8)}.jpg",
            maxEdgePx = MAX_WORKING_IMAGE_EDGE_PX,
            preserveAlpha = false,
        )

    suspend fun importStickerImage(projectId: String, sourceUri: Uri): ImportedImageResult =
        importScaledImage(
            sourceUri = sourceUri,
            relativeDir = "projects/$projectId/stickers",
            fileName = "sticker_${UUID.randomUUID().toString().take(8)}.png",
            maxEdgePx = MAX_STICKER_EDGE_PX,
            preserveAlpha = true,
        )

    suspend fun importCustomTemplate(templateId: String, sourceUri: Uri): ImportedImageResult =
        importScaledImage(
            sourceUri = sourceUri,
            relativeDir = "templates",
            fileName = "tpl_${templateId}.png",
            maxEdgePx = MAX_WORKING_IMAGE_EDGE_PX,
            preserveAlpha = true,
        )

    suspend fun saveThumbnail(projectId: String, bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        val relPath = "projects/$projectId/thumb.jpg"
        val file = resolveRelativeFile(relPath)
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
        }
        relPath
    }

    suspend fun duplicateProjectMedia(sourceProjectId: String, targetProjectId: String): Map<String, String> =
        withContext(Dispatchers.IO) {
            val srcDir = resolveRelativeFile("projects/$sourceProjectId")
            if (!srcDir.exists()) return@withContext emptyMap()
            val dstDir = resolveRelativeFile("projects/$targetProjectId")
            dstDir.mkdirs()

            val pathMapping = mutableMapOf<String, String>()
            srcDir.walkTopDown().filter { it.isFile }.forEach { srcFile ->
                val relInsideProject = srcFile.relativeTo(srcDir).path
                val oldRel = "projects/$sourceProjectId/$relInsideProject"
                val newRel = "projects/$targetProjectId/$relInsideProject"
                val dstFile = resolveRelativeFile(newRel)
                dstFile.parentFile?.mkdirs()
                srcFile.copyTo(dstFile, overwrite = true)
                pathMapping[oldRel] = newRel
            }
            pathMapping
        }

    suspend fun deleteProjectMedia(projectId: String) = withContext(Dispatchers.IO) {
        val dir = resolveRelativeFile("projects/$projectId")
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    suspend fun deleteRelativeFile(relativePath: String) = withContext(Dispatchers.IO) {
        val file = resolveRelativeFile(relativePath)
        if (file.exists()) file.delete()
    }

    suspend fun calculateTotalStorageBytes(): Long = withContext(Dispatchers.IO) {
        mediaRootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private suspend fun importScaledImage(
        sourceUri: Uri,
        relativeDir: String,
        fileName: String,
        maxEdgePx: Int,
        preserveAlpha: Boolean,
    ): ImportedImageResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val tempCopy = File.createTempFile("import_", ".tmp", context.cacheDir)
        try {
            resolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(tempCopy).use { out -> input.copyTo(out) }
            } ?: error("Unable to open image stream")

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tempCopy.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) {
                "Selected file is not a supported image"
            }

            val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(tempCopy.absolutePath, decodeOpts)
                ?: error("Failed to decode image")

            val orientation = runCatching {
                ExifInterface(tempCopy.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val oriented = applyExifOrientation(decoded, orientation)
            if (oriented !== decoded) decoded.recycle()

            val scaled = scaleDownIfNeeded(oriented, maxEdgePx)
            if (scaled !== oriented) oriented.recycle()

            val relPath = "$relativeDir/$fileName"
            val outFile = resolveRelativeFile(relPath)
            outFile.parentFile?.mkdirs()

            FileOutputStream(outFile).use { out ->
                if (preserveAlpha) {
                    scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                } else {
                    scaled.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
            }
            val aspectRatio = scaled.width.toFloat() / scaled.height.coerceAtLeast(1).toFloat()
            scaled.recycle()

            ImportedImageResult(relativePath = relPath, aspectRatio = aspectRatio)
        } finally {
            tempCopy.delete()
        }
    }

    private fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        val maxDim = maxOf(width, height)
        while (maxDim / sample > maxEdge * 2) {
            sample *= 2
        }
        return sample
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val maxDim = maxOf(bitmap.width, bitmap.height)
        if (maxDim <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / maxDim.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    data class ImportedImageResult(
        val relativePath: String,
        val aspectRatio: Float,
    )

    companion object {
        const val MAX_WORKING_IMAGE_EDGE_PX = 2048
        const val MAX_STICKER_EDGE_PX = 1024
    }
}
