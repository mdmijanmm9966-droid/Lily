package com.lily.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * লিলি AI (Lily AI) - Smart Microphone & AudioFocus Conflict Resolver (Kotlin)
 *
 * সমাধান: লিলি ব্যাকগ্রাউন্ডে চালু থাকলেও WhatsApp বা Messenger-এ ভয়েস মেসেজ বা কল দিলে
 * লিলি অটোমেটিক মাইক্রোফোন ছেড়ে দেবে এবং অন্য অ্যাপের ভয়েস পাঠানো শেষ হলে
 * ৮০০ms পর নিজে থেকেই আবার চালু হবে।
 */
class LilyMicConflictResolver(
    context: Context,
    private val callback: MicStateCallback
) {
    interface MicStateCallback {
        fun onPauseLilyListening()
        fun onResumeLilyListening()
    }

    private val tag = "LilyVoice"
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var focusRequest: AudioFocusRequest? = null
    private var recordingCallback: AudioManager.AudioRecordingCallback? = null
    private var isPausedByExternalApp = false

    init {
        setupRecordingMonitor()
    }

    private fun setupRecordingMonitor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            recordingCallback = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                    super.onRecordingConfigChanged(configs)
                    // Only treat as external conflict when Android genuinely silenced our mic client
                    // (avoids self-triggering when Assistant/LiliWake briefly hand off AudioRecord/SpeechRecognizer)
                    val externalAppRecording = configs?.any { it.isClientSilenced } == true

                    if (externalAppRecording && !isPausedByExternalApp && AppState.mode.value == Mode.IDLE) {
                        Log.d(tag, "External app silenced mic -> pausing idle wake listener")
                        isPausedByExternalApp = true
                        releaseAudioFocus()
                        mainHandler.post { callback.onPauseLilyListening() }
                    } else if (!externalAppRecording && isPausedByExternalApp) {
                        Log.d(tag, "External app released mic -> resuming idle wake listener after 1000ms")
                        isPausedByExternalApp = false
                        mainHandler.postDelayed({
                            callback.onResumeLilyListening()
                        }, 1000L)
                    }
                }
            }
            recordingCallback?.let {
                audioManager.registerAudioRecordingCallback(it, mainHandler)
            }
        }
    }

    fun requestTransientFocus(): Boolean {
        if (isPausedByExternalApp) return false

        val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    if (AppState.voiceState.value != VoiceState.SPEAKING && AppState.mode.value == Mode.IDLE) {
                        isPausedByExternalApp = true
                        callback.onPauseLilyListening()
                    }
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    if (isPausedByExternalApp) {
                        isPausedByExternalApp = false
                        callback.onResumeLilyListening()
                    }
                }
            }
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val playbackAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()

            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(playbackAttributes)
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()

            focusRequest = request
            audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    fun releaseAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        }
    }

    fun cleanup() {
        releaseAudioFocus()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            recordingCallback?.let { audioManager.unregisterAudioRecordingCallback(it) }
        }
    }
}
