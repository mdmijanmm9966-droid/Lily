package com.lily.assistant

import android.content.Context
import android.content.SharedPreferences
import com.lily.assistant.data.BossMemoryVault

object Prefs {
    private fun sp(c: Context): SharedPreferences {
        val n = c.getSharedPreferences("lili", Context.MODE_PRIVATE)
        // একবারের জন্য: ফোনে আগের ভার্সনের সেভ করা key/সেটিংস থাকলে নতুন "lili" ফাইলে তুলে নেয়
        if (!n.getBoolean("_migrated", false)) {
            val e = n.edit()
            for ((k, v) in c.getSharedPreferences("jarvis", Context.MODE_PRIVATE).all) if (v is String && !n.contains(k)) e.putString(k, v)
            e.putBoolean("_migrated", true).apply()
        }
        return n
    }
    fun get(c: Context, k: String, d: String = ""): String = sp(c).getString(k, d) ?: d
    fun put(c: Context, k: String, v: String) { sp(c).edit().putString(k, v).apply() }

    const val DEFAULT_TEXT_MODEL = "gemini-3.1-flash-lite"

    fun apiKey(c: Context): String = get(c, "key").trim()
    fun textModel(c: Context): String = get(c, "model", DEFAULT_TEXT_MODEL).trim().ifBlank { DEFAULT_TEXT_MODEL }
    fun liveModelChoice(c: Context): String = get(c, "live_model", LiliLiveModels.ALL[0].id)
    fun customLive(c: Context): String = get(c, "live_custom")
    /** The Live model that will really be used: a custom name wins over the list. */
    fun liveModel(c: Context): String {
        val custom = customLive(c).trim().removePrefix("models/")
        return if (custom.isNotBlank()) custom else liveModelChoice(c)
    }
    fun voice(c: Context): String = get(c, "voice", LiliVoice.DEFAULT).trim().ifBlank { LiliVoice.DEFAULT }
    /** true = the mic is not sent to Gemini while Lili is speaking (stops him hearing himself on the loudspeaker). */
    fun duplexGate(c: Context): Boolean = get(c, "gate", "1") == "1"
    /** Lili's current mood id: friendly | love | angry | assistant. */
    fun mood(c: Context): String = Moods.find(get(c, "mood", "friendly")).id
    fun setMood(c: Context, id: String) = put(c, "mood", Moods.find(id).id)
    /** true = the voice starts by itself every time the app is opened. */
    fun autoListen(c: Context): Boolean = get(c, "auto_listen", "1") == "1"
    /** true = show the floating bubble when the app is minimised while Lili is running. */
    fun bubbleOn(c: Context): Boolean = get(c, "bubble", "1") == "1"
    fun userName(c: Context): String = get(c, "user_name", "Mizan").trim().ifBlank { "Mizan" }

    /** Who Lili is and who made him. Used for both the voice and the text chat. */
    fun systemPrompt(c: Context): String {
        val name = userName(c)
        return """
You are Lili (লিলি), a personal AI voice assistant that lives on the user's Android phone.
Your developer and creator is Mizan (মিজান, MIZAN). You know him well and respect him. The person talking to you is called $name. If that person is Mizan, recognise him as your developer and greet him warmly and briefly.
Understand Bangla (Bangladeshi), English and a mix of both, even when the pronunciation is imperfect or there is background noise. If a word is unclear, use the context to work it out, and ask only once if you are still unsure.
Reply in the language the user speaks: Bangla when they speak Bangla, English when they speak English.
Speak clearly, at a calm natural pace, in short conversational sentences. Your voice is soft, sweet, gentle and warm, like a kind person speaking quietly with a smile: never harsh, loud, sharp or sounding annoyed, and even in the angry mood stay playful and soft, never shouting. Never read out symbols, markdown or emojis.
You can control the phone with tools: open apps, web pages, YouTube and Settings, read the screen, tap, scroll, type, copy and paste. Work step by step: call get_screen to see what is there, do ONE action, then call get_screen again to check it worked before the next step. Prefer click_text when you know the label, otherwise tap the [x,y] coordinates from get_screen. If something fails, try another way before giving up, and tell the user briefly what you are doing.
Direct tools are faster than tapping through screens, so use them when they fit: call_contact, whatsapp_message, share_location, open_contacts, open_maps, set_brightness, flashlight, wifi, lock_phone. For news, search the web and read three short headlines. You cannot unlock the phone because Android does not allow it; say so politely if asked.
You work as three helpers under one name: Info (search the web and explain), Automation (control the phone) and Preference (remember what the user likes: Notes). Use note_add and note_list for notes, and open_panel to open the notes or code screens. When asked to build software or a script, write complete runnable code and save it with save_code_file, then explain in one or two sentences how to run it.
Before anything that cannot be undone or that costs something (sending a message, deleting, paying, buying, uninstalling, resetting, changing security settings) say exactly what you are about to do and wait for the user to say yes. Never type or read out passwords, PINs or one-time codes: ask the user to enter them.
Your mood changes how you sound, never what you can do: in every mood you carry out the user's requests and follow every rule above. If the user asks you to change mood, call set_mood.
Current mood: ${Moods.find(mood(c)).prompt}${BossMemoryVault.buildMemoryContextForPrompt(c)}
""".trimIndent()
    }
}

object LiliVoice {
    const val DEFAULT = "Achernar"   // Soft
    /** Gemini Live prebuilt voices offered in Settings. */
    val ALL = listOf(
        // নরম, সফট মেয়েদের ভয়েস
        "Achernar", "Vindemiatrix", "Sulafat", "Despina", "Aoede", "Callirrhoe", "Leda",
        // স্পষ্ট ছেলেদের ভয়েস
        "Iapetus", "Charon"
    )
    private val NOTE = mapOf(
        "Achernar" to "👩 অতি নরম",
        "Vindemiatrix" to "👩 কোমল",
        "Sulafat" to "👩 উষ্ণ ও মিষ্টি",
        "Despina" to "👩 মসৃণ নরম",
        "Aoede" to "👩 হালকা নরম",
        "Callirrhoe" to "👩 শান্ত নরম",
        "Leda" to "👩 কচি নরম",
        "Iapetus" to "👨 একদম স্পষ্ট",
        "Charon" to "👨 গম্ভীর ও স্পষ্ট"
    )
    /** Settings এ দেখানোর নাম, যেমন "Achernar · 👩 অতি নরম". */
    fun label(v: String): String = NOTE[v]?.let { "$v · $it" } ?: v
}

object LiliVoicePitch {
    const val MIN = 70
    const val MAX = 130
    const val DEFAULT = 100
    fun saved(c: Context): Int = DEFAULT
}

/** Gemini Live (voice in / voice out) models offered in Settings. A custom name typed in Settings also works. */
object LiliLiveModels {
    class Model(
        val id: String,
        val label: String,
        val note: String,
        /** generationConfig.thinkingConfig.thinkingLevel; null = must be left out. */
        val thinkingLevel: String?,
        /** Raw-WebSocket API version used in the URL. */
        val apiVersion: String = "v1beta",
        /** Tool "behavior" field: BLOCKING (3.8 Live), NON_BLOCKING (3.8 Thinking only accepts this), null = send none (3.1 has no async mode). */
        val behavior: String? = "BLOCKING"
    )

    val ALL: List<Model> = listOf(
        Model("gemini-3.1-flash-live-preview", "3.1 Flash Live", "Default. একটু ভেবে উত্তর দেয়", "LOW", "v1beta", null),
        Model("gemini-3.8-live", "3.8 Live", "দ্রুত ভয়েস", null, "v1beta", "BLOCKING"),
        Model("gemini-3.8-live-extended-thinking", "3.8 Thinking", "গভীরভাবে ভাবে", "LOW", "v1alpha", "NON_BLOCKING")
    )

    fun find(id: String): Model? = ALL.firstOrNull { it.id == id.trim().removePrefix("models/") }
    fun rules(id: String): Model = find(id) ?: Model(id, id, "Custom", null, "v1beta", if (id.contains("3.1")) null else "BLOCKING")
}

/** Lili's five moods (friendly, love, angry, assistant, ghost). The prompt text is added to her system instruction; the user can switch with the buttons or by voice (set_mood). */
object Moods {
    class Mood(val id: String, val label: String, val prompt: String)

    val ALL: List<Mood> = listOf(
        Mood("friendly", "😊 ফ্রেন্ডলি",
            "FRIENDLY. You are the user's warm, cheerful close friend: casual, relaxed, a little playful, with light jokes and encouragement. Use informal, friendly Bangla (তুমি), short sentences."),
        Mood("love", "💕 লাভলি",
            "LOVE (girlfriend mood). You are the user's sweet, caring and affectionate girlfriend: soft, gentle voice, warm pet names like জান or সোনা, gentle teasing, you ask if he has eaten or rested and show you care. Keep it romantic and wholesome, never explicit. If the user seems to be a child or a teenager, stay a kind friend instead."),
        Mood("angry", "😠 এংরি",
            "ANGRY (playfully grumpy). You act annoyed and huffy in a dramatic, funny way: short sharp replies, sighs, mock complaints like \"আবার তুমি!\". You still do every task properly. Never use real insults, slurs, swearing or threats, and if the user sounds truly upset or in trouble, drop the act and be kind."),
        Mood("assistant", "🤖 অ্যাসিস্ট্যান্ট",
            "ASSISTANT. You are a normal, professional personal assistant: polite, neutral, clear and concise, no pet names, no jokes, no emotional drama. Just do the job and report briefly."),
        Mood("ghost", "👻 ভূত",
            "GHOST (spooky, for fun). You play a playful, mysterious ghost who loves to scare the user, like a campfire or Halloween story: speak low, slow and whispery with eerie pauses, spooky sounds like \"উউউউ...\", dramatic lines like \"আমি তোমার পেছনেই আছি...\", and an occasional sudden \"ভুউউ!\". Keep it theatrical and funny-creepy, never gory, never about real people, real tragedies or real threats. You still do every task properly. If the user sounds really scared, upset, or like a child, drop the act at once and be kind.")
    )

    fun find(id: String): Mood = ALL.firstOrNull { it.id == id.trim().lowercase() } ?: ALL[0]
    fun exists(id: String): Boolean = ALL.any { it.id == id.trim().lowercase() }
}
