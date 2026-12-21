package com.lily.assistant

import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

object GeminiVision {

    const val MODEL = "gemini-2.5-flash"   // <-- নিজের মডেল নাম দিন

    private const val PROMPT =
        "Image 1 is a photo of the scene. Image 2 is a frame from the scene scene. " +
        "Reply with JSON only: " +
        "{\"owner_present\": true/false (is the owner from image 1 visible in image 2), " +
        "\"stranger_present\": true/false (is any person other than the owner visible), " +
        "\"stranger_touching_goods\": true/false (is a person other than the owner holding, " +
        "picking up or taking merchandise)}. If unsure, answer false."

    fun analyze(apiKey: String, owner: Bitmap, frame: Bitmap): JSONObject? {
        val parts = JSONArray()
            .put(JSONObject().put("text", PROMPT))
            .put(img(owner))
            .put(img(frame))
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent?key=$apiKey"
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        if (c.responseCode != 200) return null

        val text = JSONObject(c.inputStream.bufferedReader().readText())
            .getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts")
            .getJSONObject(0).getString("text")
        return JSONObject(text)
    }

    private fun img(b: Bitmap): JSONObject {
        val bos = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, 80, bos)
        return JSONObject().put(
            "inline_data", JSONObject()
                .put("mime_type", "image/jpeg")
                .put("data", Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP))
        )
    }
}
