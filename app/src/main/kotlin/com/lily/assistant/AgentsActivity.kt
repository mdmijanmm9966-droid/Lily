package com.lily.assistant

import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/** Lili Agents screen: replaces the old "10 Action" page. */
class AgentsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LiliHub.start(this)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { AgentsScreen { finish() } } }
    }
}

@Composable
private fun AgentsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var key by remember { mutableStateOf(Prefs.get(ctx, "agent_api_key")) }
    var model by remember { mutableStateOf(Prefs.get(ctx, "agent_model")) }
    var wake by remember { mutableStateOf(Prefs.wakeWordOn(ctx)) }
    var agent by remember { mutableStateOf("browser") }
    var payload by remember { mutableStateOf("") }
    val log by LiliHub.log.collectAsState()
    val confirm by LiliHub.confirmRequest.collectAsState()

    Column(
        Modifier.fillMaxSize().background(Color(0xFF07061A)).statusBarsPadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← পেছনে") }
            Text("লিলি এজেন্ট", fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        }
        Text("শুধু লিলি কথা বলে। বাকিরা চুপচাপ কাজ করে, শেষে লিলিকে রিপোর্ট দেয়।", color = Color(0xFFB9B7D6))

        Card("লিলি (কথা বলে)", "একমাত্র যে ইউজারের সাথে কথা বলে, বাকিদের কাজ পাঠায়")
        Card("টাস্ক এজেন্ট", "রিমাইন্ডার। কমান্ড: মিনিট|লেখা, যেমন 10|রহিমকে কল")
        Card("ব্রাউজার এজেন্ট", "ওয়েবসাইট খোলা ও পড়া। এই স্ক্রিন খোলা থাকলে চলে")

        Section("ডাকলেই উত্তর (লিলি Wake Word)")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = wake, onCheckedChange = {
                wake = it
                Prefs.put(ctx, "wake_on", if (it) "1" else "0")
                if (it) LiliWake.start(ctx) else LiliWake.stop()
            })
            Spacer(Modifier.width(12.dp))
            Text("\"লিলি\" বললেই সাথে সাথে উত্তর দেবে")
        }

        Section("এজেন্টদের আলাদা API (Gemini)")
        OutlinedTextField(key, { key = it }, label = { Text("API key (খালি রাখলে লিলির মূল key)") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(model, { model = it }, label = { Text("মডেল (খালি = ডিফল্ট)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = { Prefs.put(ctx, "agent_api_key", key.trim()); Prefs.put(ctx, "agent_model", model.trim()) }) { Text("সেভ") }

        Section("কাজ পাঠিয়ে দেখো")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("browser", "task").forEach { a ->
                FilterChip(selected = agent == a, onClick = { agent = a }, label = { Text(a) })
            }
        }
        OutlinedTextField(payload, { payload = it }, label = { Text("কমান্ড") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = { LiliHub.dispatch(agent, payload) }, enabled = payload.isNotBlank()) { Text("পাঠাও") }

        Section("রিপোর্ট")
        Column(
            Modifier.fillMaxWidth().border(1.dp, Color(0xFF3B2F7A), RoundedCornerShape(14.dp)).padding(12.dp)
        ) {
            if (log.isEmpty()) Text("এখনো কিছু নেই", color = Color(0xFFB9B7D6))
            log.takeLast(12).forEach { Text(it, fontSize = 13.sp) }
        }

        Section("ব্রাউজার")
        AndroidView(
            factory = { c -> WebView(c).also { LiliHub.browser.attach(it); LiliHub.browserReady = true } },
            onRelease = { LiliHub.browser.detach(); LiliHub.browserReady = false },
            modifier = Modifier.fillMaxWidth().height(240.dp)
        )
    }

    confirm?.let { req ->
        AlertDialog(
            onDismissRequest = { req.answer.complete(false) },
            title = { Text("অনুমতি দেবে?") },
            text = { Text(req.text) },
            confirmButton = { TextButton(onClick = { req.answer.complete(true) }) { Text("হ্যাঁ") } },
            dismissButton = { TextButton(onClick = { req.answer.complete(false) }) { Text("না") } }
        )
    }
}

@Composable
private fun Section(t: String) = Text(t, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFA78BFA))

@Composable
private fun Card(title: String, note: String) {
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF14122A), RoundedCornerShape(16.dp))
            .border(1.dp, Color(0xFF3B2F7A), RoundedCornerShape(16.dp)).padding(14.dp)
    ) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(note, color = Color(0xFFB9B7D6), fontSize = 14.sp)
    }
}
