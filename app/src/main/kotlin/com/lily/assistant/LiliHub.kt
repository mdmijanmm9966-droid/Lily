package com.lily.assistant

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.webkit.URLUtil
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * LILI HUB: one place for every agent.
 *  - Only Lili (VoiceAgent) talks to the user.
 *  - Lili sends jobs to the silent sub-agents: browser, task (reminder), code (MuseCodeAgent).
 *  - Includes a built-in background web & file download engine (`LilyHubBrowser`) so agents
 *    can read web pages and download files directly even when no screen is open.
 *  - Automatically pauses Lili on incoming/active phone calls and yields mic to WhatsApp/Messenger.
 */
object LiliHub {
    data class ConfirmReq(val text: String, val answer: CompletableDeferred<Boolean>)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var started = false
    private lateinit var appCtx: Context
    private lateinit var manager: AgentManager

    private var micConflictResolver: LilyMicConflictResolver? = null
    private var callStateHandler: LilyCallStateHandler? = null

    @Volatile var isPausedForCallOrExternalMic = false
        private set

    private var wasAssistantActiveBeforeCall = false

    val log = MutableStateFlow<List<String>>(emptyList())
    val confirmRequest = MutableStateFlow<ConfirmReq?>(null)
    val browser = BrowserAgent { q -> askConfirm(q) }
    @Volatile var browserReady = false

    private val labels = mapOf("browser" to "ব্রাউজার এজেন্ট", "task" to "টাস্ক এজেন্ট", "code" to "কোড এজেন্ট")

    fun start(ctx: Context) {
        if (started) return
        started = true
        appCtx = ctx.applicationContext
        manager = AgentManager()
        manager.register(VoiceAgent(LiliHubVoiceEngine()))
        manager.register(TaskAgent { text -> say("মনে করিয়ে দিচ্ছি: $text") })
        manager.register(browser)
        manager.register(MuseAgent(appCtx))
        scope.launch { manager.results.collect { onResult(it) } }

        // ১. WhatsApp / Messenger ভয়েস মেসেজের সময় মাইক্রোফোন অটো-রিলিজ ও রিজিউম সেটআপ
        micConflictResolver = LilyMicConflictResolver(appCtx, object : LilyMicConflictResolver.MicStateCallback {
            override fun onPauseLilyListening() {
                isPausedForCallOrExternalMic = true
                LiliWake.stop()
                addLog("মাইক ফ্রি: WhatsApp/Messenger ভয়েস চলছে")
            }

            override fun onResumeLilyListening() {
                isPausedForCallOrExternalMic = false
                if (AppState.mode.value == Mode.IDLE && Prefs.get(appCtx, "wake_on") == "1") {
                    LiliWake.start(appCtx)
                }
                addLog("লিলি মাইক আবার চালু হয়েছে")
            }
        })

        // ২. মোবাইলে কল আসলে লিলি সাথে সাথে বন্ধ ও কল শেষ হলে আবার চালু সেটআপ
        callStateHandler = LilyCallStateHandler(appCtx, object : LilyCallStateHandler.CallStateCallback {
            override fun onCallStartedPauseLily() {
                isPausedForCallOrExternalMic = true
                wasAssistantActiveBeforeCall = (AppState.mode.value != Mode.IDLE)
                LiliWake.stop()
                try {
                    Assistant.stop()
                } catch (_: Exception) {}
                addLog("ফোন কল চলছে -> লিলি সাময়িক বন্ধ")
            }

            override fun onCallEndedResumeLily() {
                isPausedForCallOrExternalMic = false
                if (wasAssistantActiveBeforeCall) {
                    wasAssistantActiveBeforeCall = false
                    try {
                        Assistant.start(appCtx)
                    } catch (_: Exception) {}
                } else if (AppState.mode.value == Mode.IDLE && Prefs.get(appCtx, "wake_on") == "1") {
                    LiliWake.start(appCtx)
                }
                addLog("ফোন কল শেষ -> লিলি আবার চালু হয়েছে")
            }
        })
        callStateHandler?.startMonitoring()

        // "Hey Lili" listens only while Lili's live voice is idle and no call/external mic is active.
        scope.launch {
            AppState.mode.collect { m ->
                if (m == Mode.IDLE && Prefs.get(appCtx, "wake_on") == "1" && !isPausedForCallOrExternalMic) {
                    LiliWake.start(appCtx)
                } else {
                    LiliWake.stop()
                }
            }
        }
    }

    /**
     * Lili gives a job to a sub-agent.
     * Supports direct background web/download tasks via `LilyHubBrowser` even without UI WebView,
     * while keeping `BrowserAgent` dispatch intact for interactive UI browsing.
     */
    fun dispatch(agent: String, payload: String): Boolean {
        if (!started) return false
        val trimmed = payload.trim()

        if (agent == "browser") {
            val lower = trimmed.lowercase()
            val isDownloadCmd = lower.startsWith("download ") || lower.startsWith("download:") || lower.startsWith("dl ")
            val isFetchCmd = lower.startsWith("fetch ") || lower.startsWith("fetch:") || lower.startsWith("web ") || lower.startsWith("read_url ")

            if (isDownloadCmd) {
                val url = trimmed.substringAfter(":").substringAfter(" ").trim()
                addLog("→ ব্রাউজার ডাউনলোড: $url")
                scope.launch {
                    val res = LilyHubBrowser.downloadFile(appCtx, url)
                    onResult(AgentResult(UUID.randomUUID().toString(), "browser", res, ok = !res.startsWith("⚠")))
                }
                return true
            }

            if (isFetchCmd || !browserReady) {
                val target = trimmed.substringAfter(":").substringAfter(" ").trim()
                if (target.startsWith("http://") || target.startsWith("https://")) {
                    addLog("→ ব্রাউজার ব্যাকগ্রাউন্ড রিড: $target")
                    scope.launch {
                        val res = LilyHubBrowser.fetchPageText(target)
                        onResult(AgentResult(UUID.randomUUID().toString(), "browser", res, ok = !res.startsWith("⚠")))
                    }
                    return true
                }
            }

            if (!browserReady) {
                addLog("ব্রাউজার চালু নেই: লিলি এজেন্ট স্ক্রিন খোলো")
                say("ব্রাউজার এজেন্টের স্ক্রিন খোলা নেই, আগে খুলে দাও")
                return false
            }
        }

        addLog("→ ${labels[agent] ?: agent}: ${trimmed.take(80)}")
        return manager.submit(agent, AgentTask(UUID.randomUUID().toString(), trimmed))
    }

    /** Direct helper so any agent or tool can download a file and get its saved path. */
    suspend fun download(url: String, customFileName: String? = null): String {
        val ctx = if (::appCtx.isInitialized) appCtx else return "⚠ LiliHub শুরু হয়নি"
        return LilyHubBrowser.downloadFile(ctx, url, customFileName)
    }

    /** Direct helper so any agent or tool can fetch readable text from a URL. */
    suspend fun fetchUrl(url: String): String = LilyHubBrowser.fetchPageText(url)

    /** The only way anything is said to the user. */
    fun say(text: String) {
        if (started && !isPausedForCallOrExternalMic) {
            manager.submit("voice", AgentTask(UUID.randomUUID().toString(), text))
        }
    }

    private fun onResult(r: AgentResult) {
        if (r.agent == "voice") return
        val who = labels[r.agent] ?: r.agent
        val line = if (r.ok) "$who: ${r.output.take(300)}" else "$who ব্যর্থ: ${r.output.take(200)}"
        addLog("← $line")
        if (r.agent == "task" && r.ok) return // the reminder was already spoken when it was due
        say(line)
    }

    private fun addLog(s: String) { log.value = (log.value + s).takeLast(40) }

    private suspend fun askConfirm(q: String): Boolean {
        val d = CompletableDeferred<Boolean>()
        confirmRequest.value = ConfirmReq(q, d)
        say("অনুমতি লাগবে: $q")
        return try { withTimeout(60_000) { d.await() } } catch (_: Exception) { false } finally { confirmRequest.value = null }
    }
}

/**
 * LiliHub-এর নিজস্ব ব্যাকগ্রাউন্ড ব্রাউজার ও ফাইল ডাউনলোডার ইঞ্জিন।
 * যেকোনো URL থেকে ফাইল ডাউনলোড করে Public Downloads ফোল্ডারে সেভ করে এবং পাথ ফেরত দেয়।
 */
object LilyHubBrowser {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetchPageText(url: String): String = withContext(Dispatchers.IO) {
        try {
            val cleanUrl = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
            val req = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) LilyAssistant/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext "⚠ ওয়েবসাইট লোড ব্যর্থ (${resp.code})"
                val raw = resp.body?.string().orEmpty()
                val text = raw
                    .replace(Regex("""<script[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("""<style[^>]*>[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("<[^>]+>"), " ")
                    .replace(Regex("&nbsp;"), " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                if (text.isBlank()) "পৃষ্ঠায় কোনো টেক্সট পাওয়া যায়নি।" else text.take(1500)
            }
        } catch (e: Exception) {
            "⚠ ব্রাউজ করতে সমস্যা হয়েছে: ${e.message}"
        }
    }

    suspend fun downloadFile(context: Context, rawUrl: String, customFileName: String? = null): String =
        withContext(Dispatchers.IO) {
            try {
                val url = rawUrl.trim()
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    return@withContext "⚠ সঠিক http/https লিংক দিন: $url"
                }

                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) LilyAssistant/1.0")
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext "⚠ ডাউনলোড ব্যর্থ হয়েছে (HTTP ${resp.code})"
                    }
                    val body = resp.body ?: return@withContext "⚠ ফাইলের ডেটা খালি এসেছে"

                    val contentDisp = resp.header("Content-Disposition")
                    val mimeType = resp.header("Content-Type")
                    val guessedName = customFileName?.takeIf { it.isNotBlank() }
                        ?: URLUtil.guessFileName(url, contentDisp, mimeType).ifBlank { "lili_download_${System.currentTimeMillis()}.bin" }

                    // ১. ফোনের Downloads/LilyAssistant ফোল্ডারে সেভ করার চেষ্টা
                    val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    val lilyDir = File(publicDownloads, "LilyAssistant")
                    val targetFile: File = try {
                        if (!lilyDir.exists()) lilyDir.mkdirs()
                        File(lilyDir, guessedName)
                    } catch (_: Exception) {
                        val fallbackDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "LilyAssistant")
                        if (!fallbackDir.exists()) fallbackDir.mkdirs()
                        File(fallbackDir, guessedName)
                    }

                    body.byteStream().use { input ->
                        FileOutputStream(targetFile).use { output ->
                            val buf = ByteArray(8192)
                            while (true) {
                                val read = input.read(buf)
                                if (read == -1) break
                                output.write(buf, 0, read)
                            }
                            output.flush()
                        }
                    }

                    // ২. Android DownloadManager-এও লগ/নোটিফিকেশন রেজিস্টার করার চেষ্টা
                    try {
                        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                        dm?.addCompletedDownload(
                            targetFile.name,
                            "Downloaded by Lili AI",
                            true,
                            mimeType ?: "application/octet-stream",
                            targetFile.absolutePath,
                            targetFile.length(),
                            true
                        )
                    } catch (_: Exception) {}

                    val sizeKb = targetFile.length() / 1024
                    "ডাউনলোড সম্পন্ন! ফাইল: ${targetFile.name} (${sizeKb} KB) | পাথ: ${targetFile.absolutePath}"
                }
            } catch (e: Exception) {
                "⚠ ডাউনলোড ত্রুটি: ${e.message}"
            }
        }
}

/** Lili's own voice: the live session says the text. */
private class LiliHubVoiceEngine : VoiceEngine {
    override fun speak(text: String) {
        if (LiliHub.isPausedForCallOrExternalMic) return
        AppState.messages.add(Msg("model", text))
        Assistant.sendText("Tell the user this in your own voice, in the language they speak, in one or two short sentences: $text")
    }
    override fun stopSpeaking() {}
    override fun startListening() {}
    override fun stopListening() {}
}

/**
 * Code sub-agent: wraps MuseCodeAgent (sandbox files only).
 * payload: "file.txt|content"  or just a description (content is then written by the second API if a key is set).
 */
class MuseAgent(private val ctx: Context) : Agent {
    override val name = "code"

    override suspend fun handle(task: AgentTask): AgentResult {
        val left = task.payload.substringBefore('|', "").trim()
        val hasFile = task.payload.contains('|') && left.isNotEmpty() && left.length < 80 && !left.contains(' ')
        val file = if (hasFile) left else "notes/lili_task.txt"
        var content = if (hasFile) task.payload.substringAfter('|') else null
        if (content == null) {
            content = try { SubApi.ask(ctx, "Write only the file content the user asked for. No explanations.", task.payload) }
            catch (_: Exception) { task.payload }
        }
        val summary = suspendCancellableCoroutine<String> { cont ->
            MuseCodeBridge.runQuickNoteTask(ctx, "Lili code task", task.payload, file, content, onLog = {}, onDone = { if (cont.isActive) cont.resume(it) })
        }
        return AgentResult(task.id, name, summary, ok = !summary.startsWith("⚠"))
    }
}

/** The second API: sub-agents use their own key (falls back to Lili's main key). Gemini REST. */
object SubApi {
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    fun key(ctx: Context): String = Prefs.get(ctx, "agent_api_key").trim().ifEmpty { Prefs.apiKey(ctx) }
    fun model(ctx: Context): String =
        Prefs.get(ctx, "agent_model").trim().removePrefix("models/").ifEmpty { Prefs.textModel(ctx).removePrefix("models/") }

    suspend fun ask(ctx: Context, system: String, prompt: String): String = withContext(Dispatchers.IO) {
        val k = key(ctx)
        require(k.isNotBlank()) { "এজেন্ট API key দেওয়া নেই" }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${model(ctx)}:generateContent?key=$k"
        val req = Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { r ->
            val s = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw IllegalStateException("API ${r.code}")
            JSONObject(s).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
        }
    }
}

/** "Hey Lili": listens for the name while Lili is idle; when heard, starts Lili's live voice. */
object LiliWake {
    private val phrases = listOf("হেই লিলি", "হে লিলি", "হ্যালো লিলি", "hey lili", "hey lily", "hay lili", "hi lili")
    private val main = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null
    private var on = false

    fun start(ctx: Context) {
        main.post {
            if (on || LiliHub.isPausedForCallOrExternalMic) return@post
            on = true
            listen(ctx.applicationContext)
        }
    }

    fun stop() {
        main.post {
            on = false
            rec?.apply {
                try {
                    stopListening()
                    cancel()
                    destroy()
                } catch (_: Exception) {}
            }
            rec = null
        }
    }

    private fun listen(ctx: Context) {
        if (!on || LiliHub.isPausedForCallOrExternalMic || !SpeechRecognizer.isRecognitionAvailable(ctx)) return
        rec?.apply {
            try {
                cancel()
                destroy()
            } catch (_: Exception) {}
        }
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        rec = r
        r.setRecognitionListener(object : RecognitionListener {
            private fun heard(b: Bundle?): Boolean {
                val list = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return false
                val hit = list.any { t -> val x = t.lowercase(); phrases.any { x.contains(it) } }
                if (hit) {
                    on = false
                    r.destroy()
                    rec = null
                    Assistant.start(ctx)
                }
                return hit
            }
            override fun onPartialResults(b: Bundle?) { heard(b) }
            override fun onResults(b: Bundle?) { if (!heard(b)) again(ctx) }
            override fun onError(e: Int) { again(ctx) }
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
        r.startListening(i)
    }

    private fun again(ctx: Context) {
        main.postDelayed({ if (on && !LiliHub.isPausedForCallOrExternalMic) listen(ctx) }, 800)
    }
}
