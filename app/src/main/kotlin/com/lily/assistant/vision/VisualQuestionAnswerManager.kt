package com.lily.assistant

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * ছবি (বা শুধু লেখা) + প্রশ্ন -> Gemini-র উত্তর। বাকি সব Vision ম্যানেজার এটাকেই ব্যবহার করে।
 *
 * শুরুতে একবার: VisualQuestionAnswerManager.configure("তোমার_GEMINI_KEY", "gemini-2.5-flash")
 */
object VisualQuestionAnswerManager {

    @Volatile var apiKey: String = ""
    @Volatile var model: String = "gemini-3.5-flash-lite"

    fun configure(key: String, modelName: String? = null) {
        apiKey = key.trim()
        if (!modelName.isNullOrBlank()) model = modelName.trim()
    }

    /** bitmap = null হলে শুধু লেখা প্রশ্ন যায়। */
    suspend fun ask(bitmap: Bitmap?, question: String, language: String = "Bengali"): String =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) return@withContext "Gemini API key সেট করা নেই।"
            try {
                val parts = JSONArray()
                parts.put(JSONObject().put("text", "$question\n\nAnswer in $language, short and clear."))
                if (bitmap != null) {
                    parts.put(
                        JSONObject().put(
                            "inline_data",
                            JSONObject().put("mime_type", "image/jpeg").put("data", toBase64(bitmap))
                        )
                    )
                }
                val body = JSONObject().put(
                    "contents", JSONArray().put(JSONObject().put("parts", parts))
                )

                val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                    .openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("x-goog-api-key", apiKey)
                conn.connectTimeout = 15000
                conn.readTimeout = 60000
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray()) }

                val code = conn.responseCode
                val resp = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    .bufferedReader().use { it.readText() }
                if (code !in 200..299) return@withContext "ত্রুটি $code: ${resp.take(200)}"

                JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                    .getString("text").trim()
            } catch (e: Exception) {
                "উত্তর আনা গেল না: ${e.message}"
            }
        }

    fun scaleDown(src: Bitmap, maxSide: Int = 1280): Bitmap {
        val m = maxOf(src.width, src.height)
        if (m <= maxSide) return src
        val f = maxSide.toFloat() / m
        return Bitmap.createScaledBitmap(src, (src.width * f).toInt(), (src.height * f).toInt(), true)
    }

    private fun toBase64(bmp: Bitmap): String {
        val out = ByteArrayOutputStream()
        scaleDown(bmp).compress(Bitmap.CompressFormat.JPEG, 80, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
