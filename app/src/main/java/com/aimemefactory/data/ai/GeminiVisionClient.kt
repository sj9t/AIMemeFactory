package com.aimemefactory.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.aimemefactory.data.local.datastore.GeminiPreferencesStore
import com.aimemefactory.data.local.storage.PrivateMediaStorage
import com.aimemefactory.domain.ai.CaptionLanguage
import com.aimemefactory.domain.ai.CaptionPlacementPlanner
import com.aimemefactory.domain.ai.CaptionSource
import com.aimemefactory.domain.ai.CaptionStyleMood
import com.aimemefactory.domain.ai.CaptionSuggestion
import com.aimemefactory.domain.ai.GeminiPreferences
import com.aimemefactory.domain.ai.GeminiVisionResponse
import com.aimemefactory.domain.ai.ImageAnalysisResult
import com.aimemefactory.domain.ai.MemePromptBuilder
import com.aimemefactory.domain.model.MemeDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class GeminiStructuredPayload(
    val sceneContext: String = "",
    val captions: List<String> = emptyList(),
)

/**
 * Pure parser for Gemini `generateContent` JSON responses so payload decoding is unit testable.
 */
object GeminiResponseParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseGenerateContentResponse(rawResponseJson: String): GeminiStructuredPayload {
        val root = json.parseToJsonElement(rawResponseJson).jsonObject
        val blockReason = root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.contentOrNull
        val candidates = root["candidates"]?.jsonArray
        val firstCandidate = candidates?.firstOrNull()?.jsonObject
        if (firstCandidate == null) {
            val reason = blockReason ?: "no candidates returned"
            error("Gemini returned no response ($reason).")
        }

        val finishReason = firstCandidate["finishReason"]?.jsonPrimitive?.contentOrNull
        val parts = firstCandidate["content"]?.jsonObject?.get("parts")?.jsonArray
        if (parts == null || parts.isEmpty()) {
            val reason = listOfNotNull(finishReason, blockReason).joinToString(" / ").ifBlank { "empty parts" }
            error("Gemini returned no text ($reason). Try again or shorten the topic hint.")
        }

        // Skip internal model reasoning parts ("thought": true) emitted by thinking models
        val nonThoughtParts = parts.filter { part ->
            part.jsonObject["thought"]?.jsonPrimitive?.booleanOrNull != true
        }
        val candidateParts = if (nonThoughtParts.isNotEmpty()) nonThoughtParts else parts
        val text = candidateParts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
            .joinToString("\n")
            .trim()
        if (text.isEmpty()) {
            val reason = listOfNotNull(finishReason, blockReason).joinToString(" / ").ifBlank { "empty text" }
            error("Gemini returned empty text ($reason). Try again.")
        }

        // Strip optional markdown code fences if present
        val cleanedJson = text
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val decoded = runCatching {
            json.decodeFromString(GeminiStructuredPayload.serializer(), cleanedJson)
        }.getOrNull()

        if (decoded != null) {
            var resolvedContext = decoded.sceneContext.trim()
            if (resolvedContext.isEmpty()) {
                val obj = runCatching { json.parseToJsonElement(cleanedJson).jsonObject }.getOrNull()
                resolvedContext = obj?.let {
                    it["scene_context"] ?: it["context"] ?: it["description"] ?: it["summary"]
                }?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            }
            if (resolvedContext.isEmpty() && decoded.captions.isNotEmpty()) {
                resolvedContext = "Visual analysis complete"
            }
            return GeminiStructuredPayload(
                sceneContext = resolvedContext,
                captions = decoded.captions,
            )
        }

        return GeminiStructuredPayload(
            sceneContext = "Visual analysis complete",
            captions = MemePromptBuilder.parseBatchOutput(text, maxCount = 5),
        )
    }
}

/**
 * Opt-in cloud vision client calling Gemini Flash (`gemini-3.8-flash` by default) over HTTPS.
 *
 * Refuses to transmit any image unless the user has explicitly opted in AND entered an API key.
 */
class GeminiVisionClient(
    private val context: Context,
    private val mediaStorage: PrivateMediaStorage,
    private val geminiStore: GeminiPreferencesStore,
) {
    suspend fun analyzeAndSuggestCaptions(
        document: MemeDocument,
        analysis: ImageAnalysisResult,
        language: CaptionLanguage,
        mood: CaptionStyleMood,
        userTopic: String,
    ): GeminiVisionResponse = withContext(Dispatchers.IO) {
        val bitmap = decodeDocumentBitmap(document)
            ?: error("No image found on canvas to send to Gemini Flash Vision.")
        try {
            analyzeBitmapsAndSuggestCaptions(
                bitmaps = listOf(bitmap),
                analysis = analysis,
                language = language,
                mood = mood,
                userTopic = userTopic,
                maxEdgePx = 1024,
            )
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun analyzeBitmapsAndSuggestCaptions(
        bitmaps: List<Bitmap>,
        analysis: ImageAnalysisResult,
        language: CaptionLanguage,
        mood: CaptionStyleMood,
        userTopic: String,
        maxEdgePx: Int = 720,
    ): GeminiVisionResponse = withContext(Dispatchers.IO) {
        val prefs = geminiStore.preferences.first()
        require(prefs.isCloudOptedIn) {
            "Cloud AI opt-in is disabled. Please accept the privacy notice first."
        }
        val apiKey = geminiStore.readDecryptedApiKey()
            ?.takeIf { it.isNotBlank() }
            ?: error("No Gemini API key saved. Enter your key in Settings.")

        val encodedFrames = bitmaps.map { encodeBitmapToBase64Jpeg(it, maxEdgePx) }
        require(encodedFrames.isNotEmpty()) {
            "No frames available to send to Gemini Flash Vision."
        }

        val modelId = prefs.modelId.ifBlank { GeminiPreferences.DEFAULT_MODEL_ID }
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent"

        val langPrompt = when (language) {
            CaptionLanguage.ENGLISH -> "English"
            CaptionLanguage.HINGLISH -> "casual Roman Hinglish (Hindi words in English letters mixed with English)"
            CaptionLanguage.HINDI_DEVANAGARI -> "natural Hindi in Devanagari script"
        }
        val topicLine = userTopic.trim().ifBlank { "auto-detect best meme angle" }
        val mediaNoun = if (encodedFrames.size > 1) "sequential video clip frames" else "meme/photo image"

        val instruction = buildString {
            append("Analyze this $mediaNoun carefully. ")
            append("Return ONLY valid JSON with two keys: ")
            append("{\"sceneContext\": \"1-2 sentence description of action, expression, and meme vibe\", ")
            append("\"captions\": [\"5 distinct short punchy meme captions or subtitle lines in $langPrompt\"]}. ")
            append("Mood: ${mood.label} (${mood.instructionHint}). ")
            append("User topic hint: $topicLine. ")
            append("Keep each caption under 14 words, no hashtags.")
        }

        val requestBody = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", JsonPrimitive("user"))
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", JsonPrimitive(instruction))
                        })
                        encodedFrames.forEach { base64Jpeg ->
                            add(buildJsonObject {
                                put("inline_data", buildJsonObject {
                                    put("mime_type", JsonPrimitive("image/jpeg"))
                                    put("data", JsonPrimitive(base64Jpeg))
                                })
                            })
                        }
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", JsonPrimitive(0.85))
                put("maxOutputTokens", JsonPrimitive(2048))
                put("responseMimeType", JsonPrimitive("application/json"))
                if (prefs.modelName.startsWith("gemini-3")) {
                    put("thinkingConfig", buildJsonObject {
                        put("thinkingLevel", JsonPrimitive("low"))
                    })
                }
                put("responseSchema", buildJsonObject {
                    put("type", JsonPrimitive("OBJECT"))
                    put("properties", buildJsonObject {
                        put("sceneContext", buildJsonObject {
                            put("type", JsonPrimitive("STRING"))
                        })
                        put("captions", buildJsonObject {
                            put("type", JsonPrimitive("ARRAY"))
                            put("items", buildJsonObject {
                                put("type", JsonPrimitive("STRING"))
                            })
                        })
                    })
                    put("required", buildJsonArray {
                        add(JsonPrimitive("sceneContext"))
                        add(JsonPrimitive("captions"))
                    })
                })
            })
        }.toString()

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 35_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("x-goog-api-key", apiKey)
        }

        try {
            conn.outputStream.use { out ->
                out.write(requestBody.toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                error("Gemini API HTTP $code: ${extractErrorMessage(body)}")
            }

            val parsed = GeminiResponseParser.parseGenerateContentResponse(body)
            val suggestions = parsed.captions
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(5)
                .mapIndexed { idx, caption ->
                    val (x, y) = CaptionPlacementPlanner.suggestAnchor(analysis, idx)
                    CaptionSuggestion(
                        text = caption,
                        suggestedX = x,
                        suggestedY = y,
                        source = CaptionSource.GEMINI_FLASH_VISION,
                    )
                }

            if (parsed.sceneContext.isBlank() && suggestions.isEmpty()) {
                error("Gemini returned an empty analysis. Please try again.")
            }

            GeminiVisionResponse(
                sceneContext = parsed.sceneContext,
                suggestions = suggestions,
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun extractErrorMessage(body: String): String {
        return runCatching {
            val root = Json.parseToJsonElement(body) as JsonObject
            val err = root["error"] as? JsonObject
            err?.get("message")?.jsonPrimitive?.content ?: body.take(180)
        }.getOrElse { body.take(180) }
    }

    private fun decodeDocumentBitmap(document: MemeDocument): Bitmap? {
        return when {
            document.baseImageRelativePath != null -> {
                val f = runCatching { mediaStorage.resolveRelativeFile(document.baseImageRelativePath) }.getOrNull()
                if (f != null && f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
            }
            document.bundledTemplateAssetPath != null -> {
                runCatching {
                    context.assets.open(document.bundledTemplateAssetPath).use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
            else -> null
        }
    }

    private fun encodeBitmapToBase64Jpeg(raw: Bitmap, maxEdge: Int): String {
        val maxDim = maxOf(raw.width, raw.height)
        val scaled = if (maxDim > maxEdge) {
            val r = maxEdge.toFloat() / maxDim.toFloat()
            Bitmap.createScaledBitmap(
                raw,
                (raw.width * r).toInt().coerceAtLeast(1),
                (raw.height * r).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            raw
        }

        return try {
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        } finally {
            if (scaled !== raw) scaled.recycle()
        }
    }
}
