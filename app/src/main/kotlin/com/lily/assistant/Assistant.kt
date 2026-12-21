package com.lily.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.lily.assistant.data.BossMemoryVault
import com.lily.assistant.data.UnifiedAiRouter
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * The central voice engine for Lily AI:
 * - Single authoritative voice owner (Gemini Live when a Gemini key exists, otherwise [VoicePipeline]).
 * - Strict state machine mirrored to [AppState.voiceState]: IDLE -> LISTENING -> PROCESSING -> SPEAKING -> IDLE.
 * - Zero duplicate SpeechRecognizer/TTS loops and clean call-guard shutdown.
 * - Logcat tag: [TAG] ("LilyVoice").
 */
object Assistant {
    private const val TAG = "LilyVoice"

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var live: GeminiLive? = null
    @Volatile private var audio: AudioIO? = null
    @Volatile private var pipeline: VoicePipeline? = null
    @Volatile private var generation = 0
    @Volatile private var speaking = false
    @Volatile private var gate = true
    @Volatile private var lastPlayingAt = 0L
    private var appCtx: Context? = null
    private val toolLock = Any()
    private val toolPool = Executors.newSingleThreadExecutor { r -> Thread(r, "lili-tools").apply { isDaemon = true } }
    private var resumeHandle: String? = null
    private val cancelled = java.util.Collections.synchronizedSet(HashSet<String>())
    private var compat = 0
    private var retry = 0
    private var wantActive = false
    private var userIdx = -1
    private var aiIdx = -1

    private var callHandler: LilyCallStateHandler? = null
    private var callHandlerHasPhonePerm = false
    private var modeListener: Any? = null
    private var focusRequest: AudioFocusRequest? = null
    @Volatile var onExternalCallStop: (() -> Unit)? = null
    @Volatile var onStopExternalMic: (() -> Unit)? = null
    @Volatile private var usingFallbackVoice = false
    @Volatile private var pendingWakeCommand: String? = null
    @Volatile private var pendingWakeAck: Boolean = false

    fun warmUp(ctx: Context) {
        val c = ctx.applicationContext
        appCtx = c
        ensureCallGuard(c)
        ensurePipeline(c).warmUpTts()
    }

    private fun ensurePipeline(ctx: Context): VoicePipeline {
        val existing = pipeline
        if (existing != null) return existing
        val created = VoicePipeline(ctx.applicationContext, object : VoicePipeline.Listener {
            override fun onStateChanged(state: VoiceState, statusMessage: String) {
                if (!usingFallbackVoice) return
                AppState.voiceState.value = state
                speaking = (state == VoiceState.SPEAKING)
                if (statusMessage.isNotBlank()) setStatus(statusMessage)
                when (state) {
                    VoiceState.LISTENING, VoiceState.PROCESSING, VoiceState.SPEAKING -> {
                        if (wantActive && AppState.mode.value != Mode.ACTIVE) {
                            AppState.mode.value = Mode.ACTIVE
                        }
                    }
                    VoiceState.IDLE -> {
                        // Keep Mode.IDLE when pipeline stops itself (e.g. max errors / permission / focus loss)
                        if (wantActive && AppState.mode.value == Mode.ACTIVE && (statusMessage.startsWith("⏸") || statusMessage.startsWith("⚠"))) {
                            wantActive = false
                            AppState.mode.value = Mode.IDLE
                            VoiceService.end(appCtx)
                        }
                    }
                }
            }

            override fun onRmsLevel(normalizedLevel: Float) {
                if (usingFallbackVoice) AppState.level.value = normalizedLevel
            }

            override fun onSpeechCaptured(text: String) {
                val c = appCtx ?: return
                if (!usingFallbackVoice || !wantActive) return
                answerFallbackCommand(c, text, generation)
            }

            override fun onSpeechError(code: Int, message: String, autoRetryScheduled: Boolean) {
                Log.w(TAG, "Assistant fallback speech error=$code msg=$message autoRetry=$autoRetryScheduled")
                if (!autoRetryScheduled && usingFallbackVoice) {
                    wantActive = false
                    AppState.mode.value = Mode.IDLE
                    VoiceService.end(appCtx)
                }
            }

            override fun onTtsFinished(success: Boolean) {
                Log.d(TAG, "Assistant fallback TTS finished (success=$success)")
            }
        })
        pipeline = created
        return created
    }

    fun ensureCallGuard(ctx: Context) {
        val c = ctx.applicationContext
        appCtx = c
        val hasPerm = ContextCompat.checkSelfPermission(c, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        if (callHandler == null || (!callHandlerHasPhonePerm && hasPerm)) {
            callHandler?.stopMonitoring()
            callHandlerHasPhonePerm = hasPerm
            callHandler = LilyCallStateHandler(c, object : LilyCallStateHandler.CallStateCallback {
                override fun onCallStartedPauseLily() {
                    stopForCall()
                }
                override fun onCallEndedResumeLily() {
                    if (AppState.mode.value == Mode.IDLE) {
                        AppState.status.value = "বন্ধ আছে"
                    }
                }
            }).also {
                it.startMonitoring()
            }
        }
        if (Build.VERSION.SDK_INT >= 31 && modeListener == null) {
            val am = c.getSystemService(AudioManager::class.java)
            val ml = AudioManager.OnModeChangedListener { newMode ->
                if (newMode == AudioManager.MODE_IN_CALL ||
                    newMode == AudioManager.MODE_RINGTONE ||
                    newMode == AudioManager.MODE_CALL_SCREENING
                ) {
                    main.post { stopForCall() }
                }
            }
            modeListener = ml
            try { am.addOnModeChangedListener(c.mainExecutor, ml) } catch (_: Exception) {}
        }
    }

    @Suppress("DEPRECATION")
    private fun isCallInProgress(ctx: Context): Boolean {
        val am = ctx.getSystemService(AudioManager::class.java)
        if (am.mode == AudioManager.MODE_IN_CALL ||
            am.mode == AudioManager.MODE_RINGTONE ||
            (Build.VERSION.SDK_INT >= 31 && am.mode == AudioManager.MODE_CALL_SCREENING)
        ) return true
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            return try {
                val tm = ctx.getSystemService(TelephonyManager::class.java)
                tm.callState != TelephonyManager.CALL_STATE_IDLE
            } catch (_: Exception) {
                false
            }
        }
        return false
    }

    private fun requestCallSafeAudioFocus(ctx: Context) {
        val am = ctx.getSystemService(AudioManager::class.java)
        val listener = AudioManager.OnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                main.post {
                    if (isCallInProgress(ctx)) stopForCall()
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener(listener, main)
                .build()
            focusRequest = req
            try { am.requestAudioFocus(req) } catch (_: Exception) {}
        }
    }

    private fun abandonAudioFocus() {
        val ctx = appCtx ?: return
        val am = ctx.getSystemService(AudioManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { try { am.abandonAudioFocusRequest(it) } catch (_: Exception) {} }
            focusRequest = null
        }
    }

    private fun extractCommandAfterWake(utterance: String): String {
        val regex = Regex("(?i)^.*?(?:লিলি|লি\\s*লি|lily|lili)[,.:;!?\\-\\s]*")
        val stripped = regex.replaceFirst(utterance.trim(), "").trim()
        return if (stripped.equals(utterance.trim(), ignoreCase = true)) "" else stripped
    }

    /** Called immediately when user says "লিলি" / "Lily" while idle (or anytime). */
    fun startFromWakeWord(ctx: Context, rawUtterance: String) {
        val c = ctx.applicationContext
        appCtx = c
        ensureCallGuard(c)
        if (isCallInProgress(c)) {
            stopForCall()
            return
        }
        val cmd = extractCommandAfterWake(rawUtterance)
        Log.d(TAG, "Wake word detected: raw=\"$rawUtterance\" cmd=\"$cmd\"")
        val mode = AppState.mode.value
        if (mode == Mode.CONNECTING || mode == Mode.ACTIVE) {
            if (cmd.isNotBlank()) {
                if (usingFallbackVoice) answerFallbackCommand(c, cmd, generation)
                else live?.sendText(cmd)
            } else {
                if (usingFallbackVoice) ensurePipeline(c).speak("জি বস, বলুন!", resumeListeningAfter = true)
                else live?.sendText("বস তোমাকে লিলি বলে ডেকেছে। সাথে সাথে খুব সংক্ষেপে ১ লাইনে উত্তর দাও: জি বস, বলুন!")
            }
            return
        }
        pendingWakeCommand = cmd.ifBlank { null }
        pendingWakeAck = cmd.isBlank()
        start(c)
    }

    fun start(ctx: Context) {
        val c = ctx.applicationContext
        appCtx = c
        Log.d(TAG, "Assistant.start() requested (mode=${AppState.mode.value})")
        // Release ALL competing mic owners synchronously before acquiring mic
        LiliWake.stopImmediate()
        try { onStopExternalMic?.invoke() } catch (_: Exception) {}
        ensureCallGuard(c)
        ensurePipeline(c).warmUpTts()

        if (isCallInProgress(c)) {
            stopForCall()
            return
        }
        val mode = AppState.mode.value
        if (mode == Mode.CONNECTING || mode == Mode.ACTIVE) return
        if (!UnifiedAiRouter.hasAnyAiKey(c)) {
            pendingWakeCommand = null
            pendingWakeAck = false
            failStop("⚠ আগে Settings > সব API কন্ট্রোল-এ Gemini / OpenRouter বা যেকোনো Free API Key দিন।")
            return
        }
        if (c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingWakeCommand = null
            pendingWakeAck = false
            failStop("⚠ মাইকের অনুমতি (RECORD_AUDIO) দরকার।")
            return
        }
        if (mode == Mode.IDLE) resumeHandle = null
        wantActive = true; compat = 0; retry = 0
        AppState.muted.value = false
        VoiceService.begin(c)
        val liveGeminiKey = UnifiedAiRouter.resolveGeminiLiveKey(c)
        if (liveGeminiKey.isNotBlank()) {
            usingFallbackVoice = false
            requestCallSafeAudioFocus(c)
            openSession(liveGeminiKey)
        } else {
            usingFallbackVoice = true
            startFallbackVoiceSession(c)
        }
    }

    fun toggleMute() {
        val m = !AppState.muted.value
        AppState.muted.value = m
        Log.d(TAG, "Assistant.toggleMute() -> muted=$m")
        if (usingFallbackVoice) {
            pipeline?.setMuted(m)
        } else if (AppState.mode.value == Mode.ACTIVE && !speaking) {
            setStatus(idleText())
        }
    }

    fun sleep() {
        if (AppState.mode.value == Mode.IDLE) return
        Log.d(TAG, "Assistant.sleep()")
        wantActive = false
        generation++
        closeSession()
        abandonAudioFocus()
        VoiceService.end(appCtx)
        AppState.mode.value = Mode.SLEEPING
        AppState.voiceState.value = VoiceState.IDLE
        AppState.level.value = 0f
        setStatus("😴 ঘুমিয়ে আছি। জাগাতে বাটন চাপো")
    }

    fun stop() {
        Log.d(TAG, "Assistant.stop()")
        wantActive = false
        generation++
        pendingWakeCommand = null
        pendingWakeAck = false
        closeSession()
        abandonAudioFocus()
        VoiceService.end(appCtx)
        resumeHandle = null
        AppState.muted.value = false
        AppState.mode.value = Mode.IDLE
        AppState.voiceState.value = VoiceState.IDLE
        AppState.level.value = 0f
        setStatus("বন্ধ আছে")
    }

    /** কল আসা মাত্র বা কল চলাকালীন ইনস্ট্যান্ট স্পিকার+মাইক, সার্ভিস, পুতুল ও সব সাউন্ড বন্ধ করে। */
    fun stopForCall() {
        val runBlock = {
            Log.w(TAG, "Assistant.stopForCall() -> shutting down all audio")
            wantActive = false
            generation++
            MicYield.cancelForCall()
            pendingWakeCommand = null
            pendingWakeAck = false
            try { audio?.flush() } catch (_: Exception) {}
            closeSession()
            abandonAudioFocus()
            try { LiliWake.stopImmediate() } catch (_: Exception) {}
            try { Bubble.hide() } catch (_: Exception) {}
            try { onExternalCallStop?.invoke() } catch (_: Exception) {}
            VoiceService.end(appCtx)
            resumeHandle = null
            AppState.muted.value = false
            AppState.mode.value = Mode.IDLE
            AppState.voiceState.value = VoiceState.IDLE
            AppState.level.value = 0f
            AppState.outLevel.value = 0f
            setStatus("📞 কল এসেছে — লিলি সম্পূর্ণ বন্ধ")
        }
        if (Looper.myLooper() == Looper.getMainLooper()) runBlock() else main.post(runBlock)
    }

    fun resetLive() { userIdx = -1; aiIdx = -1 }

    fun sendText(t: String) {
        if (usingFallbackVoice) {
            appCtx?.let { ensurePipeline(it).speak(t, resumeListeningAfter = wantActive) }
        } else {
            live?.sendText(t)
        }
    }

    fun release() {
        stop()
        pipeline?.release()
        pipeline = null
    }

    private fun echoBlocked(): Boolean {
        if (!gate) return false
        if (audio?.hasExternalOutput() == true) return false
        val now = SystemClock.uptimeMillis()
        if (speaking || audio?.isPlaying() == true) { lastPlayingAt = now; return true }
        return now - lastPlayingAt < 150
    }

    private fun setStatus(s: String) { AppState.status.value = s }
    private fun idleText(): String = if (AppState.muted.value) "🔇 মিউট করা আছে" else "🎤 শুনছি..."

    private fun openSession(explicitKey: String? = null) {
        val ctx = appCtx ?: return
        if (isCallInProgress(ctx)) {
            stopForCall()
            return
        }
        closeSession()
        val gen = ++generation
        gate = Prefs.duplexGate(ctx)
        AppState.mode.value = Mode.CONNECTING
        AppState.voiceState.value = VoiceState.PROCESSING
        setStatus("⏳ লাইভ ভয়েস সংযোগ হচ্ছে...")
        val rules = LiliLiveModels.rules(Prefs.liveModel(ctx))
        val key = explicitKey ?: UnifiedAiRouter.resolveGeminiLiveKey(ctx)
        if (key.isBlank()) {
            usingFallbackVoice = true
            startFallbackVoiceSession(ctx)
            return
        }
        usingFallbackVoice = false
        Log.d(TAG, "Opening GeminiLive session model=${rules.id} ver=${rules.apiVersion} compat=$compat")
        val g = GeminiLive(
            key, rules.id, Prefs.voice(ctx), Prefs.systemPrompt(ctx), PhoneTools.declarations(rules.behavior),
            resumeHandle, rules.thinkingLevel, rules.apiVersion, compat, callback(gen)
        )
        live = g
        g.connect()
    }

    private fun closeSession() {
        val l = live; live = null
        val a = audio; audio = null
        try { l?.close() } catch (_: Exception) {}
        try { a?.stop() } catch (_: Exception) {}
        pipeline?.stop("বন্ধ আছে")
        speaking = false
    }

    private fun startFallbackVoiceSession(ctx: Context) {
        val l = live; live = null
        val a = audio; audio = null
        try { l?.close() } catch (_: Exception) {}
        try { a?.stop() } catch (_: Exception) {}
        abandonAudioFocus()

        val gen = ++generation
        val vp = ensurePipeline(ctx)
        usingFallbackVoice = true
        AppState.mode.value = Mode.ACTIVE

        val cmd = pendingWakeCommand
        val ack = pendingWakeAck
        pendingWakeCommand = null
        pendingWakeAck = false

        Log.d(TAG, "Starting VoicePipeline fallback (cmd=\"${cmd.orEmpty()}\", ack=$ack)")
        when {
            !cmd.isNullOrBlank() -> answerFallbackCommand(ctx, cmd, gen)
            ack -> vp.startSessionListening(initialPrompt = "জি বস, বলুন!")
            else -> vp.startSessionListening(initialPrompt = null)
        }
    }

    private fun answerFallbackCommand(ctx: Context, spoken: String, gen: Int) {
        if (gen != generation || !wantActive || isCallInProgress(ctx)) return
        val vp = ensurePipeline(ctx)
        vp.enterProcessing("⚡ উত্তর খুঁজছে...")
        AppState.messages.add(Msg("user", spoken))
        BossMemoryVault.recordConversation(ctx, "BOSS", spoken, "FREE_VOICE")
        Log.d(TAG, "LLM request start for speech: \"$spoken\"")
        val startMs = SystemClock.elapsedRealtime()
        toolPool.execute {
            val reply = try {
                val history = AppState.messages
                    .filter { !it.text.startsWith("⚠") }
                    .dropWhile { it.role != "user" }
                    .takeLast(10)
                    .map { it.role to it.text }
                UnifiedAiRouter.chatWithTools(ctx, Prefs.systemPrompt(ctx), history, useTools = true)
            } catch (e: Exception) {
                Log.e(TAG, "LLM request failed: ${e.message}")
                "⚠ উত্তর আসেনি: ${e.message?.take(140) ?: "অজানা ত্রুটি"}"
            }
            val elapsed = SystemClock.elapsedRealtime() - startMs
            Log.d(TAG, "LLM reply received in ${elapsed}ms (${reply.length} chars)")
            main.post {
                if (gen != generation || !wantActive || isCallInProgress(ctx)) return@post
                AppState.messages.add(Msg("model", reply))
                BossMemoryVault.recordConversation(ctx, "LILY", reply, "FREE_VOICE")
                MemoryStore.save(ctx)
                val resumeMic = !reply.startsWith("⚠") || wantActive
                vp.speak(reply, resumeListeningAfter = resumeMic)
            }
        }
    }

    private fun onSessionReady() {
        val ctx = appCtx ?: return
        if (isCallInProgress(ctx)) {
            stopForCall()
            return
        }
        try {
            val a = AudioIO(ctx) { pcm -> if (!AppState.muted.value && !echoBlocked()) live?.sendAudio(pcm) }
            a.start()
            audio = a
        } catch (e: Exception) {
            Log.e(TAG, "AudioIO start failed: ${e.message} -> falling back to VoicePipeline")
            if (UnifiedAiRouter.hasAnyAiKey(ctx)) {
                live?.close()
                live = null
                abandonAudioFocus()
                usingFallbackVoice = true
                startFallbackVoiceSession(ctx)
                return
            }
            failStop("⚠ মাইক চালু হয়নি: ${e.message}")
            return
        }
        retry = 0
        AppState.mode.value = Mode.ACTIVE
        AppState.voiceState.value = VoiceState.LISTENING
        setStatus(idleText())
        Log.d(TAG, "GeminiLive session READY")
        val cmd = pendingWakeCommand
        val ack = pendingWakeAck
        pendingWakeCommand = null
        pendingWakeAck = false
        if (!cmd.isNullOrBlank()) {
            live?.sendText(cmd)
        } else if (ack) {
            live?.sendText("বস তোমাকে লিলি বলে ডেকেছে। সাথে সাথে খুব সংক্ষেপে ১ লাইনে উত্তর দাও: জি বস, বলুন!")
        }
    }

    private fun handleClosed(reason: String, fatal: Boolean, quick: Boolean) {
        val wasReady = audio != null
        Log.w(TAG, "GeminiLive closed: reason=$reason fatal=$fatal quick=$quick wasReady=$wasReady retry=$retry")
        val l = live; live = null
        val a = audio; audio = null
        try { l?.close() } catch (_: Exception) {}
        try { a?.stop() } catch (_: Exception) {}
        speaking = false
        if (!wantActive) return

        val ctx = appCtx
        val hasAltFallback = ctx != null && UnifiedAiRouter.hasAnyAiKey(ctx)
        if (fatal) {
            if (hasAltFallback && ctx != null) {
                Log.d(TAG, "Fatal GeminiLive error -> switching permanently to VoicePipeline fallback")
                startFallbackVoiceSession(ctx)
            } else {
                failStop("⚠ $reason")
            }
            return
        }
        if (!wasReady) {
            retry++
            resumeHandle = null
            if (compat < 2) compat++
        }
        if (retry > 2) {
            if (hasAltFallback && ctx != null) {
                Log.d(TAG, "GeminiLive retries exhausted -> switching to VoicePipeline fallback")
                startFallbackVoiceSession(ctx)
            } else {
                failStop("⚠ সংযোগ হয়নি: $reason")
            }
            return
        }
        AppState.mode.value = Mode.CONNECTING
        AppState.voiceState.value = VoiceState.PROCESSING
        setStatus("⏳ আবার সংযোগ হচ্ছে...")
        val token = ++generation
        main.postDelayed({ if (token == generation && wantActive) openSession() }, if (quick) 200L else 1400L)
    }

    private fun failStop(msg: String) {
        Log.e(TAG, "Assistant.failStop: $msg")
        wantActive = false
        generation++
        closeSession()
        abandonAudioFocus()
        VoiceService.end(appCtx)
        AppState.muted.value = false
        AppState.mode.value = Mode.IDLE
        AppState.voiceState.value = VoiceState.IDLE
        AppState.level.value = 0f
        setStatus(msg)
        AppState.messages.add(Msg("model", msg))
    }

    private fun appendLive(isUser: Boolean, t: String) {
        val list = AppState.messages
        if (isUser) {
            aiIdx = -1
            if (userIdx in list.indices && list[userIdx].role == "user") {
                list[userIdx] = Msg("user", list[userIdx].text + t)
            } else {
                list.add(Msg("user", t.trimStart())); userIdx = list.lastIndex
            }
        } else {
            userIdx = -1
            if (aiIdx in list.indices && list[aiIdx].role == "model") {
                list[aiIdx] = Msg("model", list[aiIdx].text + t)
            } else {
                list.add(Msg("model", t.trimStart())); aiIdx = list.lastIndex
            }
        }
    }

    private fun callback(gen: Int) = object : GeminiLive.Callback {
        override fun onReady() {
            main.post { if (gen == generation) onSessionReady() }
        }

        override fun onAudio(pcm: ByteArray) {
            if (gen != generation) return
            val ctx = appCtx
            if (ctx != null && isCallInProgress(ctx)) {
                stopForCall()
                return
            }
            audio?.play(pcm)
            if (!speaking) {
                speaking = true
                main.post {
                    if (gen == generation) {
                        userIdx = -1
                        AppState.voiceState.value = VoiceState.SPEAKING
                        setStatus("🔊 বলছে...")
                    }
                }
            }
        }

        override fun onInterrupted() {
            if (gen != generation) return
            audio?.flush()
            speaking = false
            main.post {
                if (gen == generation) {
                    aiIdx = -1
                    AppState.voiceState.value = VoiceState.LISTENING
                    setStatus(idleText())
                }
            }
        }

        override fun onTurnComplete() {
            if (gen != generation) return
            audio?.endTurn()
            speaking = false
            main.post {
                if (gen == generation) {
                    userIdx = -1; aiIdx = -1
                    AppState.voiceState.value = VoiceState.LISTENING
                    setStatus(idleText())
                    Log.d(TAG, "GeminiLive turn complete")
                    appCtx?.let { ctx ->
                        MemoryStore.save(ctx)
                        AppState.messages.takeLast(2).forEach { m ->
                            val spk = if (m.role == "user") "BOSS" else "LILY"
                            BossMemoryVault.recordConversation(ctx, spk, m.text, "LIVE_VOICE")
                        }
                    }
                }
            }
        }

        override fun onInText(t: String) {
            main.post {
                if (gen == generation) {
                    AppState.voiceState.value = VoiceState.PROCESSING
                    appendLive(true, t)
                }
            }
        }

        override fun onOutText(t: String) {
            main.post { if (gen == generation) appendLive(false, t) }
        }

        override fun onToolCall(id: String, name: String, args: JSONObject) {
            if (gen != generation) return
            val l = live ?: return
            val c = appCtx ?: return
            toolPool.execute {
                synchronized(toolLock) {
                    if (gen != generation) return@execute
                    if (cancelled.remove(id)) return@execute
                    Log.d(TAG, "Tool call: $name")
                    main.post { if (gen == generation) { AppState.voiceState.value = VoiceState.PROCESSING; setStatus("🛠 $name ...") } }
                    val r = try { PhoneTools.run(c, name, args) } catch (e: Exception) { JSONObject().put("error", e.message ?: "failed") }
                    if (gen != generation) return@execute
                    l.sendToolResponse(id, name, r)
                    main.post { if (gen == generation && !speaking) { AppState.voiceState.value = VoiceState.LISTENING; setStatus(idleText()) } }
                }
            }
        }

        override fun onToolCancel(ids: List<String>) { cancelled.addAll(ids) }

        override fun onResumeHandle(handle: String) {
            if (gen == generation) resumeHandle = handle
        }

        override fun onClosed(reason: String, fatal: Boolean, quick: Boolean) {
            main.post { if (gen == generation) handleClosed(reason, fatal, quick) }
        }
    }
}
