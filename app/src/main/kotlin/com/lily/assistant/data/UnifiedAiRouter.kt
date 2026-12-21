package com.lily.assistant.data

import android.content.Context
import android.util.Log
import com.lily.assistant.Gemini
import com.lily.assistant.PhoneTools
import com.lily.assistant.Prefs
import com.lily.assistant.VisualQuestionAnswerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

enum class AiProvider(
    val id: String,
    val label: String,
    val defaultModel: String,
    val endpointUrl: String,
    val keyHint: String,
    val signupUrl: String
) {
    AUTO(
        "auto",
        "Auto Detect",
        "openrouter/auto",
        "",
        "AIza... / sk-or-... / gsk_... / hf_...",
        ""
    ),
    GEMINI(
        "gemini",
        "Google Gemini (Free)",
        "gemini-3.5-flash-lite",
        "https://generativelanguage.googleapis.com/v1beta",
        "AIza...",
        "https://aistudio.google.com/app/apikey"
    ),
    OPENROUTER(
        "openrouter",
        "OpenRouter (Free)",
        "openrouter/auto",
        "https://openrouter.ai/api/v1/chat/completions",
        "sk-or-v1-...",
        "https://openrouter.ai/keys"
    ),
    GROQ(
        "groq",
        "Groq (Fast Free)",
        "llama-3.3-70b-versatile",
        "https://api.groq.com/openai/v1/chat/completions",
        "gsk_...",
        "https://console.groq.com/keys"
    ),
    HUGGINGFACE(
        "huggingface",
        "HuggingFace (Free)",
        "Qwen/Qwen2.5-72B-Instruct",
        "https://router.huggingface.co/v1/chat/completions",
        "hf_...",
        "https://huggingface.co/settings/tokens"
    ),
    CEREBRAS(
        "cerebras",
        "Cerebras (Free)",
        "llama-3.3-70b",
        "https://api.cerebras.ai/v1/chat/completions",
        "csk-...",
        "https://cloud.cerebras.ai"
    ),
    MISTRAL(
        "mistral",
        "Mistral (Free Tier)",
        "mistral-small-latest",
        "https://api.mistral.ai/v1/chat/completions",
        "Mistral API key",
        "https://console.mistral.ai/api-keys"
    ),
    DEEPSEEK(
        "deepseek",
        "DeepSeek API",
        "deepseek-chat",
        "https://api.deepseek.com/v1/chat/completions",
        "sk-...",
        "https://platform.deepseek.com/api_keys"
    ),
    CUSTOM(
        "custom",
        "Custom URL",
        "gpt-4o-mini",
        "",
        "যেকোনো API Key",
        ""
    );

    companion object {
        fun fromId(id: String): AiProvider = entries.firstOrNull { it.id.equals(id.trim(), true) } ?: AUTO
    }
}

data class ResolvedEndpoint(
    val slotName: String,
    val provider: AiProvider,
    val apiKey: String,
    val model: String,
    val endpointUrl: String
)

data class KeyTestResult(
    val ok: Boolean,
    val summary: String,
    val workingModel: String? = null
)

/**
 * ২টি মূল কোর API Key (Primary + Backup Failover) ও সব AI প্রোভাইডার রাউটার।
 * ১ নম্বর কী কাজ না করলে ২ নম্বর কী স্বয়ংক্রিয়ভাবে ব্যাকআপ হিসেবে কোর ফিচার চালায়।
 */
object UnifiedAiRouter {
    private const val TAG = "LilyVoice"

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    @Volatile
    private var cachedOpenAiTools: JSONArray? = null

    val freeModelPresets = listOf(
        "openrouter/auto",
        "meta-llama/llama-3.3-70b-instruct:free",
        "deepseek/deepseek-chat-v3-0324:free",
        "qwen/qwen-2.5-72b-instruct:free",
        "llama-3.3-70b-versatile",
        "gemini-3.5-flash-lite",
        "gemini-3.8-flash"
    )

    val metaModelPresets = listOf(
        "meta-llama/llama-3.3-70b-instruct:free",
        "meta-llama/llama-3.3-70b-instruct",
        "llama-3.3-70b-versatile",
        "meta-llama/llama-3.1-8b-instruct:free",
        "gemini-3.5-flash-lite"
    )

    fun sanitizeKey(raw: String): String {
        return raw
            .replace("\u200B", "")
            .replace("\u200C", "")
            .replace("\u200D", "")
            .replace("\uFEFF", "")
            .replace(Regex("\\s+"), "")
            .trim('"', '\'')
    }

    fun detectProvider(rawKey: String, selectedProviderId: String = "auto"): AiProvider {
        val k = sanitizeKey(rawKey)
        if (k.startsWith("AIza")) return AiProvider.GEMINI
        if (k.startsWith("sk-or-", ignoreCase = true)) return AiProvider.OPENROUTER
        if (k.startsWith("gsk_", ignoreCase = true)) return AiProvider.GROQ
        if (k.startsWith("hf_", ignoreCase = true)) return AiProvider.HUGGINGFACE
        if (k.startsWith("csk-", ignoreCase = true)) return AiProvider.CEREBRAS
        val explicit = AiProvider.fromId(selectedProviderId)
        if (explicit != AiProvider.AUTO) return explicit
        return AiProvider.OPENROUTER
    }

    fun isGeminiKey(key: String): Boolean = sanitizeKey(key).startsWith("AIza")

    fun resolveGeminiKeyChain(ctx: Context): List<String> {
        val store = AppConfigStore(ctx)
        return listOf(
            store.corePrimaryApiKey,
            store.coreBackupApiKey,
            Prefs.apiKey(ctx),
            store.geminiApiKey,
            store.lily1ApiKey,
            store.lily2ApiKey
        )
            .map { it.trim() }
            .filter { isGeminiKey(it) }
            .distinct()
    }

    fun resolveGeminiLiveKey(ctx: Context): String = resolveGeminiKeyChain(ctx).firstOrNull() ?: ""

    fun hasAnyAiKey(ctx: Context): Boolean = resolveCandidates(ctx).isNotEmpty()

    fun summaryLabel(ctx: Context): String {
        val store = AppConfigStore(ctx)
        val hasPrimary = store.corePrimaryApiKey.isNotBlank()
        val hasBackup = store.coreBackupApiKey.isNotBlank()
        val hasWa = store.whatsappAccessToken.isNotBlank() || store.metaApiKey.isNotBlank()
        val coreText = when {
            hasPrimary && hasBackup -> "২টি কোর Key (Primary+Backup)"
            hasPrimary -> "১টি কোর Key সক্রিয়"
            hasBackup -> "ব্যাকআপ কোর Key সক্রিয়"
            else -> "কোর API Key সেট করুন"
        }
        return if (hasWa) "$coreText · WhatsApp/Meta আলাদা" else coreText
    }

    fun syncCoreKeys(
        ctx: Context,
        primaryKey: String,
        primaryProviderId: String,
        primaryModel: String,
        primaryBaseUrl: String,
        backupKey: String,
        backupProviderId: String,
        backupModel: String,
        backupBaseUrl: String
    ) {
        val store = AppConfigStore(ctx)
        val pKey = primaryKey.trim()
        val bKey = backupKey.trim()

        store.corePrimaryApiKey = pKey
        store.corePrimaryProviderId = primaryProviderId.ifBlank { "auto" }
        store.corePrimaryModel = primaryModel.trim().ifBlank {
            detectProvider(pKey, primaryProviderId).defaultModel
        }
        store.corePrimaryBaseUrl = primaryBaseUrl.trim()

        store.coreBackupApiKey = bKey
        store.coreBackupProviderId = backupProviderId.ifBlank { "auto" }
        store.coreBackupModel = backupModel.trim().ifBlank {
            detectProvider(bKey, backupProviderId).defaultModel
        }
        store.coreBackupBaseUrl = backupBaseUrl.trim()

        // Keep Prefs and legacy Core provider slots synced cleanly (WhatsApp/Meta stay untouched!)
        val activeMainKey = pKey.ifBlank { bKey }
        Prefs.put(ctx, "key", activeMainKey)
        val activeModel = if (pKey.isNotBlank()) store.corePrimaryModel else store.coreBackupModel
        if (activeModel.isNotBlank()) {
            Prefs.put(ctx, "model", activeModel)
            store.selectedModel = activeModel
        }
        val activeProv = if (pKey.isNotBlank()) store.corePrimaryProviderId else store.coreBackupProviderId
        store.aiProviderId = activeProv
        store.customAiBaseUrl = if (pKey.isNotBlank()) store.corePrimaryBaseUrl else store.coreBackupBaseUrl

        val allCore = listOf(
            pKey to store.corePrimaryProviderId,
            bKey to store.coreBackupProviderId
        ).filter { it.first.isNotBlank() }

        var gKey = ""
        var orKey = ""
        var altKey = ""
        for ((k, pid) in allCore) {
            when (detectProvider(k, pid)) {
                AiProvider.GEMINI -> if (gKey.isBlank()) gKey = k
                AiProvider.OPENROUTER -> if (orKey.isBlank()) orKey = k
                else -> if (altKey.isBlank()) altKey = k
            }
        }
        store.geminiApiKey = gKey
        store.openRouterApiKey = orKey
        store.freeAltApiKey = altKey

        if (gKey.isNotBlank()) {
            val gemModel = if (store.selectedModel.contains("gemini") && !store.selectedModel.contains("/")) {
                store.selectedModel
            } else {
                Prefs.DEFAULT_TEXT_MODEL
            }
            VisualQuestionAnswerManager.configure(gKey, gemModel)
        }
    }

    fun syncAllSettings(
        ctx: Context,
        primaryKey: String? = null,
        geminiKey: String? = null,
        openRouterKey: String? = null,
        freeAltKey: String? = null,
        providerId: String? = null,
        textModel: String? = null,
        customBaseUrl: String? = null
    ) {
        val store = AppConfigStore(ctx)
        if (providerId != null) store.aiProviderId = providerId
        if (customBaseUrl != null) store.customAiBaseUrl = customBaseUrl

        val pKey = primaryKey?.trim()
        var gKey = geminiKey?.trim() ?: store.geminiApiKey
        var orKey = openRouterKey?.trim() ?: store.openRouterApiKey
        var altKey = freeAltKey?.trim() ?: store.freeAltApiKey

        if (pKey != null) {
            Prefs.put(ctx, "key", pKey)
            if (pKey.isNotEmpty()) {
                when (detectProvider(pKey, store.aiProviderId)) {
                    AiProvider.GEMINI -> gKey = pKey
                    AiProvider.OPENROUTER -> orKey = pKey
                    else -> altKey = pKey
                }
            }
        } else {
            val fallbackPrimary = gKey.ifBlank { orKey }.ifBlank { altKey }
            if (fallbackPrimary.isNotBlank() && Prefs.apiKey(ctx).isBlank()) {
                Prefs.put(ctx, "key", fallbackPrimary)
            }
        }

        store.geminiApiKey = gKey
        store.openRouterApiKey = orKey
        store.freeAltApiKey = altKey

        val core1 = pKey?.takeIf { it.isNotBlank() } ?: gKey.ifBlank { orKey }.ifBlank { altKey }
        val core2 = listOf(orKey, altKey, gKey).firstOrNull { it.isNotBlank() && it != core1 }.orEmpty()
        if (core1.isNotBlank()) store.corePrimaryApiKey = core1
        if (core2.isNotBlank() && store.coreBackupApiKey.isBlank()) store.coreBackupApiKey = core2

        if (textModel != null && textModel.isNotBlank()) {
            val m = textModel.trim()
            Prefs.put(ctx, "model", m)
            store.selectedModel = m
        }

        if (gKey.isNotBlank()) {
            val gemModel = if (store.selectedModel.contains("gemini") && !store.selectedModel.contains("/")) {
                store.selectedModel
            } else {
                Prefs.DEFAULT_TEXT_MODEL
            }
            VisualQuestionAnswerManager.configure(gKey, gemModel)
        }
    }

    fun resolveCandidates(ctx: Context, overrideModel: String? = null): List<ResolvedEndpoint> {
        val store = AppConfigStore(ctx)
        val out = mutableListOf<ResolvedEndpoint>()
        val seenKeys = HashSet<String>()

        fun addCandidate(
            slotName: String,
            rawKey: String,
            providerId: String,
            preferredModel: String,
            customBase: String
        ) {
            val k = sanitizeKey(rawKey)
            if (k.isBlank() || !seenKeys.add(k)) return
            val prov = detectProvider(k, providerId)
            val modelSource = overrideModel?.takeIf { it.isNotBlank() } ?: preferredModel
            val model = resolveModelForProvider(prov, modelSource)
            val normalizedCustom = normalizeChatEndpoint(customBase)
            val url = when (prov) {
                AiProvider.CUSTOM -> normalizedCustom
                AiProvider.GEMINI -> AiProvider.GEMINI.endpointUrl
                else -> if (normalizedCustom.isNotBlank() && AiProvider.fromId(providerId) == AiProvider.CUSTOM) normalizedCustom else prov.endpointUrl
            }
            if (prov == AiProvider.CUSTOM && url.isBlank()) return
            out.add(ResolvedEndpoint(slotName, prov, k, model, url))
        }

        // ১) Core Key 1 (Primary)
        addCandidate(
            slotName = "Core Key 1 (Primary)",
            rawKey = store.corePrimaryApiKey,
            providerId = store.corePrimaryProviderId,
            preferredModel = store.corePrimaryModel.ifBlank { Prefs.get(ctx, "model") },
            customBase = store.corePrimaryBaseUrl.ifBlank { store.customAiBaseUrl }
        )

        // ২) Core Key 2 (Automatic Backup)
        addCandidate(
            slotName = "Core Key 2 (Backup)",
            rawKey = store.coreBackupApiKey,
            providerId = store.coreBackupProviderId,
            preferredModel = store.coreBackupModel,
            customBase = store.coreBackupBaseUrl
        )

        // ৩) Legacy / Extra slots if any distinct keys exist
        val fallbackModel = Prefs.get(ctx, "model").trim().ifBlank { store.selectedModel }
        addCandidate("Legacy Key", Prefs.apiKey(ctx), store.aiProviderId, fallbackModel, store.customAiBaseUrl)
        addCandidate("Gemini Slot", store.geminiApiKey, AiProvider.GEMINI.id, fallbackModel, "")
        addCandidate("OpenRouter Slot", store.openRouterApiKey, AiProvider.OPENROUTER.id, fallbackModel, "")
        addCandidate("Free Slot", store.freeAltApiKey, store.aiProviderId, fallbackModel, store.customAiBaseUrl)

        return out
    }

    private fun resolveModelForProvider(provider: AiProvider, savedModel: String): String {
        val m = savedModel.trim()
        if (m.isBlank()) return provider.defaultModel
        return when (provider) {
            AiProvider.GEMINI -> m.removePrefix("models/").removePrefix("google/").substringBefore(":").trim()
                .ifBlank { AiProvider.GEMINI.defaultModel }
            AiProvider.OPENROUTER -> m
            AiProvider.HUGGINGFACE -> m
            AiProvider.GROQ,
            AiProvider.CEREBRAS,
            AiProvider.DEEPSEEK -> m.removePrefix("models/").substringBefore(":").let {
                if (it.contains("/")) it.substringAfterLast("/") else it
            }.ifBlank { provider.defaultModel }
            AiProvider.MISTRAL -> m.removePrefix("models/").substringBefore(":").substringAfterLast("/")
                .ifBlank { provider.defaultModel }
            AiProvider.CUSTOM -> m
            AiProvider.AUTO -> m
        }
    }

    private fun normalizeChatEndpoint(raw: String): String {
        val u = raw.trim().trimEnd('/')
        if (u.isBlank()) return ""
        return if (u.endsWith("/chat/completions")) u else "$u/chat/completions"
    }

    private val toolTriggerKeywords = listOf(
        "open", "খোল", "চালু", "চালা", "play", "বাজা", "call", "কল", "ফোন",
        "whatsapp", "হোয়াটসঅ্যাপ", "হোয়াটসঅ্যাপ", "মেসেজ", "message", "sms",
        "download", "ডাউনলোড", "নামা", "search", "সার্চ", "খুঁজ", "google",
        "web", "website", "ওয়েব", "ওয়েব", "লিংক", "http", "www",
        "news", "খবর", "সংবাদ", "weather", "আবহাওয়া", "আবহাওয়া",
        "note", "নোট", "battery", "ব্যাটারি", "চার্জ", "time", "সময়", "সময়", "কয়টা", "কয়টা",
        "date", "তারিখ", "torch", "flashlight", "টর্চ", "ফ্ল্যাশ", "wifi", "ওয়াইফাই", "ওয়াইফাই",
        "brightness", "ব্রাইটনেস", "আলো", "কমা", "বাড়া", "বাড়া", "ডিসপ্লে",
        "location", "লোকেশন", "কোথায়", "কোথায়", "map", "ম্যাপ", "contact", "নম্বর", "নাম্বার",
        "scroll", "tap", "click", "ট্যাপ", "ক্লিক", "স্ক্রিন", "screen", "lock", "লক",
        "mood", "মুড", "remind", "রিমাইন্ড", "setting", "সেটিং", "app", "অ্যাপ",
        "youtube", "ইউটিউব", "facebook", "ফেসবুক", "mail", "ইমেইল", "বন্ধ কর", "অফ কর", "অন কর",
        "update", "upgrade", "আপডেট", "ভিতরে", "ভেতরে", "স্কিল", "skill", "কোড", "code",
        "java", "kotlin", "শিখে", "শেখা", "যুক্ত", "যোগ কর", "বদলা", "পরিবর্তন", "নতুন কিছু", "ফিচার", "ability", "এবিলিটি"
    )

    private fun shouldAttachTools(history: List<Pair<String, String>>): Boolean {
        val lastUserText = history.lastOrNull { it.first == "user" }?.second?.lowercase().orEmpty()
        if (lastUserText.isBlank()) return false
        return toolTriggerKeywords.any { lastUserText.contains(it) }
    }

    fun chatWithTools(
        ctx: Context,
        system: String,
        history: List<Pair<String, String>>,
        useTools: Boolean = true,
        overrideModel: String? = null
    ): String {
        val candidates = resolveCandidates(ctx, overrideModel)
        if (candidates.isEmpty()) {
            return "⚠ আগে Settings > সব API কন্ট্রোল-এ মূল Key ১ এবং ব্যাকআপ Key ২ দিন।"
        }
        val compactHistory = if (history.size > 10) history.takeLast(10) else history
        val attachTools = useTools && shouldAttachTools(compactHistory)
        val errors = mutableListOf<String>()
        for (ep in candidates) {
            val startMs = System.currentTimeMillis()
            try {
                Log.d(TAG, "AI route try: ${ep.slotName} / ${ep.provider.label} / model=${ep.model} tools=$attachTools")
                val reply = executeWithModelFallback(ctx, ep, system, compactHistory, attachTools)
                val elapsed = System.currentTimeMillis() - startMs
                Log.d(TAG, "AI route OK (${elapsed}ms): ${ep.slotName} len=${reply.length}")
                return reply
            } catch (e: Exception) {
                val elapsed = System.currentTimeMillis() - startMs
                Log.w(TAG, "AI route FAIL (${elapsed}ms): ${ep.slotName} (${ep.provider.label}) -> ${e.message}")
                errors.add("${ep.slotName} (${ep.provider.label}): ${e.message}")
            }
        }
        val summary = errors.joinToString(" | ").ifBlank { "কোনো কোর API Key থেকে উত্তর পাওয়া যায়নি।" }
        throw Exception("সব API চেষ্টা ব্যর্থ হয়েছে: $summary")
    }

    private fun shouldFallbackModel(errMsg: String): Boolean {
        val lower = errMsg.lowercase()
        val isRecoverableHttp = lower.contains("http 400") || lower.contains("http 404") ||
            lower.contains("http 422") || lower.contains("http 429") || lower.contains("http 503")
        val mentionsIssue = lower.contains("model") || lower.contains("not found") ||
            lower.contains("does not exist") || lower.contains("unsupported") ||
            lower.contains("invalid_argument") || lower.contains("quota") ||
            lower.contains("overloaded") || lower.contains("timeout") || lower.contains("সময় শেষ")
        return isRecoverableHttp || mentionsIssue
    }

    private fun executeWithModelFallback(
        ctx: Context,
        ep: ResolvedEndpoint,
        system: String,
        history: List<Pair<String, String>>,
        useTools: Boolean
    ): String = executeWithModelFallbackDetailed(ctx, ep, system, history, useTools).first

    private fun executeWithModelFallbackDetailed(
        ctx: Context,
        ep: ResolvedEndpoint,
        system: String,
        history: List<Pair<String, String>>,
        useTools: Boolean
    ): Pair<String, String> {
        val staticChain = if (ep.provider == AiProvider.GEMINI) {
            listOf(ep.model, "gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-3.1-flash-lite")
                .filter { it.isNotBlank() }
                .distinct()
        } else {
            listOf(ep.model, ep.provider.defaultModel).filter { it.isNotBlank() }.distinct()
        }
        val tried = mutableSetOf<String>()
        var lastError: Exception? = null
        for ((idx, modelName) in staticChain.withIndex()) {
            tried.add(modelName)
            try {
                if (idx > 0) {
                    Log.d(TAG, "Model fallback (${ep.provider.label}): trying $modelName")
                }
                val reply = executeOnEndpoint(ctx, ep.copy(model = modelName), system, history, useTools)
                return reply to modelName
            } catch (e: Exception) {
                lastError = e
                val msg = e.message.orEmpty()
                if (!shouldFallbackModel(msg)) {
                    throw e
                }
                Log.w(TAG, "Model $modelName failed (${msg.take(120)}), switching fallback...")
            }
        }
        // If every static Gemini model returned 404/deprecated, auto-discover active models from this API key
        if (ep.provider == AiProvider.GEMINI && lastError != null && shouldFallbackModel(lastError.message.orEmpty())) {
            val discovered = Gemini.discoverFastTextModels(ep.apiKey).filter { it !in tried }
            for (modelName in discovered) {
                try {
                    Log.d(TAG, "Auto-discovered Gemini model try: $modelName")
                    val reply = executeOnEndpoint(ctx, ep.copy(model = modelName), system, history, useTools)
                    return reply to modelName
                } catch (e: Exception) {
                    lastError = e
                    Log.w(TAG, "Discovered model $modelName failed: ${e.message?.take(120)}")
                }
            }
        }
        throw lastError ?: Exception("উত্তর পাওয়া যায়নি।")
    }

    private fun executeOnEndpoint(
        ctx: Context,
        ep: ResolvedEndpoint,
        system: String,
        history: List<Pair<String, String>>,
        useTools: Boolean
    ): String {
        return if (ep.provider == AiProvider.GEMINI) {
            if (useTools) Gemini.chatWithTools(ctx, ep.apiKey, ep.model, system, history)
            else Gemini.chat(ep.apiKey, ep.model, system, history)
        } else {
            openAiCompatibleChatWithTools(ctx, ep, system, history, useTools)
        }
    }

    private fun describeInvalidOpenRouterKey(k: String): String {
        return when {
            k.startsWith("sk-", ignoreCase = true) ->
                "⚠ এই কী-টি OpenRouter (`sk-or-v1-...`) নয়—সম্ভবত DeepSeek বা OpenAI কী। উপরের চিপ থেকে সঠিক প্রোভাইডার (DeepSeek / Custom) সিলেক্ট করুন।"
            k.startsWith("EAA", ignoreCase = false) ->
                "⚠ এটি Meta/WhatsApp টোকেনের মতো দেখাচ্ছে! কোর AI Key-তে এটা কাজ করবে না—WhatsApp/Meta আলাদা বক্সে রাখুন।"
            else ->
                "⚠ OpenRouter Key সবসময় `sk-or-v1-...` দিয়ে শুরু হয়। এই কী-টি OpenRouter গ্রহণ করেনি (401 Missing Authentication header)। সঠিক কী পেস্ট করুন অথবা উপরের চিপ থেকে প্রোভাইডার সিলেক্ট করুন।"
        }
    }

    suspend fun testSingleAiKey(
        ctx: Context,
        rawKey: String,
        providerId: String,
        model: String,
        customBaseUrl: String,
        promptText: String = "হ্যালো, ১ লাইনে উত্তর দাও: সংযোগ ঠিক আছে?",
        slotLabel: String = "API Key"
    ): KeyTestResult = withContext(Dispatchers.IO) {
        val k = sanitizeKey(rawKey)
        if (k.isBlank()) {
            return@withContext KeyTestResult(false, "⚠ আগে $slotLabel বসান।")
        }
        val prov = detectProvider(k, providerId)
        if (prov == AiProvider.OPENROUTER && !k.startsWith("sk-or-", ignoreCase = true)) {
            return@withContext KeyTestResult(false, describeInvalidOpenRouterKey(k))
        }
        val effModel = resolveModelForProvider(prov, model.ifBlank { prov.defaultModel })
        val customUrl = normalizeChatEndpoint(customBaseUrl)
        val url = when (prov) {
            AiProvider.CUSTOM -> customUrl
            AiProvider.GEMINI -> AiProvider.GEMINI.endpointUrl
            else -> if (customUrl.isNotBlank() && AiProvider.fromId(providerId) == AiProvider.CUSTOM) customUrl else prov.endpointUrl
        }
        if (prov == AiProvider.CUSTOM && url.isBlank()) {
            return@withContext KeyTestResult(false, "⚠ Custom প্রোভাইডারের জন্য Base URL দিন।")
        }
        val ep = ResolvedEndpoint(slotLabel, prov, k, effModel, url)
        return@withContext try {
            val (reply, usedModel) = executeWithModelFallbackDetailed(
                ctx = ctx,
                ep = ep,
                system = "Reply in one very short sentence.",
                history = listOf("user" to promptText),
                useTools = false
            )
            val switchedNote = if (usedModel != effModel) " (পুরোনো '$effModel' বাদ দিয়ে অটো-সিলেক্ট হয়েছে '$usedModel')" else ""
            KeyTestResult(
                ok = true,
                summary = "✅ $slotLabel সচল (${prov.label} · $usedModel)$switchedNote: ${reply.take(90)}",
                workingModel = usedModel
            )
        } catch (e: Exception) {
            KeyTestResult(false, "❌ $slotLabel ব্যর্থ (${prov.label}): ${e.message?.take(180)}")
        }
    }

    suspend fun testYouTubeApiKey(youtubeKey: String): KeyTestResult = withContext(Dispatchers.IO) {
        val k = youtubeKey.trim()
        if (k.isBlank()) return@withContext KeyTestResult(false, "⚠ আগে YouTube API Key বসান।")
        return@withContext try {
            val enc = URLEncoder.encode(k, "UTF-8")
            val req = Request.Builder()
                .url("https://www.googleapis.com/youtube/v3/videos?part=id&chart=mostPopular&maxResults=1&key=$enc")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    KeyTestResult(true, "✅ YouTube Data API v3 সচল ও অনুমোদিত!")
                } else {
                    val err = runCatching {
                        JSONObject(raw).optJSONObject("error")?.optString("message")
                    }.getOrNull() ?: "HTTP ${resp.code}"
                    KeyTestResult(false, "❌ YouTube Key ব্যর্থ: $err")
                }
            }
        } catch (e: Exception) {
            KeyTestResult(false, "❌ নেটওয়ার্ক ত্রুটি: ${e.message}")
        }
    }

    suspend fun testVideoApiKey(
        provider: String,
        videoKey: String,
        model: String,
        customEndpoint: String
    ): KeyTestResult = withContext(Dispatchers.IO) {
        val k = videoKey.trim()
        if (k.isBlank()) return@withContext KeyTestResult(false, "⚠ আগে Video API Key বসান।")
        return@withContext try {
            val cleanModel = model.trim().removePrefix("models/")
            val urlAndHeader: Pair<String, Pair<String, String>> = when {
                provider.contains("Gemini", true) || k.startsWith("AIza") -> {
                    val target = cleanModel.ifBlank { "gemini-3.5-flash-lite" }
                    "https://generativelanguage.googleapis.com/v1beta/models/$target?key=${URLEncoder.encode(k, "UTF-8")}" to ("X-Client" to "Lily")
                }
                provider.contains("OpenAI", true) || provider.contains("Sora", true) -> {
                    "https://api.openai.com/v1/models" to ("Authorization" to "Bearer $k")
                }
                provider.contains("Runway", true) -> {
                    "https://api.dev.runwayml.com/v1/tasks" to ("Authorization" to "Bearer $k")
                }
                provider.contains("Luma", true) -> {
                    "https://api.lumalabs.ai/dream-machine/v1/generations?limit=1" to ("Authorization" to "Bearer $k")
                }
                provider.contains("Replicate", true) -> {
                    "https://api.replicate.com/v1/account" to ("Authorization" to "Bearer $k")
                }
                else -> {
                    val ep = customEndpoint.trim().ifBlank { return@withContext KeyTestResult(false, "⚠ Custom Video Endpoint URL দিন।") }
                    ep to ("Authorization" to "Bearer $k")
                }
            }
            val req = Request.Builder()
                .url(urlAndHeader.first)
                .header(urlAndHeader.second.first, urlAndHeader.second.second)
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    KeyTestResult(true, "✅ Video API ($provider) সচল!")
                } else if (resp.code == 401 || resp.code == 403) {
                    KeyTestResult(false, "❌ Video Key অনুমোদিত নয় (HTTP ${resp.code})")
                } else {
                    KeyTestResult(true, "✅ Endpoint সাড়া দিয়েছে (HTTP ${resp.code}) · Key ফরম্যাট গ্রহণযোগ্য: ${raw.take(60)}")
                }
            }
        } catch (e: Exception) {
            KeyTestResult(false, "❌ Video API ত্রুটি: ${e.message}")
        }
    }

    private fun openAiCompatibleChatWithTools(
        ctx: Context,
        ep: ResolvedEndpoint,
        system: String,
        history: List<Pair<String, String>>,
        useTools: Boolean
    ): String {
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", system))
        for ((role, text) in history) {
            val openAiRole = if (role == "model") "assistant" else "user"
            messages.put(JSONObject().put("role", openAiRole).put("content", text))
        }

        val tools = if (useTools) (cachedOpenAiTools ?: buildOpenAiToolsJson().also { cachedOpenAiTools = it }) else null
        var includeTools = useTools

        repeat(4) {
            val payload = JSONObject()
                .put("model", ep.model)
                .put("messages", messages)
                .put("max_tokens", 950)
            if (includeTools && tools != null && tools.length() > 0) {
                payload.put("tools", tools)
                payload.put("tool_choice", "auto")
            }

            val cleanKey = sanitizeKey(ep.apiKey)
            val reqBuilder = Request.Builder()
                .url(ep.endpointUrl)
                .header("Authorization", "Bearer $cleanKey")
                .header("Content-Type", "application/json")
            if (ep.provider == AiProvider.OPENROUTER) {
                reqBuilder.header("HTTP-Referer", "https://lily.boss.local")
                reqBuilder.header("X-Title", "Lily Assistant")
            }

            val respText: String
            val respCode: Int
            try {
                http.newCall(reqBuilder.post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build())
                    .execute().use { resp ->
                        respCode = resp.code
                        respText = resp.body?.string().orEmpty()
                    }
            } catch (e: SocketTimeoutException) {
                throw Exception("সময় শেষ (timeout) — সার্ভার ২৫ সেকেন্ডে উত্তর দেয়নি।")
            } catch (e: UnknownHostException) {
                throw Exception("ইন্টারনেট সংযোগ পাওয়া যায়নি।")
            } catch (e: InterruptedIOException) {
                throw Exception("সময় শেষ (timeout) — সংযোগ ধীর বা বিচ্ছিন্ন।")
            }

            if (respCode !in 200..299) {
                if (includeTools && (respCode == 400 || respCode == 404 || respCode == 422) &&
                    (respText.contains("tool", true) || respText.contains("function", true))
                ) {
                    includeTools = false
                    return@repeat
                }
                if (respCode == 401 && ep.provider == AiProvider.OPENROUTER &&
                    respText.contains("Missing Authentication header", ignoreCase = true)
                ) {
                    throw Exception(describeInvalidOpenRouterKey(cleanKey))
                }
                throw Exception("HTTP $respCode: ${respText.take(260)}")
            }

            val root = JSONObject(respText)
            val msg = root.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            val toolCalls = msg.optJSONArray("tool_calls")
            if (toolCalls == null || toolCalls.length() == 0) {
                return msg.optString("content", "").trim().ifBlank { "কাজ সম্পন্ন হয়েছে।" }
            }

            messages.put(msg)
            for (i in 0 until toolCalls.length()) {
                val tc = toolCalls.getJSONObject(i)
                val callId = tc.optString("id", "call_$i")
                val fn = tc.getJSONObject("function")
                val fnName = fn.getString("name")
                val argsStr = fn.optString("arguments", "{}")
                val argsJson = runCatching { JSONObject(argsStr) }.getOrDefault(JSONObject())
                val toolOut = try {
                    PhoneTools.run(ctx, fnName, argsJson)
                } catch (e: Exception) {
                    JSONObject().put("error", e.message ?: "tool error")
                }
                messages.put(
                    JSONObject()
                        .put("role", "tool")
                        .put("tool_call_id", callId)
                        .put("content", toolOut.toString())
                )
            }
        }
        return "কাজ সম্পন্ন হয়েছে।"
    }

    private fun buildOpenAiToolsJson(): JSONArray {
        val geminiDecls = PhoneTools.declarations(null)
        val out = JSONArray()
        for (i in 0 until geminiDecls.length()) {
            val d = geminiDecls.getJSONObject(i)
            val fn = JSONObject()
                .put("name", d.getString("name"))
                .put("description", d.optString("description", ""))
            if (d.has("parameters")) {
                fn.put("parameters", normalizeSchemaTypes(d.getJSONObject("parameters")))
            } else {
                fn.put(
                    "parameters",
                    JSONObject().put("type", "object").put("properties", JSONObject())
                )
            }
            out.put(JSONObject().put("type", "function").put("function", fn))
        }
        return out
    }

    private fun normalizeSchemaTypes(obj: JSONObject): JSONObject {
        val copy = JSONObject()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.get(k)
            when {
                k == "type" && v is String -> copy.put(k, v.lowercase())
                v is JSONObject -> copy.put(k, normalizeSchemaTypes(v))
                v is JSONArray -> copy.put(k, v)
                else -> copy.put(k, v)
            }
        }
        return copy
    }
}
