package com.lily.assistant

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

// ---- AppState compatibility fields ----
var AppState.pendingBrowserUrl: MutableStateFlow<String>
    get() = CompatHolder.pendingBrowserUrl
    set(value) { CompatHolder.pendingBrowserUrl = value }

var AppState.downloadRefreshTick: MutableStateFlow<Int>
    get() = CompatHolder.downloadRefreshTick
    set(value) { CompatHolder.downloadRefreshTick = value }

var AppState.checkUpdateRequest: MutableStateFlow<Boolean>
    get() = CompatHolder.checkUpdateRequest
    set(value) { CompatHolder.checkUpdateRequest = value }

var AppState.directApkInstallUrl: MutableStateFlow<String>
    get() = CompatHolder.directApkInstallUrl
    set(value) { CompatHolder.directApkInstallUrl = value }

var AppState.openBrowserTab: MutableStateFlow<Boolean>
    get() = CompatHolder.openBrowserTab
    set(value) { CompatHolder.openBrowserTab = value }

private object CompatHolder {
    var pendingBrowserUrl = MutableStateFlow("")
    var downloadRefreshTick = MutableStateFlow(0)
    var checkUpdateRequest = MutableStateFlow(false)
    var directApkInstallUrl = MutableStateFlow("")
    var openBrowserTab = MutableStateFlow(false)
}

// ---- Assistant / Prefs / Mic compatibility ----
var Assistant.voiceState: VoiceState
    get() = VoiceState.IDLE
    set(_) {}

fun Assistant.stopImmediate() {
    stop()
}

val Assistant.hasExternalOutput: Boolean
    get() = false

var Prefs.wakeWordOn: Boolean
    get() = false
    set(_) {}

var Prefs.advocateBrainOn: Boolean
    get() = false
    set(_) {}

// ---- MuseCodeBridge stub ----
object MuseCodeBridge {
    fun runQuickNoteTask(
        context: Context,
        title: String,
        prompt: String,
        file: String,
        content: String,
        onLog: (String) -> Unit = {},
        onDone: (String) -> Unit
    ) {
        onLog("CompatBridge: $title -> $file")
        onDone("Saved note stub for $file")
    }
}

// ---- LilyHubBrowser compatibility object ----
object LilyHubBrowser {
    const val DESKTOP_CHROME_UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    const val MOBILE_CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    data class ExtractedLink(
        val url: String,
        val label: String = url,
        val mime: String = "application/octet-stream"
    )

    data class SearchResult(
        val ok: Boolean = false,
        val extractedLinks: List<ExtractedLink> = emptyList(),
        val message: String = ""
    )

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    fun normalizeUrl(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return ""
        return if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "https://$t"
    }

    fun guessMimeFromName(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".apk") -> "application/vnd.android.package-archive"
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".zip") -> "application/zip"
            lower.endsWith(".mp3") -> "audio/mpeg"
            lower.endsWith(".mp4") -> "video/mp4"
            else -> "application/octet-stream"
        }
    }

    fun fetchRawHtml(url: String, userAgent: String = MOBILE_CHROME_UA): String {
        return try {
            val req = Request.Builder()
                .url(normalizeUrl(url))
                .header("User-Agent", userAgent)
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    fun extractDownloadLinks(html: String, baseUrl: String = ""): List<ExtractedLink> {
        val regex = Regex("""href\s*=\s*["']([^"']+\.(?:apk|zip|pdf|mp4|mp3)[^"']*)["']""", RegexOption.IGNORE_CASE)
        return regex.findAll(html).map { m ->
            val raw = m.groupValues[1]
            val full = if (raw.startsWith("http", true)) raw else normalizeUrl("${baseUrl.trimEnd('/')}/${raw.trimStart('/')}")
            ExtractedLink(url = full, label = raw.substringAfterLast('/'), mime = guessMimeFromName(raw))
        }.distinctBy { it.url }.toList()
    }

    fun searchAndDownload(query: String): SearchResult {
        val url = normalizeUrl(query)
        val html = fetchRawHtml(url)
        val links = extractDownloadLinks(html, url)
        return SearchResult(
            ok = links.isNotEmpty(),
            extractedLinks = links,
            message = if (links.isNotEmpty()) "Found ${links.size} links" else "No direct links found"
        )
    }
}
