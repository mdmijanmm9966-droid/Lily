package com.lily.assistant

import android.content.Context
import android.app.Notification
import android.service.notification.StatusBarNotification

/**
 * নোটিফিকেশন বুঝে বাংলায় সংক্ষেপ/বিভাগ করে দেয়।
 * NotificationListenerService-এর onNotificationPosted(sbn) থেকে parse() ডাকো।
 * দরকার: Notification access পারমিশন (Settings > Notification access)।
 */
object NotificationUnderstandingManager {

    data class Notif(val app: String, val title: String, val text: String, val time: Long)

    private val recent = ArrayDeque<Notif>()

    fun parse(ctx: Context, sbn: StatusBarNotification): Notif? {
        val n = sbn.notification ?: return null
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return null
        val app = try {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString()
        } catch (e: Exception) {
            sbn.packageName
        }
        val item = Notif(app, title, text, sbn.postTime)
        synchronized(recent) {
            recent.addFirst(item)
            while (recent.size > 30) recent.removeLast()
        }
        return item
    }

    fun recentList(): List<Notif> = synchronized(recent) { recent.toList() }

    fun category(n: Notif): String {
        val s = "${n.title} ${n.text}".lowercase()
        return when {
            Regex("otp|verification code|ভেরিফিকেশন|কোড").containsMatchIn(s) -> "OTP/কোড"
            Regex("bkash|nagad|rocket|বিকাশ|নগদ|টাকা|৳|\\btk\\b|balance|payment").containsMatchIn(s) -> "টাকা-পয়সা"
            Regex("missed call|মিসড কল|calling|incoming call").containsMatchIn(s) -> "কল"
            Regex("order|delivery|parcel|অর্ডার|ডেলিভারি").containsMatchIn(s) -> "অর্ডার/ডেলিভারি"
            Regex("message|messenger|whatsapp|sms|মেসেজ").containsMatchIn(s + n.app.lowercase()) -> "মেসেজ"
            else -> "অন্যান্য"
        }
    }

    /** OTP কোড থাকলে বের করে (৪-৮ সংখ্যা)। জোরে পড়ে শোনানোর আগে ভেবে নিও। */
    fun extractOtp(n: Notif): String? =
        Regex("\\b\\d{4,8}\\b").find("${n.title} ${n.text}")?.value

    /** শোনানোর জন্য ছোট বাক্য। OTP-র আসল সংখ্যা বলে না। */
    fun speakable(n: Notif): String {
        val cat = category(n)
        return if (cat == "OTP/কোড") "${n.app} থেকে একটা কোড এসেছে।"
        else "${n.app} থেকে ${cat}: ${n.title} ${n.text}".trim().take(200)
    }

    suspend fun summarize(list: List<Notif> = recentList()): String {
        if (list.isEmpty()) return "নতুন নোটিফিকেশন নেই।"
        val body = list.take(15).joinToString("\n") { "- ${it.app}: ${it.title} ${it.text}" }
        return VisualQuestionAnswerManager.ask(
            null,
            "Summarize these phone notifications, group by importance, mention urgent ones first. Do not read out OTP codes.\n$body"
        )
    }
}
