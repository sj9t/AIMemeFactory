package com.aimemefactory.data.ai

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.aimemefactory.data.local.datastore.ImageGenPreferencesStore
import com.aimemefactory.domain.ai.ImageGenBackend
import com.aimemefactory.domain.ai.ImageGenPreferences
import com.aimemefactory.domain.ai.ImageGenRequest
import com.aimemefactory.domain.model.MemeProject
import com.aimemefactory.domain.repository.ProjectRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Pure JVM request/response codec for Hugging Face Router and Automatic1111 txt2img APIs.
 */
object StableDiffusionCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun buildHuggingFaceRequestJson(request: ImageGenRequest): String = buildJsonObject {
        put("inputs", JsonPrimitive(request.prompt.trim()))
        put("parameters", buildJsonObject {
            if (request.negativePrompt.isNotBlank()) {
                put("negative_prompt", JsonPrimitive(request.negativePrompt.trim()))
            }
            put("width", JsonPrimitive(request.aspect.width))
            put("height", JsonPrimitive(request.aspect.height))
            put("num_inference_steps", JsonPrimitive(request.steps.coerceIn(8, 40)))
            put("guidance_scale", JsonPrimitive(request.guidanceScale.coerceIn(1f, 15f)))
        })
    }.toString()

    fun buildAutomatic1111RequestJson(request: ImageGenRequest): String = buildJsonObject {
        put("prompt", JsonPrimitive(request.prompt.trim()))
        put("negative_prompt", JsonPrimitive(request.negativePrompt.trim()))
        put("width", JsonPrimitive(request.aspect.width))
        put("height", JsonPrimitive(request.aspect.height))
        put("steps", JsonPrimitive(request.steps.coerceIn(8, 40)))
        put("cfg_scale", JsonPrimitive(request.guidanceScale.coerceIn(1f, 15f)))
    }.toString()

    fun extractAutomatic1111Base64Image(rawResponseJson: String): String {
        val obj = json.parseToJsonElement(rawResponseJson).jsonObject
        val images = obj["images"]?.jsonArray
            ?: error("Automatic1111 response missing 'images' array")
        return images.firstOrNull()?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: error("Automatic1111 returned empty image list")
    }
}

/**
 * Experimental Stable Diffusion client gated behind [ImageGenPreferences.isFeatureEnabled].
 */
class StableDiffusionClient(
    private val context: Context,
    private val prefsStore: ImageGenPreferencesStore,
    private val projectRepository: ProjectRepository,
) {
    suspend fun generateMemeProject(request: ImageGenRequest): MemeProject = withContext(Dispatchers.IO) {
        val prefs = prefsStore.preferences.first()
        require(prefs.isFeatureEnabled) {
            "Stable Diffusion generator is disabled. Enable it in Settings first."
        }
        require(request.prompt.isNotBlank()) {
            "Please enter an image prompt."
        }

        val imageBytes = when (prefs.backend) {
            ImageGenBackend.HUGGING_FACE_ROUTER -> {
                require(prefs.isCloudOptedIn) {
                    "Please accept the cloud privacy notice before sending prompts to Hugging Face."
                }
                val token = prefsStore.readDecryptedToken()
                    ?.takeIf { it.isNotBlank() }
                    ?: error("No Hugging Face token saved. Enter your token in Settings.")
                callHuggingFace(prefs, request, token)
            }

            ImageGenBackend.AUTOMATIC1111_API -> {
                callAutomatic1111(prefs, request)
            }
        }

        val tempFile = File(context.cacheDir, "sd_gen_${System.currentTimeMillis()}.png")
        try {
            tempFile.writeBytes(imageBytes)
            val title = request.prompt.trim().take(28).ifBlank { "AI Generated Meme" }
            projectRepository.createProjectFromImageUri(Uri.fromFile(tempFile), title = title)
        } finally {
            tempFile.delete()
        }
    }

    private fun callHuggingFace(
        prefs: ImageGenPreferences,
        request: ImageGenRequest,
        token: String,
    ): ByteArray {
        val modelId = prefs.modelId.ifBlank { ImageGenPreferences.DEFAULT_HF_MODEL_ID }
        val endpoint = "https://router.huggingface.co/hf-inference/models/$modelId"
        val payload = StableDiffusionCodec.buildHuggingFaceRequestJson(request)

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "image/png")
        }

        try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty().take(200)
                error("Hugging Face HTTP $code: $err")
            }
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private fun callAutomatic1111(
        prefs: ImageGenPreferences,
        request: ImageGenRequest,
    ): ByteArray {
        val baseUrl = prefs.customBaseUrl.trimEnd('/')
        val endpoint = "$baseUrl/sdapi/v1/txt2img"
        val payload = StableDiffusionCodec.buildAutomatic1111RequestJson(request)

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }

        try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                error("SD WebUI HTTP $code: ${body.take(180)}")
            }
            val b64 = StableDiffusionCodec.extractAutomatic1111Base64Image(body)
            return Base64.decode(b64, Base64.DEFAULT)
        } finally {
            conn.disconnect()
        }
    }
}
