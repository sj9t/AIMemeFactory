package com.aimemefactory.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.aimemefactory.data.local.storage.PrivateMediaStorage
import com.aimemefactory.domain.ai.DetectedTag
import com.aimemefactory.domain.ai.ImageAnalysisResult
import com.aimemefactory.domain.ai.NormalizedBox
import com.aimemefactory.domain.ai.OcrBlock
import com.aimemefactory.domain.ai.VisionAnalyzer
import com.aimemefactory.domain.model.MemeDocument
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Offline on-device image analyzer combining ML Kit Devanagari+Latin OCR and
 * ML Kit Object Detection to extract text regions and scene context tags.
 */
class MlKitVisionAnalyzer(
    private val context: Context,
    private val mediaStorage: PrivateMediaStorage,
) : VisionAnalyzer {

    private val textRecognizer by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    private val objectDetector by lazy {
        val options = ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
            .enableMultipleObjects()
            .enableClassification()
            .build()
        ObjectDetection.getClient(options)
    }

    override suspend fun analyzeDocumentImage(document: MemeDocument): ImageAnalysisResult =
        withContext(Dispatchers.IO) {
            val bitmap = decodeBaseBitmap(document) ?: return@withContext ImageAnalysisResult()
            try {
                val w = bitmap.width.toFloat().coerceAtLeast(1f)
                val h = bitmap.height.toFloat().coerceAtLeast(1f)
                val inputImage = InputImage.fromBitmap(bitmap, 0)

                val visionText = runCatching {
                    textRecognizer.process(inputImage).await()
                }.getOrNull()

                val ocrBlocks = visionText?.textBlocks.orEmpty().mapNotNull { block ->
                    val rect = block.boundingBox ?: return@mapNotNull null
                    val text = block.text.trim()
                    if (text.isEmpty()) return@mapNotNull null
                    OcrBlock(
                        text = text,
                        box = NormalizedBox(
                            left = (rect.left / w).coerceIn(0f, 1f),
                            top = (rect.top / h).coerceIn(0f, 1f),
                            right = (rect.right / w).coerceIn(0f, 1f),
                            bottom = (rect.bottom / h).coerceIn(0f, 1f),
                        ),
                    )
                }

                val detectedObjects = runCatching {
                    objectDetector.process(inputImage).await()
                }.getOrNull().orEmpty()

                val tags = detectedObjects.flatMap { obj ->
                    val rect = obj.boundingBox
                    val box = NormalizedBox(
                        left = (rect.left / w).coerceIn(0f, 1f),
                        top = (rect.top / h).coerceIn(0f, 1f),
                        right = (rect.right / w).coerceIn(0f, 1f),
                        bottom = (rect.bottom / h).coerceIn(0f, 1f),
                    )
                    if (obj.labels.isEmpty()) {
                        listOf(DetectedTag("Subject", 0.5f, box))
                    } else {
                        obj.labels.map { lbl ->
                            DetectedTag(
                                label = lbl.text,
                                confidence = lbl.confidence,
                                box = box,
                            )
                        }
                    }
                }

                ImageAnalysisResult(
                    ocrBlocks = ocrBlocks,
                    detectedTags = tags,
                )
            } finally {
                bitmap.recycle()
            }
        }

    private fun decodeBaseBitmap(document: MemeDocument): Bitmap? {
        val relPath = document.baseImageRelativePath
        if (relPath != null) {
            val file = runCatching { mediaStorage.resolveRelativeFile(relPath) }.getOrNull()
            if (file != null && file.exists()) {
                return decodeSampled(file.absolutePath)
            }
        }
        val assetPath = document.bundledTemplateAssetPath
        if (assetPath != null) {
            return runCatching {
                context.assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
        return null
    }

    private fun decodeSampled(path: String, maxEdge: Int = 1024): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxDim / sample > maxEdge * 2) {
            sample *= 2
        }
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
