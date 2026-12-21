package com.lily.assistant.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

// =========================================================================
// 1. Shared Media & Gemini Image Utility
// =========================================================================

object MediaFileHelper {
    fun saveBitmapToExternal(
        context: Context,
        bitmap: Bitmap,
        subFolder: String,
        prefix: String
    ): File {
        val dir = File(context.getExternalFilesDir(null), subFolder).apply { mkdirs() }
        val out = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
        FileOutputStream(out).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
        }
        return out
    }

    fun copyUriToExternalImage(context: Context, uri: Uri, subFolder: String, prefix: String): File? {
        return try {
            val bmp = decodeBitmapFromUri(context, uri, 1280) ?: return null
            saveBitmapToExternal(context, bmp, subFolder, prefix)
        } catch (_: Exception) {
            null
        }
    }

    fun decodeBitmapFromUri(context: Context, uri: Uri, maxDim: Int = 1024): Bitmap? {
        return try {
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it)
            } ?: return null
            scaleDown(raw, maxDim)
        } catch (_: Exception) {
            null
        }
    }

    fun scaleDown(src: Bitmap, maxDim: Int = 1024): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= maxDim && h <= maxDim) return src
        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
        return Bitmap.createScaledBitmap(
            src,
            (w * ratio).toInt().coerceAtLeast(1),
            (h * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    fun toBase64Jpeg(bitmap: Bitmap, quality: Int = 86): String {
        val scaled = scaleDown(bitmap, 1024)
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }
}

// =========================================================================
// 2. Hair Style Studio AI Manager
// =========================================================================

data class HairStyleOption(
    val id: String,
    val nameBn: String,
    val nameEn: String,
    val group: String,
    val promptHint: String
)

data class HairStyleAiResult(
    val editedBitmap: Bitmap? = null,
    val adviceText: String = "",
    val error: String = ""
)

object HairStyleAiManager {
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    val styles = listOf(
        HairStyleOption("fade", "হাই স্কিন ফেড", "High Skin Fade", "ছেলেদের", "clean modern high skin fade haircut with textured short top, sharp hairline"),
        HairStyleOption("low_taper", "লো টেপার ফেড", "Low Taper Fade", "ছেলেদের", "stylish low taper fade with natural volume on top"),
        HairStyleOption("two_block", "কোরিয়ান টু-ব্লক", "Korean Two-Block", "ছেলেদের", "trendy Korean two-block K-pop haircut with soft layered bangs"),
        HairStyleOption("pompadour", "পম্পাডোর ক্লাসিক", "Classic Pompadour", "ছেলেদের", "sleek modern pompadour haircut with clean faded sides"),
        HairStyleOption("undercut", "ডিসকানেক্টেড আন্ডারকাট", "Undercut", "ছেলেদের", "sharp disconnected undercut with swept-back textured hair"),
        HairStyleOption("french_crop", "ফ্রেঞ্চ ক্রপ", "French Crop", "ছেলেদের", "textured French crop haircut with blunt fringe and fade sides"),
        HairStyleOption("curly_fringe", "কার্লি ফ্রিঞ্জ", "Curly Fringe Fade", "ছেলেদের", "natural curly top fringe with mid drop fade"),
        HairStyleOption("wolf_cut", "উলফ কাট (Wolf Cut)", "Wolf Cut", "ইউনিসেক্স", "trendy layered wolf cut with shaggy curtain bangs and volume"),
        HairStyleOption("bob_cut", "বব কাট (Bob Cut)", "Sleek Bob Cut", "মেয়েদের", "chic chin-length sleek bob haircut framing the face"),
        HairStyleOption("butterfly", "বাটারফ্লাই লেয়ার্স", "Butterfly Layers", "মেয়েদের", "voluminous butterfly layered long haircut with face-framing layers"),
        HairStyleOption("pixie", "পিক্সি শর্ট কাট", "Pixie Cut", "মেয়েদের", "modern soft textured pixie haircut"),
        HairStyleOption("beard_combo", "হেয়ার + বিয়ার্ড লুক", "Fade & Sharp Beard", "ছেলেদের", "sharp skin fade haircut paired with a neatly sculpted short beard")
    )

    suspend fun applyHairStyle(
        apiKey: String,
        photo: Bitmap,
        style: HairStyleOption,
        customRequest: String
    ): HairStyleAiResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext HairStyleAiResult(error = "আগে Settings > Connections-এ Gemini API Key দিন।")
        }
        val b64 = MediaFileHelper.toBase64Jpeg(photo, 88)
        val extra = if (customRequest.isNotBlank()) " Additional request: $customRequest." else ""
        val editPrompt =
            "Keep the person's exact face, eyes, skin tone, expression, clothing, and background completely unchanged. " +
                "Only change their hairstyle to: ${style.nameEn} (${style.promptHint}).$extra " +
                "Make it ultra-realistic studio barbershop/salon quality. Also give 2 short lines in Bangla explaining why this cut suits the face."

        val imageModels = listOf(
            "gemini-2.0-flash-exp-image-generation",
            "gemini-2.5-flash-image"
        )
        var lastErr = ""
        for (model in imageModels) {
            try {
                val res = callGeminiMultimodal(apiKey, model, editPrompt, b64, wantImage = true)
                if (res.editedBitmap != null) return@withContext res
                if (res.adviceText.isNotBlank()) {
                    return@withContext res
                }
            } catch (e: Exception) {
                lastErr = e.message ?: "Error"
            }
        }

        // Fallback: Vision face-shape & barbershop instruction guide if image output model isn't enabled
        return@withContext try {
            val guidePrompt =
                "তুমি একজন প্রফেশনাল হেয়ার স্টাইলিস্ট। এই ছবিটি দেখে '${style.nameBn} (${style.nameEn})' " +
                    "স্টাইলটি কীভাবে কাটতে হবে (চুলের দৈর্ঘ্য, সাইড ফেড/লেয়ার নাম্বার, মুখের শেপ অনুযায়ী টিপস) বাংলায় স্পষ্ট করে লিখে দাও। $extra"
            val visionRes = callGeminiMultimodal(apiKey, "gemini-3.5-flash-lite", guidePrompt, b64, wantImage = false)
            visionRes.copy(
                error = if (lastErr.isNotBlank()) "সরাসরি ইমেজ এডিট মডেল উপলব্ধ নয় ($lastErr), তবে ফেস-শেপ স্টাইল গাইড তৈরি হয়েছে:" else ""
            )
        } catch (e: Exception) {
            HairStyleAiResult(error = "AI হেয়ার স্টাইল ত্রুটি: ${e.message}")
        }
    }

    private fun callGeminiMultimodal(
        apiKey: String,
        model: String,
        prompt: String,
        imageBase64: String,
        wantImage: Boolean
    ): HairStyleAiResult {
        val parts = JSONArray()
            .put(JSONObject().put("text", prompt))
            .put(
                JSONObject().put(
                    "inlineData",
                    JSONObject().put("mimeType", "image/jpeg").put("data", imageBase64)
                )
            )

        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
        if (wantImage) {
            body.put(
                "generationConfig",
                JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
            )
        }

        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${raw.take(220)}")
            }
            val json = JSONObject(raw)
            val candParts = json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?: JSONArray()
            var bmp: Bitmap? = null
            val sb = StringBuilder()
            for (i in 0 until candParts.length()) {
                val p = candParts.optJSONObject(i) ?: continue
                if (p.has("text")) {
                    sb.append(p.optString("text")).append("\n")
                }
                val inline = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data")
                if (inline != null) {
                    val data = inline.optString("data")
                    if (data.isNotBlank()) {
                        val bytes = Base64.decode(data, Base64.DEFAULT)
                        bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                }
            }
            return HairStyleAiResult(editedBitmap = bmp, adviceText = sb.toString().trim())
        }
    }
}

// =========================================================================
// 3. Banknote (Real vs Fake) Inspection AI Manager
// =========================================================================

object BanknoteVerifyManager {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun inspectBanknote(
        apiKey: String,
        bitmap: Bitmap,
        currencyHint: String
    ): String = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext "⚠ আগে Settings > Connections-এ Gemini API Key দিন।"
        }
        val b64 = MediaFileHelper.toBase64Jpeg(bitmap, 92)
        val prompt = """
তুমি একজন ফরেনসিক কারেন্সি ও নোট নিরাপত্তা বিশ্লেষক। ব্যবহারকারী "$currencyHint" নোটের ছবি দিয়েছেন।
ছবিটি খুব মনোযোগ দিয়ে দেখে বাংলায় নিচের ধাপ অনুযায়ী রিপোর্ট দাও:
১) নোট শনাক্তকরণ: কোন দেশের কত টাকার নোট মনে হচ্ছে।
২) প্রাথমিক মূল্যায়ন: "আসল হওয়ার সম্ভাবনা বেশি", "সন্দেহজনক / জাল হতে পারে", নাকি "ছবি অস্পষ্ট - আবার কাছ থেকে আলোতে তুলুন"।
৩) দৃশ্যমান নিরাপত্তা চিহ্ন (যেগুলো ছবিতে দেখা যাচ্ছে):
   - জলছাপ (Watermark) ও নিরাপত্তা সুতা (Security Thread)
   - রঙ পরিবর্তনশীল কালি / হলোগ্রাম (OVI)
   - ছাপার ধার (Intaglio sharpness), মাইক্রোপ্রিন্ট ও সিরিয়াল নম্বরের এলাইনমেন্ট
   - কোনো ঝাপসা কালি, কাটা-ছেঁড়া বা নকল ছাপ আছে কি না
৪) হাতে যাচাই করার ৩টি দ্রুত উপায় (UV আলো, কাগজের খসখসে ভাব, রোদে ধরে দেখা)।
শেষে ১ লাইনে সতর্কতা দাও: ক্যামেরার ছবি দিয়ে ১০০% নিশ্চিত হওয়া যায় না, বড় অঙ্কের ক্ষেত্রে UV লাইট বা ব্যাংকের মেশিন দিয়ে যাচাই করুন।
""".trimIndent()

        val models = listOf("gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-3.1-flash-lite")
        var lastError = ""
        for (m in models) {
            try {
                val parts = JSONArray()
                    .put(JSONObject().put("text", prompt))
                    .put(
                        JSONObject().put(
                            "inlineData",
                            JSONObject().put("mimeType", "image/jpeg").put("data", b64)
                        )
                    )
                val body = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                val req = Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent")
                    .header("x-goog-api-key", apiKey)
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val text = JSONObject(raw)
                            .optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts")
                            ?.optJSONObject(0)
                            ?.optString("text")
                            .orEmpty()
                        if (text.isNotBlank()) return@withContext text.trim()
                    } else {
                        lastError = "HTTP ${resp.code}"
                    }
                }
            } catch (e: Exception) {
                lastError = e.message ?: "Network error"
            }
        }
        "⚠ নোট বিশ্লেষণ ব্যর্থ হয়েছে ($lastError)। পরিষ্কার আলোতে নোটের সোজা ছবি তুলে আবার চেষ্টা করুন।"
    }
}

// =========================================================================
// 4. YouTube Channel Connect, Full HD Video Prep, AI Agent & Upload Manager
// =========================================================================

data class YouTubeVideoMetrics(
    val id: String,
    val title: String,
    val publishedAt: String,
    val views: Long,
    val likes: Long,
    val comments: Long
)

data class YouTubeChannelSnapshot(
    val channelId: String,
    val title: String,
    val subscribers: Long,
    val totalViews: Long,
    val videoCount: Long,
    val recentVideos: List<YouTubeVideoMetrics> = emptyList(),
    val error: String = ""
)

data class YouTubeAiPackage(
    val seoTitle: String,
    val description: String,
    val tagsCsv: String,
    val thumbnailPrompt: String,
    val diagnosisAndFixBn: String
)

data class LocalVideoMeta(
    val width: Int,
    val height: Int,
    val durationSec: Int,
    val isFullHd: Boolean
)

object YouTubeAgentManager {
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    suspend fun fetchChannelAndVideos(
        youtubeApiKey: String,
        channelQuery: String
    ): YouTubeChannelSnapshot = withContext(Dispatchers.IO) {
        val key = youtubeApiKey.trim()
        val q = channelQuery.trim()
        if (key.isBlank() || q.isBlank()) {
            return@withContext YouTubeChannelSnapshot("", "", 0, 0, 0, error = "YouTube API Key এবং Channel @Handle বা Channel ID দিন।")
        }
        try {
            val cleanQuery = q
                .removePrefix("https://www.youtube.com/")
                .removePrefix("https://youtube.com/")
                .trimEnd('/')
            val channelUrl = when {
                cleanQuery.startsWith("UC") && !cleanQuery.contains(" ") ->
                    "https://www.googleapis.com/youtube/v3/channels?part=snippet,statistics&id=${URLEncoder.encode(cleanQuery, "UTF-8")}&key=$key"
                else -> {
                    val handle = cleanQuery.removePrefix("channel/").let { if (it.startsWith("@")) it else "@$it" }
                    "https://www.googleapis.com/youtube/v3/channels?part=snippet,statistics&forHandle=${URLEncoder.encode(handle, "UTF-8")}&key=$key"
                }
            }

            val chJson = getJson(channelUrl)
            val chItem = chJson.optJSONArray("items")?.optJSONObject(0)
                ?: return@withContext YouTubeChannelSnapshot("", "", 0, 0, 0, error = "চ্যানেল খুঁজে পাওয়া যায়নি। সঠিক @handle বা UC... ID দিন।")

            val chId = chItem.optString("id")
            val chTitle = chItem.optJSONObject("snippet")?.optString("title", "YouTube Channel").orEmpty()
            val stats = chItem.optJSONObject("statistics")
            val subs = stats?.optString("subscriberCount", "0")?.toLongOrNull() ?: 0L
            val views = stats?.optString("viewCount", "0")?.toLongOrNull() ?: 0L
            val vidCount = stats?.optString("videoCount", "0")?.toLongOrNull() ?: 0L

            // Fetch recent videos
            val searchUrl = "https://www.googleapis.com/youtube/v3/search?part=snippet&channelId=$chId&order=date&type=video&maxResults=6&key=$key"
            val searchJson = getJson(searchUrl)
            val sItems = searchJson.optJSONArray("items") ?: JSONArray()
            val videoIds = mutableListOf<String>()
            for (i in 0 until sItems.length()) {
                val vidId = sItems.optJSONObject(i)?.optJSONObject("id")?.optString("videoId").orEmpty()
                if (vidId.isNotBlank()) videoIds.add(vidId)
            }

            val metrics = mutableListOf<YouTubeVideoMetrics>()
            if (videoIds.isNotEmpty()) {
                val vidUrl = "https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics&id=${videoIds.joinToString(",")}&key=$key"
                val vJson = getJson(vidUrl)
                val vItems = vJson.optJSONArray("items") ?: JSONArray()
                for (i in 0 until vItems.length()) {
                    val v = vItems.optJSONObject(i) ?: continue
                    val sn = v.optJSONObject("snippet")
                    val st = v.optJSONObject("statistics")
                    metrics.add(
                        YouTubeVideoMetrics(
                            id = v.optString("id"),
                            title = sn?.optString("title", "Untitled").orEmpty(),
                            publishedAt = sn?.optString("publishedAt", "")?.take(10).orEmpty(),
                            views = st?.optString("viewCount", "0")?.toLongOrNull() ?: 0L,
                            likes = st?.optString("likeCount", "0")?.toLongOrNull() ?: 0L,
                            comments = st?.optString("commentCount", "0")?.toLongOrNull() ?: 0L
                        )
                    )
                }
            }

            YouTubeChannelSnapshot(chId, chTitle, subs, views, vidCount, metrics)
        } catch (e: Exception) {
            YouTubeChannelSnapshot("", "", 0, 0, 0, error = "YouTube API ত্রুটি: ${e.message}")
        }
    }

    private fun getJson(url: String): JSONObject {
        val req = Request.Builder().url(url).build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${raw.take(200)}")
            }
            return JSONObject(raw)
        }
    }

    suspend fun runAiAgentSeoWithContext(
        context: Context,
        videoTopic: String,
        channel: YouTubeChannelSnapshot?
    ): YouTubeAiPackage = withContext(Dispatchers.IO) {
        if (!UnifiedAiRouter.hasAnyAiKey(context)) {
            return@withContext runAiAgentSeoAndDiagnosis("", videoTopic, channel)
        }
        val channelSummary = if (channel != null && channel.channelId.isNotBlank()) {
            val vidText = channel.recentVideos.joinToString("\n") {
                "- ${it.title}: ${it.views} views, ${it.likes} likes, ${it.comments} comments"
            }
            "Channel: ${channel.title}, Subs: ${channel.subscribers}, Total Views: ${channel.totalViews}\nRecent Videos:\n$vidText"
        } else {
            "No live channel stats attached yet."
        }
        val prompt = """
তুমি একজন প্রফেশনাল YouTube Growth & SEO Agent।
নতুন ভিডিওর বিষয়/টপিক: "$videoTopic"
চ্যানেলের বর্তমান অবস্থা:
$channelSummary

নিচের ফরম্যাটে শুধুমাত্র JSON রিটার্ন করো (কোনো markdown code fence নয়):
{
  "seoTitle": "আকর্ষণীয় ক্লিক-যোগ্য টাইটেল (৬৫ অক্ষরের মধ্যে)",
  "description": "SEO সমৃদ্ধ সম্পূর্ণ ডিসক্রিপশন + ৩টি হ্যাশট্যাগ",
  "tagsCsv": "tag1, tag2, tag3, tag4, tag5, tag6, tag7, tag8",
  "thumbnailPrompt": "vivid 16:9 YouTube thumbnail visual description in English",
  "diagnosisAndFixBn": "বাংলায় স্পষ্ট রিপোর্ট: ১) ভিউ কম হলে কারণ কী হতে পারে (থাম্বনেইল/টাইটেল/ট্যাগ/হুক), ২) ঠিক করার সরাসরি ৩টি সমাধান, ৩) কখন আপলোড করলে বেশি ভিউ পাওয়া যাবে।"
}
""".trimIndent()
        return@withContext try {
            val text = UnifiedAiRouter.chatWithTools(
                ctx = context,
                system = "Return valid JSON only.",
                history = listOf("user" to prompt),
                useTools = false
            )
            val cleaned = text.substringAfter("{").substringBeforeLast("}")
            val json = JSONObject("{$cleaned}")
            YouTubeAiPackage(
                seoTitle = json.optString("seoTitle", "$videoTopic | Full HD"),
                description = json.optString("description", videoTopic),
                tagsCsv = json.optString("tagsCsv", "$videoTopic, bangla, youtube"),
                thumbnailPrompt = json.optString("thumbnailPrompt", "Bold vibrant YouTube thumbnail for $videoTopic"),
                diagnosisAndFixBn = json.optString("diagnosisAndFixBn", "ভিডিও টাইটেল ও থাম্বনেইল অপ্টিমাইজ করা হয়েছে।")
            )
        } catch (e: Exception) {
            runAiAgentSeoAndDiagnosis(UnifiedAiRouter.resolveGeminiLiveKey(context), videoTopic, channel)
        }
    }

    suspend fun runAiAgentSeoAndDiagnosis(
        geminiKey: String,
        videoTopic: String,
        channel: YouTubeChannelSnapshot?
    ): YouTubeAiPackage = withContext(Dispatchers.IO) {
        if (geminiKey.isBlank()) {
            return@withContext YouTubeAiPackage(
                seoTitle = "$videoTopic | Full HD 2026",
                description = "ভিডিও বিষয়: $videoTopic\nলাইক ও সাবস্ক্রাইব করে সাথে থাকুন।",
                tagsCsv = "$videoTopic, bangla video, trending, full hd",
                thumbnailPrompt = "Eye-catching YouTube thumbnail for $videoTopic",
                diagnosisAndFixBn = "⚠ অটোমেটিক AI এনালাইসিসের জন্য Settings > Connections-এ Gemini API Key যোগ করুন।"
            )
        }
        val channelSummary = if (channel != null && channel.channelId.isNotBlank()) {
            val vidText = channel.recentVideos.joinToString("\n") {
                "- ${it.title}: ${it.views} views, ${it.likes} likes, ${it.comments} comments"
            }
            "Channel: ${channel.title}, Subs: ${channel.subscribers}, Total Views: ${channel.totalViews}\nRecent Videos:\n$vidText"
        } else {
            "No live channel stats attached yet."
        }

        val prompt = """
তুমি একজন প্রফেশনাল YouTube Growth & SEO Agent।
নতুন ভিডিওর বিষয়/টপিক: "$videoTopic"
চ্যানেলের বর্তমান অবস্থা:
$channelSummary

নিচের ফরম্যাটে শুধুমাত্র JSON রিটার্ন করো (কোনো markdown code fence নয়):
{
  "seoTitle": "আকর্ষণীয় ক্লিক-যোগ্য টাইটেল (৬৫ অক্ষরের মধ্যে)",
  "description": "SEO সমৃদ্ধ সম্পূর্ণ ডিসক্রিপশন + ৩টি হ্যাশট্যাগ",
  "tagsCsv": "tag1, tag2, tag3, tag4, tag5, tag6, tag7, tag8",
  "thumbnailPrompt": "vivid 16:9 YouTube thumbnail visual description in English",
  "diagnosisAndFixBn": "বাংলায় স্পষ্ট রিপোর্ট: ১) ভিউ কম হলে কারণ কী হতে পারে (থাম্বনেইল/টাইটেল/ট্যাগ/হুক), ২) ঠিক করার সরাসরি ৩টি সমাধান, ৩) কখন আপলোড করলে বেশি ভিউ পাওয়া যাবে।"
}
""".trimIndent()

        return@withContext try {
            val text = com.lily.assistant.Gemini.chat(
                key = geminiKey,
                model = "gemini-3.5-flash-lite",
                system = "Return valid JSON only.",
                history = listOf("user" to prompt)
            )
            val cleaned = text.substringAfter("{").substringBeforeLast("}")
            val json = JSONObject("{$cleaned}")
            YouTubeAiPackage(
                seoTitle = json.optString("seoTitle", "$videoTopic | Full HD"),
                description = json.optString("description", videoTopic),
                tagsCsv = json.optString("tagsCsv", "$videoTopic, bangla, youtube"),
                thumbnailPrompt = json.optString("thumbnailPrompt", "Bold vibrant YouTube thumbnail for $videoTopic"),
                diagnosisAndFixBn = json.optString("diagnosisAndFixBn", "ভিডিও টাইটেল ও থাম্বনেইল অপ্টিমাইজ করা হয়েছে।")
            )
        } catch (e: Exception) {
            YouTubeAiPackage(
                seoTitle = "$videoTopic — Full HD Guide",
                description = "আজকের ভিডিও: $videoTopic\nচ্যানেলটি সাবস্ক্রাইব করুন এবং মতামত জানান।\n#Bangla #YouTube #Trending",
                tagsCsv = "$videoTopic, bangla tutorial, full hd, viral video",
                thumbnailPrompt = "High-contrast neon YouTube thumbnail about $videoTopic",
                diagnosisAndFixBn = "AI এজেন্ট ডায়াগনসিস: টাইটেল ও থাম্বনেইল কনট্রাস্ট বাড়ান, প্রথম ৫ সেকেন্ডে হুক রাখুন (${e.message})."
            )
        }
    }

    suspend fun generateThumbnail(
        context: Context,
        geminiKey: String,
        headline: String,
        visualPrompt: String
    ): Pair<Bitmap, File> = withContext(Dispatchers.IO) {
        var bmp: Bitmap? = null
        if (geminiKey.isNotBlank()) {
            val fullPrompt =
                "Create a high-click-through-rate 16:9 YouTube thumbnail artwork (1280x720 look), vivid colors, dramatic lighting, " +
                    "clean bold space for text: $visualPrompt. Theme: $headline"
            for (model in listOf("gemini-2.0-flash-exp-image-generation", "gemini-2.5-flash-image")) {
                try {
                    val body = JSONObject()
                        .put(
                            "contents",
                            JSONArray().put(
                                JSONObject().put("role", "user").put(
                                    "parts",
                                    JSONArray().put(JSONObject().put("text", fullPrompt))
                                )
                            )
                        )
                        .put(
                            "generationConfig",
                            JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
                        )
                    val req = Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                        .header("x-goog-api-key", geminiKey)
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val parts = JSONObject(resp.body?.string().orEmpty())
                                .optJSONArray("candidates")?.optJSONObject(0)
                                ?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
                            for (i in 0 until parts.length()) {
                                val inline = parts.optJSONObject(i)?.optJSONObject("inlineData")
                                    ?: parts.optJSONObject(i)?.optJSONObject("inline_data")
                                val data = inline?.optString("data").orEmpty()
                                if (data.isNotBlank()) {
                                    val bytes = Base64.decode(data, Base64.DEFAULT)
                                    bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    break
                                }
                            }
                        }
                    }
                    if (bmp != null) break
                } catch (_: Exception) {
                }
            }
        }
        val finalBmp = bmp ?: renderHighContrastThumbnailCanvas(headline.ifBlank { "FULL HD VIDEO" })
        val file = MediaFileHelper.saveBitmapToExternal(context, finalBmp, "yt_studio", "thumb")
        finalBmp to file
    }

    private fun renderHighContrastThumbnailCanvas(headline: String): Bitmap {
        val w = 1280
        val h = 720
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(Color.parseColor("#040C1E"), Color.parseColor("#0B2A52"), Color.parseColor("#180D36")),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(65, 0, 229, 255)
        }
        canvas.drawCircle(w * 0.82f, h * 0.25f, 240f, glow)
        glow.color = Color.argb(60, 255, 64, 129)
        canvas.drawCircle(w * 0.16f, h * 0.80f, 220f, glow)

        val badgeRect = RectF(64f, 62f, 340f, 132f)
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF1744") }
        canvas.drawRoundRect(badgeRect, 22f, 22f, badgePaint)

        val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("FULL HD 1080p", 84f, 109f, badgeText)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 68f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(12f, 4f, 4f, Color.BLACK)
        }
        val words = headline.trim().split(" ")
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val test = if (current.isEmpty()) word else "$current $word"
            if (titlePaint.measureText(test) > w - 140 && current.isNotEmpty()) {
                lines.add(current)
                current = word
            } else {
                current = test
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        lines.take(3).forEachIndexed { idx, line ->
            canvas.drawText(line, 68f, 290f + idx * 96f, titlePaint)
        }

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 10f
            color = Color.parseColor("#00E5FF")
        }
        canvas.drawRect(10f, 10f, w - 10f, h - 10f, borderPaint)
        return bmp
    }

    fun inspectVideoUri(context: Context, uri: Uri): LocalVideoMeta {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            LocalVideoMeta(w, h, (durMs / 1000L).toInt().coerceAtLeast(1), maxOf(w, h) >= 1920 || minOf(w, h) >= 1080)
        } catch (_: Exception) {
            LocalVideoMeta(1920, 1080, 10, true)
        } finally {
            runCatching { mmr.release() }
        }
    }

    suspend fun trimAndExportMp4(
        context: Context,
        inputUri: Uri,
        startSec: Int,
        endSec: Int
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.getExternalFilesDir(null), "yt_studio").apply { mkdirs() }
        val outFile = File(dir, "yt_fhd_${System.currentTimeMillis()}.mp4")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, inputUri, null)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackMap = HashMap<Int, Int>()
            var maxBufferSize = 256 * 1024
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    val dstIdx = muxer.addTrack(fmt)
                    trackMap[i] = dstIdx
                    if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        val s = fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                        if (s > maxBufferSize) maxBufferSize = s
                    }
                }
            }
            muxer.start()
            val startUs = startSec.coerceAtLeast(0) * 1_000_000L
            val endUs = if (endSec > startSec) endSec * 1_000_000L else Long.MAX_VALUE
            if (startUs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val buffer = ByteBuffer.allocate(maxBufferSize)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val trackIndex = extractor.sampleTrackIndex
                if (trackIndex < 0) break
                val pts = extractor.sampleTime
                if (pts > endUs) break
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val dstIndex = trackMap[trackIndex]
                if (dstIndex != null) {
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = (pts - startUs).coerceAtLeast(0L)
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(dstIndex, buffer, info)
                }
                extractor.advance()
            }
            muxer.stop()
            outFile
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    suspend fun uploadVideoResumable(
        oauthToken: String,
        videoFile: File,
        title: String,
        description: String,
        tagsCsv: String,
        privacyStatus: String = "public"
    ): String = withContext(Dispatchers.IO) {
        val token = oauthToken.trim()
        if (token.isBlank()) {
            return@withContext "⚠ সরাসরি API আপলোডের জন্য YouTube OAuth Bearer Token প্রয়োজন। অথবা নিচের 'YouTube অ্যাপে পাঠান' বোতামে ট্যাপ করে এক ক্লিকে আপলোড করুন (Title, Description ও Tags অটো কপি করা আছে)।"
        }
        val tagsArr = JSONArray()
        tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }.take(15).forEach { tagsArr.put(it) }
        val metaJson = JSONObject()
            .put(
                "snippet",
                JSONObject()
                    .put("title", title.take(98))
                    .put("description", description)
                    .put("tags", tagsArr)
                    .put("categoryId", "22")
            )
            .put(
                "status",
                JSONObject().put("privacyStatus", privacyStatus)
            )

        val initReq = Request.Builder()
            .url("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status")
            .header("Authorization", "Bearer $token")
            .header("X-Upload-Content-Length", videoFile.length().toString())
            .header("X-Upload-Content-Type", "video/mp4")
            .post(metaJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val uploadSessionUrl = client.newCall(initReq).execute().use { resp ->
            val err = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext "⚠ YouTube আপলোড সেশন শুরু ব্যর্থ (HTTP ${resp.code}): ${err.take(220)}"
            }
            resp.header("Location").orEmpty()
        }
        if (uploadSessionUrl.isBlank()) {
            return@withContext "⚠ Upload URL পাওয়া যায়নি।"
        }

        val bytes = videoFile.readBytes()
        val putReq = Request.Builder()
            .url(uploadSessionUrl)
            .put(bytes.toRequestBody("video/mp4".toMediaType()))
            .build()

        client.newCall(putReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@withContext "⚠ ভিডিও ফাইল আপলোড ব্যর্থ (HTTP ${resp.code}): ${raw.take(220)}"
            }
            val vidId = runCatching { JSONObject(raw).optString("id") }.getOrDefault("")
            if (vidId.isNotBlank()) {
                "✅ ভিডিও সফলভাবে YouTube-এ আপলোড হয়েছে! Video ID: $vidId\nলিংক: https://youtu.be/$vidId"
            } else {
                "✅ ভিডিও আপলোড সম্পন্ন হয়েছে!"
            }
        }
    }
}
