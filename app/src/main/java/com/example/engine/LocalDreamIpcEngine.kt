package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.example.data.local.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class LoopbackHealthStatus(
    val isReachable: Boolean,
    val latencyMs: Long,
    val message: String,
    val discoveredModels: List<String> = emptyList()
)

class LocalDreamIpcEngine {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var activeCall: Call? = null

    fun abortActiveRequest() {
        runCatching { activeCall?.cancel() }
        activeCall = null
    }

    private fun enforceAirGapGuard(prefs: AppPreferences) {
        val host = prefs.loopbackHost.trim().lowercase(Locale.US)
        val isLoopback = host == "127.0.0.1" || host == "localhost" || host == "::1"
        if (prefs.airGapLockEnabled && !isLoopback) {
            throw SecurityException(
                "Air-Gap Lock only allows local loopback hosts (127.0.0.1 / localhost). Blocked: $host"
            )
        }
    }

    suspend fun checkHealth(prefs: AppPreferences): LoopbackHealthStatus = withContext(Dispatchers.IO) {
        try {
            enforceAirGapGuard(prefs)
            val baseUrl = prefs.loopbackBaseUrl
            val start = System.currentTimeMillis()
            val healthReq = Request.Builder().url("$baseUrl/health").get().build()

            val reachable = runCatching {
                client.newCall(healthReq).execute().use { it.isSuccessful }
            }.getOrDefault(false)

            val models = mutableListOf<String>()
            val modelsReq = Request.Builder().url("$baseUrl/v1/models/installed").get().build()
            val modelsReachable = runCatching {
                client.newCall(modelsReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        parseModelNames(body, models)
                        true
                    } else {
                        false
                    }
                }
            }.getOrDefault(false)

            val elapsed = System.currentTimeMillis() - start
            if (reachable || modelsReachable) {
                LoopbackHealthStatus(
                    isReachable = true,
                    latencyMs = elapsed,
                    message = "Connected to local daemon (${elapsed}ms)",
                    discoveredModels = models
                )
            } else {
                LoopbackHealthStatus(
                    isReachable = false,
                    latencyMs = elapsed,
                    message = "No local-dream / sd.cpp daemon listening on $baseUrl"
                )
            }
        } catch (t: Throwable) {
            LoopbackHealthStatus(
                isReachable = false,
                latencyMs = 0L,
                message = t.message ?: "Loopback probe failed"
            )
        }
    }

    suspend fun generate(
        request: GenerationRequest,
        modelId: String?,
        prefs: AppPreferences,
        onProgress: (InferenceProgress) -> Unit
    ): Bitmap = withContext(Dispatchers.IO) {
        enforceAirGapGuard(prefs)
        val baseUrl = prefs.loopbackBaseUrl
        val jsonMedia = "application/json; charset=utf-8".toMediaType()

        onProgress(
            InferenceProgress(
                stageName = "Loopback IPC",
                currentStep = 1,
                totalSteps = request.steps,
                detail = "Dispatching to $baseUrl (QNN / MNN daemon)"
            )
        )
        coroutineContext.ensureActive()

        val payload = JSONObject().apply {
            put("prompt", request.prompt)
            put("negative_prompt", request.negativePrompt)
            put("width", request.width)
            put("height", request.height)
            put("steps", request.steps)
            put("cfg_scale", request.cfgScale.toDouble())
            put("seed", request.seed)
            put("sampler", request.scheduler.id)
            put("scheduler", request.scheduler.id)
            put("size", "${request.width}x${request.height}")
            put("response_format", "b64_json")
            if (!modelId.isNullOrBlank()) {
                put("model", modelId)
            }
        }.toString()

        // Try OGAM / local-dream /txt2img first, then OpenAI-compatible /v1/images/generations
        val endpoints = listOf("$baseUrl/txt2img", "$baseUrl/v1/images/generations")
        var lastError: Throwable? = null

        for (endpoint in endpoints) {
            coroutineContext.ensureActive()
            try {
                val httpReq = Request.Builder()
                    .url(endpoint)
                    .post(payload.toRequestBody(jsonMedia))
                    .build()
                val call = client.newCall(httpReq)
                activeCall = call

                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        lastError = IllegalStateException("HTTP ${resp.code} from $endpoint")
                        return@use
                    }
                    val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                    val bytes = resp.body?.bytes()
                        ?: throw IllegalStateException("Empty response from local daemon")

                    val bitmap = if (contentType.contains("image/")) {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    } else {
                        decodeBase64ImageFromJson(String(bytes, Charsets.UTF_8))
                    }

                    if (bitmap != null) {
                        onProgress(
                            InferenceProgress(
                                stageName = "Loopback IPC",
                                currentStep = request.steps,
                                totalSteps = request.steps,
                                detail = "Decoded local daemon PNG"
                            )
                        )
                        return@withContext bitmap
                    } else {
                        lastError = IllegalStateException("Local daemon returned unreadable image payload.")
                    }
                }
            } catch (t: Throwable) {
                lastError = t
            } finally {
                activeCall = null
            }
        }

        throw lastError ?: IllegalStateException(
            "Unable to reach local OGAM / local-dream daemon on $baseUrl."
        )
    }

    private fun parseModelNames(rawJson: String, out: MutableList<String>) {
        runCatching {
            val obj = JSONObject(rawJson)
            val arr = obj.optJSONArray("models") ?: obj.optJSONArray("data") ?: return
            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                when (item) {
                    is String -> out.add(item)
                    is JSONObject -> {
                        val name = item.optString("id").ifBlank { item.optString("name") }
                        if (name.isNotBlank()) out.add(name)
                    }
                }
            }
        }
    }

    private fun decodeBase64ImageFromJson(jsonText: String): Bitmap? {
        val obj = JSONObject(jsonText)
        val b64 = when {
            obj.has("image") -> obj.optString("image")
            obj.has("b64_json") -> obj.optString("b64_json")
            obj.has("images") -> obj.optJSONArray("images")?.optString(0).orEmpty()
            obj.has("data") -> obj.optJSONArray("data")?.optJSONObject(0)?.optString("b64_json").orEmpty()
            else -> ""
        }
        val clean = b64.substringAfter("base64,").trim()
        if (clean.isEmpty()) return null
        val decoded = Base64.decode(clean, Base64.DEFAULT)
        return BitmapFactory.decodeByteArray(decoded, 0, decoded.size)
    }
}
