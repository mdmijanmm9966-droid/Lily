package com.lily.assistant

import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.flow.MutableStateFlow

enum class Mode { IDLE, CONNECTING, ACTIVE, SLEEPING }

/** One chat line. role is "user" or "model". */
data class Msg(val role: String, val text: String)

/** Shared state between the voice engine (Assistant) and the screens. */
object AppState {
    val mode = MutableStateFlow(Mode.IDLE)
    val muted = MutableStateFlow(false)
    val status = MutableStateFlow("বন্ধ আছে")
    /** 0..1 loudness of the mic / the voice that is playing (drives the level bar). */
    val level = MutableStateFlow(0f)
    val outLevel = MutableStateFlow(0f)
    @Volatile var outAt = 0L
    /** True once the voice has been auto-started for this app launch. */
    @Volatile var autoStarted = false
    /** Current mood id (see Moods). */
    val mood = MutableStateFlow("friendly")
    val messages = mutableStateListOf<Msg>()
    /** A screen Lili was asked to open by voice: notes | code. MainActivity shows it and clears this. */
    val openPanel = androidx.compose.runtime.mutableStateOf("")

    fun add(s: String) { android.util.Log.d("Lili", s) }
}
