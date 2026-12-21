package com.lily.assistant.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedContact(
    val id: String,
    val name: String,
    val phone: String
)

data class DownloadedApkItem(
    val fileName: String,
    val sourceUrl: String,
    val savedPath: String,
    val timestamp: Long
)

data class VoiceSample(
    val id: String,
    val label: String,
    val filePath: String,
    val isBossMasterVoice: Boolean = false
)

data class RuledNoteLine(
    val lineNumber: Int,
    val text: String
)

data class NewsHeadlineItem(
    val slot: String, // 08:00 AM, 03:00 PM, 06:00 PM
    val title: String,
    val summary: String
)

data class GeneratedVideoItem(
    val id: String,
    val prompt: String,
    val provider: String,
    val model: String,
    val status: String,
    val videoUrl: String,
    val localPath: String,
    val timestamp: Long
)

data class TenActionProduct(
    val id: String,
    val name: String,
    val imagePath: String = "",
    val color: String = "সাদা (White)",
    val price: Int = 0,
    val stock: Int = 0,
    val soldToday: Int = 0,
    val lastSaleDate: String = ""
)

data class TenActionSaleRecord(
    val id: String,
    val date: String,
    val time: String,
    val productId: String,
    val productName: String,
    val color: String,
    val quantity: Int,
    val remainingStock: Int
)

class AppConfigStore(context: Context) {
    private val appCtx: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appCtx.getSharedPreferences("lily_boss_prefs", Context.MODE_PRIVATE)

    // --- ২টি মূল API Key (Core Key 1 Primary + Core Key 2 Backup) — সম্পূর্ণ কোর সিস্টেমের জন্য ---
    var corePrimaryApiKey: String
        get() = SecureKeyVault.getSecret(appCtx, "core_primary_api_key").ifBlank {
            geminiApiKey.ifBlank { openRouterApiKey }.ifBlank { freeAltApiKey }
        }
        set(value) = SecureKeyVault.putSecret(appCtx, "core_primary_api_key", value)

    var corePrimaryProviderId: String
        get() = prefs.getString("core_primary_provider_id", aiProviderId) ?: aiProviderId
        set(value) = prefs.edit().putString("core_primary_provider_id", value.trim().lowercase()).apply()

    var corePrimaryModel: String
        get() = prefs.getString("core_primary_model", selectedModel) ?: selectedModel
        set(value) = prefs.edit().putString("core_primary_model", value.trim()).apply()

    var corePrimaryBaseUrl: String
        get() = prefs.getString("core_primary_base_url", customAiBaseUrl) ?: customAiBaseUrl
        set(value) = prefs.edit().putString("core_primary_base_url", value.trim()).apply()

    var coreBackupApiKey: String
        get() = SecureKeyVault.getSecret(appCtx, "core_backup_api_key").ifBlank {
            val primary = SecureKeyVault.getSecret(appCtx, "core_primary_api_key")
            listOf(openRouterApiKey, freeAltApiKey, geminiApiKey)
                .firstOrNull { it.isNotBlank() && it != primary }
                ?: ""
        }
        set(value) = SecureKeyVault.putSecret(appCtx, "core_backup_api_key", value)

    var coreBackupProviderId: String
        get() = prefs.getString("core_backup_provider_id", "auto") ?: "auto"
        set(value) = prefs.edit().putString("core_backup_provider_id", value.trim().lowercase()).apply()

    var coreBackupModel: String
        get() = prefs.getString("core_backup_model", "openrouter/auto") ?: "openrouter/auto"
        set(value) = prefs.edit().putString("core_backup_model", value.trim()).apply()

    var coreBackupBaseUrl: String
        get() = prefs.getString("core_backup_base_url", "") ?: ""
        set(value) = prefs.edit().putString("core_backup_base_url", value.trim()).apply()

    // --- Legacy & synced Core provider slots (all encrypted via SecureKeyVault) ---
    var geminiApiKey: String
        get() = SecureKeyVault.getSecret(appCtx, "gemini_api_key", prefs, "gemini_api_key")
        set(value) = SecureKeyVault.putSecret(appCtx, "gemini_api_key", value, prefs, "gemini_api_key")

    var openRouterApiKey: String
        get() = SecureKeyVault.getSecret(appCtx, "openrouter_api_key", prefs, "openrouter_api_key")
        set(value) = SecureKeyVault.putSecret(appCtx, "openrouter_api_key", value, prefs, "openrouter_api_key")

    var freeAltApiKey: String
        get() = SecureKeyVault.getSecret(appCtx, "free_alt_api_key", prefs, "free_alt_api_key")
        set(value) = SecureKeyVault.putSecret(appCtx, "free_alt_api_key", value, prefs, "free_alt_api_key")

    var aiProviderId: String
        get() = prefs.getString("ai_provider_id", "auto") ?: "auto"
        set(value) = prefs.edit().putString("ai_provider_id", value.trim().lowercase()).apply()

    var customAiBaseUrl: String
        get() = prefs.getString("custom_ai_base_url", "") ?: ""
        set(value) = prefs.edit().putString("custom_ai_base_url", value.trim()).apply()

    var selectedModel: String
        get() = prefs.getString("selected_model", "openrouter/auto") ?: "openrouter/auto"
        set(value) = prefs.edit().putString("selected_model", value.trim()).apply()

    var bossVoiceLocked: Boolean
        get() = prefs.getBoolean("boss_voice_locked", true)
        set(value) = prefs.edit().putBoolean("boss_voice_locked", value).apply()

    var bossVoiceSignature: String
        get() = prefs.getString("boss_voice_signature", "BOSS_MASTER_VOICE_LOCKED_V1") ?: "BOSS_MASTER_VOICE_LOCKED_V1"
        set(value) = prefs.edit().putString("boss_voice_signature", value).apply()

    var newsOverlayEnabled: Boolean
        get() = prefs.getBoolean("news_overlay_enabled", true)
        set(value) = prefs.edit().putBoolean("news_overlay_enabled", value).apply()

    var banglaSlangModeEnabled: Boolean
        get() = prefs.getBoolean("bangla_slang_mode_enabled", true)
        set(value) = prefs.edit().putBoolean("bangla_slang_mode_enabled", value).apply()

    // --- সম্পূর্ণ আলাদা Meta & WhatsApp API + Meta মডেল সেটিংস ---
    var metaApiKey: String
        get() = SecureKeyVault.getSecret(appCtx, "meta_api_key", prefs, "meta_api_key")
        set(value) = SecureKeyVault.putSecret(appCtx, "meta_api_key", value, prefs, "meta_api_key")

    var metaAppId: String
        get() = prefs.getString("meta_app_id", "") ?: ""
        set(value) = prefs.edit().putString("meta_app_id", value.trim()).apply()

    var metaAppSecret: String
        get() = SecureKeyVault.getSecret(appCtx, "meta_app_secret", prefs, "meta_app_secret")
        set(value) = SecureKeyVault.putSecret(appCtx, "meta_app_secret", value, prefs, "meta_app_secret")

    var metaVerifyToken: String
        get() = prefs.getString("meta_verify_token", "lily_ai_verify_2026") ?: "lily_ai_verify_2026"
        set(value) = prefs.edit().putString("meta_verify_token", value.trim()).apply()

    var metaAiModel: String
        get() = prefs.getString("meta_ai_model", "meta-llama/llama-3.3-70b-instruct:free") ?: "meta-llama/llama-3.3-70b-instruct:free"
        set(value) = prefs.edit().putString("meta_ai_model", value.trim()).apply()

    var metaGraphVersion: String
        get() = prefs.getString("meta_graph_version", "v21.0") ?: "v21.0"
        set(value) = prefs.edit().putString("meta_graph_version", value.trim().ifBlank { "v21.0" }).apply()

    var messengerPageId: String
        get() = prefs.getString("messenger_page_id", "") ?: ""
        set(value) = prefs.edit().putString("messenger_page_id", value.trim()).apply()

    var messengerAccessToken: String
        get() = SecureKeyVault.getSecret(appCtx, "messenger_access_token", prefs, "messenger_access_token")
        set(value) = SecureKeyVault.putSecret(appCtx, "messenger_access_token", value, prefs, "messenger_access_token")

    var messengerConnected: Boolean
        get() = prefs.getBoolean("messenger_connected", false)
        set(value) = prefs.edit().putBoolean("messenger_connected", value).apply()

    var messengerAccountName: String
        get() = prefs.getString("messenger_account_name", "") ?: ""
        set(value) = prefs.edit().putString("messenger_account_name", value).apply()

    var messengerAutoReplyEnabled: Boolean
        get() = prefs.getBoolean("messenger_auto_reply", false)
        set(value) = prefs.edit().putBoolean("messenger_auto_reply", value).apply()

    var whatsappPhoneNumberId: String
        get() = prefs.getString("whatsapp_phone_number_id", "") ?: ""
        set(value) = prefs.edit().putString("whatsapp_phone_number_id", value.trim()).apply()

    var whatsappBusinessAccountId: String
        get() = prefs.getString("whatsapp_waba_id", "") ?: ""
        set(value) = prefs.edit().putString("whatsapp_waba_id", value.trim()).apply()

    var whatsappAccessToken: String
        get() = SecureKeyVault.getSecret(appCtx, "whatsapp_access_token", prefs, "whatsapp_access_token")
        set(value) = SecureKeyVault.putSecret(appCtx, "whatsapp_access_token", value, prefs, "whatsapp_access_token")

    var whatsappConnected: Boolean
        get() = prefs.getBoolean("whatsapp_connected", false)
        set(value) = prefs.edit().putBoolean("whatsapp_connected", value).apply()

    var whatsappDisplayPhone: String
        get() = prefs.getString("whatsapp_display_phone", "") ?: ""
        set(value) = prefs.edit().putString("whatsapp_display_phone", value).apply()

    var whatsappAutoReplyEnabled: Boolean
        get() = prefs.getBoolean("whatsapp_auto_reply", false)
        set(value) = prefs.edit().putBoolean("whatsapp_auto_reply", value).apply()

    var autoAiSmartReplyEnabled: Boolean
        get() = prefs.getBoolean("auto_ai_smart_reply", true)
        set(value) = prefs.edit().putBoolean("auto_ai_smart_reply", value).apply()

    var whatsappAutoReplyPrompt: String
        get() = prefs.getString(
            "whatsapp_auto_reply_prompt",
            "আসসালামু আলাইকুম! আমি বস-এর Lily অ্যাসিস্ট্যান্ট। বস ব্যস্ত আছেন, আপনার মেসেজ নোট করে রাখা হয়েছে।"
        ) ?: ""
        set(value) = prefs.edit().putString("whatsapp_auto_reply_prompt", value).apply()

    var messengerAutoReplyPrompt: String
        get() = prefs.getString(
            "messenger_auto_reply_prompt",
            "হ্যালো! আমি বস-এর Lily। একটু পরে বস রিপ্লাই দেবেন, আপনার বার্তাটি সংরক্ষিত হয়েছে।"
        ) ?: ""
        set(value) = prefs.edit().putString("messenger_auto_reply_prompt", value).apply()

    // --- Separate Dual Agent API Keys (Lily-1 & Lily-2) ---
    var lily1ApiKey: String
        get() = SecureKeyVault.getSecret(appCtx, "lily1_api_key", prefs, "lily1_api_key")
        set(value) = SecureKeyVault.putSecret(appCtx, "lily1_api_key", value, prefs, "lily1_api_key")

    var lily1Model: String
        get() = prefs.getString("lily1_model", "openrouter/auto") ?: "openrouter/auto"
        set(value) = prefs.edit().putString("lily1_model", value.trim()).apply()

    var lily2ApiKey: String
        get() = SecureKeyVault.getSecret(appCtx, "lily2_api_key", prefs, "lily2_api_key")
        set(value) = SecureKeyVault.putSecret(appCtx, "lily2_api_key", value, prefs, "lily2_api_key")

    var lily2Model: String
        get() = prefs.getString("lily2_model", "openrouter/auto") ?: "openrouter/auto"
        set(value) = prefs.edit().putString("lily2_model", value.trim()).apply()

    // --- Video Generation API & Config ---
    var videoApiProvider: String
        get() = prefs.getString("video_api_provider", "Gemini Veo") ?: "Gemini Veo"
        set(value) = prefs.edit().putString("video_api_provider", value).apply()

    var videoApiKey: String
        get() = SecureKeyVault.getSecret(appCtx, "video_api_key", prefs, "video_api_key")
        set(value) = SecureKeyVault.putSecret(appCtx, "video_api_key", value, prefs, "video_api_key")

    var videoModel: String
        get() = prefs.getString("video_model", "veo-2.0-generate-001") ?: "veo-2.0-generate-001"
        set(value) = prefs.edit().putString("video_model", value.trim()).apply()

    var videoCustomEndpoint: String
        get() = prefs.getString("video_custom_endpoint", "") ?: ""
        set(value) = prefs.edit().putString("video_custom_endpoint", value.trim()).apply()

    // --- Today's Activity Tracking ---
    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun ensureToday() {
        val today = todayKey()
        if (prefs.getString("activity_date", "") != today) {
            prefs.edit()
                .putString("activity_date", today)
                .putLong("activity_usage_sec", 0L)
                .putInt("activity_tasks_done", 0)
                .putInt("activity_tasks_ok", 0)
                .apply()
        }
    }

    fun getUsageSecondsToday(): Long {
        ensureToday()
        return prefs.getLong("activity_usage_sec", 0L)
    }

    fun addUsageSeconds(deltaSec: Long) {
        if (deltaSec <= 0L) return
        ensureToday()
        val cur = prefs.getLong("activity_usage_sec", 0L)
        prefs.edit().putLong("activity_usage_sec", cur + deltaSec).apply()
    }

    fun getTasksDoneToday(): Int {
        ensureToday()
        return prefs.getInt("activity_tasks_done", 0)
    }

    fun getSuccessRatePercent(): Int {
        ensureToday()
        val total = prefs.getInt("activity_tasks_done", 0)
        if (total <= 0) return 100
        val ok = prefs.getInt("activity_tasks_ok", 0)
        return ((ok * 100f) / total).toInt().coerceIn(0, 100)
    }

    fun recordTaskResult(success: Boolean) {
        ensureToday()
        val total = prefs.getInt("activity_tasks_done", 0) + 1
        val ok = prefs.getInt("activity_tasks_ok", 0) + if (success) 1 else 0
        prefs.edit()
            .putInt("activity_tasks_done", total)
            .putInt("activity_tasks_ok", ok)
            .apply()
    }

    var backgroundWallpaperUri: String
        get() = prefs.getString("bg_wallpaper_uri", "") ?: ""
        set(value) = prefs.edit().putString("bg_wallpaper_uri", value).apply()

    var lastBrowserUrl: String
        get() = prefs.getString("last_browser_url", "https://www.google.com") ?: "https://www.google.com"
        set(value) = prefs.edit().putString("last_browser_url", value).apply()

    fun addGeneratedVideo(item: GeneratedVideoItem) {
        val list = getGeneratedVideos().toMutableList()
        list.removeAll { it.id == item.id }
        list.add(0, item)
        val arr = JSONArray()
        list.take(25).forEach { v ->
            arr.put(JSONObject().apply {
                put("id", v.id)
                put("prompt", v.prompt)
                put("provider", v.provider)
                put("model", v.model)
                put("status", v.status)
                put("videoUrl", v.videoUrl)
                put("localPath", v.localPath)
                put("timestamp", v.timestamp)
            })
        }
        prefs.edit().putString("generated_videos_json", arr.toString()).apply()
    }

    fun getGeneratedVideos(): List<GeneratedVideoItem> {
        val raw = prefs.getString("generated_videos_json", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val res = mutableListOf<GeneratedVideoItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            res.add(
                GeneratedVideoItem(
                    id = obj.optString("id", "$i"),
                    prompt = obj.optString("prompt", ""),
                    provider = obj.optString("provider", ""),
                    model = obj.optString("model", ""),
                    status = obj.optString("status", ""),
                    videoUrl = obj.optString("videoUrl", ""),
                    localPath = obj.optString("localPath", ""),
                    timestamp = obj.optLong("timestamp", 0L)
                )
            )
        }
        return res
    }

    fun saveContacts(contacts: List<SavedContact>) {
        val arr = JSONArray()
        contacts.forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.id)
                put("name", c.name)
                put("phone", c.phone)
            })
        }
        prefs.edit().putString("contacts_json", arr.toString()).apply()
    }

    fun getContacts(): List<SavedContact> {
        val raw = prefs.getString("contacts_json", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val result = mutableListOf<SavedContact>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            result.add(
                SavedContact(
                    id = obj.optString("id", "$i"),
                    name = obj.optString("name", "Unknown"),
                    phone = obj.optString("phone", "")
                )
            )
        }
        return result
    }

    fun addDownloadedApk(item: DownloadedApkItem) {
        val list = getDownloadedApks().toMutableList()
        list.add(0, item)
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(JSONObject().apply {
                put("fileName", d.fileName)
                put("sourceUrl", d.sourceUrl)
                put("savedPath", d.savedPath)
                put("timestamp", d.timestamp)
            })
        }
        prefs.edit().putString("downloaded_apks", arr.toString()).apply()
    }

    fun getDownloadedApks(): List<DownloadedApkItem> {
        val raw = prefs.getString("downloaded_apks", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val res = mutableListOf<DownloadedApkItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            res.add(
                DownloadedApkItem(
                    fileName = obj.optString("fileName", "app.apk"),
                    sourceUrl = obj.optString("sourceUrl", ""),
                    savedPath = obj.optString("savedPath", ""),
                    timestamp = obj.optLong("timestamp", 0L)
                )
            )
        }
        return res
    }

    fun saveVoiceSamples(samples: List<VoiceSample>) {
        val arr = JSONArray()
        samples.forEach { v ->
            arr.put(JSONObject().apply {
                put("id", v.id)
                put("label", v.label)
                put("filePath", v.filePath)
                put("isBossMasterVoice", v.isBossMasterVoice)
            })
        }
        prefs.edit().putString("voice_samples_json", arr.toString()).apply()
    }

    fun getVoiceSamples(): List<VoiceSample> {
        val raw = prefs.getString("voice_samples_json", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val res = mutableListOf<VoiceSample>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            res.add(
                VoiceSample(
                    id = obj.optString("id", "$i"),
                    label = obj.optString("label", "Voice"),
                    filePath = obj.optString("filePath", ""),
                    isBossMasterVoice = obj.optBoolean("isBossMasterVoice", false)
                )
            )
        }
        return res
    }

    fun saveRuledNotes(lines: List<String>) {
        val arr = JSONArray()
        lines.forEach { arr.put(it) }
        prefs.edit().putString("ruled_notes_json", arr.toString()).apply()
    }

    fun getRuledNotes(): List<String> {
        val raw = prefs.getString("ruled_notes_json", "[]") ?: "[]"
        val arr = JSONArray(raw)
        if (arr.length() == 0) {
            return List(20) { "" }
        }
        val res = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            res.add(arr.optString(i, ""))
        }
        while (res.size < 20) res.add("")
        return res
    }

    // --- YouTube Channel & Agent Config ---
    var youtubeChannelQuery: String
        get() = prefs.getString("yt_channel_query", "") ?: ""
        set(value) = prefs.edit().putString("yt_channel_query", value.trim()).apply()

    var youtubeApiKey: String
        get() = SecureKeyVault.getSecret(appCtx, "yt_api_key", prefs, "yt_api_key")
        set(value) = SecureKeyVault.putSecret(appCtx, "yt_api_key", value, prefs, "yt_api_key")

    var youtubeOAuthToken: String
        get() = SecureKeyVault.getSecret(appCtx, "yt_oauth_token", prefs, "yt_oauth_token")
        set(value) = SecureKeyVault.putSecret(appCtx, "yt_oauth_token", value, prefs, "yt_oauth_token")

    // --- MotionStudio AI Agent Config ---
    var motionStudioGmail: String
        get() = prefs.getString("motion_studio_gmail", "MdMijan.MM44@gmail.com") ?: "MdMijan.MM44@gmail.com"
        set(value) = prefs.edit().putString("motion_studio_gmail", value.trim()).apply()

    // --- Ten Action Online Shop & Daily Sales Ledger ---
    fun todayDateFormatted(): String = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())

    fun getTenActionProducts(): List<TenActionProduct> {
        val raw = prefs.getString("ten_action_products_json", null)
        if (raw.isNullOrBlank()) {
            val today = todayDateFormatted()
            val demo = listOf(
                TenActionProduct("ta_1", "টি-শার্ট (White Polo)", "", "সাদা (White)", 450, 25, 0, today),
                TenActionProduct("ta_2", "হুডি (Classic White)", "", "সাদা (White)", 850, 15, 0, today),
                TenActionProduct("ta_3", "কেডস / স্নিকার্স", "", "সাদা (White)", 1250, 12, 0, today)
            )
            saveTenActionProducts(demo)
            return demo
        }
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        val today = todayDateFormatted()
        val list = mutableListOf<TenActionProduct>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val savedDate = o.optString("lastSaleDate", today)
            val sold = if (savedDate == today) o.optInt("soldToday", 0) else 0
            list.add(
                TenActionProduct(
                    id = o.optString("id", "ta_$i"),
                    name = o.optString("name", "Product"),
                    imagePath = o.optString("imagePath", ""),
                    color = o.optString("color", "সাদা (White)"),
                    price = o.optInt("price", 0),
                    stock = o.optInt("stock", 0),
                    soldToday = sold,
                    lastSaleDate = today
                )
            )
        }
        return list
    }

    fun saveTenActionProducts(products: List<TenActionProduct>) {
        val arr = JSONArray()
        products.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("imagePath", p.imagePath)
                put("color", p.color)
                put("price", p.price)
                put("stock", p.stock)
                put("soldToday", p.soldToday)
                put("lastSaleDate", p.lastSaleDate)
            })
        }
        prefs.edit().putString("ten_action_products_json", arr.toString()).apply()
    }

    fun getTenActionSales(): List<TenActionSaleRecord> {
        val raw = prefs.getString("ten_action_sales_json", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        val list = mutableListOf<TenActionSaleRecord>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                TenActionSaleRecord(
                    id = o.optString("id", "sale_$i"),
                    date = o.optString("date", ""),
                    time = o.optString("time", ""),
                    productId = o.optString("productId", ""),
                    productName = o.optString("productName", ""),
                    color = o.optString("color", "সাদা (White)"),
                    quantity = o.optInt("quantity", 1),
                    remainingStock = o.optInt("remainingStock", 0)
                )
            )
        }
        return list
    }

    fun saveTenActionSales(sales: List<TenActionSaleRecord>) {
        val arr = JSONArray()
        sales.take(200).forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("date", s.date)
                put("time", s.time)
                put("productId", s.productId)
                put("productName", s.productName)
                put("color", s.color)
                put("quantity", s.quantity)
                put("remainingStock", s.remainingStock)
            })
        }
        prefs.edit().putString("ten_action_sales_json", arr.toString()).apply()
    }

    fun recordTenActionSale(productId: String, qty: Int): Pair<List<TenActionProduct>, List<TenActionSaleRecord>> {
        val today = todayDateFormatted()
        val time = SimpleDateFormat("hh:mm a", Locale.US).format(Date())
        val products = getTenActionProducts().toMutableList()
        val sales = getTenActionSales().toMutableList()
        val idx = products.indexOfFirst { it.id == productId }
        if (idx >= 0 && qty > 0) {
            val p = products[idx]
            val actualQty = qty.coerceAtMost(p.stock.coerceAtLeast(0))
            if (actualQty > 0) {
                val newStock = (p.stock - actualQty).coerceAtLeast(0)
                val updated = p.copy(
                    stock = newStock,
                    soldToday = (if (p.lastSaleDate == today) p.soldToday else 0) + actualQty,
                    lastSaleDate = today
                )
                products[idx] = updated
                sales.add(
                    0,
                    TenActionSaleRecord(
                        id = "sale_${System.currentTimeMillis()}",
                        date = today,
                        time = time,
                        productId = p.id,
                        productName = p.name,
                        color = p.color,
                        quantity = actualQty,
                        remainingStock = newStock
                    )
                )
                saveTenActionProducts(products)
                saveTenActionSales(sales)
            }
        }
        return products to sales
    }
}
