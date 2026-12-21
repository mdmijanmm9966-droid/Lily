package com.lily.assistant.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lily.assistant.*
import com.lily.assistant.R
import com.lily.assistant.data.AppConfigStore
import com.lily.assistant.data.DailyNewsItem
import com.lily.assistant.data.DailyNewsManager
import com.lily.assistant.data.MetaConnectManager
import com.lily.assistant.data.NewsCategory
import com.lily.assistant.ui.GmailCleanDialog
import com.lily.assistant.ui.theme.CyberColors
import kotlinx.coroutines.delay
import java.util.Calendar

@Composable
fun CyberHomeDashboard(
    store: AppConfigStore,
    beginVoice: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenMetaAuto: () -> Unit,
    onOpenVideoMaker: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenVision: () -> Unit,
    onOpenAppsSheet: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenSettings: () -> Unit,
    onShowDoll: () -> Unit,
    onEnrollBossVoice: () -> Unit,
    onOpenMenuTool: (String) -> Unit,
    onAskSubmitted: (String) -> Unit
) {
    val ctx = LocalContext.current
    val mode by AppState.mode.collectAsState()
    val voiceState by AppState.voiceState.collectAsState()
    val muted by AppState.muted.collectAsState()
    val status by AppState.status.collectAsState()
    val level by AppState.level.collectAsState()
    val mood by AppState.mood.collectAsState()

    var askInput by remember { mutableStateOf("") }
    var accOn by remember { mutableStateOf(LilyAccessibilityService.inst != null) }
    var ovlOn by remember { mutableStateOf(Bubble.canDraw(ctx)) }
    var usageSeconds by remember { mutableLongStateOf(store.getUsageSecondsToday()) }
    var tasksDone by remember { mutableIntStateOf(store.getTasksDoneToday()) }
    var successRate by remember { mutableIntStateOf(store.getSuccessRatePercent()) }
    var moreMenuExpanded by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showGmailCleanDialog by remember { mutableStateOf(false) }
    var liveHeadlines by remember { mutableStateOf<List<DailyNewsItem>>(DailyNewsManager.fallbackFreeAiNews()) }

    LaunchedEffect(Unit) {
        liveHeadlines = DailyNewsManager.fetchTopHeadlines()
    }

    LaunchedEffect(Unit) {
        while (true) {
            accOn = LilyAccessibilityService.inst != null
            ovlOn = Bubble.canDraw(ctx)
            usageSeconds = store.getUsageSecondsToday()
            tasksDone = store.getTasksDoneToday()
            successRate = store.getSuccessRatePercent()
            delay(1000)
        }
    }

    val greeting = remember {
        val hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        when {
            hr < 12 -> "Good morning!"
            hr < 17 -> "Good afternoon!"
            else -> "Good evening!"
        }
    }

    val statusText = when {
        muted && mode == Mode.ACTIVE -> "Muted • Tap Voice to unmute"
        voiceState == VoiceState.LISTENING -> "Listening (bn-BD) • Speak now"
        voiceState == VoiceState.PROCESSING -> "Processing • Thinking reply..."
        voiceState == VoiceState.SPEAKING -> "Speaking • Mic paused safely"
        mode == Mode.CONNECTING -> "Connecting Lily voice..."
        mode == Mode.SLEEPING -> "Sleeping • Tap Voice to wake"
        mode == Mode.ACTIVE -> "Your AI companion is ready • Active"
        store.messengerConnected || store.whatsappConnected -> "Meta API ready • Idle"
        else -> "Ready • Idle (Tap Voice to talk)"
    }

    val statusDotColor = when {
        voiceState == VoiceState.LISTENING -> CyberColors.NeonGreen
        voiceState == VoiceState.PROCESSING -> CyberColors.NeonAmber
        voiceState == VoiceState.SPEAKING -> CyberColors.NeonCyan
        mode == Mode.ACTIVE -> CyberColors.NeonGreen
        else -> CyberColors.NeonCyan
    }

    val formattedTime = remember(usageSeconds) {
        val mins = (usageSeconds / 60).coerceAtLeast(1)
        val hrs = mins / 60
        val rem = mins % 60
        if (hrs > 0) "${hrs}h ${rem}m" else "${mins}m"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Spacer(Modifier.height(4.dp))

            // 1. Top Header Bar (matching reference design)
            Surface(
                color = CyberColors.CardSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.2.dp, CyberColors.NeonBorderBright),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Lily",
                            style = MaterialTheme.typography.headlineMedium,
                            color = CyberColors.NeonCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            Icons.Default.Face,
                            contentDescription = "Lily Agent",
                            tint = CyberColors.NeonCyan,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onOpenNotifications,
                            modifier = Modifier.size(48.dp).testTag("header_notifications_btn")
                        ) {
                            Icon(
                                Icons.Default.Notifications,
                                contentDescription = "Notifications & News",
                                tint = CyberColors.NeonCyan
                            )
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.size(48.dp).testTag("header_settings_btn")
                        ) {
                            Icon(
                                Icons.Default.Settings,
                                contentDescription = "Settings",
                                tint = CyberColors.NeonCyan
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { moreMenuExpanded = true },
                                modifier = Modifier.size(48.dp).testTag("header_more_menu_btn")
                            ) {
                                Icon(
                                    Icons.Default.MoreVert,
                                    contentDescription = "More & Update Menu",
                                    tint = CyberColors.NeonCyan
                                )
                            }
                            DropdownMenu(
                                expanded = moreMenuExpanded,
                                onDismissRequest = { moreMenuExpanded = false },
                                modifier = Modifier.background(Color(0xFF0A1D3B))
                            ) {
                                DropdownMenuItem(
                                    text = { Text("📱 অ্যাপ (APK) বানানোর পদ্ধতি", color = CyberColors.NeonCyan, fontWeight = FontWeight.SemiBold) },
                                    onClick = { moreMenuExpanded = false; onOpenMenuTool("apk_guide") }
                                )
                                DropdownMenuItem(
                                    text = { Text("💇 AI হেয়ার কাটিং স্টাইল", color = Color.White, fontWeight = FontWeight.SemiBold) },
                                    onClick = { moreMenuExpanded = false; onOpenMenuTool("hair_style") }
                                )
                                DropdownMenuItem(
                                    text = { Text("💵 টাকা আসল/জাল যাচাই", color = CyberColors.NeonGreen, fontWeight = FontWeight.SemiBold) },
                                    onClick = { moreMenuExpanded = false; onOpenMenuTool("banknote_verify") }
                                )
                                DropdownMenuItem(
                                    text = { Text("▶️ YouTube চ্যানেল ও AI এজেন্ট", color = CyberColors.NeonPink, fontWeight = FontWeight.SemiBold) },
                                    onClick = { moreMenuExpanded = false; onOpenMenuTool("youtube_agent") }
                                )
                                DropdownMenuItem(
                                    text = { Text("📰 আজকের টপ নিউজ (Free AI প্রথম)", color = CyberColors.NeonAmber, fontWeight = FontWeight.SemiBold) },
                                    onClick = { moreMenuExpanded = false; onOpenMenuTool("daily_news") }
                                )
                                DropdownMenuItem(
                                    text = { Text("🛍️ Ten Action অনলাইন শপ", color = Color.White, fontWeight = FontWeight.Bold) },
                                    onClick = { moreMenuExpanded = false; onOpenMenuTool("ten_action_shop") }
                                )
                                DropdownMenuItem(
                                    text = { Text("🎬 MotionStudio AI এজেন্ট", color = CyberColors.NeonCyan, fontWeight = FontWeight.SemiBold) },
                                    onClick = { moreMenuExpanded = false; onOpenMenuTool("motion_studio") }
                                )
                                DropdownMenuItem(
                                    text = { Text("✨ লিলি সেলফ-আপডেট ও কোড", color = CyberColors.NeonGreen, fontWeight = FontWeight.Bold) },
                                    onClick = { moreMenuExpanded = false; onOpenMenuTool("self_upgrade") }
                                )
                                HorizontalDivider(color = CyberColors.NeonBorder)
                                DropdownMenuItem(
                                    text = { Text("⬆️ অ্যাপ আপডেট করুন", color = Color.White) },
                                    onClick = {
                                        moreMenuExpanded = false
                                        showUpdateDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("🔄 দ্রুত আপডেট চেক", color = CyberColors.NeonCyan) },
                                    onClick = {
                                        moreMenuExpanded = false
                                        (ctx as? Activity)?.let { UpdateManager.check(it, true) }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("📧 Gmail ফালতু মেইল ক্লিন", color = Color.White) },
                                    onClick = {
                                        moreMenuExpanded = false
                                        showGmailCleanDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("ℹ️ অ্যাপের ফাংশন ও তথ্য", color = Color.White) },
                                    onClick = {
                                        moreMenuExpanded = false
                                        showAboutDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("⚙️ Settings", color = CyberColors.MutedText) },
                                    onClick = {
                                        moreMenuExpanded = false
                                        onOpenSettings()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 2. Hero Profile Row (Avatar left + Greeting & Dashboard status right)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                val lv = level.coerceIn(0f, 1f)
                val pulseScale by animateFloatAsState(1f + lv * 0.12f, label = "avatarPulse")
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .scale(pulseScale)
                        .clip(CircleShape)
                        .border(2.dp, CyberColors.NeonCyan, CircleShape)
                        .background(Brush.radialGradient(listOf(Color(0x5500E5FF), CyberColors.DeepVoid)))
                        .clickable {
                            if (mode == Mode.IDLE || mode == Mode.SLEEPING) beginVoice()
                            else Assistant.toggleMute()
                        }
                        .testTag("hero_avatar_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.img_pagli_avatar),
                        contentDescription = "Lily Avatar",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                    )
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        greeting,
                        style = MaterialTheme.typography.headlineMedium,
                        color = CyberColors.PureWhite,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Lily — Home Dashboard",
                        color = CyberColors.NeonCyan,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                        Text(
                            statusText,
                            color = CyberColors.MutedText,
                            fontSize = 11.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (status != "বন্ধ আছে" && status.isNotBlank()) {
                        Text(status, color = CyberColors.NeonAmber, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Voice Live Control Strip (when active/sleeping)
            if (mode != Mode.IDLE) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (mode == Mode.SLEEPING) {
                        Button(
                            onClick = beginVoice,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonCyan, contentColor = CyberColors.DeepVoid)
                        ) { Text("Wake Up", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                    } else {
                        OutlinedButton(
                            onClick = { Assistant.toggleMute() },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, CyberColors.NeonBorder)
                        ) { Text(if (muted) "Unmute" else "Mute", color = CyberColors.NeonCyan, fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = { Assistant.sleep() },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, CyberColors.NeonBorder)
                        ) { Text("Sleep", color = Color.White, fontSize = 12.sp) }
                    }
                    Button(
                        onClick = { Assistant.stop() },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444), contentColor = Color.White)
                    ) { Text("Stop", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                }
            }

            // 3. Quick Actions 2x2 Grid (exact layout from reference image)
            Text(
                "Quick Actions",
                style = MaterialTheme.typography.titleMedium,
                color = CyberColors.PureWhite,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickActionTile(
                    icon = Icons.Default.Phone,
                    title = when {
                        muted && mode == Mode.ACTIVE -> "Muted"
                        voiceState == VoiceState.LISTENING -> "Listening"
                        voiceState == VoiceState.PROCESSING -> "Thinking"
                        voiceState == VoiceState.SPEAKING -> "Speaking"
                        mode == Mode.ACTIVE -> "Listening"
                        else -> "Voice"
                    },
                    subtitle = "Voice Command",
                    highlighted = mode == Mode.ACTIVE,
                    modifier = Modifier.weight(1f).testTag("quick_voice_btn"),
                    onClick = {
                        if (mode == Mode.IDLE || mode == Mode.SLEEPING) beginVoice()
                        else Assistant.toggleMute()
                    }
                )
                QuickActionTile(
                    icon = Icons.Default.MailOutline,
                    title = "Chat",
                    subtitle = "Continue Chat",
                    highlighted = false,
                    modifier = Modifier.weight(1f).testTag("quick_chat_btn"),
                    onClick = onOpenChat
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickActionTile(
                    icon = Icons.Default.Menu,
                    title = "Apps",
                    subtitle = "Open Apps",
                    highlighted = false,
                    modifier = Modifier.weight(1f).testTag("quick_apps_btn"),
                    onClick = onOpenAppsSheet
                )
                QuickActionTile(
                    icon = Icons.Default.PlayArrow,
                    title = "Music",
                    subtitle = "Now Playing",
                    highlighted = false,
                    modifier = Modifier.weight(1f).testTag("quick_music_btn"),
                    onClick = onOpenMusic
                )
            }

            // 4. Meta Connect, Video Maker & Companion Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CyberChipCard(
                    label = "Meta / WA",
                    sub = if (store.messengerConnected || store.whatsappConnected) "Connected" else "Setup API",
                    accent = CyberColors.NeonGreen,
                    testTag = "strip_meta_btn",
                    onClick = onOpenMetaAuto
                )
                CyberChipCard(
                    label = "Video Maker",
                    sub = if (store.videoApiKey.isNotBlank()) "Ready" else "Add Key",
                    accent = CyberColors.NeonAmber,
                    testTag = "strip_video_btn",
                    onClick = onOpenVideoMaker
                )
                CyberChipCard(
                    label = "Vision OCR",
                    sub = "Scan & AI",
                    accent = CyberColors.NeonCyan,
                    testTag = "strip_vision_btn",
                    onClick = onOpenVision
                )
                CyberChipCard(
                    label = "Floating Doll",
                    sub = "পুতুল চালু",
                    accent = CyberColors.NeonPink,
                    testTag = "strip_doll_btn",
                    onClick = onShowDoll
                )
                CyberChipCard(
                    label = "Voice Lock",
                    sub = "বস ভয়েস",
                    accent = CyberColors.ElectricBlue,
                    testTag = "strip_voice_lock_btn",
                    onClick = onEnrollBossVoice
                )
            }

            // Mood Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Moods.ALL.forEach { m ->
                    val selected = m.id == mood
                    FilterChip(
                        selected = selected,
                        onClick = { pickMood(ctx, m.id) },
                        label = { Text(m.label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyberColors.NeonCyan.copy(alpha = 0.25f),
                            selectedLabelColor = CyberColors.NeonCyan
                        )
                    )
                }
            }

            // Permission hints if Accessibility or Overlay is off
            if (!accOn || !ovlOn) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!accOn) {
                        Surface(
                            color = CyberColors.CardSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, CyberColors.NeonBorder),
                            modifier = Modifier.weight(1f).clickable {
                                ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            }
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text("♿ Accessibility", color = CyberColors.NeonAmber, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Text("চালু করতে ট্যাপ করুন", color = CyberColors.MutedText, fontSize = 11.sp)
                            }
                        }
                    }
                    if (!ovlOn) {
                        Surface(
                            color = CyberColors.CardSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, CyberColors.NeonBorder),
                            modifier = Modifier.weight(1f).clickable {
                                ctx.startActivity(
                                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                                )
                            }
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text("🫧 Overlay", color = CyberColors.NeonCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Text("পুতুলের অনুমতি দিন", color = CyberColors.MutedText, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            // 5. Today's Activity Card (exact 3-column layout from reference image)
            Text(
                "Today's Activity",
                style = MaterialTheme.typography.titleMedium,
                color = CyberColors.PureWhite,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )

            Surface(
                color = CyberColors.CardSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, CyberColors.NeonBorderBright),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ActivityMetricCol(
                        icon = Icons.Default.Info,
                        value = formattedTime,
                        label = "Usage Time",
                        modifier = Modifier.weight(1f)
                    )
                    VerticalDivider()
                    ActivityMetricCol(
                        icon = Icons.Default.Star,
                        value = "$tasksDone",
                        label = "Tasks Done",
                        modifier = Modifier.weight(1f)
                    )
                    VerticalDivider()
                    ActivityMetricCol(
                        icon = Icons.Default.CheckCircle,
                        value = "$successRate%",
                        label = "Success Rate",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 6. Live Daily Top Headlines Card (Free AI APK first -> Bangladesh -> Sports)
            Surface(
                color = CyberColors.CardSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, CyberColors.NeonGreen.copy(alpha = 0.75f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { onOpenMenuTool("daily_news") }
                    .testTag("home_daily_news_card")
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("📰 আজকের টপ শিরোনাম (Free AI প্রথম)", color = CyberColors.NeonGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("সব দেখুন ›", color = CyberColors.NeonCyan, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    val firstAi = liveHeadlines.firstOrNull { it.category == NewsCategory.FREE_AI_APK }
                    val firstBd = liveHeadlines.firstOrNull { it.category == NewsCategory.BANGLADESH }
                    val firstSports = liveHeadlines.firstOrNull { it.category == NewsCategory.SPORTS }
                    listOfNotNull(firstAi, firstBd, firstSports).forEach { h ->
                        val color = when (h.category) {
                            NewsCategory.FREE_AI_APK -> CyberColors.NeonGreen
                            NewsCategory.BANGLADESH -> CyberColors.NeonCyan
                            NewsCategory.SPORTS -> CyberColors.NeonAmber
                        }
                        Text(
                            "[${h.category.badge}] ${h.title}",
                            color = Color.White,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(h.summary, color = color.copy(alpha = 0.85f), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
        }

        // 6. Pinned Bottom Search / Ask Bar (exact match to reference image)
        Surface(
            color = CyberColors.CardSurfaceElevated,
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.2.dp, CyberColors.NeonBorderBright),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextField(
                    value = askInput,
                    onValueChange = { askInput = it },
                    placeholder = { Text("Search or ask Lily...", color = CyberColors.MutedText, fontSize = 14.sp) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier.weight(1f).testTag("home_ask_input")
                )
                IconButton(
                    onClick = {
                        val txt = askInput.trim()
                        if (txt.isNotEmpty()) {
                            askInput = ""
                            onAskSubmitted(txt)
                        }
                    },
                    modifier = Modifier.size(48.dp).testTag("home_ask_send_btn")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Ask Lily",
                        tint = CyberColors.NeonCyan
                    )
                }
            }
        }
    }

    if (showUpdateDialog) {
        AppUpdateDialog(onDismiss = { showUpdateDialog = false })
    }
    if (showGmailCleanDialog) {
        GmailCleanDialog(onDismiss = { showGmailCleanDialog = false })
    }
    if (showAboutDialog) {
        AppFeaturesInfoDialog(onDismiss = { showAboutDialog = false })
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = if (highlighted) CyberColors.CardSurfaceElevated else CyberColors.CardSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(if (highlighted) 1.6.dp else 1.1.dp, if (highlighted) CyberColors.NeonCyan else CyberColors.NeonBorder),
        modifier = modifier
            .height(102.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                icon,
                contentDescription = title,
                tint = CyberColors.NeonCyan,
                modifier = Modifier.size(30.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = CyberColors.PureWhite,
                fontWeight = FontWeight.Bold
            )
            Text(
                subtitle,
                color = CyberColors.MutedText,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CyberChipCard(
    label: String,
    sub: String,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        color = CyberColors.CardSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Text(sub, color = accent, fontSize = 10.sp)
        }
    }
}

@Composable
private fun ActivityMetricCol(
    icon: ImageVector,
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(icon, contentDescription = label, tint = CyberColors.NeonCyan, modifier = Modifier.size(18.dp))
        Text(value, color = CyberColors.PureWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(label, color = CyberColors.MutedText, fontSize = 11.sp)
    }
}

@Composable
private fun VerticalDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(38.dp)
            .background(CyberColors.NeonBorder)
    )
}

@Composable
fun AppsQuickLauncherDialog(
    onDismiss: () -> Unit,
    onOpenMetaAuto: () -> Unit,
    onOpenVideoMaker: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenMusic: () -> Unit
) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF081833),
        titleContentColor = CyberColors.NeonCyan,
        textContentColor = Color.White,
        title = { Text("Open Apps & Connect", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { MetaConnectManager.openMessengerApp(ctx); onDismiss() },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, CyberColors.NeonBorder)
                ) { Text("💬 Open Messenger App", color = CyberColors.ElectricBlue) }

                OutlinedButton(
                    onClick = { MetaConnectManager.openWhatsAppApp(ctx); onDismiss() },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, CyberColors.NeonBorder)
                ) { Text("📱 Open WhatsApp App", color = CyberColors.NeonGreen) }

                OutlinedButton(
                    onClick = { onDismiss(); onOpenMetaAuto() },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, CyberColors.NeonBorder)
                ) { Text("🔗 Meta / WA Auto API Connect", color = CyberColors.NeonCyan) }

                OutlinedButton(
                    onClick = { onDismiss(); onOpenVideoMaker() },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, CyberColors.NeonBorder)
                ) { Text("🎬 AI Video Maker", color = CyberColors.NeonAmber) }

                OutlinedButton(
                    onClick = { onDismiss(); onOpenMusic() },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, CyberColors.NeonBorder)
                ) { Text("🎵 Mini YouTube / Music", color = Color.White) }

                OutlinedButton(
                    onClick = { onDismiss(); onOpenBrowser() },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, CyberColors.NeonBorder)
                ) { Text("🌐 Browser & APK Vault", color = Color.White) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = CyberColors.NeonCyan) }
        }
    )
}

@Composable
fun AppUpdateDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val act = ctx as? Activity
    val versionLabel = remember { UpdateManager.currentVersionLabel(ctx) }
    var versionJsonUrl by remember { mutableStateOf(UpdateManager.getVersionUrl(ctx)) }
    var directApkUrl by remember { mutableStateOf(UpdateManager.getDirectApkUrl(ctx)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF081833),
        titleContentColor = CyberColors.NeonCyan,
        textContentColor = Color.White,
        title = { Text("⬆️ অ্যাপ আপডেট ($versionLabel)", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "ভবিষ্যতে নতুন ভার্সন বের হলে এখান থেকেই ডাউনলোড ও ইনস্টল করতে পারবেন।",
                    color = CyberColors.MutedText,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = versionJsonUrl,
                    onValueChange = { versionJsonUrl = it },
                    label = { Text("Update JSON লিংক (version.json)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("update_json_url_input")
                )
                Button(
                    onClick = {
                        UpdateManager.setVersionUrl(ctx, versionJsonUrl)
                        if (act != null) UpdateManager.check(act, true)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("update_check_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonCyan, contentColor = CyberColors.DeepVoid)
                ) {
                    Text("আপডেট চেক করুন", fontWeight = FontWeight.Bold)
                }

                HorizontalDivider(color = CyberColors.NeonBorder)

                OutlinedTextField(
                    value = directApkUrl,
                    onValueChange = { directApkUrl = it },
                    label = { Text("সরাসরি APK ডাউনলোড লিংক (.apk)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("update_apk_url_input")
                )
                OutlinedButton(
                    onClick = {
                        if (act != null) UpdateManager.installFromApkUrl(act, directApkUrl)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("update_direct_install_btn"),
                    border = BorderStroke(1.dp, CyberColors.NeonGreen)
                ) {
                    Text("সরাসরি APK ডাউনলোড ও আপডেট", color = CyberColors.NeonGreen, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                UpdateManager.setVersionUrl(ctx, versionJsonUrl)
                UpdateManager.setDirectApkUrl(ctx, directApkUrl)
                onDismiss()
            }) { Text("Save & Close", color = CyberColors.NeonCyan) }
        }
    )
}

@Composable
fun AppFeaturesInfoDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val versionLabel = remember { UpdateManager.currentVersionLabel(ctx) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF081833),
        titleContentColor = CyberColors.NeonCyan,
        textContentColor = Color.White,
        title = { Text("Lily • $versionLabel", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("এই অ্যাপের ভেতর শুধুমাত্র নিচের দৃশ্যমান ফিচারগুলো রয়েছে (কোনো গোপন ফাংশন, Termux বা Code File নেই):", color = CyberColors.MutedText, fontSize = 12.sp)
                Text("• ভয়েস ও চ্যাট (Gemini Live / Text Chat + মেমোরি)", fontSize = 12.5.sp)
                Text("• AirPods / Bluetooth সেফ রাউটিং ও কল আসলে ইনস্ট্যান্ট স্টপ", fontSize = 12.5.sp)
                Text("• Meta Messenger ও WhatsApp API কানেক্ট ও অটো-রিপ্লাই", fontSize = 12.5.sp)
                Text("• AI হেয়ার কাটিং স্টাইল ও টাকা আসল/জাল যাচাই", fontSize = 12.5.sp)
                Text("• YouTube চ্যানেল, Full HD ভিডিও এডিটর ও AI গ্রোথ এজেন্ট", fontSize = 12.5.sp)
                Text("• আজকের টপ নিউজ (Free AI APK প্রথম, বাংলাদেশ, খেলা)", fontSize = 12.5.sp)
                Text("• Ten Action অনলাইন শপ (সেল হিসাব, স্টক ও WhatsApp শেয়ার)", fontSize = 12.5.sp)
                Text("• MotionStudio AI এজেন্ট, ভাসমান পুতুল ও ইন-অ্যাপ আপডেট", fontSize = 12.5.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("ঠিক আছে", color = CyberColors.NeonCyan) }
        }
    )
}
