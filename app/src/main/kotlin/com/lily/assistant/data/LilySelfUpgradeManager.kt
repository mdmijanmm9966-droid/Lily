package com.lily.assistant.data

import android.content.Context
import android.util.Log
import com.lily.assistant.AppState
import com.lily.assistant.Moods
import com.lily.assistant.Prefs
import com.lily.assistant.UpdateManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class LilyLiveSkill(
    val id: String,
    val title: String,
    val triggerPhrase: String = "",
    val instruction: String,
    val sourceCode: String = "",
    val language: String = "Rule",
    val enabled: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * নিরাপদ সেলফ-আপডেট ও লাইভ স্কিল ইঞ্জিন (Google Play নীতিমালা মেনে চলে — কোনো অবৈধ .dex/.so লোড করে না):
 * ১) ভয়েস বা চ্যাটে নতুন নিয়ম/কাজ/শর্টকাট দিলে সাথে সাথে লিলির ব্রেইনে (System Prompt) আপডেট হয়।
 * ২) Java / Kotlin / JS কোড পেস্ট করলে AI সেই কোডের লজিক ও কমান্ডগুলোকে লাইভ স্কিলে রূপান্তর করে।
 * ৩) রানটাইম সেটিংস (মুড, ওয়েক-ওয়ার্ড, মডেল, অটো-লিসেন, নাম) ভয়েস/চ্যাট থেকেই আপডেট করা যায়।
 * ৪) নতুন APK রিলিজ চেক ও ইনস্টলার সরাসরি ট্রিগার করা যায়।
 */
object LilySelfUpgradeManager {
    private const val TAG = "LilyVoice"
    private const val PREF_NAME = "lily_self_upgrade_prefs"
    private const val KEY_SKILLS = "live_skills_json"

    val version = MutableStateFlow(0)

    private fun backupFile(ctx: Context) = File(ctx.filesDir, "lily_self_upgrades.json")

    @Synchronized
    fun getSkills(ctx: Context): List<LilyLiveSkill> {
        val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        var raw = sp.getString(KEY_SKILLS, "") ?: ""
        if (raw.isBlank()) {
            val f = backupFile(ctx)
            if (f.exists()) {
                raw = runCatching { f.readText() }.getOrDefault("")
            }
        }
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        val list = mutableListOf<LilyLiveSkill>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val inst = o.optString("instruction", "").trim()
            if (inst.isBlank()) continue
            list.add(
                LilyLiveSkill(
                    id = o.optString("id", "skill_$i"),
                    title = o.optString("title", "Custom Upgrade").ifBlank { "Custom Upgrade" },
                    triggerPhrase = o.optString("triggerPhrase", ""),
                    instruction = inst,
                    sourceCode = o.optString("sourceCode", ""),
                    language = o.optString("language", "Rule"),
                    enabled = o.optBoolean("enabled", true),
                    updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                )
            )
        }
        return list.sortedByDescending { it.updatedAt }
    }

    @Synchronized
    private fun saveSkills(ctx: Context, list: List<LilyLiveSkill>) {
        val arr = JSONArray()
        list.take(50).forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("title", s.title)
                    .put("triggerPhrase", s.triggerPhrase)
                    .put("instruction", s.instruction)
                    .put("sourceCode", s.sourceCode.take(6000))
                    .put("language", s.language)
                    .put("enabled", s.enabled)
                    .put("updatedAt", s.updatedAt)
            )
        }
        val json = arr.toString()
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_SKILLS, json).apply()
        runCatching { backupFile(ctx).writeText(json) }
        version.value = version.value + 1
    }

    @Synchronized
    fun upsertSkill(
        ctx: Context,
        title: String,
        instruction: String,
        triggerPhrase: String = "",
        sourceCode: String = "",
        language: String = "Rule"
    ): LilyLiveSkill {
        val cleanTitle = title.trim().ifBlank { "নতুন আপডেট" }.take(80)
        val cleanInst = instruction.trim().take(2500)
        val list = getSkills(ctx).toMutableList()
        val existingIdx = list.indexOfFirst { it.title.equals(cleanTitle, ignoreCase = true) }
        val skill = LilyLiveSkill(
            id = if (existingIdx >= 0) list[existingIdx].id else "up_${System.currentTimeMillis()}",
            title = cleanTitle,
            triggerPhrase = triggerPhrase.trim(),
            instruction = cleanInst,
            sourceCode = sourceCode.trim(),
            language = language.trim().ifBlank { "Rule" },
            enabled = true,
            updatedAt = System.currentTimeMillis()
        )
        if (existingIdx >= 0) list[existingIdx] = skill else list.add(0, skill)
        saveSkills(ctx, list)
        Log.d(TAG, "Self-upgrade installed/updated: ${skill.title} (${skill.language})")
        return skill
    }

    @Synchronized
    fun toggleSkill(ctx: Context, id: String, enabled: Boolean) {
        val list = getSkills(ctx).map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveSkills(ctx, list)
    }

    @Synchronized
    fun deleteSkill(ctx: Context, id: String) {
        val list = getSkills(ctx).filterNot { it.id == id }
        saveSkills(ctx, list)
    }

    fun removeSkillByTitleOrId(ctx: Context, query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isBlank()) return false
        val list = getSkills(ctx)
        val filtered = list.filterNot { it.id.equals(q, true) || it.title.lowercase().contains(q) }
        if (filtered.size == list.size) return false
        saveSkills(ctx, filtered)
        return true
    }

    fun buildActiveUpgradePromptBlock(ctx: Context): String {
        val active = getSkills(ctx).filter { it.enabled }
        if (active.isEmpty()) return ""
        val sb = StringBuilder("\nLIVE SELF-UPGRADES & CUSTOM SKILLS INSTALLED BY BOSS (FOLLOW STRICTLY):\n")
        active.take(15).forEachIndexed { i, s ->
            sb.append("${i + 1}) [${s.title}]")
            if (s.triggerPhrase.isNotBlank()) sb.append(" (Trigger: \"${s.triggerPhrase}\")")
            sb.append(": ${s.instruction.take(420)}\n")
        }
        return sb.toString()
    }

    fun applyRuntimeConfigUpdate(ctx: Context, rawKey: String, rawValue: String): String {
        val k = rawKey.trim().lowercase()
        val v = rawValue.trim()
        val store = AppConfigStore(ctx)
        val boolVal = v.equals("true", true) || v == "1" || v.equals("on", true) || v.contains("চালু") || v.contains("হ্যাঁ")
        return when (k) {
            "mood", "মুড" -> {
                if (!Moods.exists(v)) return "অজানা মুড: $v (friendly, love, angry, assistant, advocate, ghost)"
                val m = Moods.find(v)
                Prefs.setMood(ctx, m.id)
                AppState.mood.value = m.id
                "মুড আপডেট হয়েছে: ${m.label}"
            }
            "user_name", "name", "নাম" -> {
                if (v.isBlank()) return "নাম খালি রাখা যাবে না"
                Prefs.put(ctx, "user_name", v)
                "ব্যবহারকারীর নাম আপডেট হয়েছে: $v"
            }
            "advocate_brain", "advocate", "অ্যাডভোকেট" -> {
                Prefs.put(ctx, "advocate_brain", if (boolVal) "1" else "0")
                "অ্যাডভোকেট ব্রেন ${if (boolVal) "চালু" else "বন্ধ"} করা হয়েছে"
            }
            "wake_word", "wake_on", "ওয়েক" -> {
                Prefs.put(ctx, "wake_on", if (boolVal) "1" else "0")
                "লিলি ওয়েক-ওয়ার্ড ${if (boolVal) "চালু" else "বন্ধ"} করা হয়েছে"
            }
            "auto_listen", "অটো_লিসেন" -> {
                Prefs.put(ctx, "auto_listen", if (boolVal) "1" else "0")
                "অ্যাপ খুললেই শোনা ${if (boolVal) "চালু" else "বন্ধ"} করা হয়েছে"
            }
            "duplex_gate", "gate", "ইকো" -> {
                Prefs.put(ctx, "gate", if (boolVal) "1" else "0")
                "কথা বলার সময় মাইক মিউট ${if (boolVal) "চালু" else "বন্ধ"} করা হয়েছে"
            }
            "bangla_slang", "slang" -> {
                store.banglaSlangModeEnabled = boolVal
                "বাংলা বোল্ড স্টাইল ${if (boolVal) "চালু" else "বন্ধ"} করা হয়েছে"
            }
            "text_model", "model", "মডেল" -> {
                if (v.isBlank()) return "মডেলের নাম দিন"
                Prefs.put(ctx, "model", v)
                store.corePrimaryModel = v
                store.selectedModel = v
                "AI মডেল আপডেট হয়েছে: $v"
            }
            "live_model" -> {
                if (v.isBlank()) return "Live মডেলের নাম দিন"
                Prefs.put(ctx, "live_custom", v)
                "Live ভয়েস মডেল আপডেট হয়েছে: $v"
            }
            "update_url", "version_url" -> {
                UpdateManager.setVersionUrl(ctx, v)
                "APK Update JSON লিংক আপডেট হয়েছে: $v"
            }
            else -> {
                // Unknown key -> save as live custom preference rule so Lily remembers it immediately
                val skill = upsertSkill(ctx, "Setting: $rawKey", "User set $rawKey = $rawValue", language = "Config")
                "নতুন কনফিগারেশন '${skill.title}' হিসেবে লিলিতে আপডেট করা হয়েছে।"
            }
        }
    }

    /**
     * Parses pasted Java/Kotlin/JS code OR a plain-Bengali/English update request into an active Live Skill.
     */
    fun importCodeOrInstructionSync(
        ctx: Context,
        language: String,
        rawInput: String,
        goalNote: String = ""
    ): LilyLiveSkill {
        val cleanedInput = rawInput.trim()
        require(cleanedInput.isNotBlank()) { "আগে কোড বা আপডেট নির্দেশ লিখুন।" }

        val goal = goalNote.trim()
        if (UnifiedAiRouter.hasAnyAiKey(ctx)) {
            val prompt = """
You are Lily's Live Self-Upgrade Compiler inside an Android app.
The Boss wants to update Lily with new logic/behavior or pasted $language code.
Note: Android does not run raw uncompiled .dex/.jar files dynamically, so extract ALL functional rules, prompts, endpoints/URLs, triggers, calculations, and step-by-step behaviors into a clean executable Lily Live Skill.

User Goal / Note: ${goal.ifBlank { "Update Lily with this capability" }}
Pasted $language Content:
```
${cleanedInput.take(3500)}
```

Return JSON ONLY (no markdown fences):
{
  "title": "short descriptive Bengali/English skill title (max 50 chars)",
  "triggerPhrase": "optional voice/chat command trigger if applicable, else empty string",
  "instruction": "clear, exact step-by-step instructions and logic for Lily to follow whenever relevant or triggered (including any URLs, formulas, formats, or PhoneTools actions to invoke)"
}
""".trimIndent()
            try {
                val aiOut = UnifiedAiRouter.chatWithTools(
                    ctx = ctx,
                    system = "Return valid JSON only.",
                    history = listOf("user" to prompt),
                    useTools = false
                )
                val body = aiOut.substringAfter("{").substringBeforeLast("}")
                val obj = JSONObject("{$body}")
                val title = obj.optString("title", "").ifBlank {
                    goal.take(45).ifBlank { "$language Custom Logic" }
                }
                val trigger = obj.optString("triggerPhrase", "")
                val inst = obj.optString("instruction", "").ifBlank {
                    buildFallbackInstruction(language, cleanedInput, goal)
                }
                return upsertSkill(ctx, title, inst, trigger, cleanedInput, language)
            } catch (e: Exception) {
                Log.w(TAG, "AI code compiler fallback to direct rule: ${e.message}")
            }
        }

        val fallbackTitle = goal.take(45).ifBlank {
            cleanedInput.lineSequence().firstOrNull { it.isNotBlank() }?.take(45) ?: "$language Update"
        }
        return upsertSkill(
            ctx = ctx,
            title = fallbackTitle,
            instruction = buildFallbackInstruction(language, cleanedInput, goal),
            triggerPhrase = "",
            sourceCode = cleanedInput,
            language = language
        )
    }

    private fun buildFallbackInstruction(language: String, rawInput: String, goal: String): String {
        val prefix = if (goal.isNotBlank()) "Goal: $goal. " else ""
        return "${prefix}Apply this $language logic/rule when asked: ${rawInput.take(1200)}"
    }

    /** Executed directly by Voice/Chat PhoneTools (`self_update_lily`). */
    fun applyFromVoiceOrChatTool(
        ctx: Context,
        action: String,
        title: String,
        instruction: String,
        triggerPhrase: String,
        codeSnippet: String,
        configKey: String,
        configValue: String,
        url: String
    ): JSONObject {
        val act = action.trim().lowercase()
        return when (act) {
            "add_skill", "update_behavior", "learn", "add_shortcut" -> {
                val effectiveInst = instruction.ifBlank { codeSnippet }.trim()
                if (effectiveInst.isBlank()) {
                    JSONObject().put("error", "কী আপডেট করতে হবে তা স্পষ্ট করে দিন (instruction খালি)।")
                } else {
                    val saved = upsertSkill(
                        ctx = ctx,
                        title = title.ifBlank { effectiveInst.take(40) },
                        instruction = effectiveInst,
                        triggerPhrase = triggerPhrase,
                        sourceCode = codeSnippet,
                        language = if (codeSnippet.isNotBlank()) "Code/Skill" else "Live Rule"
                    )
                    JSONObject().put(
                        "result",
                        "✅ লিলিতে নতুন আপডেট '${saved.title}' সক্রিয় হয়েছে! এখন থেকেই এটি কাজ করবে।"
                    )
                }
            }
            "import_code", "paste_code" -> {
                val raw = codeSnippet.ifBlank { instruction }.trim()
                if (raw.isBlank()) {
                    JSONObject().put("error", "পেস্ট করার মতো কোনো কোড বা লজিক পাওয়া যায়নি।")
                } else {
                    val saved = importCodeOrInstructionSync(ctx, "Kotlin/Java", raw, title)
                    JSONObject().put(
                        "result",
                        "✅ কোড বিশ্লেষণ করে লিলির ভেতরে '${saved.title}' স্কিল হিসেবে আপডেট করা হয়েছে।"
                    )
                }
            }
            "set_config", "update_setting" -> {
                val msg = applyRuntimeConfigUpdate(ctx, configKey.ifBlank { title }, configValue.ifBlank { instruction })
                JSONObject().put("result", "✅ $msg")
            }
            "check_apk_update", "check_update" -> {
                if (url.isNotBlank()) UpdateManager.setVersionUrl(ctx, url)
                AppState.checkUpdateRequest.value = true
                JSONObject().put("result", "🔄 লিলির নতুন APK ভার্সন চেক শুরু করা হয়েছে।")
            }
            "install_apk_url", "download_update" -> {
                if (url.isBlank()) {
                    JSONObject().put("error", "APK ডাউনলোড লিংক (http/https) দিন।")
                } else {
                    AppState.directApkInstallUrl.value = url.trim()
                    JSONObject().put("result", "⬇️ নতুন APK আপডেট ডাউনলোড ও ইনস্টলার চালু হচ্ছে: ${url.trim()}")
                }
            }
            "list_skills", "list" -> {
                val list = getSkills(ctx)
                if (list.isEmpty()) {
                    JSONObject().put("result", "এখনো কোনো কাস্টম সেলফ-আপডেট স্কিল যোগ করা হয়নি।")
                } else {
                    val summary = list.joinToString("\n") { s ->
                        "${if (s.enabled) "✅" else "⏸"} ${s.title} (${s.language}): ${s.instruction.take(80)}"
                    }
                    JSONObject().put("result", summary)
                }
            }
            "remove_skill", "delete_skill" -> {
                val removed = removeSkillByTitleOrId(ctx, title.ifBlank { instruction })
                if (removed) JSONObject().put("result", "🗑 '$title' আপডেটটি মুছে ফেলা হয়েছে।")
                else JSONObject().put("error", "এই নামের কোনো আপডেট পাওয়া যায়নি।")
            }
            "open_studio" -> {
                AppState.openPanel.value = "self_upgrade"
                JSONObject().put("result", "✨ Self-Update ও Code Studio পেজ খোলা হয়েছে।")
            }
            else -> {
                val fallbackInst = instruction.ifBlank { codeSnippet }.trim()
                if (fallbackInst.isNotBlank()) {
                    val saved = upsertSkill(ctx, title.ifBlank { "Live Update" }, fallbackInst, triggerPhrase, codeSnippet)
                    JSONObject().put("result", "✅ লিলি আপডেট হয়েছে: ${saved.title}")
                } else {
                    JSONObject().put("error", "অজানা আপডেট অ্যাকশন: $action")
                }
            }
        }
    }
}
