package com.lily.assistant

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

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

// ---- Assistant / Prefs compatibility ----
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
