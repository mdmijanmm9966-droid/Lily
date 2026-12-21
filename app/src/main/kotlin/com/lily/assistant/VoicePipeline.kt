package com.lily.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Single authoritative voice pipeline state machine for Lily AI.
 * Flow: IDLE -> LISTENING -> PROCESSING -> SPEAKING -> IDLE
 */
enum class VoiceState {
    IDLE,
    LISTENING,
    PROCESSING,
    SPEAKING
}

/**
 * Production-grade SpeechManager / VoicePipeline (compileSdk 34, JDK 17):
 * - Single SpeechRecognizer instance with strict destroy/release before every recreate.
 * - Mandatory 900ms–1500ms cooldown/debounce on SpeechRecognizer errors to kill "পি পি" beep loops.
 * - Stops auto-retry when RECORD_AUDIO permission is missing, AudioFocus is denied, or max errors hit.
 * - Strict AudioManager focus handling (transient duck safe) + Phone call safety.
 * - Bangla (bn-BD) support with graceful fallback if on-device speech recognizer is unavailable.
 * - TTS playback pauses/mutes mic strictly and guarantees recovery back to IDLE/LISTENING via watchdog.
 * - Clean Logcat tag: [TAG] ("LilyVoice").
 */
class VoicePipeline(
    context: Context,
    private val listener: Listener
) {
    interface Listener {
        fun onStateChanged(state: VoiceState, statusMessage: String)
        fun onRmsLevel(normalizedLevel: Float)
        fun onSpeechCaptured(text: String)
        fun onSpeechError(code: Int, message: String, autoRetryScheduled: Boolean)
        fun onTtsFinished(success: Boolean)
    }

    companion object {
        const val TAG = "LilyVoice"

        private const val COOLDOWN_NO_MATCH_MS = 1100L
        private const val COOLDOWN_BUSY_MS = 1500L
        private const val COOLDOWN_AUDIO_CLIENT_MS = 1400L
        private const val COOLDOWN_AFTER_TTS_MS = 900L
        private const val COOLDOWN_NETWORK_MS = 1500L
        private const val MAX_CONSECUTIVE_ERRORS = 4
        private const val MIN_TTS_WATCHDOG_MS = 6500L
    }

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _state = MutableStateFlow(VoiceState.IDLE)
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private val _lastError = MutableStateFlow("")
    val lastError: StateFlow<String> = _lastError.asStateFlow()

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    @Volatile private var ttsInitializing = false
    @Volatile private var pendingSpeakText: String? = null
    @Volatile private var pendingSpeakResumeAfter: Boolean = false
    @Volatile private var resumeAfterTts = false
    @Volatile private var activeSession = false
    @Volatile private var muted = false
    @Volatile private var released = false
    @Volatile private var hasAudioFocus = false
    @Volatile private var usingOnDeviceRecognizer = false

    private var consecutiveErrors = 0
    private var retryRunnable: Runnable? = null
    private var ttsWatchdogRunnable: Runnable? = null
    private var ttsReadyTimeoutRunnable: Runnable? = null
    private var focusRequest: AudioFocusRequest? = null

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        Log.d(TAG, "AudioFocus changed: $change (state=${_state.value})")
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                if (isCallInProgress()) {
                    Log.w(TAG, "Call detected during AUDIOFOCUS_LOSS -> stopping pipeline")
                    stop("📞 কল এসেছে — মাইক বন্ধ")
                } else if (_state.value == VoiceState.LISTENING) {
                    Log.w(TAG, "Permanent focus loss -> pausing auto-loop to IDLE")
                    activeSession = false
                    destroyRecognizerOnly()
                    transition(VoiceState.IDLE, "অডিও ফোকাস হারিয়েছে — আবার শুরু করতে ট্যাপ করুন")
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasAudioFocus = false
                Log.d(TAG, "Transient focus loss ignored so Lily keeps listening continuously")
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
            }
        }
    }

    fun isTtsReady(): Boolean = ttsReady && tts != null

    fun currentState(): VoiceState = _state.value

    fun warmUpTts(onReady: ((Boolean) -> Unit)? = null) {
        if (released) {
            onReady?.invoke(false)
            return
        }
        main.post {
            if (ttsReady && tts != null) {
                onReady?.invoke(true)
                return@post
            }
            if (ttsInitializing) {
                return@post
            }
            ttsInitializing = true
            Log.d(TAG, "Initializing TextToSpeech (bn-BD preferred)")
            ttsReadyTimeoutRunnable?.let { main.removeCallbacks(it) }
            ttsReadyTimeoutRunnable = Runnable {
                if (!ttsReady) {
                    ttsInitializing = false
                    Log.w(TAG, "TTS init timed out after 3500ms; continuing without blocking voice listening")
                    val text = pendingSpeakText
                    val resume = pendingSpeakResumeAfter
                    pendingSpeakText = null
                    pendingSpeakResumeAfter = false
                    if (!text.isNullOrBlank()) {
                        finishSpeaking(success = false, resumeListening = resume)
                    }
                    onReady?.invoke(false)
                }
            }.also { main.postDelayed(it, 3500L) }

            try {
                tts = TextToSpeech(appContext) { status ->
                    main.post {
                        ttsReadyTimeoutRunnable?.let { main.removeCallbacks(it) }
                        ttsReadyTimeoutRunnable = null
                        ttsInitializing = false
                        if (released) {
                            releaseTtsOnly()
                            return@post
                        }
                        if (status == TextToSpeech.SUCCESS) {
                            ttsReady = true
                            configureTtsEngine()
                            Log.d(TAG, "TTS ready (bn-BD + US fallback)")
                            onReady?.invoke(true)
                            val queued = pendingSpeakText
                            val queuedResume = pendingSpeakResumeAfter
                            pendingSpeakText = null
                            pendingSpeakResumeAfter = false
                            if (!queued.isNullOrBlank() && activeSession) {
                                speakInternal(queued, queuedResume)
                            }
                        } else {
                            ttsReady = false
                            Log.e(TAG, "TTS initialization failed with status=$status")
                            onReady?.invoke(false)
                            val queuedResume = pendingSpeakResumeAfter
                            pendingSpeakText = null
                            pendingSpeakResumeAfter = false
                            if (_state.value == VoiceState.SPEAKING) {
                                finishSpeaking(success = false, resumeListening = queuedResume)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                ttsInitializing = false
                ttsReady = false
                Log.e(TAG, "TTS creation exception: ${e.message}")
                onReady?.invoke(false)
            }
        }
    }

    private fun configureTtsEngine() {
        val engine = tts ?: return
        try {
            val bn = Locale("bn", "BD")
            val res = engine.setLanguage(bn)
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.w(TAG, "bn-BD TTS voice missing (code=$res); trying bn-IN then US")
                val bnIn = engine.setLanguage(Locale("bn", "IN"))
                if (bnIn == TextToSpeech.LANG_MISSING_DATA || bnIn == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.setLanguage(Locale.US)
                }
            }
            engine.setSpeechRate(1.12f)
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    main.post {
                        Log.d(TAG, "TTS onStart: $utteranceId")
                    }
                }

                override fun onDone(utteranceId: String?) {
                    main.post {
                        Log.d(TAG, "TTS onDone: $utteranceId")
                        if (_state.value == VoiceState.SPEAKING) {
                            finishSpeaking(success = true, resumeListening = resumeAfterTts)
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    main.post {
                        Log.e(TAG, "TTS onError: $utteranceId")
                        if (_state.value == VoiceState.SPEAKING) {
                            finishSpeaking(success = false, resumeListening = resumeAfterTts)
                        }
                    }
                }
            })
        } catch (e: Exception) {
            Log.e(TAG, "TTS configure error: ${e.message}")
        }
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun isCallInProgress(): Boolean {
        if (audioManager.mode == AudioManager.MODE_IN_CALL ||
            audioManager.mode == AudioManager.MODE_RINGTONE ||
            (Build.VERSION.SDK_INT >= 31 && audioManager.mode == AudioManager.MODE_CALL_SCREENING)
        ) return true
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            return try {
                val tm = appContext.getSystemService(TelephonyManager::class.java)
                tm.callState != TelephonyManager.CALL_STATE_IDLE
            } catch (_: Exception) {
                false
            }
        }
        return false
    }

    fun startSessionListening(initialPrompt: String? = null) {
        main.post {
            if (released) return@post
            activeSession = true
            muted = false
            consecutiveErrors = 0
            warmUpTts()
            if (!initialPrompt.isNullOrBlank()) {
                speak(initialPrompt, resumeListeningAfter = true)
            } else {
                startListeningInternal()
            }
        }
    }

    fun setMuted(isMuted: Boolean) {
        main.post {
            muted = isMuted
            Log.d(TAG, "Muted=$isMuted")
            if (isMuted) {
                cancelRetry()
                destroyRecognizerOnly()
                if (_state.value == VoiceState.LISTENING) {
                    transition(VoiceState.IDLE, "🔇 মিউট করা আছে")
                }
            } else if (activeSession && _state.value == VoiceState.IDLE) {
                consecutiveErrors = 0
                startListeningInternal()
            }
        }
    }

    fun enterProcessing(statusMessage: String = "⚡ উত্তর খুঁজছে...") {
        main.post {
            cancelRetry()
            destroyRecognizerOnly()
            transition(VoiceState.PROCESSING, statusMessage)
        }
    }

    fun speak(rawText: String, resumeListeningAfter: Boolean = true) {
        main.post {
            if (released) return@post
            if (isCallInProgress()) {
                stop("📞 কল এসেছে — লিলি বন্ধ")
                return@post
            }
            val clean = rawText.replace(Regex("[*#_`~]"), "").trim()
            if (clean.isBlank()) {
                finishSpeaking(success = true, resumeListening = resumeListeningAfter)
                return@post
            }
            // Strictly stop & destroy mic BEFORE speaking so TTS never collides or echoes into mic
            cancelRetry()
            destroyRecognizerOnly()
            resumeAfterTts = resumeListeningAfter
            transition(VoiceState.SPEAKING, "🔊 বলছে...")

            if (!ttsReady || tts == null) {
                Log.w(TAG, "TTS not ready yet -> queuing utterance and warming up")
                pendingSpeakText = clean
                pendingSpeakResumeAfter = resumeListeningAfter
                warmUpTts()
                return@post
            }
            speakInternal(clean, resumeListeningAfter)
        }
    }

    private fun speakInternal(cleanText: String, resumeListeningAfter: Boolean) {
        val engine = tts
        if (engine == null || !ttsReady) {
            finishSpeaking(success = false, resumeListening = resumeListeningAfter)
            return
        }
        resumeAfterTts = resumeListeningAfter
        val hasBangla = cleanText.any { it in '\u0980'..'\u09FF' }
        try {
            val targetLocale = if (hasBangla) Locale("bn", "BD") else Locale.US
            val res = engine.setLanguage(targetLocale)
            if (hasBangla && (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED)) {
                engine.setLanguage(Locale("bn", "IN"))
            }
        } catch (_: Exception) {}

        val uttId = "LILY_TTS_${System.currentTimeMillis()}"
        Log.d(TAG, "TTS speaking (${cleanText.length} chars, bn=$hasBangla): ${cleanText.take(60)}")

        // Watchdog guarantees mic recovers even if an OEM TTS engine drops onDone()
        cancelTtsWatchdog()
        val maxWaitMs = (cleanText.length * 140L).coerceIn(MIN_TTS_WATCHDOG_MS, 60_000L)
        ttsWatchdogRunnable = Runnable {
            if (_state.value == VoiceState.SPEAKING) {
                Log.w(TAG, "TTS watchdog fired after ${maxWaitMs}ms -> recovering state")
                finishSpeaking(success = false, resumeListening = resumeAfterTts)
            }
        }.also { main.postDelayed(it, maxWaitMs) }

        val speakResult = try {
            engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, uttId)
        } catch (e: Exception) {
            Log.e(TAG, "TTS speak exception: ${e.message}")
            TextToSpeech.ERROR
        }

        if (speakResult == TextToSpeech.ERROR) {
            Log.e(TAG, "TTS speak() returned ERROR -> immediately finishing SPEAKING state")
            finishSpeaking(success = false, resumeListening = resumeListeningAfter)
        }
    }

    private fun finishSpeaking(success: Boolean, resumeListening: Boolean) {
        cancelTtsWatchdog()
        listener.onRmsLevel(0f)
        listener.onTtsFinished(success)
        if (!activeSession || muted || !resumeListening || isCallInProgress()) {
            transition(VoiceState.IDLE, if (muted) "🔇 মিউট করা আছে" else "প্রস্তুত")
            return
        }
        // Cooldown after TTS so speaker tail never triggers SpeechRecognizer echo/error
        transition(VoiceState.IDLE, "🎤 শুনছি...")
        scheduleListeningAfter(COOLDOWN_AFTER_TTS_MS, "post-TTS cooldown")
    }

    fun stop(reason: String = "বন্ধ আছে") {
        main.post {
            Log.d(TAG, "Pipeline stop: $reason")
            activeSession = false
            pendingSpeakText = null
            pendingSpeakResumeAfter = false
            resumeAfterTts = false
            consecutiveErrors = 0
            cancelRetry()
            cancelTtsWatchdog()
            destroyRecognizerOnly()
            try { tts?.stop() } catch (_: Exception) {}
            abandonAudioFocus()
            listener.onRmsLevel(0f)
            transition(VoiceState.IDLE, reason)
        }
    }

    fun release() {
        main.post {
            Log.d(TAG, "Pipeline release()")
            released = true
            activeSession = false
            pendingSpeakText = null
            pendingSpeakResumeAfter = false
            cancelRetry()
            cancelTtsWatchdog()
            ttsReadyTimeoutRunnable?.let { main.removeCallbacks(it) }
            ttsReadyTimeoutRunnable = null
            destroyRecognizerOnly()
            releaseTtsOnly()
            abandonAudioFocus()
            transition(VoiceState.IDLE, "বন্ধ আছে")
        }
    }

    private fun releaseTtsOnly() {
        val engine = tts
        tts = null
        ttsReady = false
        ttsInitializing = false
        try { engine?.stop() } catch (_: Exception) {}
        try { engine?.shutdown() } catch (_: Exception) {}
    }

    private fun startListeningInternal() {
        if (released || !activeSession || muted) return
        if (isCallInProgress()) {
            stop("📞 কল এসেছে — মাইক বন্ধ")
            return
        }
        if (!hasMicPermission()) {
            _lastError.value = "RECORD_AUDIO পারমিশন নেই"
            Log.e(TAG, "RECORD_AUDIO missing -> aborting auto-loop")
            activeSession = false
            transition(VoiceState.IDLE, "⚠ মাইকের অনুমতি দিন (RECORD_AUDIO)")
            listener.onSpeechError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, "মাইকের অনুমতি নেই", false)
            return
        }
        if (!requestAudioFocus()) {
            _lastError.value = "অডিও ফোকাস পাওয়া যায়নি"
            Log.w(TAG, "AudioFocus denied -> stopping auto-loop")
            activeSession = false
            transition(VoiceState.IDLE, "⚠ অন্য অ্যাপ অডিও ব্যবহার করছে — পরে চেষ্টা করুন")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            val hasOnDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
            if (!hasOnDevice) {
                _lastError.value = "Speech Recognition পাওয়া যায়নি"
                Log.e(TAG, "Neither cloud nor on-device SpeechRecognizer available")
                activeSession = false
                transition(VoiceState.IDLE, "⚠ এই ফোনে স্পিচ সার্ভিস নেই — চ্যাট ব্যবহার করুন")
                return
            }
        }

        // Always destroy any old recognizer instance before creating a fresh one
        destroyRecognizerOnly()
        cancelRetry()

        val rec = createSafeRecognizer()
        if (rec == null) {
            Log.e(TAG, "Failed to create SpeechRecognizer")
            scheduleErrorRetry(SpeechRecognizer.ERROR_CLIENT, "মাইক চালু করা যায়নি", COOLDOWN_AUDIO_CLIENT_MS)
            return
        }

        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                Log.d(TAG, "Mic ready (onDevice=$usingOnDeviceRecognizer)")
                if (_state.value == VoiceState.LISTENING) {
                    listener.onStateChanged(VoiceState.LISTENING, "🎤 শুনছি... বলুন")
                }
            }

            override fun onBeginningOfSpeech() {
                Log.d(TAG, "User started speaking")
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (_state.value == VoiceState.LISTENING) {
                    listener.onRmsLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
                }
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                Log.d(TAG, "User finished speaking")
                listener.onRmsLevel(0f)
            }

            override fun onError(error: Int) {
                val (label, cooldownMs, allowAutoRetry) = mapError(error)
                Log.w(TAG, "SpeechRecognizer error=$error ($label) consecutive=$consecutiveErrors")
                listener.onRmsLevel(0f)
                destroyRecognizerOnly()

                if (!activeSession || muted || isCallInProgress()) {
                    transition(VoiceState.IDLE, if (muted) "🔇 মিউট করা আছে" else "বন্ধ আছে")
                    return
                }
                if (!allowAutoRetry) {
                    _lastError.value = label
                    activeSession = false
                    transition(VoiceState.IDLE, "⚠ $label")
                    listener.onSpeechError(error, label, false)
                    return
                }
                scheduleErrorRetry(error, label, cooldownMs)
            }

            override fun onResults(results: Bundle?) {
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                Log.d(TAG, "Speech captured: \"$spoken\"")
                listener.onRmsLevel(0f)
                destroyRecognizerOnly()

                if (!activeSession || muted || isCallInProgress()) {
                    transition(VoiceState.IDLE, "বন্ধ আছে")
                    return
                }
                if (spoken.isBlank()) {
                    scheduleErrorRetry(SpeechRecognizer.ERROR_NO_MATCH, "কথা বোঝা যায়নি", COOLDOWN_NO_MATCH_MS)
                    return
                }
                consecutiveErrors = 0
                _lastError.value = ""
                transition(VoiceState.PROCESSING, "⚡ উত্তর তৈরি হচ্ছে...")
                listener.onSpeechCaptured(spoken)
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
        }

        transition(VoiceState.LISTENING, "🎤 শুনছি... বলুন")
        try {
            rec.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "startListening threw: ${e.message}")
            destroyRecognizerOnly()
            scheduleErrorRetry(SpeechRecognizer.ERROR_CLIENT, "মাইক শুরু করতে ব্যর্থ", COOLDOWN_AUDIO_CLIENT_MS)
        }
    }

    private fun createSafeRecognizer(): SpeechRecognizer? {
        return try {
            if (SpeechRecognizer.isRecognitionAvailable(appContext)) {
                usingOnDeviceRecognizer = false
                SpeechRecognizer.createSpeechRecognizer(appContext)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
            ) {
                usingOnDeviceRecognizer = true
                SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "createSafeRecognizer error: ${e.message}")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
            ) {
                try {
                    usingOnDeviceRecognizer = true
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
        }
    }

    private fun scheduleErrorRetry(code: Int, label: String, cooldownMs: Long) {
        consecutiveErrors++
        _lastError.value = label
        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
            Log.w(TAG, "Reached MAX_CONSECUTIVE_ERRORS ($MAX_CONSECUTIVE_ERRORS) -> pausing auto-loop to stop beep spam")
            activeSession = false
            transition(VoiceState.IDLE, "⏸ $label — কথা বলতে Voice বাটনে ট্যাপ করুন")
            listener.onSpeechError(code, label, false)
            return
        }
        val finalDelay = cooldownMs.coerceIn(850L, 1500L)
        transition(VoiceState.IDLE, "⏳ $label — পুনরায় প্রস্তুত হচ্ছে...")
        listener.onSpeechError(code, label, true)
        scheduleListeningAfter(finalDelay, "error=$code cooldown")
    }

    private fun scheduleListeningAfter(delayMs: Long, reason: String) {
        cancelRetry()
        Log.d(TAG, "Scheduling next listen in ${delayMs}ms ($reason)")
        retryRunnable = Runnable {
            retryRunnable = null
            if (!released && activeSession && !muted && !isCallInProgress() && _state.value == VoiceState.IDLE) {
                startListeningInternal()
            }
        }.also { main.postDelayed(it, delayMs) }
    }

    private fun destroyRecognizerOnly() {
        val r = recognizer
        recognizer = null
        if (r != null) {
            try { r.stopListening() } catch (_: Exception) {}
            try { r.cancel() } catch (_: Exception) {}
            try { r.destroy() } catch (_: Exception) {}
            Log.d(TAG, "SpeechRecognizer destroyed cleanly")
        }
    }

    private fun cancelRetry() {
        retryRunnable?.let { main.removeCallbacks(it) }
        retryRunnable = null
    }

    private fun cancelTtsWatchdog() {
        ttsWatchdogRunnable?.let { main.removeCallbacks(it) }
        ttsWatchdogRunnable = null
    }

    private fun requestAudioFocus(): Boolean {
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener(focusChangeListener, main)
                .build()
            focusRequest = req
            try {
                audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } catch (e: Exception) {
                Log.e(TAG, "requestAudioFocus exception: ${e.message}")
                false
            }
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        hasAudioFocus = granted
        Log.d(TAG, "requestAudioFocus granted=$granted")
        return granted
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let {
                try { audioManager.abandonAudioFocusRequest(it) } catch (_: Exception) {}
            }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            try { audioManager.abandonAudioFocus(focusChangeListener) } catch (_: Exception) {}
        }
        hasAudioFocus = false
    }

    private fun transition(next: VoiceState, statusMessage: String) {
        val prev = _state.value
        _state.value = next
        if (prev != next) {
            Log.d(TAG, "STATE: $prev -> $next | $statusMessage")
        }
        listener.onStateChanged(next, statusMessage)
    }

    private data class ErrorPlan(val label: String, val cooldownMs: Long, val allowAutoRetry: Boolean)

    private fun mapError(error: Int): ErrorPlan = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH -> ErrorPlan("কথা শোনা যায়নি", COOLDOWN_NO_MATCH_MS, true)
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> ErrorPlan("কোনো কথা ধরা পড়েনি", COOLDOWN_NO_MATCH_MS, true)
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> ErrorPlan("স্পিচ সার্ভিস ব্যস্ত", COOLDOWN_BUSY_MS, true)
        SpeechRecognizer.ERROR_AUDIO -> ErrorPlan("মাইক্রোফোন অডিও সমস্যা", COOLDOWN_AUDIO_CLIENT_MS, true)
        SpeechRecognizer.ERROR_CLIENT -> ErrorPlan("মাইক রিস্টার্ট হচ্ছে", COOLDOWN_AUDIO_CLIENT_MS, true)
        SpeechRecognizer.ERROR_NETWORK -> ErrorPlan("নেটওয়ার্ক নেই (স্পিচ)", COOLDOWN_NETWORK_MS, true)
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> ErrorPlan("স্পিচ নেটওয়ার্ক টাইমআউট", COOLDOWN_NETWORK_MS, true)
        SpeechRecognizer.ERROR_SERVER -> ErrorPlan("স্পিচ সার্ভার ব্যস্ত", COOLDOWN_NETWORK_MS, true)
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> ErrorPlan("RECORD_AUDIO পারমিশন নেই", 0L, false)
        else -> ErrorPlan("স্পিচ এরর ($error)", COOLDOWN_AUDIO_CLIENT_MS, true)
    }
}
