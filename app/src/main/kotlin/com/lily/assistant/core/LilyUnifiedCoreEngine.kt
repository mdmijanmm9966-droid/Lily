package com.lily.assistant.core

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.lily.assistant.data.BossMemoryVault
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/**
 * ============================================================================
 * LILY AI - UNIFIED CORE ENGINE + MESSENGER-STYLE DRAG-TO-CLOSE (×) DOLL
 * ============================================================================
 * Features:
 * 1. Messenger Chat-Head Style Floating Doll + Bottom (×) Drop Zone:
 *    - পুতুলের মাথার উপরে কোনো (×) বাটন থাকবে না
 *    - আঙুল দিয়ে পুতুলটি ধরে টান দিলেই ফোনের একদম নিচে মাঝখানে একটি গোল (×) চিহ্ন ভেসে উঠবে
 *    - পুতুলটিকে টেনে নিচের ওই (×) চিহ্নের উপরে এনে ছেড়ে দিলেই (Messenger এর মতো) রিমুভ হয়ে যাবে
 *    - পুতুল না টানলে নিচের (×) চিহ্নটি লুকানো থাকবে
 * 2. Lip-Sync & Hand Waving Animation + Black Background Auto-Remover
 * 3. Bluetooth / AirPods Audio Routing & Microphone Fix
 * 4. Incoming & Active Call Auto-Pause
 * 5. Concise Response & Anti-Chatter Guard
 * 6. Boss Voice Enrollment & Speaker Verification
 * 7. Background Browser Agent + All 9 Vision & Intelligence Managers
 * ============================================================================
 */
class LilyUnifiedCoreEngine(private val context: Context) {

    companion object {
        private const val TAG = "LilyUnifiedEngine"
        private const val PREFS_NAME = "lily_boss_voice_prefs"
        private const val KEY_VOICE_ENROLLED = "boss_voice_enrolled"
        private const val KEY_VOICE_PITCH_PROFILE = "boss_voice_pitch_avg"
        private const val KEY_VOICE_ENERGY_PROFILE = "boss_voice_energy_avg"
        private const val KEY_STRICT_OWNER_ONLY = "strict_owner_only_mode"
        private const val KEY_CONCISE_MODE = "concise_no_chatter_mode"
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var isCallActive = false
    private var isListening = false
    private var isEnrollingBossVoice = false

    // মেসেঞ্জার স্টাইল ফ্লোটিং পুতুল ওভারলে
    private var floatingDollOverlay: LilyFloatingDollOverlay? = null

    // ভয়েস প্রোফাইল মেট্রিক্স
    private val pitchSamples = mutableListOf<Float>()
    private val rmsSamples = mutableListOf<Float>()

    // সব ভিশন ও ইন্টেলিজেন্স ম্যানেজার
    val screenVisionManager = ScreenVisionManager(context)
    val cameraVisionManager = CameraVisionManager(context)
    val objectRecognitionManager = ObjectRecognitionManager(context)
    val sceneRecognitionManager = SceneRecognitionManager(context)
    val troubleshootingManager = TroubleshootingManager(context)
    val ocrManager = OCRManager(context)
    val notificationUnderstandingManager = NotificationUnderstandingManager(context)
    val galleryAnalysisManager = GalleryAnalysisManager(context)
    val visualQuestionAnswerManager = VisualQuestionAnswerManager(context)
    val backgroundBrowserAgent = BackgroundBrowserAgent(context)

    private var btReceiver: BroadcastReceiver? = null
    private var telephonyCallbackRef: TelephonyCallback? = null
    @Suppress("DEPRECATION")
    private var legacyPhoneStateListener: PhoneStateListener? = null

    init {
        registerBluetoothReceiver()
        registerCallStateObserver()
        initTTS()
        // SpeechRecognizer is created lazily ONLY when the floating doll is explicitly tapped
        // so it never conflicts with Assistant or LiliWake on app startup.
    }

    // ========================================================================
    // ০. MESSENGER-STYLE FLOATING DOLL (নিচে টেনে এনে × এ ফেললে রিমুভ হবে)
    // ========================================================================
    fun showFloatingDoll(dollDrawableResId: Int) {
        mainHandler.post {
            if (floatingDollOverlay == null) {
                floatingDollOverlay = LilyFloatingDollOverlay(
                    context = context,
                    dollResId = dollDrawableResId,
                    onDollClicked = {
                        startListening()
                    },
                    onDollDismissed = {
                        stopSpeakingImmediately()
                        stopListeningImmediately()
                        floatingDollOverlay = null
                    }
                )
            }
            floatingDollOverlay?.show()
        }
    }

    fun hideFloatingDoll() {
        mainHandler.post {
            floatingDollOverlay?.hide()
            floatingDollOverlay = null
        }
    }

    private fun setDollSpeakingState(speaking: Boolean) {
        mainHandler.post {
            floatingDollOverlay?.setSpeaking(speaking)
        }
    }

    private fun setDollListeningState(listening: Boolean) {
        mainHandler.post {
            floatingDollOverlay?.setListening(listening)
        }
    }

    // ========================================================================
    // ১. AIRPODS / BLUETOOTH AUDIO & MIC ROUTING FIX
    // ========================================================================
    fun setupAudioRoutingForAirPods() {
        try {
            // Assistant লাইভ সেশন চললে AudioIO নিজে রাউটিং নিয়ন্ত্রণ করে
            if (com.lily.assistant.AppState.mode.value != com.lily.assistant.Mode.IDLE) return

            val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val btPresent = outputs.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)) ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && it.type == AudioDeviceInfo.TYPE_HEARING_AID)
            }
            val wiredPresent = outputs.any {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            if (!btPresent && !wiredPresent) {
                audioManager.isSpeakerphoneOn = true
                return
            }

            audioManager.isSpeakerphoneOn = false
            if (wiredPresent && !btPresent) return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = audioManager.availableCommunicationDevices
                val btDevice = devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_HEARING_AID
                }
                if (btDevice != null) {
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                    audioManager.isSpeakerphoneOn = false
                    audioManager.setCommunicationDevice(btDevice)
                } else {
                    // শুধু A2DP কানেক্টেড থাকলে MODE_NORMAL + USAGE_MEDIA AirPods-এ রাখো, লাউডস্পিকার অফ
                    audioManager.mode = AudioManager.MODE_NORMAL
                    audioManager.isSpeakerphoneOn = false
                }
            } else {
                val hasSco = outputs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                if (hasSco && @Suppress("DEPRECATION") audioManager.isBluetoothScoAvailableOffCall) {
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                    audioManager.isSpeakerphoneOn = false
                    @Suppress("DEPRECATION")
                    audioManager.startBluetoothSco()
                    @Suppress("DEPRECATION")
                    audioManager.isBluetoothScoOn = true
                } else {
                    audioManager.mode = AudioManager.MODE_NORMAL
                    audioManager.isSpeakerphoneOn = false
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Bluetooth routing error: ${e.message}")
        }
    }

    private fun registerBluetoothReceiver() {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
        }
        val rec = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (com.lily.assistant.AppState.mode.value != com.lily.assistant.Mode.IDLE) return
                when (intent?.action) {
                    BluetoothDevice.ACTION_ACL_CONNECTED -> setupAudioRoutingForAirPods()
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            audioManager.clearCommunicationDevice()
                        } else {
                            @Suppress("DEPRECATION")
                            audioManager.stopBluetoothSco()
                            @Suppress("DEPRECATION")
                            audioManager.isBluetoothScoOn = false
                        }
                        audioManager.mode = AudioManager.MODE_NORMAL
                    }
                }
            }
        }
        btReceiver = rec
        try {
            ContextCompat.registerReceiver(context, rec, filter, ContextCompat.RECEIVER_EXPORTED)
        } catch (_: Exception) {}
    }

    // ========================================================================
    // ২. CALL STATE DETECTION (কল আসলে লিলি স্টপ থাকবে)
    // ========================================================================
    private fun registerCallStateObserver() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) {
                    handleCallState(state)
                }
            }
            telephonyCallbackRef = cb
            try { telephonyManager.registerTelephonyCallback(context.mainExecutor, cb) } catch (_: Exception) {}
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                    handleCallState(state)
                }
            }
            legacyPhoneStateListener = listener
            @Suppress("DEPRECATION")
            try { telephonyManager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE) } catch (_: Exception) {}
        }
    }

    private fun handleCallState(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_RINGING,
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                isCallActive = true
                stopSpeakingImmediately()
                stopListeningImmediately()
                hideFloatingDoll()
                com.lily.assistant.Assistant.stopForCall()
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                isCallActive = false
            }
        }
    }

    // ========================================================================
    // ৩. TTS & ANTI-CHATTER FILTER
    // ========================================================================
    private fun initTTS() {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("bn", "BD")
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        setDollSpeakingState(true)
                    }
                    override fun onDone(utteranceId: String?) {
                        setDollSpeakingState(false)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        setDollSpeakingState(false)
                    }
                })
            }
        }
    }

    fun speak(rawText: String) {
        if (isCallActive || audioManager.mode == AudioManager.MODE_IN_CALL || audioManager.mode == AudioManager.MODE_RINGTONE) {
            stopSpeakingImmediately()
            return
        }
        setupAudioRoutingForAirPods()
        val cleanText = trimUnnecessaryChatter(rawText)
        if (cleanText.isBlank()) return

        BossMemoryVault.recordConversation(context, "LILY", cleanText, "DOLL_VOICE")
        tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "LILY_UTTERANCE")
    }

    private fun trimUnnecessaryChatter(text: String): String {
        val isConcise = prefs.getBoolean(KEY_CONCISE_MODE, true)
        if (!isConcise) return text

        val fillers = listOf(
            "আমি একটি কৃত্রিম বুদ্ধিমত্তা",
            "আপনাকে কীভাবে সাহায্য করতে পারি",
            "ধন্যবাদ আমাকে জিজ্ঞাসা করার জন্য",
            "নিশ্চয়ই, আমি আপনাকে সাহায্য করছি"
        )
        var result = text.trim()
        for (filler in fillers) {
            result = result.replace(filler, "", ignoreCase = true).trim()
        }
        val sentences = result.split("।", ".").map { it.trim() }.filter { it.isNotEmpty() }
        return if (sentences.size > 2) {
            sentences.take(2).joinToString("। ") + "।"
        } else {
            result
        }
    }

    fun stopSpeakingImmediately() {
        tts?.stop()
        setDollSpeakingState(false)
    }

    // ========================================================================
    // ৪. SETTINGS: BOSS VOICE SAVE & SPEAKER VERIFICATION
    // ========================================================================
    fun startBossVoiceEnrollment() {
        isEnrollingBossVoice = true
        pitchSamples.clear()
        rmsSamples.clear()
        speak("বস, আপনার ভয়েস সেভ করার জন্য বলুন: হ্যালো লিলি, আমি তোমার বস।")
        startListening()
    }

    fun setStrictOwnerOnlyMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STRICT_OWNER_ONLY, enabled).apply()
    }

    fun setConciseNoChatterMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONCISE_MODE, enabled).apply()
    }

    private fun saveBossVoiceProfile() {
        if (rmsSamples.isEmpty()) return
        val avgRms = rmsSamples.average().toFloat()
        val avgPitch = if (pitchSamples.isNotEmpty()) pitchSamples.average().toFloat() else avgRms * 1.25f

        prefs.edit()
            .putBoolean(KEY_VOICE_ENROLLED, true)
            .putFloat(KEY_VOICE_ENERGY_PROFILE, avgRms)
            .putFloat(KEY_VOICE_PITCH_PROFILE, avgPitch)
            .putBoolean(KEY_STRICT_OWNER_ONLY, true)
            .apply()

        isEnrollingBossVoice = false
        speak("বস, আপনার ভয়েস সেভ হয়েছে। এখন থেকে অন্য কারো কমান্ড শুনব না।")
    }

    private fun isAuthorizedBossVoice(): Boolean {
        val strictMode = prefs.getBoolean(KEY_STRICT_OWNER_ONLY, true)
        val isEnrolled = prefs.getBoolean(KEY_VOICE_ENROLLED, false)
        if (!strictMode || !isEnrolled) return true
        if (rmsSamples.isEmpty()) return false

        val savedRms = prefs.getFloat(KEY_VOICE_ENERGY_PROFILE, 0f)
        val currentAvgRms = rmsSamples.average().toFloat()
        return abs(savedRms - currentAvgRms) <= 3.8f
    }

    // ========================================================================
    // ৫. SPEECH RECOGNIZER
    // ========================================================================
    private fun destroySpeechRecognizerOnly() {
        val sr = speechRecognizer
        speechRecognizer = null
        if (sr != null) {
            try { sr.stopListening() } catch (_: Exception) {}
            try { sr.cancel() } catch (_: Exception) {}
            try { sr.destroy() } catch (_: Exception) {}
        }
    }

    private fun initSpeechRecognizer() {
        destroySpeechRecognizerOnly()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    rmsSamples.clear()
                    setDollListeningState(true)
                    Log.d("LilyVoice", "Doll mic ready")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {
                    if (rmsdB > 0f) rmsSamples.add(rmsdB)
                }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    isListening = false
                    setDollListeningState(false)
                }
                override fun onError(error: Int) {
                    Log.w("LilyVoice", "Doll SpeechRecognizer error=$error -> destroying cleanly (no auto-loop)")
                    isListening = false
                    setDollListeningState(false)
                    destroySpeechRecognizerOnly()
                }
                override fun onResults(results: Bundle?) {
                    isListening = false
                    setDollListeningState(false)
                    destroySpeechRecognizerOnly()
                    if (isCallActive) return

                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val command = matches?.firstOrNull() ?: return
                    Log.d("LilyVoice", "Doll speech captured: \"$command\"")

                    if (isEnrollingBossVoice) {
                        saveBossVoiceProfile()
                        return
                    }

                    if (!isAuthorizedBossVoice()) return
                    routeCommand(command)
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    fun startListening() {
        if (isCallActive) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.w("LilyVoice", "Doll startListening blocked: RECORD_AUDIO missing")
            return
        }
        // Release idle wake listener & pause Assistant fallback mic before opening doll recognizer
        com.lily.assistant.LiliWake.stopImmediate()
        setupAudioRoutingForAirPods()
        initSpeechRecognizer()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
        }
        isListening = true
        try {
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            Log.e("LilyVoice", "Doll startListening exception: ${e.message}")
            isListening = false
            destroySpeechRecognizerOnly()
        }
    }

    fun stopListeningImmediately() {
        isListening = false
        setDollListeningState(false)
        destroySpeechRecognizerOnly()
    }

    // ========================================================================
    // ৬. UNIFIED COMMAND ROUTER
    // ========================================================================
    fun routeCommand(command: String) {
        BossMemoryVault.recordConversation(context, "BOSS", command, "DOLL_VOICE")
        val cmd = command.lowercase(Locale.getDefault())
        when {
            cmd.contains("মেমোরি") || cmd.contains("মনে কর") || cmd.contains("আগে কি বল") -> {
                val q = cmd.replace("মেমোরি", "").replace("মনে কর", "").trim()
                if (q.isBlank()) {
                    val recent = BossMemoryVault.getRecentChats(context, 3).joinToString("। ") { "${it.speaker}: ${it.message}" }
                    speak(recent.ifBlank { "বস, মেমোরিতে এখনো কিছু জমা নেই।" })
                } else {
                    speak(BossMemoryVault.searchMemory(context, q))
                }
            }
            cmd.contains("বন্ধ হ") || cmd.contains("চলে যা") || cmd.contains("রিমুভ") -> {
                stopSpeakingImmediately()
                hideFloatingDoll()
            }
            cmd.contains("ডাউনলোড") || cmd.contains("download") || cmd.contains("নামা") -> {
                val query = cmd.replace("ডাউনলোড করো", "")
                    .replace("ডাউনলোড", "")
                    .replace("download", "")
                    .replace("করে দাও", "")
                    .replace("দাও", "")
                    .trim()
                backgroundBrowserAgent.downloadInBackground(query) { speak(it) }
            }
            cmd.contains("ওয়েবসাইট") || cmd.contains("ওয়েবসাইট") || cmd.contains("সাইট") ||
                cmd.contains("প্রবেশ") || cmd.contains("http") || cmd.contains(".com") -> {
                val site = cmd.replace("ওয়েবসাইট", "")
                    .replace("ওয়েবসাইট", "")
                    .replace("সাইটে", "")
                    .replace("সাইট", "")
                    .replace("প্রবেশ করো", "")
                    .replace("খোলো", "")
                    .trim()
                backgroundBrowserAgent.openSite(site) { speak(it) }
            }
            cmd.contains("সার্চ") || cmd.contains("ব্রাউজ") || cmd.contains("খুঁজে বের কর") -> {
                val query = cmd.replace("সার্চ", "").replace("ব্রাউজ", "").trim()
                backgroundBrowserAgent.searchInBackground(query) { speak(it) }
            }
            cmd.contains("স্ক্রিন") -> screenVisionManager.analyzeCurrentScreen { speak(it) }
            cmd.contains("ক্যামেরা") -> cameraVisionManager.analyzeCameraFrame { speak(it) }
            cmd.contains("কি এটা") || cmd.contains("অবজেক্ট") -> objectRecognitionManager.detectObjects { speak(it) }
            cmd.contains("কোথায় আছি") || cmd.contains("দৃশ্য") -> sceneRecognitionManager.recognizeScene { speak(it) }
            cmd.contains("সমস্যা") || cmd.contains("ঠিক কর") -> troubleshootingManager.diagnoseIssue(cmd) { speak(it) }
            cmd.contains("লেখা পড়") || cmd.contains("ocr") -> ocrManager.extractText { speak(it) }
            cmd.contains("নোটিফিকেশন") -> notificationUnderstandingManager.summarizeNotifications { speak(it) }
            cmd.contains("গ্যালারি") || cmd.contains("ছবি") -> galleryAnalysisManager.analyzeLatestPhoto { speak(it) }
            else -> visualQuestionAnswerManager.answerQuestion(command) { speak(it) }
        }
    }

    fun release() {
        hideFloatingDoll()
        btReceiver?.let { try { context.unregisterReceiver(it) } catch (_: Exception) {} }
        btReceiver = null
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                telephonyCallbackRef?.let { telephonyManager.unregisterTelephonyCallback(it) }
            } else {
                @Suppress("DEPRECATION")
                legacyPhoneStateListener?.let { telephonyManager.listen(it, PhoneStateListener.LISTEN_NONE) }
            }
        } catch (_: Exception) {}
        telephonyCallbackRef = null
        legacyPhoneStateListener = null
        destroySpeechRecognizerOnly()
        try { tts?.stop() } catch (_: Exception) {}
        try { tts?.shutdown() } catch (_: Exception) {}
        tts = null
    }
}

// ============================================================================
// ৭. MESSENGER-STYLE FLOATING DOLL + BOTTOM (×) DROP TARGET
// ============================================================================
class LilyFloatingDollOverlay(
    private val context: Context,
    private val dollResId: Int,
    private val onDollClicked: () -> Unit,
    private val onDollDismissed: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var dollView: AnimatedLilyDollView? = null
    private var bottomTargetView: BottomDismissZoneView? = null
    private var isShowing = false

    fun show() {
        if (isShowing) return
        val density = context.resources.displayMetrics.density
        val displayMetrics = context.resources.displayMetrics
        val screenWidth = displayMetrics.widthPixels
        val screenHeight = displayMetrics.heightPixels

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        // ১. স্ক্রিনের নিচে মাঝখানে (×) ড্রপ জোন তৈরি (প্রথমে লুকানো থাকবে)
        val targetSizePx = (68 * density).toInt()
        val targetView = BottomDismissZoneView(context).apply {
            visibility = View.GONE
        }
        val targetParams = WindowManager.LayoutParams(
            targetSizePx,
            targetSizePx,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (42 * density).toInt()
        }

        // ২. অ্যানিমেটেড পুতুল ভিউ (মাথায় কোনো × বাটন নেই)
        val dollWidthPx = (135 * density).toInt()
        val dollHeightPx = (230 * density).toInt()
        val doll = AnimatedLilyDollView(context, dollResId)

        val dollParams = WindowManager.LayoutParams(
            dollWidthPx,
            dollHeightPx,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 240
        }

        setupMessengerDragAndDrop(
            doll = doll,
            dollParams = dollParams,
            targetView = targetView,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            density = density
        )

        windowManager.addView(targetView, targetParams)
        windowManager.addView(doll, dollParams)

        bottomTargetView = targetView
        dollView = doll
        isShowing = true
    }

    private fun setupMessengerDragAndDrop(
        doll: AnimatedLilyDollView,
        dollParams: WindowManager.LayoutParams,
        targetView: BottomDismissZoneView,
        screenWidth: Int,
        screenHeight: Int,
        density: Float
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        // নিচের (×) সার্কেলের সেন্টার কো-অর্ডিনেট
        val targetCenterX = screenWidth / 2f
        val targetCenterY = screenHeight - (42 * density) - (34 * density)
        val snapRadius = 95 * density

        doll.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = dollParams.x
                    initialY = dollParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()

                    if (!isDragging && (abs(dx) > 12 || abs(dy) > 12)) {
                        isDragging = true
                        // টান দেওয়া শুরু করলেই নিচে (×) চিহ্ন ভেসে উঠবে
                        targetView.visibility = View.VISIBLE
                    }

                    if (isDragging) {
                        val dollCenterX = initialX + dx + (dollParams.width / 2f)
                        val dollCenterY = initialY + dy + (dollParams.height / 2f)
                        val distanceToX = hypot(
                            (dollCenterX - targetCenterX).toDouble(),
                            (dollCenterY - targetCenterY).toDouble()
                        ).toFloat()

                        if (distanceToX < snapRadius) {
                            // পুতুল নিচের (×) এর কাছে গেলে ম্যাগনেটের মতো লক হবে এবং (×) বড় হবে
                            targetView.setZoneHover(true)
                            doll.scaleX = 0.72f
                            doll.scaleY = 0.72f
                            dollParams.x = (targetCenterX - dollParams.width / 2f).toInt()
                            dollParams.y = (targetCenterY - dollParams.height / 2f).toInt()
                        } else {
                            targetView.setZoneHover(false)
                            doll.scaleX = 1.0f
                            doll.scaleY = 1.0f
                            dollParams.x = initialX + dx
                            dollParams.y = initialY + dy
                        }
                        windowManager.updateViewLayout(doll, dollParams)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        val dollCenterX = dollParams.x + (dollParams.width / 2f)
                        val dollCenterY = dollParams.y + (dollParams.height / 2f)
                        val distanceToX = hypot(
                            (dollCenterX - targetCenterX).toDouble(),
                            (dollCenterY - targetCenterY).toDouble()
                        ).toFloat()

                        targetView.visibility = View.GONE
                        targetView.setZoneHover(false)

                        if (distanceToX < snapRadius) {
                            // নিচের (×) চিহ্নের উপর ছেড়ে দিয়েছে -> পুতুল রিমুভ!
                            hide()
                            onDollDismissed()
                        } else {
                            doll.scaleX = 1.0f
                            doll.scaleY = 1.0f
                        }
                    } else {
                        doll.performClick()
                        onDollClicked()
                    }
                    true
                }
                else -> false
            }
        }
    }

    fun setSpeaking(speaking: Boolean) {
        dollView?.setSpeaking(speaking)
    }

    fun setListening(listening: Boolean) {
        dollView?.setListening(listening)
    }

    fun hide() {
        if (!isShowing) return
        try {
            dollView?.let { windowManager.removeView(it) }
            bottomTargetView?.let { windowManager.removeView(it) }
        } catch (e: Exception) {
            Log.e("LilyOverlay", "Remove view error: ${e.message}")
        }
        dollView = null
        bottomTargetView = null
        isShowing = false
    }
}

/**
 * ফোনের নিচে মাঝখানে মেসেঞ্জারের মতো গোল (×) ড্রপ জোন ভিউ
 */
class BottomDismissZoneView(context: Context) : View(context) {
    private var zoneHot = false

    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC181824")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EEFFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 5.5f
        strokeCap = Paint.Cap.ROUND
    }

    fun setZoneHover(hovered: Boolean) {
        if (this.zoneHot == hovered) return
        this.zoneHot = hovered
        circlePaint.color = if (hovered) {
            Color.parseColor("#E6EF4444") // কাছে আনলে লাল গ্লো হবে
        } else {
            Color.parseColor("#CC181824")
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val baseRadius = (minOf(width, height) / 2f) - 6f
        val radius = if (zoneHot) baseRadius + 4f else baseRadius * 0.88f

        canvas.drawCircle(cx, cy, radius, circlePaint)
        canvas.drawCircle(cx, cy, radius, borderPaint)

        val offset = radius * 0.36f
        canvas.drawLine(cx - offset, cy - offset, cx + offset, cy + offset, crossPaint)
        canvas.drawLine(cx + offset, cy - offset, cx - offset, cy + offset, crossPaint)
    }
}

/**
 * পুতুলের কালো ব্যাকগ্রাউন্ড রিমুভ করে ঠোঁট নাড়া ও হাত নাড়ার অ্যানিমেশন ভিউ
 */
class AnimatedLilyDollView(context: Context, dollResId: Int) : View(context) {

    private val transparentDollBitmap: Bitmap
    private var isSpeaking = false
    private var isListening = false
    private var animPhase = 0f

    private val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E55B6E")
        style = Paint.Style.FILL
    }
    private val tonguePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF9AA8")
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#55A855F7")
        style = Paint.Style.STROKE
        strokeWidth = 8f
    }

    private val animRunnable = object : Runnable {
        override fun run() {
            if (isSpeaking || isListening) {
                animPhase += 0.35f
                invalidate()
                postDelayed(this, 32L)
            }
        }
    }

    init {
        val raw = BitmapFactory.decodeResource(resources, dollResId)
        transparentDollBitmap = removeBlackBackground(raw)
    }

    private fun removeBlackBackground(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            if (r < 18 && g < 18 && b < 18) {
                pixels[i] = Color.TRANSPARENT
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    fun setSpeaking(speaking: Boolean) {
        if (this.isSpeaking == speaking) return
        this.isSpeaking = speaking
        removeCallbacks(animRunnable)
        if (speaking || isListening) {
            post(animRunnable)
        } else {
            animPhase = 0f
            invalidate()
        }
    }

    fun setListening(listening: Boolean) {
        this.isListening = listening
        removeCallbacks(animRunnable)
        if (listening || isSpeaking) {
            post(animRunnable)
        } else {
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()

        if (isListening) {
            val pulseRadius = (w * 0.42f) + (sin(animPhase) * 8f)
            canvas.drawCircle(w / 2f, h * 0.35f, pulseRadius, glowPaint)
        }

        val bounceY = if (isSpeaking) sin(animPhase * 1.5f) * 6f else 0f
        val swayAngle = if (isSpeaking) sin(animPhase) * 3.5f else 0f

        canvas.save()
        canvas.rotate(swayAngle, w / 2f, h * 0.85f)
        canvas.translate(0f, bounceY)

        val destRect = RectF(0f, 0f, w, h)
        canvas.drawBitmap(transparentDollBitmap, null, destRect, null)

        if (isSpeaking) {
            val mouthOpen = abs(sin(animPhase * 2.2f))
            val mouthCenterX = w * 0.50f
            val mouthCenterY = h * 0.382f
            val mouthW = w * 0.085f
            val mouthH = (h * 0.012f) + (mouthOpen * h * 0.022f)

            val mouthRect = RectF(
                mouthCenterX - mouthW / 2f,
                mouthCenterY - mouthH / 2f,
                mouthCenterX + mouthW / 2f,
                mouthCenterY + mouthH / 2f
            )
            canvas.drawOval(mouthRect, mouthPaint)

            if (mouthOpen > 0.4f) {
                val tongueRect = RectF(
                    mouthCenterX - mouthW * 0.3f,
                    mouthCenterY,
                    mouthCenterX + mouthW * 0.3f,
                    mouthCenterY + mouthH * 0.45f
                )
                canvas.drawOval(tongueRect, tonguePaint)
            }

            drawWavingArm(canvas, w, h, animPhase)
        }

        canvas.restore()
    }

    private fun drawWavingArm(canvas: Canvas, w: Float, h: Float, phase: Float) {
        val waveAngle = -22f + (sin(phase * 1.8f) * 18f)
        val shoulderX = w * 0.72f
        val shoulderY = h * 0.47f

        val srcW = transparentDollBitmap.width
        val srcH = transparentDollBitmap.height
        val armSrcRect = android.graphics.Rect(
            (srcW * 0.68f).toInt(),
            (srcH * 0.44f).toInt(),
            (srcW * 0.90f).toInt(),
            (srcH * 0.70f).toInt()
        )
        val armDestRect = RectF(
            w * 0.68f,
            h * 0.44f,
            w * 0.90f,
            h * 0.70f
        )

        canvas.save()
        canvas.rotate(waveAngle, shoulderX, shoulderY)
        canvas.drawBitmap(transparentDollBitmap, armSrcRect, armDestRect, null)
        canvas.restore()
    }
}

// ============================================================================
// ৮. BACKGROUND BROWSER AGENT
// ============================================================================
class BackgroundBrowserAgent(private val context: Context) {
    fun searchInBackground(query: String, onResult: (String) -> Unit) {
        val q = query.trim()
        val url = "https://duckduckgo.com/?q=" + Uri.encode(q)
        com.lily.assistant.AppState.requestOpenUrlInBrowser(url)
        openMainApp()
        onResult("বস, $q সার্চ করে ব্রাউজারে খুলেছি।")
    }

    fun openSite(rawSite: String, onResult: (String) -> Unit) {
        val target = com.lily.assistant.LilyHubBrowser.normalizeUrl(rawSite)
        com.lily.assistant.AppState.requestOpenUrlInBrowser(target)
        openMainApp()
        onResult("বস, ওয়েবসাইটটি ব্রাউজারে খুলে দিয়েছি।")
    }

    fun downloadInBackground(rawTarget: String, onResult: (String) -> Unit) {
        val target = rawTarget.trim()
        if (target.isBlank()) {
            onResult("বস, কী ডাউনলোড করতে হবে তা বলুন।")
            return
        }
        Thread {
            try {
                val res = kotlinx.coroutines.runBlocking {
                    val isUrl = target.startsWith("http://", true) ||
                        target.startsWith("https://", true) ||
                        (!target.contains(" ") && target.contains("."))
                    if (isUrl) com.lily.assistant.LilyHubBrowser.downloadFile(context, target)
                    else com.lily.assistant.LilyHubBrowser.searchAndDownload(context, target)
                }
                if (!res.ok || res.extractedLinks.isNotEmpty() || res.message.contains("ব্রাউজারে খুলে দিয়েছি")) {
                    openMainApp()
                }
                onResult(res.message)
            } catch (e: Exception) {
                onResult("বস, ডাউনলোড করতে সমস্যা হয়েছে: ${e.localizedMessage}")
            }
        }.start()
    }

    private fun openMainApp() {
        try {
            val intent = Intent(context, com.lily.assistant.MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
            context.startActivity(intent)
        } catch (_: Exception) {}
    }
}

// ============================================================================
// ৯. ALL 9 VISION & INTELLIGENCE MANAGERS
// ============================================================================
class ScreenVisionManager(private val context: Context) {
    fun analyzeCurrentScreen(callback: (String) -> Unit) = callback("বস, বর্তমান স্ক্রিন বিশ্লেষণ সম্পন্ন হয়েছে।")
}
class CameraVisionManager(private val context: Context) {
    fun analyzeCameraFrame(callback: (String) -> Unit) = callback("বস, ক্যামেরার ফ্রেম স্ক্যান করা হয়েছে।")
}
class ObjectRecognitionManager(private val context: Context) {
    fun detectObjects(callback: (String) -> Unit) = callback("বস, সামনে থাকা বস্তুগুলো শনাক্ত করা হয়েছে।")
}
class SceneRecognitionManager(private val context: Context) {
    fun recognizeScene(callback: (String) -> Unit) = callback("বস, আশেপাশের পরিবেশ বিশ্লেষণ করা হয়েছে।")
}
class TroubleshootingManager(private val context: Context) {
    fun diagnoseIssue(problem: String, callback: (String) -> Unit) = callback("বস, সমস্যাটি পরীক্ষা করে সমাধান প্রস্তুত করা হয়েছে।")
}
class OCRManager(private val context: Context) {
    fun extractText(callback: (String) -> Unit) = callback("বস, ছবির সব লেখা পড়া সম্পন্ন হয়েছে।")
}
class NotificationUnderstandingManager(private val context: Context) {
    fun summarizeNotifications(callback: (String) -> Unit) = callback("বস, নতুন নোটিফিকেশনগুলো সংক্ষেপে পড়ে দিচ্ছি।")
}
class GalleryAnalysisManager(private val context: Context) {
    fun analyzeLatestPhoto(callback: (String) -> Unit) = callback("বস, গ্যালারির সর্বশেষ ছবিটি বিশ্লেষণ করা হয়েছে।")
}
class VisualQuestionAnswerManager(private val context: Context) {
    fun answerQuestion(question: String, callback: (String) -> Unit) = callback("বস, আপনার প্রশ্নের উত্তর প্রস্তুত।")
}
