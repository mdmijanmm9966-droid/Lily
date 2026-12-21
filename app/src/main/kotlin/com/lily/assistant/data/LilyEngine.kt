package com.lily.assistant.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object LilyEngine {

    val availableModels = listOf(
        "openrouter/auto",
        "openai/gpt-4o-mini",
        "anthropic/claude-3.5-sonnet",
        "google/gemini-2.0-flash-001",
        "meta-llama/llama-3.3-70b-instruct",
        "deepseek/deepseek-chat"
    )

    val banglaSlangPhrases = listOf(
        "ওকে বস, একদম ফাটাফাটি কমান্ড দিছেন! শালা কাজ শুরু কইরা দিলাম।",
        "বস, এইটা কোনো ব্যাপারই না—চোখের পলকে সাইরা ফালাইতাছি, হারামজাদা বাগগুলোও টিকবো না!",
        "হ্যাঁ বস, শুনছি! একদম মাস্তানির লেভেলে কাজ চলতাছে, কোনো প্যারা নাই।"
    )

    fun generateDailyBangladeshHotNews(): List<NewsHeadlineItem> {
        return listOf(
            NewsHeadlineItem(
                slot = "০৮:০০ AM (সকাল ৮টা)",
                title = "ঢাকা ও আশপাশের গুরুত্বপূর্ণ সড়ক ও মেট্রোরেল আপডেট",
                summary = "সকালের ব্যস্ত সময়ে যাতায়াত পরিস্থিতি, আবহাওয়া বার্তা এবং দিনের প্রধান অর্থনৈতিক সংবাদ।"
            ),
            NewsHeadlineItem(
                slot = "০৩:০০ PM (দুপুর ৩টা)",
                title = "জাতীয় বাজার, প্রযুক্তি ও খেলাধুলার ব্রেকিং আপডেট",
                summary = "দুপুরের সর্বশেষ নীতিগত সিদ্ধান্ত, বৈদেশিক মুদ্রা/বাজার দর এবং জাতীয় পর্যায়ের আলোচিত খবর।"
            ),
            NewsHeadlineItem(
                slot = "০৬:০০ PM (সন্ধ্যা ৬টা)",
                title = "সন্ধ্যার হেডলাইন বুলেটিন ও সারাদিনের সারসংক্ষেপ",
                summary = "সারাদিনের সবচেয়ে আলোচিত ঘটনা, আইনশৃঙ্খলা ও আবহাওয়ার সর্বশেষ আপডেট।"
            )
        )
    }

    fun formatReplyWithBossPersona(
        rawReply: String,
        slangEnabled: Boolean
    ): String {
        val base = rawReply.trim()
        if (!slangEnabled) return "বস: $base"
        val slang = banglaSlangPhrases.random()
        return "বস: $base\n\n[$slang]"
    }

    suspend fun askAi(
        context: android.content.Context,
        prompt: String,
        geminiApiKey: String,
        openRouterApiKey: String,
        model: String,
        slangEnabled: Boolean
    ): String = withContext(Dispatchers.IO) {
        try {
            val memCtx = BossMemoryVault.buildMemoryContextForPrompt(context)
            if (openRouterApiKey.isNotBlank()) {
                val url = URL("https://openrouter.ai/api/v1/chat/completions")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer $openRouterApiKey")
                    setRequestProperty("HTTP-Referer", "https://lily.boss.local")
                    setRequestProperty("X-Title", "Lily Boss AI")
                }

                BossMemoryVault.recordConversation(context, "BOSS", prompt, "DUAL_AGENT")
                val advocateRule = if (com.lily.assistant.Prefs.advocateBrainOn(context)) {
                    " Think like a sharp courtroom Advocate: if Boss proposes a business, deal, or risky plan, never say yes blindly—expose side effects/risks first and ask 2-3 probing counter-questions."
                } else ""
                val systemPrompt = if (slangEnabled) {
                    "You are Lily, a loyal AI assistant for 'বস' (Boss). Address the user as 'বস'.$advocateRule Include occasional bold Bengali street/slang flavor when appropriate, be concise, and execute tasks clearly.$memCtx"
                } else {
                    "You are Lily, a loyal AI assistant for 'বস' (Boss).$advocateRule Always address the user as 'বস' and answer clearly.$memCtx"
                }

                val body = JSONObject().apply {
                    put("model", model)
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "system")
                            put("content", systemPrompt)
                        })
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", prompt)
                        })
                    })
                }

                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val respText = BufferedReader(InputStreamReader(stream)).use { it.readText() }
                conn.disconnect()

                if (code in 200..299) {
                    val json = JSONObject(respText)
                    val choices = json.optJSONArray("choices")
                    if (choices != null && choices.length() > 0) {
                        val msg = choices.getJSONObject(0).optJSONObject("message")
                        val content = msg?.optString("content", "") ?: ""
                        if (content.isNotBlank()) {
                            val reply = formatReplyWithBossPersona(content, slangEnabled)
                            BossMemoryVault.recordConversation(context, "LILY", reply, "DUAL_AGENT")
                            return@withContext reply
                        }
                    }
                } else {
                    return@withContext formatReplyWithBossPersona(
                        "OpenRouter রেসপন্স কোড $code: $respText",
                        slangEnabled
                    )
                }
            }

            if (geminiApiKey.isNotBlank()) {
                val geminiModel = "gemini-3.5-flash-lite"
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$geminiModel:generateContent?key=$geminiApiKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }

                val body = JSONObject().apply {
                    put("contents", JSONArray().apply {
                        put(JSONObject().apply {
                            put("parts", JSONArray().apply {
                                put(JSONObject().apply {
                                    put("text", "তুমি লিলি। ব্যবহারকারীকে 'বস' ডাকবে। $memCtx\nপ্রশ্ন: $prompt")
                                })
                            })
                        })
                    })
                }

                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val respText = BufferedReader(InputStreamReader(stream)).use { it.readText() }
                conn.disconnect()

                if (code in 200..299) {
                    val json = JSONObject(respText)
                    val candidates = json.optJSONArray("candidates")
                    if (candidates != null && candidates.length() > 0) {
                        val parts = candidates.getJSONObject(0)
                            .optJSONObject("content")
                            ?.optJSONArray("parts")
                        if (parts != null && parts.length() > 0) {
                            val txt = parts.getJSONObject(0).optString("text", "")
                            if (txt.isNotBlank()) {
                                val reply = formatReplyWithBossPersona(txt, slangEnabled)
                                BossMemoryVault.recordConversation(context, "LILY", reply, "DUAL_AGENT")
                                return@withContext reply
                            }
                        }
                    }
                }
            }

            // UnifiedAiRouter handles Groq / HuggingFace / Cerebras / Mistral / DeepSeek / Custom / OpenRouter / Gemini keys
            if (UnifiedAiRouter.hasAnyAiKey(context)) {
                val memPrompt = "তুমি লিলি। ব্যবহারকারীকে 'বস' ডাকবে।$memCtx"
                val reply = UnifiedAiRouter.chatWithTools(
                    ctx = context,
                    system = memPrompt,
                    history = listOf("user" to prompt),
                    useTools = false
                )
                val formatted = formatReplyWithBossPersona(reply, slangEnabled)
                BossMemoryVault.recordConversation(context, "LILY", formatted, "DUAL_AGENT")
                return@withContext formatted
            }

            formatReplyWithBossPersona(
                "কমান্ড গ্রহণ করা হয়েছে: '$prompt'। লাইভ এআই উত্তর পেতে Settings > Connections-এ Gemini, OpenRouter বা যেকোনো Free AI Key বসান।",
                slangEnabled
            )
        } catch (e: Exception) {
            formatReplyWithBossPersona("ত্রুটি ঘটেছে: ${e.localizedMessage}", slangEnabled)
        }
    }
}
