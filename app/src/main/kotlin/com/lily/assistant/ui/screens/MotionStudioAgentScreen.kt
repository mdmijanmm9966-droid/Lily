package com.lily.assistant.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.lily.assistant.Gemini
import com.lily.assistant.Prefs
import com.lily.assistant.data.AppConfigStore
import com.lily.assistant.ui.theme.CyberColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val MOTION_STUDIO_URL = "https://motionstudio.design/editor"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MotionStudioAgentScreen(store: AppConfigStore) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var gmailInput by remember { mutableStateOf(store.motionStudioGmail) }
    var agentCommand by remember { mutableStateOf("") }
    var agentLog by remember { mutableStateOf("MotionStudio Editor লোড হচ্ছে... Gmail: ${store.motionStudioGmail}") }
    var busy by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun injectEmailToDom(wv: WebView?, email: String) {
        if (wv == null || email.isBlank()) return
        val safeEmail = email.replace("'", "\\'")
        val js = """
            (function(){
              var inputs = document.querySelectorAll('input[type="email"], input[name*="email" i], input[placeholder*="email" i]');
              var count = 0;
              inputs.forEach(function(el){
                el.focus();
                var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                setter.call(el, '$safeEmail');
                el.dispatchEvent(new Event('input', {bubbles:true}));
                el.dispatchEvent(new Event('change', {bubbles:true}));
                count++;
              });
              return 'filled:' + count;
            })();
        """.trimIndent()
        wv.evaluateJavascript(js) { res ->
            agentLog = "✅ Gmail ($email) অটো-ফিল চেষ্টা সম্পন্ন ($res)"
        }
    }

    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Top AI Agent Control Strip
        Surface(
            color = CyberColors.CardSurface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, CyberColors.NeonBorderBright),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("🎬 MotionStudio AI Agent", color = CyberColors.NeonCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Row {
                        IconButton(
                            onClick = {
                                val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cb.setPrimaryClip(ClipData.newPlainText("Gmail", gmailInput.trim()))
                                Toast.makeText(ctx, "Gmail কপি হয়েছে: ${gmailInput.trim()}", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = "Copy Gmail", tint = CyberColors.NeonGreen)
                        }
                        IconButton(
                            onClick = { webViewRef?.loadUrl(MOTION_STUDIO_URL) },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Reload Editor", tint = CyberColors.NeonCyan)
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = gmailInput,
                        onValueChange = { gmailInput = it },
                        label = { Text("Gmail Account") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("motion_gmail_input")
                    )
                    Button(
                        onClick = {
                            store.motionStudioGmail = gmailInput
                            injectEmailToDom(webViewRef, gmailInput.trim())
                        },
                        modifier = Modifier.testTag("motion_autofill_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonGreen, contentColor = CyberColors.DeepVoid)
                    ) { Text("Save & Fill", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = agentCommand,
                        onValueChange = { agentCommand = it },
                        label = { Text("AI এজেন্ট কমান্ড (যেমন: Sign in বাটন ক্লিক করো)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("motion_agent_cmd_input")
                    )
                    Button(
                        onClick = {
                            val wv = webViewRef ?: return@Button
                            val cmd = agentCommand.trim().ifBlank { "Analyze page and continue sign in or editor action" }
                            val key = Prefs.apiKey(ctx).ifBlank { store.geminiApiKey }
                            if (key.isBlank()) {
                                agentLog = "⚠ AI এজেন্ট চালানোর জন্য Settings > Connections-এ Gemini API Key দিন।"
                                return@Button
                            }
                            busy = true
                            val inspectJs = """
                                (function(){
                                  var items = [];
                                  document.querySelectorAll('button, a, input, [role="button"]').forEach(function(el, i){
                                    if(i < 30){
                                      items.push((el.tagName||'') + '|text=' + (el.innerText||el.placeholder||el.value||'').trim().slice(0,40) + '|type=' + (el.type||''));
                                    }
                                  });
                                  return JSON.stringify({url: location.href, title: document.title, elements: items});
                                })();
                            """.trimIndent()
                            wv.evaluateJavascript(inspectJs) { domJson ->
                                scope.launch {
                                    val aiReply = try {
                                        withContext(Dispatchers.IO) {
                                            val prompt = """
You are a Web DOM Automation Agent controlling https://motionstudio.design/editor inside Android WebView.
Saved Gmail account: ${gmailInput.trim()}
Current page DOM summary: $domJson
User command: "$cmd"

Return JSON only (no markdown):
{"explanationBn": "বাংলায় সংক্ষেপে কী করা হচ্ছে", "js": "valid self-executing IIFE JS snippet to run inside the WebView"}
""".trimIndent()
                                            Gemini.chat(key, "gemini-3.5-flash-lite", "Return JSON only.", listOf("user" to prompt))
                                        }
                                    } catch (e: Exception) {
                                        busy = false
                                        agentLog = "⚠ ত্রুটি: ${e.message}"
                                        return@launch
                                    }
                                    val cleaned = aiReply.substringAfter("{").substringBeforeLast("}")
                                    val obj = runCatching { JSONObject("{$cleaned}") }.getOrNull()
                                    val exp = obj?.optString("explanationBn").orEmpty().ifBlank { "কমান্ড চালানো হয়েছে।" }
                                    val jsToRun = obj?.optString("js").orEmpty()
                                    if (jsToRun.isNotBlank()) {
                                        wv.evaluateJavascript(jsToRun) {
                                            agentLog = "🤖 $exp"
                                        }
                                    } else {
                                        agentLog = "🤖 $exp"
                                    }
                                    store.recordTaskResult(true)
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.testTag("motion_run_agent_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonCyan, contentColor = CyberColors.DeepVoid)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Run AI Agent", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (busy) "..." else "Run", fontWeight = FontWeight.Bold)
                    }
                }
                Text(agentLog, color = CyberColors.NeonAmber, fontSize = 11.5.sp)
            }
        }

        // Embedded MotionStudio WebView with Cookie Persistence
        Surface(
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, CyberColors.NeonBorder),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.userAgentString = settings.userAgentString.replace("; wv", "")
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                agentLog = "✅ লোড সম্পন্ন: ${url.orEmpty()}"
                            }
                        }
                        loadUrl(MOTION_STUDIO_URL)
                        webViewRef = this
                    }
                }
            )
        }
    }
}
