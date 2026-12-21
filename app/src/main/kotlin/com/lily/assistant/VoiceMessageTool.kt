package com.lily.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.lily.assistant.voice.VoiceMessageSender
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/** Lili-র টুল: কাউকে ভয়েস মেসেজ পাঠানো (WhatsApp / Messenger / শেয়ার)। PhoneTools আগে এখানে পাঠায়। */
object VoiceMessageTool {
    private val main = Handler(Looper.getMainLooper())
    private var sender: VoiceMessageSender? = null

    private fun ok(m: String) = JSONObject().put("result", m)
    private fun err(m: String) = JSONObject().put("error", m)

    fun declare(arr: JSONArray, behavior: String?) {
        arr.put(
            PhoneTools.fn(
                "send_voice_message",
                "Send a VOICE message to someone. The text is spoken into a voice clip and shared to WhatsApp or Messenger. " +
                    "Use it when the user says 'send a voice message / ভয়েস মেসেজ পাঠাও'. The chat app opens; then help the user pick the contact if needed.",
                behavior,
                mapOf(
                    "text" to ("STRING" to "what the voice message should say"),
                    "app" to ("STRING" to "whatsapp|messenger|auto"),
                    "to" to ("STRING" to "contact name, or phone number with country code (e.g. 8801XXXXXXXXX); may be empty")
                ),
                listOf("text")
            )
        )
    }

    fun handle(ctx: Context, name: String, a: JSONObject): JSONObject? {
        if (name != "send_voice_message") return null
        val text = a.optString("text").trim()
        if (text.isEmpty()) return err("no text for the voice message")
        val app = a.optString("app").lowercase().trim().ifEmpty { "auto" }
        val to = a.optString("to").trim()
        val appCtx = ctx.applicationContext

        thread(name = "lili-voice-msg", isDaemon = true) {
            try {
                sender?.release()
                val s = VoiceMessageSender(appCtx)
                sender = s
                Thread.sleep(1500)   // TTS engine needs a moment to start
                val cb = object : VoiceMessageSender.Callback {
                    override fun onStatus(message: String) { AppState.status.value = message }
                    override fun onVoiceReady(audioFile: File) {
                        main.post { s.sendVoiceFile(audioFile, app, to, this) }
                    }
                    override fun onSent(targetApp: String, recipient: String?, audioFile: File) {
                        AppState.status.value = "✅ ভয়েস মেসেজ প্রস্তুত: $targetApp"
                    }
                    override fun onError(error: String) { AppState.status.value = "⚠ $error" }
                }
                s.synthesizeTextToVoiceFile(text, cb)
            } catch (e: Exception) {
                AppState.status.value = "⚠ ভয়েস মেসেজ ত্রুটি: ${e.message}"
            }
        }
        return ok("voice message is being prepared; the chat app will open in a moment. Tell the user to pick the contact and press send if the app asks.")
    }
}
