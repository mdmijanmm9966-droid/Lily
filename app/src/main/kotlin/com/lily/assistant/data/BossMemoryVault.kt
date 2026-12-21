package com.lily.assistant.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BossChatRecord(
    val id: String,
    val speaker: String,
    val message: String,
    val source: String,
    val timestamp: String
)

data class BossMemoryFact(
    val id: String,
    val category: String,
    val fact: String,
    val createdAt: String
)

object BossMemoryVault {
    private const val FILE_NAME = "boss_master_memory.json"
    private const val MAX_CHAT_HISTORY = 500

    private fun memoryFile(context: Context): File = File(context.filesDir, FILE_NAME)

    private fun nowString(): String =
        SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date())

    @Synchronized
    private fun loadRoot(context: Context): JSONObject {
        val f = memoryFile(context)
        if (!f.exists()) {
            return JSONObject().apply {
                put("chats", JSONArray())
                put("facts", JSONArray())
            }
        }
        return try {
            JSONObject(f.readText())
        } catch (_: Exception) {
            JSONObject().apply {
                put("chats", JSONArray())
                put("facts", JSONArray())
            }
        }
    }

    @Synchronized
    private fun saveRoot(context: Context, root: JSONObject) {
        try {
            memoryFile(context).writeText(root.toString(2))
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun recordConversation(
        context: Context,
        speaker: String,
        message: String,
        source: String = "VOICE"
    ) {
        val cleanMsg = message.trim()
        if (cleanMsg.isBlank()) return

        val root = loadRoot(context)
        val chats = root.optJSONArray("chats") ?: JSONArray()

        chats.put(JSONObject().apply {
            put("id", System.nanoTime().toString())
            put("speaker", speaker)
            put("message", cleanMsg)
            put("source", source)
            put("timestamp", nowString())
        })

        val trimmed = JSONArray()
        val start = (chats.length() - MAX_CHAT_HISTORY).coerceAtLeast(0)
        for (i in start until chats.length()) {
            trimmed.put(chats.getJSONObject(i))
        }
        root.put("chats", trimmed)

        autoExtractImportantFact(root, speaker, cleanMsg)
        saveRoot(context, root)
    }

    private fun autoExtractImportantFact(root: JSONObject, speaker: String, text: String) {
        if (speaker != "BOSS") return
        val triggers = listOf("মনে রাখ", "আমার ব্র্যান্ড", "আমার দোকান", "আমার নাম", "পছন্দ", "remember", "my brand")
        if (triggers.any { text.contains(it, ignoreCase = true) }) {
            val facts = root.optJSONArray("facts") ?: JSONArray()
            val cat = if (text.contains("ব্র্যান্ড", true) || text.contains("brand", true) || text.contains("দোকান", true)) {
                "BRAND"
            } else {
                "INSTRUCTION"
            }
            facts.put(JSONObject().apply {
                put("id", System.nanoTime().toString())
                put("category", cat)
                put("fact", text)
                put("createdAt", nowString())
            })
            root.put("facts", facts)
        }
    }

    @Synchronized
    fun saveFact(context: Context, category: String, factText: String) {
        if (factText.isBlank()) return
        val root = loadRoot(context)
        val facts = root.optJSONArray("facts") ?: JSONArray()
        facts.put(JSONObject().apply {
            put("id", System.nanoTime().toString())
            put("category", category)
            put("fact", factText.trim())
            put("createdAt", nowString())
        })
        root.put("facts", facts)
        saveRoot(context, root)
    }

    @Synchronized
    fun getAllFacts(context: Context): List<BossMemoryFact> {
        val root = loadRoot(context)
        val arr = root.optJSONArray("facts") ?: JSONArray()
        val list = mutableListOf<BossMemoryFact>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                BossMemoryFact(
                    id = o.optString("id"),
                    category = o.optString("category", "GENERAL"),
                    fact = o.optString("fact"),
                    createdAt = o.optString("createdAt")
                )
            )
        }
        return list.reversed()
    }

    @Synchronized
    fun getRecentChats(context: Context, limit: Int = 50): List<BossChatRecord> {
        val root = loadRoot(context)
        val arr = root.optJSONArray("chats") ?: JSONArray()
        val list = mutableListOf<BossChatRecord>()
        val start = (arr.length() - limit).coerceAtLeast(0)
        for (i in start until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                BossChatRecord(
                    id = o.optString("id"),
                    speaker = o.optString("speaker"),
                    message = o.optString("message"),
                    source = o.optString("source"),
                    timestamp = o.optString("timestamp")
                )
            )
        }
        return list
    }

    @Synchronized
    fun searchMemory(context: Context, query: String): String {
        val q = query.trim().lowercase()
        val matchedFacts = getAllFacts(context).filter { it.fact.lowercase().contains(q) }
        val matchedChats = getRecentChats(context, 300).filter { it.message.lowercase().contains(q) }

        if (matchedFacts.isEmpty() && matchedChats.isEmpty()) {
            return "বস, '$query' নিয়ে মেমোরিতে কোনো পুরোনো তথ্য পাওয়া যায়নি।"
        }

        val sb = StringBuilder("বস, মেমোরিতে পাওয়া তথ্য:\n")
        matchedFacts.take(5).forEach { sb.append("• [স্থায়ী স্মৃতি] ${it.fact}\n") }
        matchedChats.takeLast(5).forEach { sb.append("• [${it.timestamp}] ${it.speaker}: ${it.message}\n") }
        return sb.toString().trim()
    }

    @Synchronized
    fun buildMemoryContextForPrompt(context: Context): String {
        val facts = getAllFacts(context).take(15)
        val recent = getRecentChats(context, 12)
        if (facts.isEmpty() && recent.isEmpty()) return ""

        val sb = StringBuilder("\n\n=== BOSS PERMANENT MEMORY & BRAND CONTEXT ===\n")
        if (facts.isNotEmpty()) {
            sb.append("Saved Facts & Brand Info about Boss:\n")
            facts.forEach { sb.append("- [${it.category}] ${it.fact}\n") }
        }
        if (recent.isNotEmpty()) {
            sb.append("\nRecent Conversation History with Boss:\n")
            recent.forEach { sb.append("${it.speaker} (${it.timestamp}): ${it.message}\n") }
        }
        return sb.toString()
    }

    @Synchronized
    fun clearAllMemory(context: Context) {
        saveRoot(context, JSONObject().apply {
            put("chats", JSONArray())
            put("facts", JSONArray())
        })
    }
}
