package com.lily.assistant

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs

/** ফোন/অ্যাপের সমস্যা ধরা: দ্রুত স্থানীয় চেক + AI-র ধাপে ধাপে সমাধান। */
object TroubleshootingManager {

    fun quickChecks(ctx: Context): List<String> {
        val warn = mutableListOf<String>()
        val bat = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0) level * 100 / scale else -1
        val status = bat?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        if (pct in 0..15 && !charging) warn.add("ব্যাটারি কম ($pct%)")

        if (!hasInternet(ctx)) warn.add("ইন্টারনেট নেই")

        val freeMb = StatFs(Environment.getDataDirectory().path).availableBytes / (1024 * 1024)
        if (freeMb < 500) warn.add("স্টোরেজ কম ($freeMb MB খালি)")
        return warn
    }

    fun deviceSnapshot(ctx: Context): String {
        val bat = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val freeMb = StatFs(Environment.getDataDirectory().path).availableBytes / (1024 * 1024)
        return "Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, " +
                "battery $level%, internet=${hasInternet(ctx)}, free storage ${freeMb}MB"
    }

    /** সমস্যার বর্ণনা (এবং চাইলে স্ক্রিনশট) দিলে ধাপে ধাপে সমাধান বলে। */
    suspend fun diagnose(ctx: Context, problem: String, screenshot: Bitmap? = null): String {
        val local = quickChecks(ctx)
        val prompt = "User's phone problem: \"$problem\".\n${deviceSnapshot(ctx)}\n" +
                (if (local.isNotEmpty()) "Local checks found: ${local.joinToString("; ")}\n" else "") +
                "Find the most likely cause and give at most 5 simple numbered steps to fix it."
        val ai = VisualQuestionAnswerManager.ask(screenshot, prompt)
        return if (local.isNotEmpty()) "আগে দেখো: ${local.joinToString(", ")}\n\n$ai" else ai
    }

    private fun hasInternet(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
