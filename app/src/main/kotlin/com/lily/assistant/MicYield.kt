package com.lily.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * WhatsApp / Messenger / Telegram ইত্যাদি সামনে এলে লিলি মাইক ছেড়ে দেয় (ঘুমায়), যাতে ওই অ্যাপে ভয়েস মেসেজ রেকর্ড করা যায়।
 * অ্যাপ থেকে বেরোলে ০.৮ সেকেন্ড পর আবার চালু হয়। বন্ধ করতে Prefs "mic_yield" = "0"।
 */
object MicYield {
    private val apps = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "com.facebook.orca", "com.facebook.mlite",
        "org.telegram.messenger", "org.telegram.messenger.web", "com.viber.voip",
        "org.thoughtcrime.securesms", "com.instagram.android", "com.imo.android.imoim",
        "com.google.android.apps.messaging"
    )
    private val main = Handler(Looper.getMainLooper())
    private var yielded = false
    private var wasActive = false
    private var resume: Runnable? = null

    fun cancelForCall() {
        main.post {
            resume?.let { main.removeCallbacks(it) }
            resume = null
            yielded = false
            wasActive = false
        }
    }

    fun onForeground(ctx: Context, pkg: String) {
        if (pkg == "com.android.systemui" || pkg.contains("inputmethod") || pkg.contains("keyboard")) return
        main.post {
            resume?.let { main.removeCallbacks(it) }
            if (pkg in apps) {
                if (!yielded) {
                    val m = AppState.mode.value
                    wasActive = m == Mode.ACTIVE || m == Mode.CONNECTING
                    yielded = true
                    if (wasActive) Assistant.sleep()
                    try { LiliWake.stop() } catch (_: Exception) {}
                }
            } else if (yielded) {
                val r = Runnable {
                    yielded = false
                    try {
                        if (wasActive) Assistant.start(ctx)
                        else if (Prefs.wakeWordOn(ctx) && AppState.mode.value == Mode.IDLE) LiliWake.start(ctx)
                    } catch (_: Exception) {}
                    wasActive = false
                }
                resume = r
                main.postDelayed(r, 800)
            }
        }
    }
}
