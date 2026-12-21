package com.lily.assistant.data

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class VideoGenerationOutcome(
    val success: Boolean,
    val statusMessage: String,
    val item: GeneratedVideoItem? = null
)

object VideoGenerationManager {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    val providers = listOf("Gemini Veo", "Luma Dream Machine", "Runway", "Custom API")

    fun defaultModelForProvider(provider: String): String = when (provider) {
        "Gemini Veo" -> "veo-2.0-generate-001"
        "Luma Dream Machine" -> "ray-2"
        "Runway" -> "gen4_turbo"
        else -> "custom-video-v1"
    }

    suspend fun generateVideo(
        context: Context,
        provider: String,
        apiKey: String,
        model: String,
        customEndpoint: String,
        prompt: String,
        aspectRatio: String,
        durationSeconds: Int,
        onProgress: (String) -> Unit
    ): VideoGenerationOutcome = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        val cleanPrompt = prompt.trim()
        if (key.isBlank()) {
            return@withContext VideoGenerationOutcome(false, "আগে Video API Key বসান ও সেভ করুন।")
        }
        if (cleanPrompt.isBlank()) {
            return@withContext VideoGenerationOutcome(false, "ভিডিও তৈরির জন্য একটি প্রম্পট লিখুন।")
        }
        val effectiveModel = model.trim().ifBlank { defaultModelForProvider(provider) }

        when (provider) {
            "Gemini Veo" -> generateWithGeminiVeo(context, key, effectiveModel, cleanPrompt, aspectRatio, durationSeconds, onProgress)
            "Luma Dream Machine" -> generateWithLuma(context, key, effectiveModel, cleanPrompt, aspectRatio, onProgress)
            "Runway" -> generateWithRunway(context, key, effectiveModel, cleanPrompt, aspectRatio, durationSeconds, onProgress)
            else -> generateWithCustomApi(context, key, effectiveModel, customEndpoint, cleanPrompt, aspectRatio, durationSeconds, onProgress)
        }
    }

    private suspend fun generateWithGeminiVeo(
        context: Context,
        apiKey: String,
        model: String,
        prompt: String,
        aspectRatio: String,
        durationSeconds: Int,
        onProgress: (String) -> Unit
    ): VideoGenerationOutcome {
        return try {
            onProgress("Gemini Veo সার্ভারে রিকোয়েস্ট পাঠানো হচ্ছে...")
            val payload = JSONObject().apply {
                put("instances", JSONArray().put(JSONObject().put("prompt", prompt)))
                put("parameters", JSONObject().apply {
                    put("aspectRatio", aspectRatio)
                    put("durationSeconds", durationSeconds)
                })
            }
            val startReq = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$model:predictLongRunning")
                .addHeader("x-goog-api-key", apiKey)
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()

            val opName: String
            client.newCall(startReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (!resp.isSuccessful || json == null) {
                    val err = json?.optJSONObject("error")?.optString("message") ?: "HTTP ${resp.code}: ${body.take(300)}"
                    return VideoGenerationOutcome(false, "Veo API ত্রুটি: $err")
                }
                opName = json.optString("name", "")
            }

            if (opName.isBlank()) {
                return VideoGenerationOutcome(false, "Veo অপারেশন আইডি পাওয়া যায়নি।")
            }

            // Poll operation up to ~3 minutes
            var remoteVideoUrl = ""
            for (attempt in 1..36) {
                delay(5000)
                onProgress("ভিডিও রেন্ডার হচ্ছে... (${attempt * 5}s)")
                val pollReq = Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/$opName")
                    .addHeader("x-goog-api-key", apiKey)
                    .get()
                    .build()
                client.newCall(pollReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    val json = runCatching { JSONObject(body) }.getOrNull()
                    if (json != null && json.optBoolean("done", false)) {
                        if (json.has("error")) {
                            val errMsg = json.optJSONObject("error")?.optString("message") ?: "Render failed"
                            return VideoGenerationOutcome(false, "Veo রেন্ডার ব্যর্থ: $errMsg")
                        }
                        val responseObj = json.optJSONObject("response")
                        val samples = responseObj
                            ?.optJSONObject("generateVideoResponse")
                            ?.optJSONArray("generatedSamples")
                            ?: responseObj?.optJSONArray("videos")
                        if (samples != null && samples.length() > 0) {
                            val first = samples.getJSONObject(0)
                            remoteVideoUrl = first.optJSONObject("video")?.optString("uri")
                                ?: first.optString("uri", "")
                        }
                        return@use
                    }
                }
                if (remoteVideoUrl.isNotBlank()) break
            }

            if (remoteVideoUrl.isBlank()) {
                return VideoGenerationOutcome(false, "ভিডিও রেন্ডার সম্পন্ন হয়নি বা ইউআরএল পাওয়া যায়নি।")
            }

            onProgress("ভিডিও ডাউনলোড হচ্ছে...")
            val localFile = downloadMp4(context, remoteVideoUrl, mapOf("x-goog-api-key" to apiKey))
            val item = GeneratedVideoItem(
                id = "${System.currentTimeMillis()}",
                prompt = prompt,
                provider = "Gemini Veo",
                model = model,
                status = "COMPLETED",
                videoUrl = remoteVideoUrl,
                localPath = localFile?.absolutePath.orEmpty(),
                timestamp = System.currentTimeMillis()
            )
            VideoGenerationOutcome(true, "✅ ভিডিও তৈরি সম্পন্ন হয়েছে!", item)
        } catch (e: Exception) {
            VideoGenerationOutcome(false, "Veo ত্রুটি: ${e.localizedMessage}")
        }
    }

    private suspend fun generateWithLuma(
        context: Context,
        apiKey: String,
        model: String,
        prompt: String,
        aspectRatio: String,
        onProgress: (String) -> Unit
    ): VideoGenerationOutcome {
        return try {
            onProgress("Luma Dream Machine-এ রিকোয়েস্ট পাঠানো হচ্ছে...")
            val payload = JSONObject().apply {
                put("prompt", prompt)
                put("model", model)
                put("aspect_ratio", aspectRatio)
            }
            val startReq = Request.Builder()
                .url("https://api.lumalabs.ai/dream-machine/v1/generations")
                .addHeader("Authorization", "Bearer $apiKey")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()

            val genId: String
            client.newCall(startReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (!resp.isSuccessful || json == null) {
                    val err = json?.optString("detail") ?: "HTTP ${resp.code}: ${body.take(300)}"
                    return VideoGenerationOutcome(false, "Luma API ত্রুটি: $err")
                }
                genId = json.optString("id", "")
            }

            if (genId.isBlank()) return VideoGenerationOutcome(false, "Luma generation ID পাওয়া যায়নি।")

            var videoUrl = ""
            for (attempt in 1..36) {
                delay(5000)
                onProgress("Luma ভিডিও তৈরি হচ্ছে... (${attempt * 5}s)")
                val pollReq = Request.Builder()
                    .url("https://api.lumalabs.ai/dream-machine/v1/generations/$genId")
                    .addHeader("Authorization", "Bearer $apiKey")
                    .get()
                    .build()
                client.newCall(pollReq).execute().use { resp ->
                    val json = runCatching { JSONObject(resp.body?.string().orEmpty()) }.getOrNull()
                    val state = json?.optString("state", "")
                    if (state == "completed") {
                        videoUrl = json.optJSONObject("assets")?.optString("video").orEmpty()
                    } else if (state == "failed") {
                        return VideoGenerationOutcome(false, "Luma জেনারেশন ব্যর্থ: ${json.optString("failure_reason")}")
                    }
                }
                if (videoUrl.isNotBlank()) break
            }

            if (videoUrl.isBlank()) return VideoGenerationOutcome(false, "Luma টাইমআউট হয়েছে।")
            onProgress("ভিডিও ডাউনলোড হচ্ছে...")
            val localFile = downloadMp4(context, videoUrl)
            val item = GeneratedVideoItem(
                id = genId,
                prompt = prompt,
                provider = "Luma Dream Machine",
                model = model,
                status = "COMPLETED",
                videoUrl = videoUrl,
                localPath = localFile?.absolutePath.orEmpty(),
                timestamp = System.currentTimeMillis()
            )
            VideoGenerationOutcome(true, "✅ Luma ভিডিও তৈরি সম্পন্ন!", item)
        } catch (e: Exception) {
            VideoGenerationOutcome(false, "Luma ত্রুটি: ${e.localizedMessage}")
        }
    }

    private suspend fun generateWithRunway(
        context: Context,
        apiKey: String,
        model: String,
        prompt: String,
        aspectRatio: String,
        durationSeconds: Int,
        onProgress: (String) -> Unit
    ): VideoGenerationOutcome {
        return try {
            onProgress("Runway সার্ভারে রিকোয়েস্ট পাঠানো হচ্ছে...")
            val ratio = when (aspectRatio) {
                "9:16" -> "720:1280"
                "1:1" -> "960:960"
                else -> "1280:720"
            }
            val payload = JSONObject().apply {
                put("model", model)
                put("promptText", prompt)
                put("ratio", ratio)
                put("duration", durationSeconds.coerceIn(5, 10))
            }
            val startReq = Request.Builder()
                .url("https://api.dev.runwayml.com/v1/text_to_video")
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("X-Runway-Version", "2024-11-06")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()

            val taskId: String
            client.newCall(startReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (!resp.isSuccessful || json == null) {
                    val err = json?.optString("error") ?: "HTTP ${resp.code}: ${body.take(300)}"
                    return VideoGenerationOutcome(false, "Runway API ত্রুটি: $err")
                }
                taskId = json.optString("id", "")
            }

            if (taskId.isBlank()) return VideoGenerationOutcome(false, "Runway Task ID পাওয়া যায়নি।")

            var videoUrl = ""
            for (attempt in 1..36) {
                delay(5000)
                onProgress("Runway ভিডিও তৈরি হচ্ছে... (${attempt * 5}s)")
                val pollReq = Request.Builder()
                    .url("https://api.dev.runwayml.com/v1/tasks/$taskId")
                    .addHeader("Authorization", "Bearer $apiKey")
                    .addHeader("X-Runway-Version", "2024-11-06")
                    .get()
                    .build()
                client.newCall(pollReq).execute().use { resp ->
                    val json = runCatching { JSONObject(resp.body?.string().orEmpty()) }.getOrNull()
                    val status = json?.optString("status", "")
                    if (status == "SUCCEEDED") {
                        val output = json.optJSONArray("output")
                        if (output != null && output.length() > 0) {
                            videoUrl = output.optString(0, "")
                        }
                    } else if (status == "FAILED") {
                        return VideoGenerationOutcome(false, "Runway ব্যর্থ: ${json.optString("failure")}")
                    }
                }
                if (videoUrl.isNotBlank()) break
            }

            if (videoUrl.isBlank()) return VideoGenerationOutcome(false, "Runway টাইমআউট হয়েছে।")
            onProgress("ভিডিও ডাউনলোড হচ্ছে...")
            val localFile = downloadMp4(context, videoUrl)
            val item = GeneratedVideoItem(
                id = taskId,
                prompt = prompt,
                provider = "Runway",
                model = model,
                status = "COMPLETED",
                videoUrl = videoUrl,
                localPath = localFile?.absolutePath.orEmpty(),
                timestamp = System.currentTimeMillis()
            )
            VideoGenerationOutcome(true, "✅ Runway ভিডিও তৈরি সম্পন্ন!", item)
        } catch (e: Exception) {
            VideoGenerationOutcome(false, "Runway ত্রুটি: ${e.localizedMessage}")
        }
    }

    private fun generateWithCustomApi(
        context: Context,
        apiKey: String,
        model: String,
        endpoint: String,
        prompt: String,
        aspectRatio: String,
        durationSeconds: Int,
        onProgress: (String) -> Unit
    ): VideoGenerationOutcome {
        val url = endpoint.trim()
        if (url.isBlank()) {
            return VideoGenerationOutcome(false, "Custom Video API Endpoint URL বসান।")
        }
        return try {
            onProgress("Custom Video API-তে রিকোয়েস্ট পাঠানো হচ্ছে...")
            val payload = JSONObject().apply {
                put("prompt", prompt)
                put("model", model)
                put("aspect_ratio", aspectRatio)
                put("duration", durationSeconds)
            }
            val req = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $apiKey")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (!resp.isSuccessful || json == null) {
                    return VideoGenerationOutcome(false, "Custom API ত্রুটি HTTP ${resp.code}: ${body.take(300)}")
                }
                val videoUrl = json.optString("video_url")
                    .ifBlank { json.optString("url") }
                    .ifBlank { json.optJSONArray("output")?.optString(0).orEmpty() }
                if (videoUrl.isBlank()) {
                    return VideoGenerationOutcome(false, "API রেসপন্সে video_url পাওয়া যায়নি: ${body.take(200)}")
                }
                val localFile = downloadMp4(context, videoUrl)
                val item = GeneratedVideoItem(
                    id = "${System.currentTimeMillis()}",
                    prompt = prompt,
                    provider = "Custom API",
                    model = model,
                    status = "COMPLETED",
                    videoUrl = videoUrl,
                    localPath = localFile?.absolutePath.orEmpty(),
                    timestamp = System.currentTimeMillis()
                )
                VideoGenerationOutcome(true, "✅ ভিডিও তৈরি সম্পন্ন হয়েছে!", item)
            }
        } catch (e: Exception) {
            VideoGenerationOutcome(false, "Custom API ত্রুটি: ${e.localizedMessage}")
        }
    }

    private fun downloadMp4(
        context: Context,
        url: String,
        headers: Map<String, String> = emptyMap()
    ): File? {
        return try {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "LilyVideos")
            if (!dir.exists()) dir.mkdirs()
            val out = File(dir, "lily_vid_${System.currentTimeMillis()}.mp4")
            val b = Request.Builder().url(url).get()
            headers.forEach { (k, v) -> b.addHeader(k, v) }
            client.newCall(b.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.byteStream()?.use { input ->
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                }
            }
            out
        } catch (_: Exception) {
            null
        }
    }
}
