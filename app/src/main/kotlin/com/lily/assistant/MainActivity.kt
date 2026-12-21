package com.lily.assistant

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.lily.assistant.core.LilyUnifiedCoreEngine
import com.lily.assistant.data.AiProvider
import com.lily.assistant.data.AppConfigStore
import com.lily.assistant.data.BossMemoryVault
import com.lily.assistant.data.KeyTestResult
import com.lily.assistant.data.LilyEngine
import com.lily.assistant.data.MetaConnectManager
import com.lily.assistant.data.SecureKeyVault
import com.lily.assistant.data.UnifiedAiRouter
import com.lily.assistant.data.VideoGenerationManager
import com.lily.assistant.ui.screens.*
import com.lily.assistant.ui.theme.CyberColors
import com.lily.assistant.ui.theme.LilySuperAssistantTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Cyan = CyberColors.NeonCyan
private val CardBg = CyberColors.CardSurface
private val Line = CyberColors.NeonBorder
private val Muted = CyberColors.MutedText

private enum class Tab { WELCOME, HOME, TASKS, FILES, PROFILE, CHAT }

class MainActivity : ComponentActivity() {
    private var unifiedCoreEngine: LilyUnifiedCoreEngine? = null

    override fun onStart() {
        super.onStart()
        Bubble.appVisible = true
        Bubble.sync(this)
    }

    override fun onStop() {
        super.onStop()
        Bubble.appVisible = false
        Bubble.sync(this)
        MemoryStore.save(this)
    }

    override fun onDestroy() {
        Assistant.onExternalCallStop = null
        Assistant.onStopExternalMic = null
        unifiedCoreEngine?.release()
        if (isFinishing) Assistant.release()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        UpdateManager.check(this, false)
        AppState.autoStarted = false
        AppState.mood.value = Prefs.mood(this)
        MemoryStore.restore(this)

        val store = AppConfigStore(this)
        val geminiKey = UnifiedAiRouter.resolveGeminiLiveKey(this)
        if (geminiKey.isNotBlank()) {
            VisualQuestionAnswerManager.configure(geminiKey, "gemini-3.5-flash-lite")
        }
        unifiedCoreEngine = LilyUnifiedCoreEngine(this)
        Assistant.warmUp(applicationContext)
        LiliHub.start(applicationContext)
        Assistant.onStopExternalMic = {
            unifiedCoreEngine?.stopListeningImmediately()
        }
        Assistant.onExternalCallStop = {
            unifiedCoreEngine?.stopSpeakingImmediately()
            unifiedCoreEngine?.stopListeningImmediately()
            unifiedCoreEngine?.hideFloatingDoll()
        }

        setContent {
            LilySuperAssistantTheme {
                LiliUnifiedApp(
                    store = store,
                    onShowDoll = {
                        if (Settings.canDrawOverlays(this)) {
                            Prefs.put(this, "bubble", "1")
                            LilyDoll.show(applicationContext)
                        } else {
                            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                        }
                    },
                    onEnrollBossVoice = {
                        unifiedCoreEngine?.startBossVoiceEnrollment()
                    }
                )
            }
        }
    }
}

object ChatBus { val busy = MutableStateFlow(false) }

fun sendTyped(ctx: Context, scope: CoroutineScope, text: String, store: AppConfigStore? = null) {
    val t = text.trim()
    if (t.isEmpty() || ChatBus.busy.value) return
    val messages = AppState.messages
    if (!UnifiedAiRouter.hasAnyAiKey(ctx)) {
        messages.add(Msg("model", "⚠ আগে Settings > Connections-এ Gemini / OpenRouter বা যেকোনো Free API key দাও।"))
        return
    }
    Assistant.resetLive()
    messages.add(Msg("user", t))
    BossMemoryVault.recordConversation(ctx, "BOSS", t, "TYPED_CHAT")
    ChatBus.busy.value = true
    val prevVoiceState = AppState.voiceState.value
    if (prevVoiceState == VoiceState.IDLE) {
        AppState.voiceState.value = VoiceState.PROCESSING
    }
    AppState.status.value = "⏳ উত্তর তৈরি হচ্ছে..."
    val history = messages
        .filter { !it.text.startsWith("⚠") }
        .dropWhile { it.role != "user" }
        .takeLast(10)
        .map { it.role to it.text }
    val system = Prefs.systemPrompt(ctx)
    scope.launch {
        val startMs = System.currentTimeMillis()
        android.util.Log.d("LilyVoice", "sendTyped start: ${t.take(60)}")
        var ok = true
        var errMsg = ""
        try {
            val reply = try {
                withContext(Dispatchers.IO) { UnifiedAiRouter.chatWithTools(ctx, system, history, useTools = true) }
            } catch (e: Exception) {
                ok = false
                errMsg = e.message ?: "উত্তর পাওয়া যায়নি।"
                android.util.Log.e("LilyVoice", "sendTyped error: $errMsg", e)
                "⚠ $errMsg"
            }
            val elapsed = System.currentTimeMillis() - startMs
            android.util.Log.d("LilyVoice", "sendTyped done ok=$ok (${elapsed}ms)")
            store?.recordTaskResult(ok)
            messages.add(Msg("model", reply))
            BossMemoryVault.recordConversation(ctx, "LILY", reply, "TYPED_CHAT")
            AppState.status.value = if (ok) "✅ প্রস্তুত" else "⚠ ${errMsg.take(60)}"
        } finally {
            ChatBus.busy.value = false
            if (AppState.voiceState.value == VoiceState.PROCESSING && AppState.mode.value == Mode.IDLE) {
                AppState.voiceState.value = VoiceState.IDLE
            }
        }
    }
}

fun pickMood(ctx: Context, id: String) {
    if (id == AppState.mood.value) return
    Prefs.setMood(ctx, id)
    AppState.mood.value = id
    val m = AppState.mode.value
    if (m == Mode.ACTIVE || m == Mode.CONNECTING) {
        Assistant.stop()
        Assistant.start(ctx)
    }
}

@Composable
fun rememberBegin(): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        Assistant.warmUp(ctx)
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            Assistant.start(ctx)
        } else {
            AppState.status.value = "⚠ মাইকের অনুমতি ছাড়া ভয়েস চলবে না"
        }
    }
    return remember {
        val f: () -> Unit = {
            val need = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                add(Manifest.permission.CALL_PHONE)
                add(Manifest.permission.READ_CONTACTS)
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.READ_PHONE_STATE)
                if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }.filter { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (need.isEmpty()) Assistant.start(ctx) else launcher.launch(need.toTypedArray())
        }
        f
    }
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    var m = modifier.fillMaxWidth().clip(shape).background(CardBg).border(1.dp, Line, shape)
    if (onClick != null) m = m.clickable { onClick() }
    Column(m.padding(14.dp), content = content)
}

@Composable
fun LiliUnifiedApp(
    store: AppConfigStore,
    onShowDoll: () -> Unit,
    onEnrollBossVoice: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(if (Prefs.get(ctx, "welcome_seen") == "1") Tab.HOME else Tab.WELCOME) }
    var tasksSubTab by remember { mutableIntStateOf(0) }
    var filesSubTab by remember { mutableIntStateOf(0) }
    val begin = rememberBegin()
    var panel by remember { mutableStateOf("") }
    var showAppsSheet by remember { mutableStateOf(false) }
    var showNotifications by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var activeToolScreen by remember { mutableStateOf("") }
    var wallpaperUri by remember { mutableStateOf(store.backgroundWallpaperUri) }

    val panelReq = AppState.openPanel.value
    LaunchedEffect(panelReq) {
        if (panelReq.isNotEmpty()) {
            if (panelReq == "self_upgrade") {
                activeToolScreen = "self_upgrade"
            } else {
                panel = panelReq
            }
            AppState.openPanel.value = ""
        }
    }

    val checkUpdReq by AppState.checkUpdateRequest.collectAsState()
    LaunchedEffect(checkUpdReq) {
        if (checkUpdReq) {
            AppState.checkUpdateRequest.value = false
            (ctx as? Activity)?.let { UpdateManager.check(it, true) }
        }
    }

    val directApkReq by AppState.directApkInstallUrl.collectAsState()
    LaunchedEffect(directApkReq) {
        if (directApkReq.isNotBlank()) {
            val u = directApkReq
            AppState.directApkInstallUrl.value = ""
            (ctx as? Activity)?.let { UpdateManager.installFromApkUrl(it, u) }
        }
    }

    val openBrowserReq = AppState.openBrowserTab.value
    LaunchedEffect(openBrowserReq) {
        if (openBrowserReq) {
            val target = AppState.pendingBrowserUrl.value
            if (target.isNotBlank()) store.lastBrowserUrl = target
            activeToolScreen = ""
            tasksSubTab = 5
            tab = Tab.TASKS
            AppState.openBrowserTab.value = false
        }
    }

    // Track daily usage time while active
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000)
            store.addUsageSeconds(10)
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
            store.backgroundWallpaperUri = uri.toString()
            wallpaperUri = uri.toString()
        }
    }

    LaunchedEffect(Unit) {
        if (!AppState.autoStarted) {
            AppState.autoStarted = true
            val hasMic = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val hasKey = UnifiedAiRouter.hasAnyAiKey(ctx)
            if (Prefs.autoListen(ctx) && AppState.mode.value == Mode.IDLE && hasMic && hasKey) {
                begin()
            } else if (Prefs.autoListen(ctx) && !hasMic) {
                AppState.status.value = "⚠ ভয়েস চালু করতে মাইকের অনুমতি দিন"
            } else if (Prefs.autoListen(ctx) && !hasKey) {
                AppState.status.value = "⚠ Settings-এ API Key দিন"
            }
        }
    }

    BackHandler(enabled = activeToolScreen.isNotEmpty() || panel.isNotEmpty() || showAppsSheet || showNotifications || showUpdateDialog || (tab != Tab.HOME && tab != Tab.WELCOME)) {
        when {
            activeToolScreen.isNotEmpty() -> activeToolScreen = ""
            showUpdateDialog -> showUpdateDialog = false
            panel.isNotEmpty() -> panel = ""
            showAppsSheet -> showAppsSheet = false
            showNotifications -> showNotifications = false
            tab != Tab.HOME && tab != Tab.WELCOME -> tab = Tab.HOME
        }
    }

    val tintTarget = when (tab) {
        Tab.TASKS -> Color(0x55001630)
        Tab.FILES -> Color(0x5503122A)
        Tab.PROFILE -> Color(0x66021824)
        else -> Color(0x44030A16)
    }
    val tint by animateColorAsState(tintTarget, label = "pageTint")
    val bgFilter = ColorFilter.tint(tint, BlendMode.SrcAtop)

    Box(Modifier.fillMaxSize().background(CyberColors.DeepVoid)) {
        if (wallpaperUri.isNotBlank()) {
            AsyncImage(
                model = Uri.parse(wallpaperUri),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                colorFilter = bgFilter
            )
        } else {
            Image(
                painter = painterResource(R.drawable.img_cyber_bg),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                colorFilter = bgFilter
            )
        }

        Scaffold(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                when {
                    activeToolScreen.isNotEmpty() -> {
                        val toolTitle = when (activeToolScreen) {
                            "apk_guide" -> "📱 অ্যাপ (APK) বানানোর পদ্ধতি"
                            "hair_style" -> "💇 AI হেয়ার কাটিং স্টাইল"
                            "banknote_verify" -> "💵 টাকা আসল/জাল যাচাই"
                            "youtube_agent" -> "▶️ YouTube চ্যানেল ও AI এজেন্ট"
                            "daily_news" -> "📰 আজকের টপ নিউজ"
                            "ten_action_shop" -> "🛍️ Ten Action অনলাইন শপ"
                            "motion_studio" -> "🎬 MotionStudio AI এজেন্ট"
                            "self_upgrade" -> "✨ সেলফ-আপডেট ও কোড স্টুডিও"
                            else -> "Lily"
                        }
                        LiliBackBar(toolTitle) { activeToolScreen = "" }
                    }
                    tab == Tab.CHAT -> LiliBackBar("💬 Lily Chat") { tab = Tab.HOME }
                }
            },
            bottomBar = {
                if (tab != Tab.WELCOME && activeToolScreen.isEmpty()) {
                    CyberBottomNav(tab) { tab = it }
                }
            }
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                if (activeToolScreen.isNotEmpty()) {
                    when (activeToolScreen) {
                        "apk_guide" -> ApkBuilderGuideScreen(store)
                        "hair_style" -> HairStyleScreen(store)
                        "banknote_verify" -> BanknoteVerifyScreen(store)
                        "youtube_agent" -> YouTubeStudioAgentScreen(store)
                        "daily_news" -> DailyNewsScreen()
                        "ten_action_shop" -> TenActionShopScreen(store)
                        "motion_studio" -> MotionStudioAgentScreen(store)
                        "self_upgrade" -> SelfUpgradeScreen(store)
                    }
                } else {
                    when (tab) {
                        Tab.WELCOME -> WelcomeScreen {
                            Prefs.put(ctx, "welcome_seen", "1")
                            tab = Tab.HOME
                        }
                        Tab.HOME -> CyberHomeDashboard(
                            store = store,
                            beginVoice = begin,
                            onOpenChat = { tab = Tab.CHAT },
                            onOpenMetaAuto = { tasksSubTab = 0; tab = Tab.TASKS },
                            onOpenVideoMaker = { tasksSubTab = 1; tab = Tab.TASKS },
                            onOpenMusic = { tasksSubTab = 4; tab = Tab.TASKS },
                            onOpenVision = { tasksSubTab = 3; tab = Tab.TASKS },
                            onOpenAppsSheet = { showAppsSheet = true },
                            onOpenNotifications = { showNotifications = true },
                            onOpenSettings = { tab = Tab.PROFILE },
                            onShowDoll = onShowDoll,
                            onEnrollBossVoice = onEnrollBossVoice,
                            onOpenMenuTool = { tool -> activeToolScreen = tool },
                            onAskSubmitted = { query ->
                                sendTyped(ctx, scope, query, store)
                                tab = Tab.CHAT
                            }
                        )
                        Tab.CHAT -> ChatScreen(store)
                        Tab.TASKS -> TasksHubScreen(
                            store = store,
                            selectedSub = tasksSubTab,
                            onSelectSub = { tasksSubTab = it }
                        )
                        Tab.FILES -> FilesHubScreen(
                            store = store,
                            selectedSub = filesSubTab,
                            onSelectSub = { filesSubTab = it },
                            onPickBackgroundImage = { imagePickerLauncher.launch(arrayOf("image/*")) }
                        )
                        Tab.PROFILE -> SettingsScreen(
                            store = store,
                            goMoods = { tab = Tab.HOME },
                            goPanel = { panel = it },
                            goMetaAuto = { tasksSubTab = 0; tab = Tab.TASKS },
                            goVideoMaker = { tasksSubTab = 1; tab = Tab.TASKS },
                            goDualAgents = { tasksSubTab = 2; tab = Tab.TASKS },
                            onOpenUpdate = { showUpdateDialog = true }
                        )
                    }
                }
            }
        }

        if (showAppsSheet) {
            AppsQuickLauncherDialog(
                onDismiss = { showAppsSheet = false },
                onOpenMetaAuto = { tasksSubTab = 0; tab = Tab.TASKS },
                onOpenVideoMaker = { tasksSubTab = 1; tab = Tab.TASKS },
                onOpenBrowser = { tasksSubTab = 5; tab = Tab.TASKS },
                onOpenMusic = { tasksSubTab = 4; tab = Tab.TASKS }
            )
        }

        if (showNotifications) {
            NotificationsAndNewsDialog(store = store, onDismiss = { showNotifications = false })
        }

        if (showUpdateDialog) {
            AppUpdateDialog(onDismiss = { showUpdateDialog = false })
        }

        when (panel) {
            "notes" -> NotesScreen { panel = "" }
        }
    }
}

@Composable
private fun TasksHubScreen(
    store: AppConfigStore,
    selectedSub: Int,
    onSelectSub: (Int) -> Unit
) {
    val tabs = listOf(
        "Meta / WA",
        "Video Maker",
        "Dual Agents",
        "Vision",
        "Music",
        "Browser & DL",
        "Voice Lab"
    )
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tabs.forEachIndexed { idx, title ->
                FilterChip(
                    selected = selectedSub == idx,
                    onClick = { onSelectSub(idx) },
                    label = { Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyberColors.NeonCyan.copy(alpha = 0.22f),
                        selectedLabelColor = CyberColors.NeonCyan
                    )
                )
            }
        }
        Box(Modifier.weight(1f)) {
            when (selectedSub) {
                0 -> MetaAutomationScreen(store)
                1 -> VideoMakerScreen(store)
                2 -> DualLilyAgentsScreen(store = store, onOpenBrowser = { url ->
                    store.lastBrowserUrl = url
                    onSelectSub(5)
                })
                3 -> VisionScreen()
                4 -> YouTubeAndNotesScreen(store)
                5 -> BrowserAndApkVaultScreen(store = store, initialUrl = store.lastBrowserUrl)
                6 -> BossVoiceAndStudioScreen(store)
            }
        }
    }
}

@Composable
private fun FilesHubScreen(
    store: AppConfigStore,
    selectedSub: Int,
    onSelectSub: (Int) -> Unit,
    onPickBackgroundImage: () -> Unit
) {
    val tabs = listOf("Memory Vault", "Bangla Notes", "Contacts", "API & Wallpaper")
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tabs.forEachIndexed { idx, title ->
                FilterChip(
                    selected = selectedSub == idx,
                    onClick = { onSelectSub(idx) },
                    label = { Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyberColors.NeonCyan.copy(alpha = 0.22f),
                        selectedLabelColor = CyberColors.NeonCyan
                    )
                )
            }
        }
        Box(Modifier.weight(1f)) {
            when (selectedSub) {
                0 -> MemoryVaultScreen()
                1 -> YouTubeAndNotesScreen(store)
                2 -> ContactsVaultScreen(store)
                3 -> ApiKeysAndBackgroundScreen(store = store, onPickBackgroundImage = onPickBackgroundImage)
            }
        }
    }
}

@Composable
private fun CyberBottomNav(tab: Tab, onTab: (Tab) -> Unit) {
    val items = listOf(
        Triple(Tab.HOME, Icons.Default.Home, "Home"),
        Triple(Tab.TASKS, Icons.AutoMirrored.Filled.List, "Tasks"),
        Triple(Tab.FILES, Icons.Default.Star, "Files"),
        Triple(Tab.PROFILE, Icons.Default.Person, "Profile")
    )
    val active = if (tab == Tab.CHAT) Tab.HOME else tab
    NavigationBar(
        containerColor = Color(0xE6050F20),
        contentColor = Color.White,
        windowInsets = WindowInsets.navigationBars
    ) {
        items.forEach { (t, icon, label) ->
            NavigationBarItem(
                selected = active == t,
                onClick = { onTab(t) },
                icon = { Icon(icon, contentDescription = label) },
                label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = CyberColors.NeonCyan,
                    selectedTextColor = CyberColors.NeonCyan,
                    unselectedIconColor = CyberColors.MutedText,
                    unselectedTextColor = CyberColors.MutedText,
                    indicatorColor = Color(0x3300E5FF)
                )
            )
        }
    }
}

@Composable
private fun LiliBackBar(title: String, onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(CyberColors.NavyPanel)
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("back_home_btn")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Cyan)
        }
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun WelcomeScreen(onStart: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(R.drawable.img_pagli_logo),
            contentDescription = "Lily Logo",
            modifier = Modifier
                .size(160.dp)
                .clip(CircleShape)
                .border(2.dp, Cyan, CircleShape),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.height(22.dp))
        Text("LILY", style = MaterialTheme.typography.headlineLarge, color = Cyan)
        Spacer(Modifier.height(8.dp))
        Text(
            "Your Smart Bengali AI Companion\nMeta Auto • Video Maker • Voice Assistant",
            color = CyberColors.MutedText,
            textAlign = TextAlign.Center,
            fontSize = 14.sp
        )
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("welcome_start_btn"),
            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = CyberColors.DeepVoid)
        ) {
            Text("Get Started", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

@Composable
private fun NotificationsAndNewsDialog(store: AppConfigStore, onDismiss: () -> Unit) {
    val headlines = remember { LilyEngine.generateDailyBangladeshHotNews() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF081833),
        titleContentColor = CyberColors.NeonCyan,
        textContentColor = Color.White,
        title = { Text("Activity & Daily Updates", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Messenger: ${if (store.messengerConnected) "Connected (${store.messengerAccountName})" else "Not connected"}",
                    color = if (store.messengerConnected) CyberColors.NeonGreen else CyberColors.MutedText,
                    fontSize = 12.sp
                )
                Text(
                    "WhatsApp: ${if (store.whatsappConnected) "Connected (${store.whatsappDisplayPhone})" else "Not connected"}",
                    color = if (store.whatsappConnected) CyberColors.NeonGreen else CyberColors.MutedText,
                    fontSize = 12.sp
                )
                HorizontalDivider(color = CyberColors.NeonBorder)
                headlines.forEach { item ->
                    Surface(
                        color = CyberColors.CardSurface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CyberColors.NeonBorder)
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(item.slot, color = CyberColors.NeonAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(item.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(item.summary, color = CyberColors.MutedText, fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = CyberColors.NeonCyan) }
        }
    )
}

@Composable
fun ChatScreen(store: AppConfigStore? = null) {
    val ctx = LocalContext.current
    val messages = AppState.messages
    val busy by ChatBus.busy.collectAsState()
    var input by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val lastText = messages.lastOrNull()?.text

    LaunchedEffect(messages.size, lastText) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex)
    }

    Column(Modifier.fillMaxSize().imePadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (messages.isEmpty()) {
                item {
                    GlassCard {
                        Text("হ্যালো বস! আমি লিলি (Lily)। নিচে কিছু লিখে চ্যাট শুরু করুন।", color = CyberColors.MutedText, fontSize = 13.sp)
                    }
                }
            }
            items(messages) { m ->
                val mine = m.role == "user"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    Surface(
                        color = if (mine) Color(0xCC0A5F8A) else CardBg,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, if (mine) Cyan else Line),
                        modifier = Modifier.widthIn(max = 295.dp)
                    ) {
                        Text(m.text, color = Color.White, modifier = Modifier.padding(12.dp))
                    }
                }
            }
        }
        if (busy) Text("লিলি উত্তর দিচ্ছে...", Modifier.padding(4.dp), color = Cyan, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f).testTag("chat_input"),
                shape = RoundedCornerShape(24.dp),
                placeholder = { Text("কিছু লেখো...") }
            )
            IconButton(
                onClick = { sendTyped(ctx, scope, input, store); input = "" },
                enabled = !busy,
                modifier = Modifier.padding(start = 6.dp).size(48.dp).testTag("chat_send_btn")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Cyan)
            }
        }
    }
}

@Composable
private fun SettingRow(emoji: String, title: String, sub: String, onClick: () -> Unit) {
    GlassCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x3300E5FF)), contentAlignment = Alignment.Center) {
                Text(emoji, fontSize = 18.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium)
                if (sub.isNotEmpty()) Text(sub, color = Muted, fontSize = 12.sp)
            }
            Text("›", color = Muted, fontSize = 22.sp)
        }
    }
}

@Composable
private fun SwitchRow(emoji: String, title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x3300E5FF)), contentAlignment = Alignment.Center) {
                Text(emoji, fontSize = 18.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium)
                if (sub.isNotEmpty()) Text(sub, color = Muted, fontSize = 12.sp)
            }
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

@Composable
private fun SectionLabel(t: String) {
    Text(t, color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
}

@Composable
fun OptionRow(selected: Boolean, title: String, note: String = "", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onClick() }, verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Column {
            Text(title)
            if (note.isNotEmpty()) Text(note, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
fun SettingsScreen(
    store: AppConfigStore,
    goMoods: () -> Unit,
    goPanel: (String) -> Unit,
    goMetaAuto: () -> Unit,
    goVideoMaker: () -> Unit,
    goDualAgents: () -> Unit = {},
    onOpenUpdate: () -> Unit
) {
    val ctx = LocalContext.current
    var page by remember { mutableStateOf("") }

    // --- ১) ২টি মূল কোর API Key (Primary + Backup Failover) ---
    var core1Key by remember { mutableStateOf(store.corePrimaryApiKey.ifBlank { Prefs.apiKey(ctx) }) }
    var core1Provider by remember { mutableStateOf(store.corePrimaryProviderId) }
    var core1Model by remember { mutableStateOf(store.corePrimaryModel.ifBlank { Prefs.textModel(ctx) }) }
    var core1BaseUrl by remember { mutableStateOf(store.corePrimaryBaseUrl) }
    var core1Test by remember { mutableStateOf<KeyTestResult?>(null) }
    var core1Testing by remember { mutableStateOf(false) }

    var core2Key by remember { mutableStateOf(store.coreBackupApiKey) }
    var core2Provider by remember { mutableStateOf(store.coreBackupProviderId) }
    var core2Model by remember { mutableStateOf(store.coreBackupModel) }
    var core2BaseUrl by remember { mutableStateOf(store.coreBackupBaseUrl) }
    var core2Test by remember { mutableStateOf<KeyTestResult?>(null) }
    var core2Testing by remember { mutableStateOf(false) }

    // --- ২) সম্পূর্ণ আলাদা সেকশন: WhatsApp API Key ও Meta মডেল ---
    var waApiKey by remember { mutableStateOf(store.whatsappAccessToken) }
    var waWabaId by remember { mutableStateOf(store.whatsappBusinessAccountId) }
    var waPhoneId by remember { mutableStateOf(store.whatsappPhoneNumberId) }
    var waTest by remember { mutableStateOf<KeyTestResult?>(null) }
    var waTesting by remember { mutableStateOf(false) }

    var metaApiKey by remember { mutableStateOf(store.metaApiKey) }
    var fbPageId by remember { mutableStateOf(store.messengerPageId) }
    var metaGraphVer by remember { mutableStateOf(store.metaGraphVersion) }
    var metaAiModel by remember { mutableStateOf(store.metaAiModel) }
    var metaTest by remember { mutableStateOf<KeyTestResult?>(null) }
    var metaModelTest by remember { mutableStateOf<KeyTestResult?>(null) }
    var metaTesting by remember { mutableStateOf(false) }

    // --- ৩) অন্যান্য সংযুক্ত API Key (এক জায়গায়) ---
    var ytApiKey by remember { mutableStateOf(store.youtubeApiKey) }
    var ytTest by remember { mutableStateOf<KeyTestResult?>(null) }
    var ytTesting by remember { mutableStateOf(false) }

    var videoProvider by remember { mutableStateOf(store.videoApiProvider) }
    var videoApiKey by remember { mutableStateOf(store.videoApiKey) }
    var videoModel by remember { mutableStateOf(store.videoModel) }
    var videoEndpoint by remember { mutableStateOf(store.videoCustomEndpoint) }
    var videoTest by remember { mutableStateOf<KeyTestResult?>(null) }
    var videoTesting by remember { mutableStateOf(false) }

    var lily1Key by remember { mutableStateOf(store.lily1ApiKey) }
    var lily1Model by remember { mutableStateOf(store.lily1Model) }
    var lily1Test by remember { mutableStateOf<KeyTestResult?>(null) }
    var lily1Testing by remember { mutableStateOf(false) }

    var lily2Key by remember { mutableStateOf(store.lily2ApiKey) }
    var lily2Model by remember { mutableStateOf(store.lily2Model) }
    var lily2Test by remember { mutableStateOf<KeyTestResult?>(null) }
    var lily2Testing by remember { mutableStateOf(false) }

    var showKeysPlain by remember { mutableStateOf(false) }
    var saveBanner by remember { mutableStateOf("") }

    var liveId by remember { mutableStateOf(Prefs.liveModelChoice(ctx)) }
    var custom by remember { mutableStateOf(Prefs.customLive(ctx)) }
    var voice by remember { mutableStateOf(Prefs.voice(ctx)) }
    var name by remember { mutableStateOf(Prefs.userName(ctx)) }
    var gate by remember { mutableStateOf(Prefs.duplexGate(ctx)) }
    var auto by remember { mutableStateOf(Prefs.autoListen(ctx)) }
    var wakeOn by remember { mutableStateOf(Prefs.wakeWordOn(ctx)) }
    var advocateBrain by remember { mutableStateOf(Prefs.advocateBrainOn(ctx)) }
    var bubbleOn by remember { mutableStateOf(Prefs.bubbleOn(ctx)) }
    var ovl by remember { mutableStateOf(Bubble.canDraw(ctx)) }
    var accOn by remember { mutableStateOf(LilyAccessibilityService.inst != null) }
    LaunchedEffect(Unit) { while (true) { accOn = LilyAccessibilityService.inst != null; ovl = Bubble.canDraw(ctx); delay(1000) } }

    val scope = rememberCoroutineScope()
    val mood by AppState.mood.collectAsState()

    BackHandler(enabled = page.isNotEmpty()) { page = "" }

    fun syncAllApiSettingsNow() {
        UnifiedAiRouter.syncCoreKeys(
            ctx = ctx,
            primaryKey = core1Key,
            primaryProviderId = core1Provider,
            primaryModel = core1Model,
            primaryBaseUrl = core1BaseUrl,
            backupKey = core2Key,
            backupProviderId = core2Provider,
            backupModel = core2Model,
            backupBaseUrl = core2BaseUrl
        )
        // WhatsApp & Meta সম্পূর্ণ আলাদাভাবে সংরক্ষিত
        store.whatsappAccessToken = waApiKey
        store.whatsappBusinessAccountId = waWabaId
        store.whatsappPhoneNumberId = waPhoneId
        store.metaApiKey = metaApiKey
        store.messengerPageId = fbPageId
        store.metaGraphVersion = metaGraphVer
        store.metaAiModel = metaAiModel
        // অন্যান্য কী
        store.youtubeApiKey = ytApiKey
        store.videoApiProvider = videoProvider
        store.videoApiKey = videoApiKey
        store.videoModel = videoModel
        store.videoCustomEndpoint = videoEndpoint
        store.lily1ApiKey = lily1Key
        store.lily1Model = lily1Model
        store.lily2ApiKey = lily2Key
        store.lily2Model = lily2Model
    }

    fun save(goBack: Boolean = true) {
        syncAllApiSettingsNow()
        Prefs.put(ctx, "live_model", liveId)
        Prefs.put(ctx, "live_custom", custom.trim())
        Prefs.put(ctx, "voice", voice)
        Prefs.put(ctx, "user_name", name.trim())
        Assistant.stop()
        if (goBack) page = "" else saveBanner = "🔒 সব API Key নিরাপদে এনক্রিপ্টেড ভল্টে সেভ হয়েছে!"
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (page.isNotEmpty()) OutlinedButton(onClick = { page = "" }) { Text("‹ Back") }
        when (page) {
            "conn" -> {
                val mask = if (showKeysPlain) VisualTransformation.None else PasswordVisualTransformation()
                Text("সব API কন্ট্রোল (Unified Hub)", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Cyan)

                // Security status & global visibility toggle
                Surface(
                    color = Color(0xFF071B2E),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Cyan.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (SecureKeyVault.isHardwareBacked()) "🔒 KeyStore AES-256 সুরক্ষিত" else "🔒 AES এনক্রিপ্টেড ভল্ট চালু",
                                color = Color(0xFF4ADE80),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Text(
                                "কোর Key-র সাথে WhatsApp/Meta আলাদা রাখা হয়েছে",
                                color = Muted,
                                fontSize = 11.sp
                            )
                        }
                        TextButton(
                            onClick = { showKeysPlain = !showKeysPlain },
                            modifier = Modifier.testTag("toggle_key_visibility")
                        ) {
                            Text(if (showKeysPlain) "লুকান" else "সব দেখুন", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // =========================================================================
                // BOX 1: ২টি মূল API Key (Core Key 1 Primary + Core Key 2 Backup)
                // =========================================================================
                GlassCard {
                    Text(
                        "১) কোর সিস্টেম: ২টি মূল API Key (Primary + Backup)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = Cyan
                    )
                    Text(
                        "ভয়েস, চ্যাট, টুলস, ভিশন ও এজেন্ট সব কোর ফিচার এই ২টি Key দিয়ে চলবে। Key ১ কাজ না করলে Key ২ সাথে সাথে ব্যাকআপ দেবে।",
                        color = Muted,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                    )

                    // --- Core Key 1 (Primary) ---
                    Text("মূল Key ১ (Primary Core)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White)
                    OutlinedTextField(
                        value = core1Key,
                        onValueChange = { core1Key = it; core1Test = null },
                        label = { Text("Core Key 1 (Gemini / OpenRouter / Groq / Free)") },
                        placeholder = { Text(AiProvider.fromId(core1Provider).keyHint) },
                        visualTransformation = mask,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("main_ai_key_input")
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AiProvider.entries.forEach { p ->
                            FilterChip(
                                selected = core1Provider == p.id,
                                onClick = {
                                    core1Provider = p.id
                                    if (p != AiProvider.AUTO) core1Model = p.defaultModel
                                },
                                label = { Text(p.label, fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = core1Model,
                        onValueChange = { core1Model = it },
                        label = { Text("Core Key 1 Model (যেকোনো মডেল নাম লিখুন)") },
                        placeholder = { Text("gemini-3.5-flash-lite / gemini-3.8-flash / openrouter/auto") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                    if (core1Provider == AiProvider.CUSTOM.id) {
                        OutlinedTextField(
                            value = core1BaseUrl,
                            onValueChange = { core1BaseUrl = it },
                            label = { Text("Core 1 Custom Base URL") },
                            placeholder = { Text("https://api.example.com/v1") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            syncAllApiSettingsNow()
                            core1Testing = true
                            scope.launch {
                                val res = UnifiedAiRouter.testSingleAiKey(
                                    ctx = ctx,
                                    rawKey = core1Key,
                                    providerId = core1Provider,
                                    model = core1Model,
                                    customBaseUrl = core1BaseUrl,
                                    slotLabel = "Core Key 1 (Primary)"
                                )
                                if (res.ok && !res.workingModel.isNullOrBlank() && res.workingModel != core1Model) {
                                    core1Model = res.workingModel
                                    syncAllApiSettingsNow()
                                }
                                core1Test = res
                                core1Testing = false
                            }
                        },
                        enabled = !core1Testing,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("test_core1_btn")
                    ) {
                        Text(if (core1Testing) "⏳ Key ১ পরীক্ষা হচ্ছে..." else "🧪 Key ১ (Primary) টেস্ট করুন", fontSize = 12.sp)
                    }
                    core1Test?.let { res ->
                        Text(
                            res.summary,
                            color = if (res.ok) Color(0xFF4ADE80) else Color(0xFFF87171),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    HorizontalDivider(
                        color = Cyan.copy(alpha = 0.25f),
                        modifier = Modifier.padding(vertical = 12.dp)
                    )

                    // --- Core Key 2 (Backup) ---
                    Text("মূল Key ২ (Automatic Backup)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = CyberColors.NeonAmber)
                    OutlinedTextField(
                        value = core2Key,
                        onValueChange = { core2Key = it; core2Test = null },
                        label = { Text("Core Key 2 (Backup — OpenRouter / Gemini / Groq / Free)") },
                        placeholder = { Text(AiProvider.fromId(core2Provider).keyHint) },
                        visualTransformation = mask,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("backup_ai_key_input")
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AiProvider.entries.forEach { p ->
                            FilterChip(
                                selected = core2Provider == p.id,
                                onClick = {
                                    core2Provider = p.id
                                    if (p != AiProvider.AUTO) core2Model = p.defaultModel
                                },
                                label = { Text(p.label, fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = core2Model,
                        onValueChange = { core2Model = it },
                        label = { Text("Core Key 2 Backup Model (যেকোনো মডেল নাম লিখুন)") },
                        placeholder = { Text("openrouter/auto / llama-3.3-70b-versatile") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                    if (core2Provider == AiProvider.CUSTOM.id) {
                        OutlinedTextField(
                            value = core2BaseUrl,
                            onValueChange = { core2BaseUrl = it },
                            label = { Text("Core 2 Custom Base URL") },
                            placeholder = { Text("https://api.example.com/v1") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            syncAllApiSettingsNow()
                            core2Testing = true
                            scope.launch {
                                val res = UnifiedAiRouter.testSingleAiKey(
                                    ctx = ctx,
                                    rawKey = core2Key,
                                    providerId = core2Provider,
                                    model = core2Model,
                                    customBaseUrl = core2BaseUrl,
                                    slotLabel = "Core Key 2 (Backup)"
                                )
                                if (res.ok && !res.workingModel.isNullOrBlank() && res.workingModel != core2Model) {
                                    core2Model = res.workingModel
                                    syncAllApiSettingsNow()
                                }
                                core2Test = res
                                core2Testing = false
                            }
                        },
                        enabled = !core2Testing,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("test_core2_btn")
                    ) {
                        Text(if (core2Testing) "⏳ Key ২ পরীক্ষা হচ্ছে..." else "🧪 Key ২ (Backup) টেস্ট করুন", fontSize = 12.sp)
                    }
                    core2Test?.let { res ->
                        Text(
                            res.summary,
                            color = if (res.ok) Color(0xFF4ADE80) else Color(0xFFF87171),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("ফ্রি API Key নেওয়ার লিংক:", color = Muted, fontSize = 11.5.sp)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AiProvider.entries.filter { it.signupUrl.isNotBlank() }.forEach { p ->
                            OutlinedButton(onClick = {
                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.signupUrl))) }
                            }) {
                                Text("🔑 ${p.label}", fontSize = 11.sp)
                            }
                        }
                    }
                }

                // =========================================================================
                // BOX 2: সম্পূর্ণ আলাদা সেকশন — WhatsApp API Key ও Meta মডেল সেটিংস
                // =========================================================================
                Surface(
                    color = Color(0xFF061B24),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.5.dp, CyberColors.NeonGreen.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "২) আলাদা সেকশন: WhatsApp API Key ও Meta মডেল",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = CyberColors.NeonGreen
                        )
                        Text(
                            "এই সেকশনটি সম্পূর্ণ আলাদা — মূল ২টি কোর Key-র সাথে মিশবে না। শুধু WhatsApp Cloud API, Meta Page ও Meta মডেল এখান থেকে নিয়ন্ত্রিত হবে।",
                            color = Muted,
                            fontSize = 11.5.sp
                        )

                        // --- Sub-box A: WhatsApp API Key & WABA ---
                        Text("WhatsApp Business API", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 13.sp)
                        OutlinedTextField(
                            value = waApiKey,
                            onValueChange = { waApiKey = it; waTest = null },
                            label = { Text("WhatsApp API Key (Messages Token)") },
                            visualTransformation = mask,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("settings_wa_api_key_input")
                        )
                        OutlinedTextField(
                            value = waWabaId,
                            onValueChange = { waWabaId = it },
                            label = { Text("WABA ID (WhatsApp Business Account ID)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = waPhoneId,
                            onValueChange = { waPhoneId = it },
                            label = { Text("WhatsApp Phone Number ID (ঐচ্ছিক)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            onClick = {
                                syncAllApiSettingsNow()
                                waTesting = true
                                scope.launch {
                                    val tok = waApiKey.trim().ifBlank { metaApiKey.trim() }
                                    val res = MetaConnectManager.verifyWhatsAppConnection(waPhoneId, waWabaId, tok, metaGraphVer)
                                    if (res.success && res.resolvedId.isNotBlank()) {
                                        waPhoneId = res.resolvedId
                                        store.whatsappPhoneNumberId = res.resolvedId
                                    }
                                    store.whatsappConnected = res.success
                                    if (res.success) store.whatsappDisplayPhone = res.title
                                    waTest = KeyTestResult(res.success, "${if (res.success) "✅" else "❌"} ${res.title}: ${res.detail}")
                                    waTesting = false
                                }
                            },
                            enabled = !waTesting,
                            border = BorderStroke(1.dp, CyberColors.NeonGreen),
                            modifier = Modifier.fillMaxWidth().testTag("test_whatsapp_key_btn")
                        ) {
                            Text(
                                if (waTesting) "⏳ WhatsApp Key যাচাই হচ্ছে..." else "🧪 WhatsApp API Key টেস্ট করুন",
                                color = CyberColors.NeonGreen,
                                fontSize = 12.sp
                            )
                        }
                        waTest?.let { res ->
                            Text(
                                res.summary,
                                color = if (res.ok) Color(0xFF4ADE80) else Color(0xFFF87171),
                                fontSize = 12.sp
                            )
                        }

                        HorizontalDivider(color = CyberColors.NeonGreen.copy(alpha = 0.25f), modifier = Modifier.padding(vertical = 6.dp))

                        // --- Sub-box B: Meta API Key & Meta Model ---
                        Text("Meta API Key ও Meta মডেল সেটিংস", fontWeight = FontWeight.Bold, color = CyberColors.ElectricBlue, fontSize = 13.sp)
                        OutlinedTextField(
                            value = metaApiKey,
                            onValueChange = { metaApiKey = it; metaTest = null },
                            label = { Text("Meta API Key (Page / System Token)") },
                            visualTransformation = mask,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("settings_meta_api_key_input")
                        )
                        OutlinedTextField(
                            value = fbPageId,
                            onValueChange = { fbPageId = it },
                            label = { Text("Facebook Page ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = metaGraphVer,
                            onValueChange = { metaGraphVer = it },
                            label = { Text("Meta Graph API Version (যেমন v21.0)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = metaAiModel,
                            onValueChange = { metaAiModel = it; metaModelTest = null },
                            label = { Text("Meta Auto-Reply Model (যেমন meta-llama/llama-3.3-70b-instruct:free)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("settings_meta_model_input")
                        )
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            UnifiedAiRouter.metaModelPresets.forEach { preset ->
                                FilterChip(
                                    selected = metaAiModel.trim() == preset,
                                    onClick = { metaAiModel = preset },
                                    label = { Text(preset.substringAfterLast("/"), fontSize = 11.sp) }
                                )
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    syncAllApiSettingsNow()
                                    metaTesting = true
                                    scope.launch {
                                        val tok = metaApiKey.trim().ifBlank { store.messengerAccessToken }
                                        val res = MetaConnectManager.verifyMessengerConnection(fbPageId, tok, metaGraphVer)
                                        if (res.success && res.resolvedId.isNotBlank()) {
                                            fbPageId = res.resolvedId
                                            store.messengerPageId = res.resolvedId
                                        }
                                        store.messengerConnected = res.success
                                        if (res.success) store.messengerAccountName = res.title
                                        metaTest = KeyTestResult(res.success, "${if (res.success) "✅" else "❌"} ${res.title}: ${res.detail}")
                                        metaTesting = false
                                    }
                                },
                                enabled = !metaTesting,
                                border = BorderStroke(1.dp, CyberColors.ElectricBlue),
                                modifier = Modifier.weight(1f).testTag("test_meta_key_btn")
                            ) {
                                Text(if (metaTesting) "⏳ যাচাই..." else "🧪 Meta Key টেস্ট", fontSize = 11.5.sp, color = CyberColors.ElectricBlue)
                            }
                            OutlinedButton(
                                onClick = {
                                    syncAllApiSettingsNow()
                                    metaTesting = true
                                    scope.launch {
                                        val res = try {
                                            val r = withContext(Dispatchers.IO) {
                                                UnifiedAiRouter.chatWithTools(
                                                    ctx = ctx,
                                                    system = "Reply in one short Bengali line.",
                                                    history = listOf("user" to "Meta অটো-রিপ্লাই টেস্ট কেমন চলছে?"),
                                                    useTools = false,
                                                    overrideModel = metaAiModel.trim().ifBlank { null }
                                                )
                                            }
                                            KeyTestResult(true, "✅ Meta মডেল ($metaAiModel) সচল: ${r.take(70)}")
                                        } catch (e: Exception) {
                                            KeyTestResult(false, "❌ Meta মডেল ত্রুটি: ${e.message?.take(120)}")
                                        }
                                        metaModelTest = res
                                        metaTesting = false
                                    }
                                },
                                enabled = !metaTesting,
                                border = BorderStroke(1.dp, CyberColors.NeonCyan),
                                modifier = Modifier.weight(1f).testTag("test_meta_model_btn")
                            ) {
                                Text("🧪 Meta মডেল টেস্ট", fontSize = 11.5.sp, color = Cyan)
                            }
                        }
                        metaTest?.let { res ->
                            Text(res.summary, color = if (res.ok) Color(0xFF4ADE80) else Color(0xFFF87171), fontSize = 12.sp)
                        }
                        metaModelTest?.let { res ->
                            Text(res.summary, color = if (res.ok) Color(0xFF4ADE80) else Color(0xFFF87171), fontSize = 12.sp)
                        }
                    }
                }

                // =========================================================================
                // BOX 3: অন্যান্য সব API Key এক জায়গায় (Video, YouTube, Dual Agents + টেস্ট বাটন)
                // =========================================================================
                GlassCard {
                    Text(
                        "৩) অন্যান্য সংযুক্ত API Key (প্রতিটির টেস্ট বাটনসহ)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = CyberColors.NeonAmber
                    )

                    // YouTube Data API v3 Key
                    OutlinedTextField(
                        value = ytApiKey,
                        onValueChange = { ytApiKey = it; ytTest = null },
                        label = { Text("YouTube Data API Key (AIza...)") },
                        visualTransformation = mask,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                    OutlinedButton(
                        onClick = {
                            syncAllApiSettingsNow()
                            ytTesting = true
                            scope.launch {
                                ytTest = UnifiedAiRouter.testYouTubeApiKey(ytApiKey)
                                ytTesting = false
                            }
                        },
                        enabled = !ytTesting,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("test_youtube_key_btn")
                    ) {
                        Text(if (ytTesting) "⏳ YouTube Key যাচাই হচ্ছে..." else "🧪 YouTube API Key টেস্ট করুন", fontSize = 12.sp)
                    }
                    ytTest?.let { res ->
                        Text(res.summary, color = if (res.ok) Color(0xFF4ADE80) else Color(0xFFF87171), fontSize = 12.sp)
                    }

                    HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = 8.dp))

                    // Video AI Maker Key
                    Text("Video AI API Key", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, color = Color.White)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VideoGenerationManager.providers.forEach { vp ->
                            FilterChip(
                                selected = videoProvider == vp,
                                onClick = { videoProvider = vp },
                                label = { Text(vp, fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = videoApiKey,
                        onValueChange = { videoApiKey = it; videoTest = null },
                        label = { Text("Video Generator API Key ($videoProvider)") },
                        visualTransformation = mask,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                    OutlinedTextField(
                        value = videoModel,
                        onValueChange = { videoModel = it },
                        label = { Text("Video Model") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                    if (videoProvider.contains("Custom", true)) {
                        OutlinedTextField(
                            value = videoEndpoint,
                            onValueChange = { videoEndpoint = it },
                            label = { Text("Custom Video Endpoint URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            syncAllApiSettingsNow()
                            videoTesting = true
                            scope.launch {
                                videoTest = UnifiedAiRouter.testVideoApiKey(videoProvider, videoApiKey, videoModel, videoEndpoint)
                                videoTesting = false
                            }
                        },
                        enabled = !videoTesting,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("test_video_key_btn")
                    ) {
                        Text(if (videoTesting) "⏳ Video Key যাচাই হচ্ছে..." else "🧪 Video API Key টেস্ট করুন", fontSize = 12.sp)
                    }
                    videoTest?.let { res ->
                        Text(res.summary, color = if (res.ok) Color(0xFF4ADE80) else Color(0xFFF87171), fontSize = 12.sp)
                    }

                    HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = 8.dp))

                    // Dual Agent Keys (Lily-1 & Lily-2)
                    Text("Dual Agents (আলাদা এজেন্ট কী — ঐচ্ছিক)", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, color = Color.White)
                    OutlinedTextField(
                        value = lily1Key,
                        onValueChange = { lily1Key = it; lily1Test = null },
                        label = { Text("Lily-1 Agent API Key") },
                        visualTransformation = mask,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                    OutlinedButton(
                        onClick = {
                            syncAllApiSettingsNow()
                            lily1Testing = true
                            scope.launch {
                                lily1Test = UnifiedAiRouter.testSingleAiKey(
                                    ctx = ctx,
                                    rawKey = lily1Key,
                                    providerId = "auto",
                                    model = lily1Model,
                                    customBaseUrl = "",
                                    slotLabel = "Lily-1 Agent Key"
                                )
                                lily1Testing = false
                            }
                        },
                        enabled = !lily1Testing,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("test_lily1_key_btn")
                    ) {
                        Text(if (lily1Testing) "⏳ Lily-1 Key যাচাই হচ্ছে..." else "🧪 Lily-1 Key টেস্ট করুন", fontSize = 12.sp)
                    }
                    lily1Test?.let { res ->
                        Text(res.summary, color = if (res.ok) Color(0xFF4ADE80) else Color(0xFFF87171), fontSize = 12.sp)
                    }

                    OutlinedTextField(
                        value = lily2Key,
                        onValueChange = { lily2Key = it; lily2Test = null },
                        label = { Text("Lily-2 Agent API Key") },
                        visualTransformation = mask,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                    )
                    OutlinedButton(
                        onClick = {
                            syncAllApiSettingsNow()
                            lily2Testing = true
                            scope.launch {
                                lily2Test = UnifiedAiRouter.testSingleAiKey(
                                    ctx = ctx,
                                    rawKey = lily2Key,
                                    providerId = "auto",
                                    model = lily2Model,
                                    customBaseUrl = "",
                                    slotLabel = "Lily-2 Agent Key"
                                )
                                lily2Testing = false
                            }
                        },
                        enabled = !lily2Testing,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("test_lily2_key_btn")
                    ) {
                        Text(if (lily2Testing) "⏳ Lily-2 Key যাচাই হচ্ছে..." else "🧪 Lily-2 Key টেস্ট করুন", fontSize = 12.sp)
                    }
                    lily2Test?.let { res ->
                        Text(res.summary, color = if (res.ok) Color(0xFF4ADE80) else Color(0xFFF87171), fontSize = 12.sp)
                    }
                }

                if (saveBanner.isNotEmpty()) {
                    Text(saveBanner, color = Color(0xFF4ADE80), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { save(goBack = false) },
                        modifier = Modifier.weight(1f).testTag("save_stay_connections_btn")
                    ) {
                        Text("🔒 নিরাপদে Save", fontSize = 12.sp)
                    }
                    Button(
                        onClick = { save(goBack = true) },
                        modifier = Modifier.weight(1f).testTag("save_all_connections_btn")
                    ) {
                        Text("Save & Done", fontSize = 12.sp)
                    }
                }
            }
            "voice" -> {
                Text("Voice & language", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                GlassCard {
                    Text("🎙 Voice model", fontWeight = FontWeight.Bold)
                    for (m in LiliLiveModels.ALL) OptionRow(liveId == m.id, m.label, m.note) { liveId = m.id }
                    OutlinedTextField(
                        value = custom, onValueChange = { custom = it },
                        label = { Text("Custom Live model (ঐচ্ছিক)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                }
                GlassCard {
                    Text("🗣 Gemini voice", fontWeight = FontWeight.Bold)
                    for (v in LiliVoice.ALL) OptionRow(voice == v, LiliVoice.label(v)) { voice = v }
                }
                Button(onClick = { save() }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
            }
            "phone" -> {
                Text("Phone control", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                GlassCard {
                    Text(if (accOn) "✅ চালু আছে: লিলি স্ক্রিন দেখতে, ট্যাপ করতে ও লিখতে পারবে" else "❌ বন্ধ আছে", fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Accessibility সেটিং খোলো") }
                }
            }
            "bubble" -> {
                Text("Floating bubble", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                GlassCard {
                    Text(if (ovl) "✅ অনুমতি দেওয়া আছে" else "❌ অনুমতি নেই", fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = {
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)))
                    }, modifier = Modifier.fillMaxWidth()) { Text("অনুমতি দাও") }
                }
                SwitchRow("🫧", "Show floating bubble", "", bubbleOn) { bubbleOn = it; Prefs.put(ctx, "bubble", if (it) "1" else "0"); Bubble.sync(ctx) }
            }
            "name" -> {
                Text("Your name", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                GlassCard {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it }, label = { Text("লিলি তোমাকে যে নামে ডাকবে") },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                }
                Button(onClick = { save() }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
            }
            else -> {
                Text("Profile & Settings", style = MaterialTheme.typography.headlineMedium, color = Cyan)
                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Image(
                            painter = painterResource(R.drawable.img_pagli_avatar),
                            contentDescription = "Lily Avatar",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(54.dp).clip(CircleShape).border(1.5.dp, Cyan, CircleShape)
                        )
                        Column {
                            Text("Lily • Boss Edition", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("Version 2.5 · Developer: Mizan (বস)", color = Muted, fontSize = 12.sp)
                        }
                    }
                }
                SectionLabel("UNIFIED API CONTROL & SEPARATE META")
                SettingRow("🔑", "সব API কন্ট্রোল (Core + WhatsApp/Meta)", UnifiedAiRouter.summaryLabel(ctx)) { page = "conn" }
                SettingRow("🤖", "Dual Agents (Lily 1 & Lily 2)", if (store.lily1ApiKey.isNotBlank() || store.lily2ApiKey.isNotBlank()) "Dual Agents · Ready" else "আলাদা এজেন্ট Key সেট করুন") { goDualAgents() }
                SettingRow("💬", "Meta Messenger & WhatsApp Console", if (store.whatsappAccessToken.isNotBlank() || store.metaApiKey.isNotBlank()) "WhatsApp/Meta · Ready" else "WABA ID + Page ID + Auto-Reply") { goMetaAuto() }
                SettingRow("🎬", "AI Video Maker Studio", if (store.videoApiKey.isNotBlank()) "Video API · Ready" else "Veo / Luma / Runway / Custom Key") { goVideoMaker() }
                SectionLabel("VOICE & PERSONALITY")
                SettingRow("🗣", "Voice & language", "$voice · ${LiliLiveModels.rules(Prefs.liveModel(ctx)).label}") { page = "voice" }
                SettingRow("🎭", "Personality", Moods.find(mood).label) { goMoods() }
                SwitchRow("⚖️", "অ্যাডভোকেট / উকিল ব্রেন", "কোনো বিজনেস বা প্ল্যান বললে সাথে সাথে হ্যাঁ না বলে ঝুঁকি ও পাল্টা প্রশ্ন করবে", advocateBrain) {
                    advocateBrain = it
                    Prefs.put(ctx, "advocate_brain", if (it) "1" else "0")
                }
                SectionLabel("LISTENING")
                SwitchRow("📣", "\"লিলি\" বললেই উত্তর দেবে", "লিলি বলে ডাকলেই সাথে সাথে জেগে ফাস্ট উত্তর দেবে", wakeOn) {
                    wakeOn = it
                    Prefs.put(ctx, "wake_on", if (it) "1" else "0")
                    if (it && AppState.mode.value == Mode.IDLE) LiliWake.start(ctx)
                    else if (!it) LiliWake.stop()
                }
                SwitchRow("🎧", "Listen when the app opens", "অ্যাপ খুললেই শোনা শুরু করবে", auto) { auto = it; Prefs.put(ctx, "auto_listen", if (it) "1" else "0") }
                SwitchRow("🔇", "Mute mic while speaking", "স্পিকারে ইকো আটকায়", gate) { gate = it; Prefs.put(ctx, "gate", if (it) "1" else "0") }
                SectionLabel("APP SETTINGS")
                SettingRow("📱", "Phone control", if (accOn) "Accessibility চালু ✅" else "Accessibility বন্ধ ❌") { page = "phone" }
                SettingRow("🫧", "Floating bubble", if (!ovl) "অনুমতি দাও ❌" else if (bubbleOn) "চালু ✅" else "বন্ধ") { page = "bubble" }
                SettingRow("👤", "Your name", name) { page = "name" }
                SettingRow("⬆️", "আপডেট চেক ও ইনস্টল", "নতুন ভার্সন ডাউনলোড ও লিংক সেট") { onOpenUpdate() }
                SettingRow("✨", "লিলি সেলফ-আপডেট ও কোড স্টুডিও", "ভয়েস/কোড দিয়ে নতুন ফিচার বা নিয়ম আপডেট করুন") { AppState.openPanel.value = "self_upgrade" }
                SettingRow("📝", "Notes", "নোট প্যাড") { goPanel("notes") }
                Spacer(Modifier.height(24.dp))
            }
        }
        if (page.isNotEmpty()) Spacer(Modifier.height(24.dp))
    }
}
