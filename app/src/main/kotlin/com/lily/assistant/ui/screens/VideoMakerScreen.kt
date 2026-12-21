package com.lily.assistant.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.lily.assistant.Prefs
import com.lily.assistant.data.AppConfigStore
import com.lily.assistant.data.GeneratedVideoItem
import com.lily.assistant.data.LilyEngine
import com.lily.assistant.data.VideoGenerationManager
import com.lily.assistant.ui.theme.CyberColors
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun VideoMakerScreen(store: AppConfigStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var provider by remember { mutableStateOf(store.videoApiProvider) }
    var videoApiKey by remember { mutableStateOf(store.videoApiKey) }
    var videoModel by remember { mutableStateOf(store.videoModel) }
    var customEndpoint by remember { mutableStateOf(store.videoCustomEndpoint) }
    var showApiKey by remember { mutableStateOf(false) }

    var prompt by remember { mutableStateOf("") }
    var aspectRatio by remember { mutableStateOf("16:9") }
    var durationSec by remember { mutableIntStateOf(5) }
    var busy by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("ভিডিও বানানোর API Key দিয়ে যেকোনো আইডিয়া থেকে AI ভিডিও তৈরি করুন।") }

    var videos by remember { mutableStateOf(store.getGeneratedVideos()) }
    var activeVideo by remember { mutableStateOf<GeneratedVideoItem?>(videos.firstOrNull()) }

    fun saveVideoConfig() {
        store.videoApiProvider = provider
        store.videoApiKey = videoApiKey
        store.videoModel = videoModel
        store.videoCustomEndpoint = customEndpoint
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Video API Key Setup Card
        Card(
            colors = CardDefaults.cardColors(containerColor = CyberColors.CardSurface),
            border = BorderStroke(1.dp, CyberColors.NeonBorderBright),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "🎬 AI Video Maker & API Key",
                    style = MaterialTheme.typography.titleLarge,
                    color = CyberColors.NeonCyan
                )
                Text(
                    "ভিডিও জেনারেট করার জন্য প্রোভাইডার ও Video API Key সেট করুন।",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CyberColors.MutedText
                )

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VideoGenerationManager.providers.forEach { p ->
                        FilterChip(
                            selected = provider == p,
                            onClick = {
                                provider = p
                                videoModel = VideoGenerationManager.defaultModelForProvider(p)
                            },
                            label = { Text(p, fontSize = 12.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = videoApiKey,
                    onValueChange = { videoApiKey = it },
                    label = { Text("$provider API Key") },
                    singleLine = true,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(Icons.Default.Lock, contentDescription = "Toggle Video API key", tint = CyberColors.NeonCyan)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("video_api_key_input")
                )

                if (provider == "Gemini Veo") {
                    val savedGemini = store.geminiApiKey.ifBlank { Prefs.apiKey(context) }
                    if (savedGemini.isNotBlank() && videoApiKey.isBlank()) {
                        TextButton(onClick = { videoApiKey = savedGemini }) {
                            Text("সেভ করা Gemini API Key ব্যবহার করুন", color = CyberColors.NeonCyan, fontSize = 12.sp)
                        }
                    }
                }

                OutlinedTextField(
                    value = videoModel,
                    onValueChange = { videoModel = it },
                    label = { Text("Video Model ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("video_model_input")
                )

                if (provider == "Custom API") {
                    OutlinedTextField(
                        value = customEndpoint,
                        onValueChange = { customEndpoint = it },
                        label = { Text("Custom Video Generation Endpoint URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("video_custom_endpoint_input")
                    )
                }

                Button(
                    onClick = {
                        saveVideoConfig()
                        statusText = "✅ Video API Key ও কনফিগারেশন সেভ হয়েছে।"
                    },
                    modifier = Modifier.fillMaxWidth().testTag("save_video_api_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonCyan, contentColor = CyberColors.DeepVoid)
                ) {
                    Text("Save Video API Key", fontWeight = FontWeight.Bold)
                }
            }
        }

        // 2. Prompt & Generation Studio Card
        Card(
            colors = CardDefaults.cardColors(containerColor = CyberColors.CardSurface),
            border = BorderStroke(1.dp, CyberColors.NeonBorder),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("ভিডিও প্রম্পট ও স্টুডিও", fontWeight = FontWeight.Bold, color = CyberColors.NeonAmber, fontSize = 15.sp)

                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("কী ধরনের ভিডিও বানাতে চান লিখুন...") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("video_prompt_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("16:9", "9:16", "1:1").forEach { ratio ->
                        FilterChip(
                            selected = aspectRatio == ratio,
                            onClick = { aspectRatio = ratio },
                            label = { Text(ratio, fontSize = 12.sp) }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    listOf(5, 8).forEach { sec ->
                        FilterChip(
                            selected = durationSec == sec,
                            onClick = { durationSec = sec },
                            label = { Text("${sec}s", fontSize = 12.sp) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            if (prompt.isBlank()) {
                                statusText = "আগে ছোট করে একটি ভিডিও আইডিয়া লিখুন।"
                                return@OutlinedButton
                            }
                            val gemKey = store.geminiApiKey.ifBlank { Prefs.apiKey(context) }
                            busy = true
                            statusText = "AI দিয়ে সিনেমাটিক প্রম্পট সাজানো হচ্ছে..."
                            scope.launch {
                                val enhanced = LilyEngine.askAi(
                                    context = context,
                                    prompt = "Rewrite this video idea into a concise, vivid English cinematic text-to-video prompt (max 50 words, no quotes): $prompt",
                                    geminiApiKey = gemKey,
                                    openRouterApiKey = store.openRouterApiKey,
                                    model = store.selectedModel,
                                    slangEnabled = false
                                ).removePrefix("বস:").trim()
                                if (!enhanced.contains("API Key বসান")) {
                                    prompt = enhanced
                                    statusText = "✨ প্রম্পট সাজানো হয়েছে!"
                                } else {
                                    statusText = "প্রম্পট অটো-এনহ্যান্স করতে Settings-এ Gemini বা OpenRouter key বসান।"
                                }
                                busy = false
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f).testTag("enhance_video_prompt_btn"),
                        border = BorderStroke(1.dp, CyberColors.NeonBorder)
                    ) {
                        Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp), tint = CyberColors.NeonAmber)
                        Spacer(Modifier.width(4.dp))
                        Text("প্রম্পট সাজাও", fontSize = 12.sp, color = CyberColors.NeonCyan)
                    }

                    Button(
                        onClick = {
                            saveVideoConfig()
                            busy = true
                            statusText = "ভিডিও তৈরি শুরু হচ্ছে..."
                            scope.launch {
                                val outcome = VideoGenerationManager.generateVideo(
                                    context = context,
                                    provider = provider,
                                    apiKey = videoApiKey,
                                    model = videoModel,
                                    customEndpoint = customEndpoint,
                                    prompt = prompt,
                                    aspectRatio = aspectRatio,
                                    durationSeconds = durationSec,
                                    onProgress = { msg -> statusText = msg }
                                )
                                store.recordTaskResult(outcome.success)
                                statusText = outcome.statusMessage
                                if (outcome.success && outcome.item != null) {
                                    store.addGeneratedVideo(outcome.item)
                                    videos = store.getGeneratedVideos()
                                    activeVideo = outcome.item
                                }
                                busy = false
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f).testTag("generate_video_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonCyan, contentColor = CyberColors.DeepVoid)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (busy) "রেন্ডারিং..." else "ভিডিও বানাও", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (busy) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = CyberColors.NeonCyan
                    )
                }
                Text(statusText, color = CyberColors.NeonCyan, fontSize = 12.sp)
            }
        }

        // 3. Video Player Preview Card
        val preview = activeVideo
        if (preview != null && (preview.localPath.isNotBlank() || preview.videoUrl.isNotBlank())) {
            val localFile = preview.localPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
            val playUri = if (localFile != null) Uri.fromFile(localFile) else Uri.parse(preview.videoUrl)

            Card(
                colors = CardDefaults.cardColors(containerColor = CyberColors.CardSurface),
                border = BorderStroke(1.dp, CyberColors.NeonGreen),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("প্রিভিউ প্লেয়ার • ${preview.provider}", fontWeight = FontWeight.Bold, color = CyberColors.NeonGreen, fontSize = 14.sp)
                    Text(preview.prompt, color = Color.White, fontSize = 12.sp, maxLines = 2)
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                val controller = MediaController(ctx)
                                controller.setAnchorView(this)
                                setMediaController(controller)
                                setVideoURI(playUri)
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true
                                    start()
                                }
                            }
                        },
                        update = { view ->
                            view.setVideoURI(playUri)
                            view.start()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                    )
                    if (localFile != null) {
                        OutlinedButton(
                            onClick = {
                                val shareUri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    localFile
                                )
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "video/mp4"
                                    putExtra(Intent.EXTRA_STREAM, shareUri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "ভিডিও শেয়ার করুন"))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, CyberColors.NeonBorder)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = CyberColors.NeonCyan)
                            Spacer(Modifier.width(6.dp))
                            Text("ভিডিও শেয়ার / সেভ করুন", color = CyberColors.NeonCyan, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // 4. Generated Videos History
        if (videos.isNotEmpty()) {
            Text("তৈরিকৃত ভিডিও তালিকা (${videos.size}):", fontWeight = FontWeight.Bold, color = CyberColors.NeonAmber, fontSize = 14.sp)
            videos.forEach { v ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = CyberColors.CardSurface),
                    border = BorderStroke(1.dp, if (activeVideo?.id == v.id) CyberColors.NeonCyan else CyberColors.NeonBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().clickable { activeVideo = v }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${v.provider} • ${v.model}", color = CyberColors.NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(v.prompt, color = Color.White, fontSize = 13.sp, maxLines = 2)
                        }
                        Icon(Icons.Default.PlayArrow, contentDescription = "Play video", tint = CyberColors.NeonCyan)
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
    }
}
