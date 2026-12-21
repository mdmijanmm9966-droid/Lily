package com.lily.assistant.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.lily.assistant.Prefs
import com.lily.assistant.data.AppConfigStore
import com.lily.assistant.data.DailyNewsItem
import com.lily.assistant.data.DailyNewsManager
import com.lily.assistant.data.LocalVideoMeta
import com.lily.assistant.data.NewsCategory
import com.lily.assistant.data.YouTubeAgentManager
import com.lily.assistant.data.YouTubeChannelSnapshot
import com.lily.assistant.ui.theme.CyberColors
import kotlinx.coroutines.launch
import java.io.File

// =========================================================================
// 1. YouTube Channel Connect + Video Editor + Full HD + AI Growth Agent
// =========================================================================

@Composable
fun YouTubeStudioAgentScreen(store: AppConfigStore) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var channelQuery by remember { mutableStateOf(store.youtubeChannelQuery) }
    var ytApiKey by remember { mutableStateOf(store.youtubeApiKey) }
    var oauthToken by remember { mutableStateOf(store.youtubeOAuthToken) }
    var channelSnapshot by remember { mutableStateOf<YouTubeChannelSnapshot?>(null) }

    var pickedVideoUri by remember { mutableStateOf<Uri?>(null) }
    var videoMeta by remember { mutableStateOf<LocalVideoMeta?>(null) }
    var exportedFile by remember { mutableStateOf<File?>(null) }
    var trimStartSec by remember { mutableStateOf("0") }
    var trimEndSec by remember { mutableStateOf("0") }

    var videoTopic by remember { mutableStateOf("") }
    var seoTitle by remember { mutableStateOf("") }
    var seoDescription by remember { mutableStateOf("") }
    var seoTags by remember { mutableStateOf("") }
    var diagnosisReport by remember { mutableStateOf("") }
    var thumbBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var thumbFile by remember { mutableStateOf<File?>(null) }

    var busyChannel by remember { mutableStateOf(false) }
    var busyTrim by remember { mutableStateOf(false) }
    var busyAgent by remember { mutableStateOf(false) }
    var busyUpload by remember { mutableStateOf(false) }
    var uploadStatus by remember { mutableStateOf("") }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            pickedVideoUri = uri
            val meta = YouTubeAgentManager.inspectVideoUri(ctx, uri)
            videoMeta = meta
            trimStartSec = "0"
            trimEndSec = meta.durationSec.toString()
            exportedFile = null
            uploadStatus = "ভিডিও নির্বাচিত: ${meta.width}x${meta.height} (${meta.durationSec} সেকেন্ড)"
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "YouTube চ্যানেল ও AI এজেন্ট",
            style = MaterialTheme.typography.headlineMedium,
            color = CyberColors.NeonCyan,
            fontWeight = FontWeight.Bold
        )
        Text(
            "আপনি শুধু ভিডিও দেবেন — থাম্বনেইল বানানো, ডিসক্রিপশন, ট্যাগ, Full HD প্রস্তুত, আপলোড এবং ভিউ না হলে সমস্যা ধরে ঠিক করার কাজ AI এজেন্ট করবে।",
            color = CyberColors.MutedText,
            fontSize = 12.sp
        )

        // Card 1: Channel Connect & Analytics Monitor
        Surface(
            color = CyberColors.CardSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, CyberColors.NeonBorderBright),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("১) YouTube চ্যানেল কানেক্ট ও ভিউ মনিটর", color = CyberColors.NeonAmber, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = channelQuery,
                    onValueChange = { channelQuery = it },
                    label = { Text("Channel @Handle বা Channel ID (UC...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("yt_channel_input")
                )
                OutlinedTextField(
                    value = ytApiKey,
                    onValueChange = { ytApiKey = it },
                    label = { Text("YouTube Data API v3 Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("yt_api_key_input")
                )
                OutlinedTextField(
                    value = oauthToken,
                    onValueChange = { oauthToken = it },
                    label = { Text("YouTube OAuth Access Token (সরাসরি আপলোডের জন্য ঐচ্ছিক)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("yt_oauth_input")
                )
                Button(
                    onClick = {
                        store.youtubeChannelQuery = channelQuery
                        store.youtubeApiKey = ytApiKey
                        store.youtubeOAuthToken = oauthToken
                        busyChannel = true
                        scope.launch {
                            channelSnapshot = YouTubeAgentManager.fetchChannelAndVideos(ytApiKey, channelQuery)
                            busyChannel = false
                        }
                    },
                    enabled = !busyChannel,
                    modifier = Modifier.fillMaxWidth().testTag("yt_connect_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonCyan, contentColor = CyberColors.DeepVoid)
                ) {
                    Text(if (busyChannel) "চ্যানেল তথ্য লোড হচ্ছে..." else "🔗 চ্যানেল কানেক্ট ও ভিউ চেক করুন", fontWeight = FontWeight.Bold)
                }

                channelSnapshot?.let { snap ->
                    if (snap.error.isNotBlank()) {
                        Text(snap.error, color = CyberColors.NeonAmber, fontSize = 12.sp)
                    } else {
                        Text(
                            "✅ ${snap.title} • Subs: ${snap.subscribers} • Total Views: ${snap.totalViews}",
                            color = CyberColors.NeonGreen,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        snap.recentVideos.take(4).forEach { v ->
                            Text(
                                "• ${v.title.take(45)} — 👁 ${v.views} | 👍 ${v.likes} | 💬 ${v.comments}",
                                color = Color.White,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }
        }

        // Card 2: Video Pick, Trim & Full HD 1080p Prep
        Surface(
            color = CyberColors.CardSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, CyberColors.NeonBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("২) ভিডিও বাছাই ও এডিটিং (Trim & Full HD)", color = CyberColors.NeonCyan, fontWeight = FontWeight.Bold)
                Button(
                    onClick = {
                        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    modifier = Modifier.fillMaxWidth().testTag("yt_pick_video_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E3A5F), contentColor = Color.White)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Pick Video")
                    Spacer(Modifier.width(6.dp))
                    Text("ফোন থেকে ভিডিও নির্বাচন করুন", fontWeight = FontWeight.SemiBold)
                }

                videoMeta?.let { meta ->
                    Text(
                        "রেজোলিউশন: ${meta.width}x${meta.height} (${if (meta.isFullHd) "Full HD রেডি ✅" else "HD/SD -> Full HD থাম্বনেইল ও মেটাডাটা সেট"}) • দৈর্ঘ্য: ${meta.durationSec}s",
                        color = CyberColors.NeonGreen,
                        fontSize = 12.sp
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = trimStartSec,
                            onValueChange = { trimStartSec = it.filter { ch -> ch.isDigit() } },
                            label = { Text("শুরু (সেকেন্ড)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = trimEndSec,
                            onValueChange = { trimEndSec = it.filter { ch -> ch.isDigit() } },
                            label = { Text("শেষ (সেকেন্ড)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val uri = pickedVideoUri ?: return@OutlinedButton
                            busyTrim = true
                            scope.launch {
                                try {
                                    val s = trimStartSec.toIntOrNull() ?: 0
                                    val e = trimEndSec.toIntOrNull() ?: meta.durationSec
                                    val out = YouTubeAgentManager.trimAndExportMp4(ctx, uri, s, e)
                                    exportedFile = out
                                    uploadStatus = "✅ এডিট করা ভিডিও সেভ হয়েছে: ${out.name} (${out.length() / 1024} KB)"
                                } catch (ex: Exception) {
                                    uploadStatus = "⚠ ট্রিম ত্রুটি: ${ex.message}"
                                }
                                busyTrim = false
                            }
                        },
                        enabled = !busyTrim,
                        modifier = Modifier.fillMaxWidth().testTag("yt_trim_export_btn"),
                        border = BorderStroke(1.dp, CyberColors.NeonCyan)
                    ) {
                        Text(if (busyTrim) "প্রসেসিং হচ্ছে..." else "✂️ ভিডিও ট্রিম ও Full HD MP4 প্রস্তুত করুন", color = CyberColors.NeonCyan)
                    }
                }
            }
        }

        // Card 3: AI Agent Auto Thumbnail, SEO Description, Tags & Low-View Fixer
        Surface(
            color = CyberColors.CardSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.2.dp, CyberColors.NeonPink.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("৩) AI এজেন্ট: থাম্বনেইল + টাইটেল + ডিসক্রিপশন + Tag + ভিউ সমস্যা সমাধান", color = CyberColors.NeonPink, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = videoTopic,
                    onValueChange = { videoTopic = it },
                    label = { Text("ভিডিওটি কী বিষয়ের? (যেমন: নতুন গেমিং/ভ্লগ/টেক রিভিউ)") },
                    modifier = Modifier.fillMaxWidth().testTag("yt_topic_input")
                )
                Button(
                    onClick = {
                        val geminiKey = com.lily.assistant.data.UnifiedAiRouter.resolveGeminiLiveKey(ctx)
                        val topic = videoTopic.ifBlank { seoTitle.ifBlank { "New Trending Full HD Video" } }
                        busyAgent = true
                        scope.launch {
                            val pkg = YouTubeAgentManager.runAiAgentSeoWithContext(ctx, topic, channelSnapshot)
                            seoTitle = pkg.seoTitle
                            seoDescription = pkg.description
                            seoTags = pkg.tagsCsv
                            diagnosisReport = pkg.diagnosisAndFixBn
                            val (bmp, file) = YouTubeAgentManager.generateThumbnail(ctx, geminiKey, pkg.seoTitle, pkg.thumbnailPrompt)
                            thumbBitmap = bmp
                            thumbFile = file
                            store.recordTaskResult(true)
                            busyAgent = false
                        }
                    },
                    enabled = !busyAgent,
                    modifier = Modifier.fillMaxWidth().testTag("yt_run_agent_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonPink, contentColor = Color.White)
                ) {
                    Text(if (busyAgent) "AI এজেন্ট কাজ করছে..." else "🤖 এক ক্লিকে থাম্বনেইল, SEO ও ভিউ বিশ্লেষণ করুন", fontWeight = FontWeight.Bold)
                }

                if (thumbBitmap != null) {
                    Image(
                        bitmap = thumbBitmap!!.asImageBitmap(),
                        contentDescription = "Generated YouTube Thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(12.dp))
                    )
                    thumbFile?.let { tf ->
                        OutlinedButton(
                            onClick = {
                                val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", tf)
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/jpeg"
                                    putExtra(Intent.EXTRA_STREAM, u)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                ctx.startActivity(Intent.createChooser(share, "থাম্বনেইল সেভ বা শেয়ার করুন"))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, CyberColors.NeonGreen)
                        ) {
                            Text("🖼 থাম্বনেইল সেভ / শেয়ার করুন", color = CyberColors.NeonGreen)
                        }
                    }
                }

                if (seoTitle.isNotBlank() || seoDescription.isNotBlank()) {
                    OutlinedTextField(
                        value = seoTitle,
                        onValueChange = { seoTitle = it },
                        label = { Text("SEO Title") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = seoDescription,
                        onValueChange = { seoDescription = it },
                        label = { Text("Description") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = seoTags,
                        onValueChange = { seoTags = it },
                        label = { Text("Tags (কমা দিয়ে)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (diagnosisReport.isNotBlank()) {
                    Surface(
                        color = Color(0xFF0A203B),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CyberColors.NeonAmber)
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("📊 ভিউ ও গ্রোথ ডায়াগনসিস (সমস্যা ও সমাধান):", color = CyberColors.NeonAmber, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            Text(diagnosisReport, color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Card 4: Upload to YouTube (Direct API + YouTube App Share)
        Surface(
            color = CyberColors.CardSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, CyberColors.NeonGreen),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("৪) YouTube-এ Full HD আপলোড", color = CyberColors.NeonGreen, fontWeight = FontWeight.Bold)
                Button(
                    onClick = {
                        val f = exportedFile
                        if (f == null || !f.exists()) {
                            uploadStatus = "⚠ আগে ধাপ ২ থেকে ভিডিও নির্বাচন ও ট্রিম/প্রস্তুত করুন।"
                            return@Button
                        }
                        busyUpload = true
                        scope.launch {
                            uploadStatus = YouTubeAgentManager.uploadVideoResumable(
                                oauthToken = oauthToken,
                                videoFile = f,
                                title = seoTitle.ifBlank { videoTopic.ifBlank { "Lily Full HD Video" } },
                                description = seoDescription,
                                tagsCsv = seoTags
                            )
                            busyUpload = false
                        }
                    },
                    enabled = !busyUpload,
                    modifier = Modifier.fillMaxWidth().testTag("yt_api_upload_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonGreen, contentColor = CyberColors.DeepVoid)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Upload Video")
                    Spacer(Modifier.width(6.dp))
                    Text(if (busyUpload) "আপলোড হচ্ছে..." else "🚀 সরাসরি YouTube API আপলোড", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = {
                        val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clipText = "Title: $seoTitle\n\nDescription:\n$seoDescription\n\nTags:\n$seoTags"
                        cb.setPrimaryClip(ClipData.newPlainText("YouTube Metadata", clipText))
                        val uriToShare = exportedFile?.let {
                            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", it)
                        } ?: pickedVideoUri
                        if (uriToShare == null) {
                            Toast.makeText(ctx, "আগে একটি ভিডিও নির্বাচন করুন", Toast.LENGTH_SHORT).show()
                            return@OutlinedButton
                        }
                        val ytIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "video/*"
                            putExtra(Intent.EXTRA_STREAM, uriToShare)
                            putExtra(Intent.EXTRA_SUBJECT, seoTitle)
                            putExtra(Intent.EXTRA_TEXT, seoDescription)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            setPackage("com.google.android.youtube")
                        }
                        try {
                            ctx.startActivity(ytIntent)
                        } catch (_: Exception) {
                            ctx.startActivity(Intent.createChooser(Intent(ytIntent).setPackage(null), "YouTube-এ আপলোড করুন"))
                        }
                        Toast.makeText(ctx, "Title, Description ও Tags কপি করা হয়েছে!", Toast.LENGTH_LONG).show()
                    },
                    modifier = Modifier.fillMaxWidth().testTag("yt_share_app_btn"),
                    border = BorderStroke(1.dp, CyberColors.NeonCyan)
                ) {
                    Text("▶ YouTube অ্যাপে পাঠান (Title/Desc কপি সহ)", color = CyberColors.NeonCyan, fontWeight = FontWeight.SemiBold)
                }

                if (uploadStatus.isNotBlank()) {
                    Text(uploadStatus, color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }
}

// =========================================================================
// 2. Daily Top Headlines Screen (Free AI APK FIRST + Bangladesh + Sports)
// =========================================================================

@Composable
fun DailyNewsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var newsList by remember { mutableStateOf<List<DailyNewsItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selectedFilter by remember { mutableStateOf<NewsCategory?>(null) }

    fun loadNews() {
        loading = true
        scope.launch {
            newsList = DailyNewsManager.fetchTopHeadlines()
            loading = false
        }
    }

    LaunchedEffect(Unit) { loadNews() }

    val displayed = remember(newsList, selectedFilter) {
        if (selectedFilter == null) newsList else newsList.filter { it.category == selectedFilter }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "আজকের টপ নিউজ ও Free AI APK",
                    style = MaterialTheme.typography.headlineSmall,
                    color = CyberColors.NeonCyan,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "প্রথমে Free AI অ্যাপের খবর • তারপর বাংলাদেশ ও খেলাধুলা",
                    color = CyberColors.MutedText,
                    fontSize = 12.sp
                )
            }
            IconButton(
                onClick = { loadNews() },
                modifier = Modifier.size(48.dp).testTag("news_refresh_btn")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh News", tint = CyberColors.NeonCyan)
            }
        }

        // Free AI APK Quick Strip FIRST
        Text("⚡ ফ্রিতে সেরা AI অ্যাপ / APK (প্রথম শিরোনাম):", color = CyberColors.NeonGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DailyNewsManager.freeAiAppsDirectory.forEach { app ->
                Surface(
                    color = CyberColors.CardSurfaceElevated,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, CyberColors.NeonGreen),
                    modifier = Modifier
                        .width(210.dp)
                        .clickable {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(app.url))) }
                        }
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(app.name, color = CyberColors.NeonGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(app.category, color = CyberColors.NeonCyan, fontSize = 11.sp)
                        Text(app.highlightBn, color = Color.White, fontSize = 11.sp, maxLines = 3)
                    }
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedFilter == null,
                onClick = { selectedFilter = null },
                label = { Text("সব (AI প্রথম)") }
            )
            NewsCategory.entries.forEach { cat ->
                FilterChip(
                    selected = selectedFilter == cat,
                    onClick = { selectedFilter = cat },
                    label = { Text(cat.badge) }
                )
            }
        }

        if (loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyberColors.NeonCyan)
        }

        displayed.forEach { item ->
            val accent = when (item.category) {
                NewsCategory.FREE_AI_APK -> CyberColors.NeonGreen
                NewsCategory.BANGLADESH -> CyberColors.NeonCyan
                NewsCategory.SPORTS -> CyberColors.NeonAmber
            }
            Surface(
                color = CyberColors.CardSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (item.link.isNotBlank()) {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.link))) }
                        }
                    }
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(item.category.labelBn, color = accent, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                        Text(item.source, color = CyberColors.MutedText, fontSize = 11.sp)
                    }
                    Text(item.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(item.summary, color = CyberColors.MutedText, fontSize = 12.sp)
                }
            }
        }
    }
}
