package com.lily.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * ভাসমান আইকনের নিয়ন্ত্রক। আগে এটা গোল বাবল ছিল, এখন লিলি পুতুল ([LilyDoll]) দেখায়।
 * লিলির ভয়েস চালু (VoiceService) আর অ্যাপ স্ক্রিনে না থাকলে পুতুল দেখা যায়।
 * ট্যাপ = অ্যাপ খোলে, ধরে রাখলে = মিউট/আনমিউট, টেনে নিচের (×) এ ফেললে বন্ধ।
 */
object Bubble {
    @Volatile var appVisible = true
    @Volatile var serviceUp = false
    private val main = Handler(Looper.getMainLooper())

    fun canDraw(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    /** অবস্থা অনুযায়ী পুতুল দেখায় বা লুকায়। যেকোনো জায়গা থেকে ডাকা যায়। */
    fun sync(ctx: Context) {
        val app = ctx.applicationContext
        main.post {
            if (serviceUp && !appVisible && canDraw(app) && Prefs.bubbleOn(app)) LilyDoll.show(app) else LilyDoll.hide()
        }
    }

    fun refresh() { LilyDoll.refresh() }

    fun hide() { LilyDoll.hide() }
}
