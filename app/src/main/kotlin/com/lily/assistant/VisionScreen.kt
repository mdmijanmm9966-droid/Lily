package com.lily.assistant

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** ভিশন পেজ: ক্যামেরা / স্ক্রিন / গ্যালারি / OCR — আসল Vision ম্যানেজারগুলোর সাথে যুক্ত। */
@Composable
fun VisionScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf("একটা অপশন বেছে নাও।") }
    var busy by remember { mutableStateOf(false) }

    fun launchVision(block: suspend () -> String) {
        if (busy) return
        busy = true
        result = "দেখছি..."
        scope.launch {
            result = try { block() } catch (e: Exception) { "ত্রুটি: ${e.message}" }
            busy = false
        }
    }

    fun configureKey() {
        val k = com.lily.assistant.data.UnifiedAiRouter.resolveGeminiLiveKey(ctx)
        if (k.isNotBlank()) VisualQuestionAnswerManager.configure(k)
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) launchVision {
            configureKey()
            VisualQuestionAnswerManager.ask(bmp, "Describe what you see in this photo. Mention any visible text.")
        }
    }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) camera.launch(null) else result = "ক্যামেরার অনুমতি দাও।"
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) launchVision {
            configureKey()
            val bmp = withContext(Dispatchers.IO) { GalleryAnalysisManager.load(ctx, uri) }
            if (bmp == null) "ছবি খোলা গেল না।"
            else VisualQuestionAnswerManager.ask(bmp, "Describe this photo briefly: people/objects/place, and mention any visible text.")
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("ভিশন", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)

        GlassCard(onClick = {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) camera.launch(null)
            else camPerm.launch(Manifest.permission.CAMERA)
        }) { Text("📷 ক্যামেরা ভিশন", color = Color.White, fontSize = 16.sp) }

        GlassCard(onClick = {
            val svc = LilyAccessibilityService.inst
            if (svc == null) result = "আগে Settings থেকে Lili Accessibility চালু করো।"
            else launchVision { configureKey(); ScreenVisionManager.describe(svc) }
        }) { Text("🖥️ স্ক্রিন ভিশন", color = Color.White, fontSize = 16.sp) }

        GlassCard(onClick = { gallery.launch("image/*") }) {
            Text("🖼️ গ্যালারি", color = Color.White, fontSize = 16.sp)
        }

        GlassCard(onClick = {
            val svc = LilyAccessibilityService.inst
            if (svc == null) result = "আগে Settings থেকে Lili Accessibility চালু করো।"
            else launchVision { configureKey(); ScreenVisionManager.readText(svc) }
        }) { Text("🔤 OCR (স্ক্রিনের লেখা পড়া)", color = Color.White, fontSize = 16.sp) }

        GlassCard {
            Text(result, color = Color.White, fontSize = 14.sp, modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(min = 60.dp, max = 320.dp))
        }
    }
}
