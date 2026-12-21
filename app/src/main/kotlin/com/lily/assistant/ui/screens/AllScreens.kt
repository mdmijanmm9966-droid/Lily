package com.lily.assistant.ui.screens

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.ContactsContract
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.lily.assistant.AppState
import com.lily.assistant.LilyHubBrowser
import com.lily.assistant.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun DualLilyAgentsScreen(
    store: AppConfigStore,
    onOpenBrowser: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bossCommand by remember { mutableStateOf("") }
    var lily1Log by remember { mutableStateOf("লিলি-১ (ব্রাউজিং, এপিকে ডাউনলোড ও কন্টাক্ট এজেন্ট): বসের নির্দেশের অপেক্ষায় আছি।") }
    var lily2Log by remember { mutableStateOf("লিলি-২ (অটোমেশন, নিউজ, ভয়েস ল্যাব ও নোট এজেন্ট): বসের নির্দেশের অপেক্ষায় আছি।") }
    var isBusy by remember { mutableStateOf(false) }

    // ডাবল এজেন্টের জন্য আলাদা আলাদা API Key ও মডেল
    var lily1Key by remember { mutableStateOf(store.lily1ApiKey) }
    var lily1Model by remember { mutableStateOf(store.lily1Model) }
    var showLily1Key by remember { mutableStateOf(false) }

    var lily2Key by remember { mutableStateOf(store.lily2ApiKey) }
    var lily2Model by remember { mutableStateOf(store.lily2Model) }
    var showLily2Key by remember { mutableStateOf(false) }

    var showKeyPanel by remember { mutableStateOf(true) }
    var keySavedMsg by remember { mutableStateOf("") }

    fun resolveKeys(separateKey: String): Pair<String, String> {
        val k = separateKey.trim()
        if (k.isNotBlank()) {
            return if (k.startsWith("AIza")) k to "" else "" to k
        }
        val gFallback = com.lily.assistant.data.UnifiedAiRouter.resolveGeminiLiveKey(context)
        val altFallback = listOf(store.corePrimaryApiKey, store.coreBackupApiKey, store.openRouterApiKey)
            .firstOrNull { it.isNotBlank() && !it.startsWith("AIza") }
            .orEmpty()
        return gFallback to altFallback
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "দুই লিলি এজেন্ট — আলাদা API Key",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF00E5FF)
            )
            OutlinedButton(
                onClick = { showKeyPanel = !showKeyPanel },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(if (showKeyPanel) "Key লুকান" else "API Key সেট", fontSize = 11.sp)
            }
        }

        if (showKeyPanel) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0B1F47)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "ডাবল এজেন্টের আলাদা API Key (Gemini বা OpenRouter Key দিন; খালি রাখলে মূল Key নেবে)",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.5.sp
                    )

                    Text("১. লিলি-১ (Browser & APK এজেন্ট) আলাদা Key:", color = Color(0xFF00E5FF), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    OutlinedTextField(
                        value = lily1Key,
                        onValueChange = { lily1Key = it },
                        label = { Text("Lily-1 API Key (AIza... বা sk-or-...)") },
                        singleLine = true,
                        visualTransformation = if (showLily1Key) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showLily1Key = !showLily1Key }) {
                                Icon(Icons.Default.Lock, contentDescription = "Toggle Lily-1 Key")
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("dual_lily1_key_input")
                    )
                    OutlinedTextField(
                        value = lily1Model,
                        onValueChange = { lily1Model = it },
                        label = { Text("Lily-1 Model (যেমন: openrouter/auto বা gemini-2.0-flash)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("dual_lily1_model_input")
                    )

                    HorizontalDivider(color = Color(0xFF1E3A8A))

                    Text("২. লিলি-২ (Automation & Voice এজেন্ট) আলাদা Key:", color = Color(0xFFFBBF24), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    OutlinedTextField(
                        value = lily2Key,
                        onValueChange = { lily2Key = it },
                        label = { Text("Lily-2 API Key (AIza... বা sk-or-...)") },
                        singleLine = true,
                        visualTransformation = if (showLily2Key) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showLily2Key = !showLily2Key }) {
                                Icon(Icons.Default.Lock, contentDescription = "Toggle Lily-2 Key")
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("dual_lily2_key_input")
                    )
                    OutlinedTextField(
                        value = lily2Model,
                        onValueChange = { lily2Model = it },
                        label = { Text("Lily-2 Model (যেমন: openrouter/auto বা gemini-2.0-flash)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("dual_lily2_model_input")
                    )

                    Button(
                        onClick = {
                            store.lily1ApiKey = lily1Key
                            store.lily1Model = lily1Model.ifBlank { "openrouter/auto" }
                            store.lily2ApiKey = lily2Key
                            store.lily2Model = lily2Model.ifBlank { "openrouter/auto" }
                            keySavedMsg = "✅ লিলি-১ এবং লিলি-২ এর আলাদা API Key ও মডেল সেভ হয়েছে!"
                        },
                        modifier = Modifier.fillMaxWidth().testTag("save_dual_agent_keys_btn")
                    ) {
                        Text("ডাবল এজেন্ট API Key সেভ করুন")
                    }
                    if (keySavedMsg.isNotBlank()) {
                        Text(keySavedMsg, color = Color(0xFF4ADE80), fontSize = 12.sp)
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF132E6B).copy(alpha = 0.92f)),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val k1Badge = if (lily1Key.isNotBlank()) "Own Key Active ✅" else "Main Key Fallback"
                Text("লিলি-১ (Web Browser, APK Vault & Contacts) • $k1Badge", fontWeight = FontWeight.Bold, color = Color(0xFF00E5FF), fontSize = 13.sp)
                Text(lily1Log, fontSize = 13.sp, color = Color.White)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF132E6B).copy(alpha = 0.92f)),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val k2Badge = if (lily2Key.isNotBlank()) "Own Key Active ✅" else "Main Key Fallback"
                Text("লিলি-২ (Messenger/WhatsApp Auto, News & Voice) • $k2Badge", fontWeight = FontWeight.Bold, color = Color(0xFFFBBF24), fontSize = 13.sp)
                Text(lily2Log, fontSize = 13.sp, color = Color.White)
            }
        }

        OutlinedTextField(
            value = bossCommand,
            onValueChange = { bossCommand = it },
            label = { Text("বস, কী কাজ করাতে চান?") },
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    if (bossCommand.isBlank()) return@Button
                    store.lily1ApiKey = lily1Key
                    store.lily1Model = lily1Model.ifBlank { "openrouter/auto" }
                    store.lily2ApiKey = lily2Key
                    store.lily2Model = lily2Model.ifBlank { "openrouter/auto" }
                    val cmd = bossCommand
                    bossCommand = ""
                    isBusy = true
                    scope.launch {
                        val (g1, or1) = resolveKeys(lily1Key)
                        val m1 = lily1Model.ifBlank { store.selectedModel }
                        val r1 = LilyEngine.askAi(
                            context = context,
                            prompt = "[Agent Lily-1 Browser/APK/Contacts Task] $cmd",
                            geminiApiKey = g1,
                            openRouterApiKey = or1,
                            model = m1,
                            slangEnabled = store.banglaSlangModeEnabled
                        )

                        val (g2, or2) = resolveKeys(lily2Key)
                        val m2 = lily2Model.ifBlank { store.selectedModel }
                        val r2 = LilyEngine.askAi(
                            context = context,
                            prompt = "[Agent Lily-2 Automation/News/Voice Task] $cmd",
                            geminiApiKey = g2,
                            openRouterApiKey = or2,
                            model = m2,
                            slangEnabled = store.banglaSlangModeEnabled
                        )
                        lily1Log = r1
                        lily2Log = r2
                        isBusy = false
                    }
                },
                enabled = !isBusy,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (isBusy) "কাজ চলছে..." else "দুই লিলিকে পাঠান")
            }

            OutlinedButton(
                onClick = { onOpenBrowser("https://www.apkmirror.com") },
                modifier = Modifier.weight(1f)
            ) {
                Text("ব্রাউজার খুলুন")
            }
        }
    }
}

@Composable
fun BrowserAndApkVaultScreen(
    store: AppConfigStore,
    initialUrl: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pendingExternalUrl by AppState.pendingBrowserUrl.collectAsState()
    val refreshTick by AppState.downloadRefreshTick.collectAsState()

    var urlInput by remember { mutableStateOf(initialUrl) }
    var activeUrl by remember { mutableStateOf(LilyHubBrowser.normalizeUrl(initialUrl)) }
    var loadTrigger by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf("যেকোনো ওয়েবসাইট (DoH আনব্লকড) ব্রাউজ করুন বা যা চান ডাউনলোড করুন।") }
    var progress by remember { mutableIntStateOf(100) }
    var desktopMode by remember { mutableStateOf(false) }
    var dohBypassMode by remember { mutableStateOf(false) }
    var showDownloadsTab by remember { mutableStateOf(false) }
    var downloadedFiles by remember { mutableStateOf(store.getDownloadedApks()) }
    var grabbedLinks by remember { mutableStateOf<List<LilyHubBrowser.ExtractedLink>>(emptyList()) }
    var showLinksDialog by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(refreshTick) {
        downloadedFiles = store.getDownloadedApks()
    }

    LaunchedEffect(pendingExternalUrl) {
        if (pendingExternalUrl.isNotBlank()) {
            val target = LilyHubBrowser.normalizeUrl(pendingExternalUrl)
            urlInput = target
            activeUrl = target
            store.lastBrowserUrl = target
            showDownloadsTab = false
            loadTrigger += 1
            AppState.pendingBrowserUrl.value = ""
        }
    }

    fun startUniversalDownload(targetInput: String, suggestedName: String? = null) {
        scope.launch {
            val trimmed = targetInput.trim()
            val looksLikeUrlOrDomain = trimmed.startsWith("http://", true) ||
                trimmed.startsWith("https://", true) ||
                (!trimmed.contains(" ") && trimmed.contains("."))
            statusText = if (looksLikeUrlOrDomain) {
                "⬇️ ডাউনলোড হচ্ছে: ${suggestedName ?: trimmed}..."
            } else {
                "🔍 খুঁজে ডাউনলোড করা হচ্ছে: $trimmed..."
            }
            val outcome = if (looksLikeUrlOrDomain) {
                LilyHubBrowser.downloadFile(context, trimmed, suggestedName)
            } else {
                LilyHubBrowser.searchAndDownload(context, trimmed)
            }
            downloadedFiles = store.getDownloadedApks()
            statusText = outcome.message
            if (outcome.extractedLinks.isNotEmpty()) {
                grabbedLinks = outcome.extractedLinks
                showLinksDialog = true
            }
        }
    }

    fun loadViaDohIntoWebView(url: String, wv: WebView?) {
        if (wv == null) return
        scope.launch {
            statusText = "🔓 DoH (1.1.1.1) দিয়ে সাইট লোড হচ্ছে: $url"
            val page = LilyHubBrowser.fetchRawHtml(url, desktop = desktopMode)
            if (page.ok && page.html.isNotBlank()) {
                wv.loadDataWithBaseURL(page.finalUrl, page.html, page.mimeType, "UTF-8", page.finalUrl)
                urlInput = page.finalUrl
                statusText = "✅ DoH দিয়ে লোড হয়েছে: ${page.finalUrl}"
            } else {
                statusText = "⚠ DoH লোড ব্যর্থ: ${page.error}"
            }
        }
    }

    fun navigateTo(raw: String) {
        val target = LilyHubBrowser.normalizeUrl(raw)
        urlInput = target
        activeUrl = target
        store.lastBrowserUrl = target
        showDownloadsTab = false
        if (dohBypassMode) {
            loadViaDohIntoWebView(target, webViewRef)
        } else {
            loadTrigger += 1
        }
    }

    fun openDownloadedItem(item: DownloadedApkItem) {
        try {
            val mime = LilyHubBrowser.guessMimeFromName(item.fileName)
            val uri = if (item.savedPath.startsWith("content://")) {
                Uri.parse(item.savedPath)
            } else {
                val f = File(item.savedPath)
                if (f.exists()) FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                else null
            }
            if (uri == null) {
                statusText = "⚠ ফাইলটি ফোনের Downloads/LilyDownloads ফোল্ডারে দেখুন।"
                return
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "ফাইল খুলুন: ${item.fileName}"))
        } catch (e: Exception) {
            statusText = "⚠ খুলতে সমস্যা হয়েছে: ${e.localizedMessage}"
        }
    }

    fun shareDownloadedItem(item: DownloadedApkItem) {
        try {
            val mime = LilyHubBrowser.guessMimeFromName(item.fileName)
            val uri = if (item.savedPath.startsWith("content://")) {
                Uri.parse(item.savedPath)
            } else {
                val f = File(item.savedPath)
                if (f.exists()) FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                else null
            }
            if (uri == null) return
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "শেয়ার করুন: ${item.fileName}"))
        } catch (_: Exception) {}
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 1. Address / Search & Download bar
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                singleLine = true,
                placeholder = { Text("যেকোনো ওয়েবসাইট বা কী ডাউনলোড করবেন...", fontSize = 12.sp) },
                modifier = Modifier.weight(1f).testTag("browser_url_input")
            )
            Button(
                onClick = { navigateTo(urlInput) },
                modifier = Modifier.height(50.dp).testTag("browser_go_btn")
            ) {
                Text("Go", fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = { startUniversalDownload(urlInput) },
                modifier = Modifier.height(50.dp).testTag("browser_download_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981), contentColor = Color(0xFF04121F))
            ) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Download", modifier = Modifier.size(18.dp))
                Text("DL", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }

        // 2. Browser Control Strip & Mode Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { webViewRef?.goBack() }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color(0xFF00E5FF))
            }
            IconButton(onClick = { webViewRef?.goForward() }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Forward", tint = Color(0xFF00E5FF))
            }
            IconButton(onClick = {
                if (dohBypassMode) loadViaDohIntoWebView(urlInput, webViewRef) else webViewRef?.reload()
            }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Refresh, contentDescription = "Reload", tint = Color(0xFF00E5FF))
            }
            FilterChip(
                selected = dohBypassMode,
                onClick = {
                    dohBypassMode = !dohBypassMode
                    if (dohBypassMode) loadViaDohIntoWebView(urlInput, webViewRef)
                },
                label = { Text("DoH Unblock", fontSize = 11.sp) }
            )
            FilterChip(
                selected = desktopMode,
                onClick = {
                    desktopMode = !desktopMode
                    webViewRef?.settings?.userAgentString =
                        if (desktopMode) LilyHubBrowser.DESKTOP_CHROME_UA else LilyHubBrowser.MOBILE_CHROME_UA
                    webViewRef?.reload()
                },
                label = { Text("Desktop", fontSize = 11.sp) }
            )
            OutlinedButton(
                onClick = {
                    val wv = webViewRef
                    if (wv != null && !showDownloadsTab) {
                        wv.evaluateJavascript("(function(){return document.documentElement ? document.documentElement.outerHTML : ''})()") { raw ->
                            val unescaped = (raw ?: "").trim().removeSurrounding("\"")
                                .replace("\\u003C", "<").replace("\\u003E", ">")
                                .replace("\\\"", "\"").replace("\\n", "\n").replace("\\\\", "\\")
                            scope.launch {
                                val current = wv.url ?: activeUrl
                                val fromDom = LilyHubBrowser.extractDownloadLinks(unescaped, current)
                                val links = if (fromDom.isNotEmpty()) fromDom else {
                                    val fetched = LilyHubBrowser.fetchRawHtml(current, desktopMode)
                                    LilyHubBrowser.extractDownloadLinks(fetched.html, fetched.finalUrl)
                                }
                                grabbedLinks = links
                                showLinksDialog = true
                            }
                        }
                    } else {
                        scope.launch {
                            val fetched = LilyHubBrowser.fetchRawHtml(urlInput, desktopMode)
                            grabbedLinks = LilyHubBrowser.extractDownloadLinks(fetched.html, fetched.finalUrl)
                            showLinksDialog = true
                        }
                    }
                },
                border = BorderStroke(1.dp, Color(0xFF00E5FF)),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("🔗 Grab Links", fontSize = 11.sp, color = Color(0xFF00E5FF))
            }
            FilterChip(
                selected = showDownloadsTab,
                onClick = { showDownloadsTab = !showDownloadsTab },
                label = { Text("⬇️ Files (${downloadedFiles.size})", fontSize = 11.sp) }
            )
        }

        if (progress in 1..99 && !showDownloadsTab) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = Color(0xFF00E5FF)
            )
        }

        Text(
            statusText,
            fontSize = 11.5.sp,
            color = Color(0xFF00E5FF),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        if (showDownloadsTab) {
            Text(
                "ডাউনলোড ভল্ট (ফোনের Download/LilyDownloads ফোল্ডারে সেভ হয়):",
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFBBF24),
                fontSize = 13.sp
            )
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (downloadedFiles.isEmpty()) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF132E6B))) {
                            Text(
                                "এখনো কোনো ফাইল ডাউনলোড হয়নি। উপরের বক্সে লিংক বা ফাইলের নাম লিখে DL চাপুন অথবা ভয়েসে বলুন!",
                                color = Color(0xFFCBD5E1),
                                fontSize = 13.sp,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }
                items(downloadedFiles) { fileItem ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF132E6B))) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(fileItem.fileName, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 14.sp)
                            Text(
                                "সেভ: ${fileItem.savedPath}",
                                fontSize = 11.sp,
                                color = Color(0xFF94A3B8),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { openDownloadedItem(fileItem) },
                                    modifier = Modifier.weight(1f),
                                    border = BorderStroke(1.dp, Color(0xFF10B981))
                                ) {
                                    Text(
                                        if (fileItem.fileName.endsWith(".apk", true)) "Install / Open" else "Open",
                                        color = Color(0xFF10B981),
                                        fontSize = 12.sp
                                    )
                                }
                                OutlinedButton(
                                    onClick = { shareDownloadedItem(fileItem) },
                                    modifier = Modifier.weight(1f),
                                    border = BorderStroke(1.dp, Color(0xFF00E5FF))
                                ) {
                                    Text("Share", color = Color(0xFF00E5FF), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            allowFileAccess = true
                            allowContentAccess = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            builtInZoomControls = true
                            displayZoomControls = false
                            javaScriptCanOpenWindowsAutomatically = true
                            mediaPlaybackRequiresUserGesture = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = false
                            userAgentString = if (desktopMode) LilyHubBrowser.DESKTOP_CHROME_UA else LilyHubBrowser.MOBILE_CHROME_UA
                        }
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val u = request?.url?.toString().orEmpty()
                                if (u.startsWith("http://", true) || u.startsWith("https://", true)) {
                                    urlInput = u
                                    store.lastBrowserUrl = u
                                    return false
                                }
                                return try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    true
                                } catch (_: Exception) {
                                    true
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank() && url.startsWith("http", true)) {
                                    urlInput = url
                                    store.lastBrowserUrl = url
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    val failingUrl = request.url?.toString().orEmpty()
                                    if (failingUrl.startsWith("http", true)) {
                                        loadViaDohIntoWebView(failingUrl, view)
                                    }
                                }
                            }
                        }
                        setDownloadListener(DownloadListener { dlUrl, _, contentDisposition, mimeType, _ ->
                            val fileName = URLUtil.guessFileName(dlUrl, contentDisposition, mimeType)
                            startUniversalDownload(dlUrl, fileName)
                        })
                        webViewRef = this
                        loadUrl(activeUrl)
                    }
                },
                update = { webView ->
                    webViewRef = webView
                    val expectedTag = "$activeUrl#$loadTrigger"
                    if (!dohBypassMode && webView.tag != expectedTag) {
                        webView.tag = expectedTag
                        if (webView.url != activeUrl) webView.loadUrl(activeUrl)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    }

    if (showLinksDialog) {
        AlertDialog(
            onDismissRequest = { showLinksDialog = false },
            containerColor = Color(0xFF081833),
            titleContentColor = Color(0xFF00E5FF),
            textContentColor = Color.White,
            title = { Text("🔗 পেজের ডাউনলোড লিংকসমূহ", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (grabbedLinks.isEmpty()) {
                        Text(
                            "এই পেজে কোনো ডাউনলোড লিংক পাওয়া যায়নি। পেজের ভেতরে ডাউনলোড বাটনে সরাসরি ট্যাপ করলেও অটো-ডাউনলোড হবে।",
                            color = Color(0xFFCBD5E1),
                            fontSize = 12.5.sp
                        )
                    } else {
                        grabbedLinks.forEach { link ->
                            Surface(
                                color = Color(0xFF132E6B),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(link.label, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(link.url, color = Color(0xFF94A3B8), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Button(
                                        onClick = {
                                            showLinksDialog = false
                                            startUniversalDownload(link.url)
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("DL", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLinksDialog = false }) { Text("বন্ধ করুন", color = Color(0xFF00E5FF)) }
            }
        )
    }
}

@Composable
fun ContactsVaultScreen(store: AppConfigStore) {
    val context = LocalContext.current
    var contacts by remember { mutableStateOf(store.getContacts()) }
    var infoText by remember { mutableStateOf("ফোনের সব কন্টাক্ট এক ক্লিকে বা কমান্ডে কপি করে লিলির মাথায় সেভ করুন।") }

    fun copyAllPhoneContacts() {
        val resolver: ContentResolver = context.contentResolver
        val cursor = resolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            null,
            null,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
        )
        val collected = mutableListOf<SavedContact>()
        cursor?.use {
            val idIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val nameIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (it.moveToNext()) {
                val id = if (idIdx >= 0) it.getString(idIdx) ?: "" else ""
                val name = if (nameIdx >= 0) it.getString(nameIdx) ?: "নাম নেই" else "নাম নেই"
                val phone = if (numIdx >= 0) it.getString(numIdx) ?: "" else ""
                if (phone.isNotBlank()) {
                    collected.add(SavedContact(id = "$id-$phone", name = name, phone = phone))
                }
            }
        }
        store.saveContacts(collected)
        contacts = collected
        infoText = "বস, মোট ${collected.size}টি কন্টাক্ট নাম্বার লিলির মাথায় কপি ও সেভ করা হয়েছে!"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("কন্টাক্ট ভল্ট (সব কন্টাক্ট কপি ও সংরক্ষণ)", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF00E5FF))
        Text(infoText, fontSize = 13.sp, color = Color(0xFF00E5FF))
        Button(onClick = { copyAllPhoneContacts() }, modifier = Modifier.fillMaxWidth()) {
            Text("সব কন্টাক্ট নাম্বার কপি করো")
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(contacts) { c ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF132E6B))) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(c.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(c.phone, color = Color(0xFFFBBF24))
                    }
                }
            }
        }
    }
}

@Composable
fun BossVoiceAndStudioScreen(store: AppConfigStore) {
    val context = LocalContext.current
    var selectedSubTab by remember { mutableStateOf(0) }
    var bossLock by remember { mutableStateOf(store.bossVoiceLocked) }
    var voiceSamples by remember { mutableStateOf(store.getVoiceSamples()) }
    var isRecording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var currentRecordFile by remember { mutableStateOf<File?>(null) }
    var statusMsg by remember { mutableStateOf("বস ভয়েস সেভ মোড সক্রিয়: বসের ভয়েস ছাড়া অন্য কারো কথা লিলি শুনবে না।") }

    var videoProjectTitle by remember { mutableStateOf("Boss Promo Cut #1") }
    var photoEffectLabel by remember { mutableStateOf("Cinematic Studio Grade") }
    var importedVoiceTarget by remember { mutableStateOf("ভিডিও / অডিও ট্র্যাক #1") }

    fun startVoiceCapture(asBossMaster: Boolean) {
        try {
            val dir = File(context.filesDir, "boss_voices")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
            currentRecordFile = file
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setOutputFile(file.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            isRecording = true
            statusMsg = if (asBossMaster) {
                "বসের মাস্টার ভয়েস রেকর্ড হচ্ছে... শেষ হলে Stop চাপুন।"
            } else {
                "ভয়েস ল্যাবে নতুন ভয়েস রেকর্ড হচ্ছে..."
            }
        } catch (e: Exception) {
            statusMsg = "মাইক্রোফোন রেকর্ড ত্রুটি: ${e.localizedMessage}"
        }
    }

    fun stopVoiceCapture(asBossMaster: Boolean) {
        try {
            recorder?.apply {
                stop()
                release()
            }
            recorder = null
            isRecording = false
            val f = currentRecordFile
            if (f != null && f.exists()) {
                if (asBossMaster) {
                    store.bossVoiceLocked = true
                    store.bossVoiceSignature = "BOSS_VOICE_${f.name}"
                    bossLock = true
                }
                val list = voiceSamples.toMutableList()
                list.add(
                    0,
                    VoiceSample(
                        id = "${System.currentTimeMillis()}",
                        label = if (asBossMaster) "বসের মাস্টার ভয়েস" else "ভয়েস ল্যাব স্যাম্পল #${list.size + 1}",
                        filePath = f.absolutePath,
                        isBossMasterVoice = asBossMaster
                    )
                )
                store.saveVoiceSamples(list)
                voiceSamples = list
                statusMsg = "ভয়েস সফলভাবে সেভ হয়েছে: ${f.name}"
            }
        } catch (e: Exception) {
            statusMsg = "সেভ করতে সমস্যা: ${e.localizedMessage}"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("বস ভয়েস লক ও মিডিয়া/ভয়েস ল্যাব স্টুডিও", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF00E5FF))

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            listOf("বস ভয়েস লক", "ভিডিও এডিটিং", "ফটো এডিটিং", "ভয়েস ল্যাব").forEachIndexed { idx, title ->
                FilterChip(
                    selected = selectedSubTab == idx,
                    onClick = { selectedSubTab = idx },
                    label = { Text(title) }
                )
            }
        }

        Text(statusMsg, fontSize = 12.sp, color = Color(0xFF00E5FF))

        when (selectedSubTab) {
            0 -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("শুধু বসের ভয়েস শুনবে (Others Ignored)", color = Color.White)
                    Switch(
                        checked = bossLock,
                        onCheckedChange = {
                            bossLock = it
                            store.bossVoiceLocked = it
                        }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { if (!isRecording) startVoiceCapture(true) else stopVoiceCapture(true) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isRecording) "রেকর্ড বন্ধ করুন" else "বসের ভয়েস সেভ করুন")
                    }
                }
            }
            1 -> {
                OutlinedTextField(
                    value = videoProjectTitle,
                    onValueChange = { videoProjectTitle = it },
                    label = { Text("ভিডিও প্রজেক্ট নাম") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("ট্রিম, কাট, স্পিড ও ভয়েস ওভার লেয়ার প্রস্তুত: $videoProjectTitle", color = Color.White, fontSize = 13.sp)
            }
            2 -> {
                OutlinedTextField(
                    value = photoEffectLabel,
                    onValueChange = { photoEffectLabel = it },
                    label = { Text("ফটো ফিল্টার / কালার গ্রেড") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("ইমেজ এডিটিং প্রিসেট সক্রিয়: $photoEffectLabel", color = Color.White, fontSize = 13.sp)
            }
            3 -> {
                OutlinedTextField(
                    value = importedVoiceTarget,
                    onValueChange = { importedVoiceTarget = it },
                    label = { Text("যে ভিডিও বা অডিওতে ভয়েস বসাবেন") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { if (!isRecording) startVoiceCapture(false) else stopVoiceCapture(false) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isRecording) "ভয়েস ল্যাব রেকর্ড থামান" else "ভয়েস ল্যাবে ভয়েস রেকর্ড/ইমপোর্ট করুন")
                }
            }
        }

        Text("সংরক্ষিত ভয়েস লিস্ট:", fontWeight = FontWeight.Bold, color = Color(0xFFFBBF24))
        voiceSamples.forEach { sample ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF132E6B))) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(sample.label, color = Color.White, fontWeight = FontWeight.Bold)
                        Text(sample.filePath, fontSize = 11.sp, color = Color(0xFF94A3B8))
                    }
                    IconButton(onClick = {
                        try {
                            val mp = MediaPlayer()
                            mp.setDataSource(sample.filePath)
                            mp.prepare()
                            mp.start()
                        } catch (_: Exception) {
                        }
                    }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = Color(0xFF00E5FF))
                    }
                }
            }
        }
    }
}

@Composable
fun AutomationAndNewsScreen(store: AppConfigStore) {
    var fbAuto by remember { mutableStateOf(store.messengerAutoReplyEnabled) }
    var waAuto by remember { mutableStateOf(store.whatsappAutoReplyEnabled) }
    var waPrompt by remember { mutableStateOf(store.whatsappAutoReplyPrompt) }
    var fbPrompt by remember { mutableStateOf(store.messengerAutoReplyPrompt) }
    var newsOverlay by remember { mutableStateOf(store.newsOverlayEnabled) }
    var slangEnabled by remember { mutableStateOf(store.banglaSlangModeEnabled) }
    val headlines = remember { LilyEngine.generateDailyBangladeshHotNews() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("মেসেঞ্জার, হোয়াটসঅ্যাপ অটোমেশন ও ডেইলি নিউজ", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF00E5FF))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Facebook Messenger Auto AI Reply", color = Color.White)
            Switch(checked = fbAuto, onCheckedChange = { fbAuto = it; store.messengerAutoReplyEnabled = it })
        }
        OutlinedTextField(
            value = fbPrompt,
            onValueChange = { fbPrompt = it; store.messengerAutoReplyPrompt = it },
            label = { Text("Messenger অটো রিপ্লাই মেসেজ") },
            modifier = Modifier.fillMaxWidth()
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("WhatsApp AI Agent Auto Reply", color = Color.White)
            Switch(checked = waAuto, onCheckedChange = { waAuto = it; store.whatsappAutoReplyEnabled = it })
        }
        OutlinedTextField(
            value = waPrompt,
            onValueChange = { waPrompt = it; store.whatsappAutoReplyPrompt = it },
            label = { Text("WhatsApp AI এজেন্ট রিপ্লাই মেসেজ") },
            modifier = Modifier.fillMaxWidth()
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("বাংলা গালি/মাস্তানি মোড (Slang Flavor)", color = Color(0xFFFBBF24))
            Switch(checked = slangEnabled, onCheckedChange = { slangEnabled = it; store.banglaSlangModeEnabled = it })
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("লিলি নিউজ ডিসপ্লে ওভারলে (৮টা, ৩টা, ৬টা)", color = Color(0xFF00E5FF))
            Switch(checked = newsOverlay, onCheckedChange = { newsOverlay = it; store.newsOverlayEnabled = it })
        }

        if (newsOverlay) {
            headlines.forEach { item ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF7F1D1D).copy(alpha = 0.85f))) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("ব্রেকিং নিউজ • ${item.slot}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFDE047))
                        Text(item.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text(item.summary, fontSize = 12.sp, color = Color(0xFFF8FAFC))
                    }
                }
            }
        }
    }
}

@Composable
fun YouTubeAndNotesScreen(store: AppConfigStore) {
    val context = LocalContext.current
    var songQuery by remember { mutableStateOf("") }
    var activeYtUrl by remember { mutableStateOf("https://m.youtube.com") }
    var noteLines by remember { mutableStateOf(store.getRuledNotes()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("মিনি ইউটিউব (ব্যাকগ্রাউন্ড গান) ও বাংলা দাগানো নোট খাতা", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF00E5FF))

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = songQuery,
                onValueChange = { songQuery = it },
                singleLine = true,
                label = { Text("গান সার্চ করুন") },
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                val q = Uri.encode(songQuery.ifBlank { "bangla song" })
                activeYtUrl = "https://m.youtube.com/results?search_query=$q"
            }) {
                Text("প্লে")
            }
            OutlinedButton(onClick = {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(activeYtUrl))
                context.startActivity(intent)
            }) {
                Text("BG")
            }
        }

        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webViewClient = WebViewClient()
                    loadUrl(activeYtUrl)
                }
            },
            update = { it.loadUrl(activeYtUrl) },
            modifier = Modifier
                .fillMaxWidth()
                .height(175.dp)
        )

        Text("বাংলা খাতা (১, ২, ৩, ৪ দাগানো লাইন — অটো সেভ হয়):", fontWeight = FontWeight.Bold, color = Color(0xFFFBBF24))

        BanglaRuledNoteBook(
            lines = noteLines,
            onLineChanged = { idx, newVal ->
                val updated = noteLines.toMutableList()
                updated[idx] = newVal
                noteLines = updated
                store.saveRuledNotes(updated)
            },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun ApiKeysAndBackgroundScreen(
    store: AppConfigStore,
    onPickBackgroundImage: () -> Unit
) {
    val context = LocalContext.current
    var geminiKey by remember { mutableStateOf(store.geminiApiKey) }
    var openRouterKey by remember { mutableStateOf(store.openRouterApiKey) }
    var freeAltKey by remember { mutableStateOf(store.freeAltApiKey) }
    var providerId by remember { mutableStateOf(store.aiProviderId) }
    var customBaseUrl by remember { mutableStateOf(store.customAiBaseUrl) }
    var selectedModel by remember { mutableStateOf(store.selectedModel) }
    var bgUri by remember { mutableStateOf(store.backgroundWallpaperUri) }
    var savedBanner by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("সব AI Key, Free প্রোভাইডার ও ব্যাকগ্রাউন্ড সেটআপ", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF00E5FF))

        Text("AI প্রোভাইডার বাছাই করুন:", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 13.sp)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            com.lily.assistant.data.AiProvider.entries.forEach { p ->
                FilterChip(
                    selected = providerId == p.id,
                    onClick = {
                        providerId = p.id
                        if (p != com.lily.assistant.data.AiProvider.AUTO) selectedModel = p.defaultModel
                    },
                    label = { Text(p.label, fontSize = 11.sp) }
                )
            }
        }

        OutlinedTextField(
            value = geminiKey,
            onValueChange = { geminiKey = it },
            label = { Text("Google Gemini API Key (অথবা যেকোনো Key)") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton(onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/app/apikey")))
        }) {
            Text("Gemini ফ্রি Key বানান", fontSize = 12.sp)
        }

        OutlinedTextField(
            value = openRouterKey,
            onValueChange = { openRouterKey = it },
            label = { Text("OpenRouter API Key (সব ফ্রি মডেল)") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton(onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://openrouter.ai/keys")))
        }) {
            Text("OpenRouter ফ্রি Key বানান", fontSize = 12.sp)
        }

        OutlinedTextField(
            value = freeAltKey,
            onValueChange = { freeAltKey = it },
            label = { Text("Groq / HuggingFace / Cerebras / Custom Free Key") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = customBaseUrl,
            onValueChange = { customBaseUrl = it },
            label = { Text("Custom Base URL (ঐচ্ছিক)") },
            modifier = Modifier.fillMaxWidth()
        )

        Text("রানিং AI মডেল (যেকোনো মডেল নাম লিখুন বা নিচে বাছাই করুন):", fontWeight = FontWeight.Bold, color = Color.White)
        OutlinedTextField(
            value = selectedModel,
            onValueChange = { selectedModel = it },
            label = { Text("Custom Model ID (যেমন openrouter/auto, gpt-4o-mini, deepseek-chat)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LilyEngine.availableModels.forEach { m ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedModel = m }
                ) {
                    RadioButton(selected = selectedModel == m, onClick = { selectedModel = m })
                    Text(m, color = Color.White, fontSize = 13.sp)
                }
            }
        }

        Button(
            onClick = {
                val primary = geminiKey.trim()
                    .ifBlank { openRouterKey.trim() }
                    .ifBlank { freeAltKey.trim() }
                com.lily.assistant.data.UnifiedAiRouter.syncAllSettings(
                    ctx = context,
                    primaryKey = primary,
                    geminiKey = geminiKey,
                    openRouterKey = openRouterKey,
                    freeAltKey = freeAltKey,
                    providerId = providerId,
                    textModel = selectedModel,
                    customBaseUrl = customBaseUrl
                )
                bgUri = store.backgroundWallpaperUri
                savedBanner = "বস, সব API Key, Free Provider ও মডেল Settings-এর সাথে একসাথে কানেক্ট হয়েছে!"
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("সব API Key একসাথে সেভ ও কানেক্ট করুন")
        }

        OutlinedButton(
            onClick = { onPickBackgroundImage() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("ব্যাকগ্রাউন্ড ছবি পরিবর্তন করুন (নতুন ছবি বসান)")
        }

        if (bgUri.isNotBlank()) {
            AsyncImage(
                model = Uri.parse(bgUri),
                contentDescription = "Selected Background",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
            )
        }

        if (savedBanner.isNotBlank()) {
            Text(savedBanner, color = Color(0xFF4ADE80), fontWeight = FontWeight.Bold)
        }
    }
}


@Composable
fun MemoryVaultScreen() {
    val context = LocalContext.current
    var facts by remember { mutableStateOf(BossMemoryVault.getAllFacts(context)) }
    var chats by remember { mutableStateOf(BossMemoryVault.getRecentChats(context, 40).reversed()) }
    var newFactText by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("BRAND") }
    var searchQuery by remember { mutableStateOf("") }
    var searchResult by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "বসের মেমোরি ও ব্র্যান্ড ভল্ট (স্থায়ী স্মৃতি)",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF00E5FF)
        )
        Text(
            "বসের সব কথাবার্তা, ব্র্যান্ড ও গুরুত্বপূর্ণ নির্দেশ এখানে স্থায়ীভাবে জমা থাকে।",
            fontSize = 12.sp,
            color = Color(0xFF94A3B8)
        )

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("BRAND" to "ব্র্যান্ড/দোকান", "PERSONAL" to "ব্যক্তিগত", "INSTRUCTION" to "নির্দেশ").forEach { (cat, label) ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    label = { Text(label, fontSize = 12.sp) }
                )
            }
        }

        OutlinedTextField(
            value = newFactText,
            onValueChange = { newFactText = it },
            label = { Text("ব্র্যান্ড বা গুরুত্বপূর্ণ তথ্য লিখে সেভ করুন") },
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    if (newFactText.isNotBlank()) {
                        BossMemoryVault.saveFact(context, selectedCategory, newFactText)
                        newFactText = ""
                        facts = BossMemoryVault.getAllFacts(context)
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("মেমোরিতে সেভ করুন")
            }
            OutlinedButton(
                onClick = {
                    BossMemoryVault.clearAllMemory(context)
                    facts = emptyList()
                    chats = emptyList()
                    searchResult = ""
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("সব মুছুন")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("পুরোনো কথা খুঁজুন") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                if (searchQuery.isNotBlank()) {
                    searchResult = BossMemoryVault.searchMemory(context, searchQuery)
                }
            }) {
                Text("খুঁজুন")
            }
        }

        if (searchResult.isNotBlank()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF132E6B))) {
                Text(searchResult, color = Color(0xFF00E5FF), fontSize = 12.sp, modifier = Modifier.padding(10.dp))
            }
        }

        Text("সংরক্ষিত ব্র্যান্ড ও স্থায়ী তথ্য (${facts.size}):", fontWeight = FontWeight.Bold, color = Color(0xFFFBBF24))
        facts.forEach { f ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF132E6B))) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text("[${f.category}] • ${f.createdAt}", fontSize = 11.sp, color = Color(0xFF00E5FF))
                    Text(f.fact, color = Color.White, fontSize = 13.sp)
                }
            }
        }

        Text("সাম্প্রতিক কথাবার্তার মেমোরি (${chats.size}):", fontWeight = FontWeight.Bold, color = Color(0xFFFBBF24))
        chats.forEach { c ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text("${c.speaker} (${c.source}) • ${c.timestamp}", fontSize = 10.sp, color = Color(0xFF94A3B8))
                    Text(c.message, color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }
}
