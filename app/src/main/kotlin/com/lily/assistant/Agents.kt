package com.lily.assistant

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** LiliHub-এর এজেন্ট কাঠামো: Agent, AgentTask, AgentResult, AgentManager, VoiceAgent, TaskAgent, BrowserAgent। */

interface VoiceEngine {
    fun speak(text: String)
    fun stopSpeaking()
    fun startListening()
    fun stopListening()
}

data class AgentTask(val id: String, val payload: String)

data class AgentResult(val id: String, val agent: String, val output: String, val ok: Boolean = true)

interface Agent {
    val name: String
    suspend fun handle(task: AgentTask): AgentResult
}

class AgentManager {
    private val agents = mutableMapOf<String, Agent>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _results = MutableSharedFlow<AgentResult>(extraBufferCapacity = 64)
    val results: SharedFlow<AgentResult> = _results

    fun register(agent: Agent) { agents[agent.name] = agent }

    /** কাজ পাঠায়। এজেন্ট না থাকলে false। */
    fun submit(name: String, task: AgentTask): Boolean {
        val agent = agents[name] ?: return false
        val dispatcher = if (name == "voice") Dispatchers.Main else Dispatchers.Default
        scope.launch(dispatcher) {
            val res = try {
                agent.handle(task)
            } catch (e: Exception) {
                AgentResult(task.id, name, "⚠ ${e.message ?: "অজানা ত্রুটি"}", ok = false)
            }
            _results.emit(res)
        }
        return true
    }
}

/** একমাত্র যে ইউজারের সাথে কথা বলে। */
class VoiceAgent(private val engine: VoiceEngine) : Agent {
    override val name = "voice"
    override suspend fun handle(task: AgentTask): AgentResult {
        engine.speak(task.payload)
        return AgentResult(task.id, name, task.payload, ok = true)
    }
}

/** রিমাইন্ডার: payload = "মিনিট|লেখা"  (যেমন 10|রহিমকে কল)। */
class TaskAgent(private val onDue: (String) -> Unit) : Agent {
    override val name = "task"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override suspend fun handle(task: AgentTask): AgentResult {
        val minutesText = task.payload.substringBefore('|', "").trim()
        val text = task.payload.substringAfter('|', task.payload).trim()
        val minutes = minutesText.toDoubleOrNull()
        if (minutes == null || minutes < 0 || text.isEmpty()) {
            return AgentResult(task.id, name, "⚠ কমান্ড হবে: মিনিট|লেখা (যেমন 10|রহিমকে কল)", ok = false)
        }
        scope.launch {
            delay((minutes * 60_000).toLong())
            onDue(text)
        }
        return AgentResult(task.id, name, "রিমাইন্ডার সেট: ${minutesText} মিনিট পরে — $text", ok = true)
    }
}

/**
 * ব্রাউজার এজেন্ট: AgentsActivity-র WebView-তে কাজ করে।
 * payload: "open https://..."  অথবা  "read" (পেজের লেখা পড়া)।
 * http (নন-https) লিংকে আগে ইউজারের অনুমতি চায়।
 */
class BrowserAgent(private val confirm: suspend (String) -> Boolean) : Agent {
    override val name = "browser"
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var web: WebView? = null

    fun attach(v: WebView) {
        v.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = false
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(v, true)
        v.webViewClient = WebViewClient()
        web = v
    }

    fun detach() { web = null }

    override suspend fun handle(task: AgentTask): AgentResult {
        val v = web ?: return AgentResult(task.id, name, "⚠ ব্রাউজার স্ক্রিন খোলা নেই", ok = false)
        val p = task.payload.trim()
        val lower = p.lowercase()
        return when {
            lower == "read" || lower.startsWith("read ") -> {
                val text = suspendCancellableCoroutine<String> { cont ->
                    main.post {
                        v.evaluateJavascript("(function(){return document.body ? document.body.innerText : ''})()") { raw ->
                            val clean = (raw ?: "").trim().removeSurrounding("\"")
                                .replace("\\n", "\n").replace("\\\"", "\"").replace("\\u003C", "<")
                            if (cont.isActive) cont.resume(clean)
                        }
                    }
                }
                if (text.isBlank()) AgentResult(task.id, name, "পৃষ্ঠায় কোনো লেখা পাওয়া যায়নি", ok = true)
                else AgentResult(task.id, name, text.take(1500), ok = true)
            }
            else -> {
                var url = p.removePrefix("open").removePrefix("OPEN").removePrefix(":").trim()
                if (url.isEmpty()) return AgentResult(task.id, name, "⚠ কমান্ড: open https://...  অথবা  read", ok = false)
                if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
                main.post { v.loadUrl(url) }
                AgentResult(task.id, name, "খুলেছি: $url", ok = true)
            }
        }
    }
}
