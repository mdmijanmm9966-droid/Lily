package com.lily.assistant

import android.util.Log
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** Plain text chat (REST with persistent OkHttp connection pooling & zero-thinking fast path). */
object Gemini {
    private const val TAG = "LilyVoice"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun fastGenConfig(model: String): JSONObject {
        val cfg = JSONObject().put("maxOutputTokens", 950)
        if (model.contains("2.5") && !model.contains("pro", ignoreCase = true)) {
            cfg.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
        }
        return cfg
    }

    private fun call(path: String, key: String, body: String?): String {
        val startMs = System.currentTimeMillis()
        val builder = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/$path")
            .header("x-goog-api-key", key)
        if (body != null) {
            builder.post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        } else {
            builder.get()
        }
        Log.d(TAG, "Gemini request -> $path")
        return try {
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val elapsed = System.currentTimeMillis() - startMs
                if (!resp.isSuccessful) {
                    Log.e(TAG, "Gemini HTTP ${resp.code} ($elapsed ms) on $path: ${text.take(220)}")
                    throw Exception("HTTP ${resp.code}: ${text.take(400)}")
                }
                Log.d(TAG, "Gemini OK ($elapsed ms) on $path")
                text
            }
        } catch (e: SocketTimeoutException) {
            val elapsed = System.currentTimeMillis() - startMs
            Log.e(TAG, "Gemini timeout ($elapsed ms) on $path")
            throw Exception("সময় শেষ (timeout) — সার্ভার থেকে ২৫ সেকেন্ডে উত্তর আসেনি।")
        } catch (e: UnknownHostException) {
            Log.e(TAG, "Gemini no internet on $path")
            throw Exception("ইন্টারনেট সংযোগ পাওয়া যায়নি।")
        } catch (e: java.io.InterruptedIOException) {
            val elapsed = System.currentTimeMillis() - startMs
            Log.e(TAG, "Gemini interrupted/timeout ($elapsed ms) on $path: ${e.message}")
            throw Exception("সময় শেষ (timeout) — সংযোগ ধীর বা বিচ্ছিন্ন।")
        }
    }

    fun chat(key: String, model: String, system: String, history: List<Pair<String, String>>): String {
        val contents = JSONArray()
        for ((role, text) in history) {
            contents.put(
                JSONObject().put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", text)))
            )
        }
        val payload = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", fastGenConfig(model))

        val res = JSONObject(call("models/$model:generateContent", key, payload.toString()))
        val parts = res.getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts")
        val sb = StringBuilder()
        for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
        return sb.toString()
    }

    fun chatWithTools(
        ctx: android.content.Context,
        key: String,
        model: String,
        system: String,
        history: List<Pair<String, String>>
    ): String {
        val contents = JSONArray()
        for ((role, text) in history) {
            contents.put(
                JSONObject().put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", text)))
            )
        }
        val tools = JSONArray().put(
            JSONObject().put("functionDeclarations", PhoneTools.declarations(null))
        )

        repeat(4) {
            val payload = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)
                .put("tools", tools)
                .put("generationConfig", fastGenConfig(model))

            val res = JSONObject(call("models/$model:generateContent", key, payload.toString()))
            val content = res.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
            val parts = content.getJSONArray("parts")

            val functionCalls = mutableListOf<Pair<String, JSONObject>>()
            val textSb = StringBuilder()
            for (i in 0 until parts.length()) {
                val p = parts.getJSONObject(i)
                if (p.has("functionCall")) {
                    val fc = p.getJSONObject("functionCall")
                    val fnName = fc.getString("name")
                    val fnArgs = fc.optJSONObject("args") ?: JSONObject()
                    functionCalls.add(fnName to fnArgs)
                } else if (p.has("text")) {
                    textSb.append(p.optString("text"))
                }
            }

            if (functionCalls.isEmpty()) {
                return textSb.toString().ifBlank { "কাজ সম্পন্ন হয়েছে।" }
            }

            contents.put(content)
            val responseParts = JSONArray()
            for ((fnName, fnArgs) in functionCalls) {
                val toolOut = try {
                    PhoneTools.run(ctx, fnName, fnArgs)
                } catch (e: Exception) {
                    JSONObject().put("error", e.message ?: "tool error")
                }
                responseParts.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject()
                            .put("name", fnName)
                            .put("response", toolOut)
                    )
                )
            }
            contents.put(JSONObject().put("role", "user").put("parts", responseParts))
        }
        return "কাজ সম্পন্ন হয়েছে।"
    }

    fun models(key: String): String {
        val arr = JSONObject(call("models?pageSize=200", key, null)).getJSONArray("models")
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
            if (methods.contains("generateContent") || methods.contains("bidiGenerateContent")) {
                out.add(m.getString("name").removePrefix("models/"))
            }
        }
        return out.joinToString("\n")
    }

    /** Auto-discover active fast text/chat models available for this exact API key. */
    fun discoverFastTextModels(key: String): List<String> {
        return try {
            val arr = JSONObject(call("models?pageSize=200", key, null)).getJSONArray("models")
            val candidates = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
                if (!methods.contains("generateContent")) continue
                val id = m.getString("name").removePrefix("models/").trim()
                val lower = id.lowercase()
                if (!lower.startsWith("gemini-")) continue
                if (lower.contains("embedding") || lower.contains("imagen") || lower.contains("veo") ||
                    lower.contains("tts") || lower.contains("audio") || lower.contains("live") ||
                    lower.contains("aqa") || lower.contains("robotics") || lower.contains("computer-use") ||
                    lower.contains("image") || lower.contains("thinking")
                ) continue
                candidates.add(id)
            }
            val ranked = candidates.distinct().sortedBy { id ->
                val l = id.lowercase()
                when {
                    l == "gemini-3.5-flash-lite" -> 0
                    l == "gemini-3.8-flash" -> 1
                    l.contains("flash-lite") && !l.contains("preview") && !l.contains("exp") -> 2
                    l.contains("flash") && !l.contains("preview") && !l.contains("exp") && !l.contains("2.5") && !l.contains("2.0") -> 3
                    l.contains("flash-lite") -> 4
                    l.contains("flash") && !l.contains("2.5") && !l.contains("2.0") -> 5
                    l.contains("flash") -> 6
                    else -> 10
                }
            }
            Log.d(TAG, "Discovered Gemini models: ${ranked.take(6)}")
            ranked.take(4)
        } catch (e: Exception) {
            Log.w(TAG, "Gemini model discovery failed: ${e.message}")
            emptyList()
        }
    }
}
