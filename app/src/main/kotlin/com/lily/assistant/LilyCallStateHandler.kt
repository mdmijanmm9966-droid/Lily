package com.lily.assistant

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * লিলি (Lily) - স্মার্ট কল গার্ড ও ইনস্ট্যান্ট স্টপ ম্যানেজার:
 * ফোনে কল আসা মাত্র (RINGING / OFFHOOK) লিলির কথা বলা, মাইক, সার্ভিস ও পুতুল সম্পূর্ণ বন্ধ করে দেয়।
 */
class LilyCallStateHandler(
    context: Context,
    private val listener: CallStateCallback
) {
    interface CallStateCallback {
        fun onCallStartedPauseLily()
        fun onCallEndedResumeLily()
    }

    private val tag = "LilyCallHandler"
    private val appContext = context.applicationContext
    private val telephonyManager =
        appContext.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isPausedByCall = false
    private var telephonyCallback: TelephonyCallback? = null

    @Suppress("DEPRECATION")
    private var legacyPhoneListener: PhoneStateListener? = null
    private var callReceiver: BroadcastReceiver? = null

    fun startMonitoring() {
        registerCallBroadcastReceiver()
        val hasPermission = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPermission) {
            Log.w(tag, "READ_PHONE_STATE নেই — Broadcast ও AudioMode দিয়ে কল গার্ড চালু আছে")
            return
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        handleCallState(state)
                    }
                }
                telephonyCallback = callback
                telephonyManager.registerTelephonyCallback(appContext.mainExecutor, callback)
            } else {
                @Suppress("DEPRECATION")
                val phoneListener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        handleCallState(state)
                    }
                }
                legacyPhoneListener = phoneListener
                @Suppress("DEPRECATION")
                telephonyManager.listen(phoneListener, PhoneStateListener.LISTEN_CALL_STATE)
            }
        } catch (e: Exception) {
            Log.e(tag, "Telephony listener error: ${e.message}")
        }
    }

    private fun registerCallBroadcastReceiver() {
        if (callReceiver != null) return
        callReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == TelephonyManager.ACTION_PHONE_STATE_CHANGED) {
                    val stateStr = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                    when (stateStr) {
                        TelephonyManager.EXTRA_STATE_RINGING -> handleCallState(TelephonyManager.CALL_STATE_RINGING)
                        TelephonyManager.EXTRA_STATE_OFFHOOK -> handleCallState(TelephonyManager.CALL_STATE_OFFHOOK)
                        TelephonyManager.EXTRA_STATE_IDLE -> handleCallState(TelephonyManager.CALL_STATE_IDLE)
                    }
                }
            }
        }
        val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
        try {
            ContextCompat.registerReceiver(
                appContext,
                callReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (_: Exception) {}
    }

    private fun handleCallState(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_RINGING,
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                isPausedByCall = true
                mainHandler.post { listener.onCallStartedPauseLily() }
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                if (isPausedByCall) {
                    isPausedByCall = false
                    mainHandler.postDelayed({ listener.onCallEndedResumeLily() }, 600L)
                }
            }
        }
    }

    fun stopMonitoring() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                telephonyCallback?.let { telephonyManager.unregisterTelephonyCallback(it) }
            } else {
                @Suppress("DEPRECATION")
                legacyPhoneListener?.let { telephonyManager.listen(it, PhoneStateListener.LISTEN_NONE) }
            }
            callReceiver?.let { appContext.unregisterReceiver(it) }
            callReceiver = null
        } catch (_: Exception) {}
    }
}

/** Manifest-registered receiver so incoming calls stop Lily instantly even in background. */
class CallStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == TelephonyManager.ACTION_PHONE_STATE_CHANGED) {
            val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
            if (state == TelephonyManager.EXTRA_STATE_RINGING || state == TelephonyManager.EXTRA_STATE_OFFHOOK) {
                Assistant.stopForCall()
            }
        }
    }
}
