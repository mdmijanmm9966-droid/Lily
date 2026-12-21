package com.lily.assistant

import android.annotation.SuppressLint
import android.content.ClipData
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** The phone-control tools Lili can call by voice. run() blocks, so it must be called from a worker thread. */
object PhoneTools {
    @Volatile private var lastCopied: String? = null

    private const val NO_SERVICE =
        "Accessibility is OFF, so the screen cannot be read or touched. Tell the user to turn Lili on in Settings > Accessibility " +
            "(Lili Settings has a button for it). Opening apps, web search and settings pages still work."

    private val NEEDS_SERVICE = setOf(
        "get_screen", "tap", "long_press", "swipe", "scroll", "click_text", "type_text", "press_key", "copy_text", "paste_text", "lock_phone"
    )

    internal fun fn(
        name: String, desc: String, behavior: String?,
        props: Map<String, Pair<String, String>>, req: List<String>
    ): JSONObject {
        val o = JSONObject().put("name", name).put("description", desc)
        // 3.8 Live runs tools asynchronously unless told BLOCKING; the 3.8 Thinking model only accepts NON_BLOCKING;
        // 3.1 Flash Live has no async mode, so it gets no "behavior" field at all.
        if (behavior != null) o.put("behavior", behavior)
        if (props.isNotEmpty()) {
            val p = JSONObject()
            for ((k, v) in props) p.put(k, JSONObject().put("type", v.first).put("description", v.second))
            o.put("parameters", JSONObject().put("type", "OBJECT").put("properties", p).put("required", JSONArray(req)))
        }
        return o
    }

    fun declarations(behavior: String?): JSONArray {
        val arr = baseDeclarations(behavior)
        PanelTools.declare(arr, behavior)
        return arr
    }

    private fun baseDeclarations(behavior: String?): JSONArray {
        fun f(name: String, desc: String, props: Map<String, Pair<String, String>> = emptyMap(), req: List<String> = emptyList()) =
            fn(name, desc, behavior, props, req)
        val xy = mapOf("x" to ("NUMBER" to "x pixel"), "y" to ("NUMBER" to "y pixel"))
        return JSONArray()
            .put(f("get_screen", "Read what is on the phone screen right now: a list of elements with their tap coordinates [x,y]. Call it before tapping and after every action to check the result."))
            .put(f("tap", "Tap at pixel coordinates taken from get_screen.", xy, listOf("x", "y")))
            .put(f("long_press", "Long-press at pixel coordinates.", xy, listOf("x", "y")))
            .put(f("swipe", "Swipe between two points.", mapOf(
                "x1" to ("NUMBER" to "start x"), "y1" to ("NUMBER" to "start y"),
                "x2" to ("NUMBER" to "end x"), "y2" to ("NUMBER" to "end y"),
                "duration_ms" to ("NUMBER" to "duration, default 300")), listOf("x1", "y1", "x2", "y2")))
            .put(f("scroll", "Scroll the page. direction: down = see content further down, up, left, right.",
                mapOf("direction" to ("STRING" to "down|up|left|right")), listOf("direction")))
            .put(f("click_text", "Tap the on-screen element whose text or description matches. Easier than coordinates when the label is known.",
                mapOf("text" to ("STRING" to "visible text or content description")), listOf("text")))
            .put(f("type_text", "Type into the focused text field (or the first one on screen). Never for passwords.", mapOf(
                "text" to ("STRING" to "text to type"),
                "replace" to ("BOOLEAN" to "true to replace the existing text")), listOf("text")))
            .put(f("press_key", "System key: back, home, recents, notifications, quick_settings, enter (enter = submit a search).",
                mapOf("key" to ("STRING" to "key name")), listOf("key")))
            .put(f("open_app", "Open an installed app by its name (as shown under the app icon).",
                mapOf("name" to ("STRING" to "app name")), listOf("name")))
            .put(f("open_url", "Open a web link in the browser.", mapOf("url" to ("STRING" to "https url")), listOf("url")))
            .put(f("web_search", "Search Google in the browser.", mapOf("query" to ("STRING" to "what to search for")), listOf("query")))
            .put(f("youtube_search", "Open YouTube with the results of a search.", mapOf("query" to ("STRING" to "what to search for")), listOf("query")))
            .put(f("open_settings", "Open a page of the phone Settings app: wifi, bluetooth, display, sound, battery, apps, location, accessibility, airplane, security, storage, nfc, date, privacy, or main.",
                mapOf("page" to ("STRING" to "page name")), listOf("page")))
            .put(f("wait", "Wait for the screen to load.", mapOf("ms" to ("NUMBER" to "milliseconds, max 5000")), listOf("ms")))
            .put(f("copy_text", "Copy text from the screen into the clipboard and return it. source: focused (the text field in focus), match (the on-screen text block containing 'query'), or screen (all visible text).",
                mapOf("source" to ("STRING" to "focused|match|screen"), "query" to ("STRING" to "phrase inside the block to copy, for source=match")), listOf("source")))
            .put(f("paste_text", "Paste the clipboard into the focused (or first) text field."))
            .put(f("clipboard_set", "Put text on the clipboard.", mapOf("text" to ("STRING" to "text to copy")), listOf("text")))
            // ---- direct phone actions (faster and more reliable than tapping through screens) ----
            .put(f("call_contact", "Phone-call a saved contact or a number. First tell the user who you will call and wait for yes, then call with confirmed=true.", mapOf("who" to ("STRING" to "contact name as the user said it, or a number"), "confirmed" to ("BOOLEAN" to "true only after the user said yes to this exact action")), listOf("who", "confirmed")))
            .put(f("whatsapp_message", "Open a WhatsApp chat with a contact or number with the text typed and press send. Confirm the text with the user first.",
                mapOf("who" to ("STRING" to "contact name or number"), "text" to ("STRING" to "message text"), "confirmed" to ("BOOLEAN" to "true only after the user said yes to this exact action")), listOf("who", "text", "confirmed")))
            .put(f("share_location", "Share the user's current location as a map link. With 'who' it is sent to that contact on WhatsApp, otherwise the share sheet opens.",
                mapOf("who" to ("STRING" to "optional contact name or number"), "confirmed" to ("BOOLEAN" to "true only after the user said yes to this exact action"))))
            .put(f("open_contacts", "Open the contacts list."))
            .put(f("open_maps", "Open Google Maps, optionally searching a place.", mapOf("query" to ("STRING" to "optional place"))))
            .put(f("set_brightness", "Set the screen brightness. percent = exact level 1-100, or change = +/- amount to raise or lower it.",
                mapOf("percent" to ("NUMBER" to "exact level 1-100"), "change" to ("NUMBER" to "relative change, negative to dim"))))
            .put(f("flashlight", "Turn the flashlight on or off.", mapOf("on" to ("BOOLEAN" to "true = on")), listOf("on")))
            .put(f("wifi", "Turn Wi-Fi on or off.", mapOf("on" to ("BOOLEAN" to "true = on")), listOf("on")))
            .put(f("lock_phone", "Lock the phone screen."))
            .put(f("set_mood", "Change Lili's mood when the user asks: friendly (বন্ধু/ফ্রেন্ডলি), love (লাভলি/গার্লফ্রেন্ড), angry (রাগী/এংরি), assistant (সাধারণ অ্যাসিস্ট্যান্ট) or ghost (ভূত, ভয় দেখানো).",
                mapOf("mood" to ("STRING" to "friendly|love|angry|assistant|ghost")), listOf("mood")))
    }

    private fun ok(msg: String = "ok") = JSONObject().put("result", msg)
    private fun err(msg: String) = JSONObject().put("error", msg)

    fun run(ctx: Context, name: String, a: JSONObject): JSONObject {
        PanelTools.handle(ctx, name, a)?.let { return it }
        val svc = LilyAccessibilityService.inst
        if (name in NEEDS_SERVICE && svc == null) return err(NO_SERVICE)
        val go = svc ?: LilyAccessibilityService.inst   // only used when the tool needs it (checked above)
        return when (name) {
            "get_screen" -> { go!!.awaitStable(); ok(go.dumpScreen(70)) }
            "tap" -> {
                val r = go!!.tap(a.optDouble("x").toFloat(), a.optDouble("y").toFloat())
                go.awaitStable()
                if (r) ok("tapped. Call get_screen to check the result.") else err("the tap did not go through")
            }
            "long_press" -> {
                val r = go!!.longPress(a.optDouble("x").toFloat(), a.optDouble("y").toFloat())
                go.awaitStable()
                if (r) ok("long-pressed") else err("the long press did not go through")
            }
            "swipe" -> {
                val r = go!!.swipe(
                    a.optDouble("x1").toFloat(), a.optDouble("y1").toFloat(),
                    a.optDouble("x2").toFloat(), a.optDouble("y2").toFloat(),
                    a.optLong("duration_ms", 300L).coerceIn(50L, 3000L)
                )
                go.awaitStable()
                if (r) ok("swiped") else err("the swipe did not go through")
            }
            "scroll" -> {
                val r = go!!.scroll(a.optString("direction"))
                go.awaitStable()
                if (r) ok("scrolled. Call get_screen to see the new content.") else err("scroll failed (direction must be down, up, left or right)")
            }
            "click_text" -> {
                val t = a.optString("text")
                val r = go!!.clickText(t)
                go.awaitStable()
                if (r) ok("tapped \"$t\". Call get_screen to check the result.")
                else err("nothing on screen matches \"$t\". Call get_screen and use its exact wording or coordinates.")
            }
            "type_text" -> {
                val r = go!!.typeText(a.optString("text"), a.optBoolean("replace", false))
                go.awaitStable(200, 1500)
                if (r == "ok") ok("typed") else err(r)
            }
            "press_key" -> {
                val k = a.optString("key")
                val r = go!!.key(k)
                go.awaitStable()
                if (r) ok("pressed $k") else err("could not press \"$k\" (allowed: back, home, recents, notifications, quick_settings, enter)")
            }
            "open_app" -> openApp(ctx, a.optString("name"))
            "open_url" -> openUrl(ctx, a.optString("url"))
            "web_search" -> openUrl(ctx, "https://www.google.com/search?q=" + URLEncoder.encode(a.optString("query"), "UTF-8"))
            "youtube_search" -> youtube(ctx, a.optString("query"))
            "open_settings" -> openSettings(ctx, a.optString("page"))
            "wait" -> {
                try { Thread.sleep(a.optLong("ms", 1000L).coerceIn(0L, 5000L)) } catch (_: InterruptedException) {}
                ok("waited")
            }
            "copy_text" -> {
                val s = go!!
                val text = when (a.optString("source")) {
                    "focused" -> s.focusedText()
                    "match" -> s.nodeTextFor(a.optString("query"))
                    else -> s.visibleText(3000)
                }
                if (text.isNullOrBlank()) err("nothing to copy there")
                else { setClip(ctx, text); ok("copied: " + text.take(1500)) }
            }
            "paste_text" -> {
                if (go!!.pasteIntoFocus(lastCopied)) ok("pasted") else err("no text field to paste into: tap a field first")
            }
            "clipboard_set" -> {
                val t = a.optString("text")
                setClip(ctx, t)
                ok("copied")
            }
            "call_contact" -> if (!a.optBoolean("confirmed", false)) err("not confirmed: tell the user whom you will call, wait for yes, then call again with confirmed=true") else call(ctx, a.optString("who"))
            "whatsapp_message" -> if (!a.optBoolean("confirmed", false)) err("not confirmed: read the message back to the user, wait for yes, then call again with confirmed=true") else whatsapp(ctx, a.optString("who"), a.optString("text"))
            "share_location" -> if (a.optString("who").isNotBlank() && !a.optBoolean("confirmed", false)) err("not confirmed: ask the user to confirm sending the location to that contact, then call again with confirmed=true") else shareLocation(ctx, a.optString("who"))
            "open_contacts" -> if (launch(ctx, Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI))) ok("contacts opened") else err("could not open contacts")
            "open_maps" -> {
                val q = a.optString("query")
                if (q.isBlank()) openApp(ctx, "maps")
                else if (launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q))))) ok("maps opened for $q") else err("could not open maps")
            }
            "set_brightness" -> brightness(ctx, a)
            "flashlight" -> flashlight(ctx, a.optBoolean("on", true))
            "wifi" -> wifi(ctx, a.optBoolean("on", true))
            "set_mood" -> {
                val id = a.optString("mood")
                if (!Moods.exists(id)) err("unknown mood \"$id\"; use friendly, love, angry, assistant or ghost")
                else {
                    val m = Moods.find(id)
                    Prefs.setMood(ctx, m.id)
                    AppState.mood.value = m.id
                    ok("Mood is now ${m.id}. From this moment: ${m.prompt}")
                }
            }
            "lock_phone" -> if (go!!.key("lock")) ok("locked") else err("could not lock (needs Android 9+ and Accessibility on)")
            else -> err("unknown tool: $name")
        }
    }

    private fun setClip(ctx: Context, text: String) {
        lastCopied = text
        try {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("lili", text))
        } catch (_: Exception) {}
    }

    /** Activities are started through the accessibility service when it is on: Android lets it open apps from the background. */
    private fun launch(ctx: Context, i: Intent): Boolean {
        val c: Context = LilyAccessibilityService.inst ?: ctx
        return try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(i)
            true
        } catch (_: Exception) { false }
    }

    private fun openApp(ctx: Context, name: String): JSONObject {
        val q = name.lowercase().trim()
        if (q.isEmpty()) return err("no app name given")
        val pm = ctx.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL)
        val hit = apps.firstOrNull { it.loadLabel(pm).toString().lowercase() == q }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(q) }
            ?: apps.firstOrNull { it.activityInfo.packageName.lowercase().contains(q) }
            ?: return err("no installed app matches \"$name\"")
        val i = pm.getLaunchIntentForPackage(hit.activityInfo.packageName) ?: return err("that app cannot be opened")
        i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val label = hit.loadLabel(pm).toString()
        if (!launch(ctx, i)) return err("Android blocked opening $label from the background. Turn Accessibility on or open Lili first.")
        try { Thread.sleep(900) } catch (_: InterruptedException) {}
        LilyAccessibilityService.inst?.awaitStable()
        return ok("opened $label. Call get_screen to see it.")
    }

    private fun openUrl(ctx: Context, raw: String): JSONObject {
        var u = raw.trim()
        if (u.isEmpty()) return err("no link given")
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) u = "https://$u"
        if (!launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(u)))) return err("could not open the link")
        try { Thread.sleep(1200) } catch (_: InterruptedException) {}
        LilyAccessibilityService.inst?.awaitStable()
        return ok("opened in the browser. Call get_screen to read the page.")
    }

    private fun youtube(ctx: Context, query: String): JSONObject {
        val uri = Uri.parse("https://www.youtube.com/results?search_query=" + URLEncoder.encode(query, "UTF-8"))
        val inApp = Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.youtube")
        val opened = launch(ctx, inApp) || launch(ctx, Intent(Intent.ACTION_VIEW, uri))
        if (!opened) return err("could not open YouTube")
        try { Thread.sleep(1500) } catch (_: InterruptedException) {}
        LilyAccessibilityService.inst?.awaitStable()
        return ok("YouTube search opened. Call get_screen to see the results, then tap a video.")
    }

    private fun openSettings(ctx: Context, page: String): JSONObject {
        val action = when (page.lowercase().trim()) {
            "wifi", "wi-fi" -> "android.settings.WIFI_SETTINGS"
            "bluetooth" -> "android.settings.BLUETOOTH_SETTINGS"
            "display", "brightness" -> "android.settings.DISPLAY_SETTINGS"
            "sound", "volume" -> "android.settings.SOUND_SETTINGS"
            "battery" -> "android.settings.BATTERY_SAVER_SETTINGS"
            "apps" -> "android.settings.APPLICATION_SETTINGS"
            "location" -> "android.settings.LOCATION_SOURCE_SETTINGS"
            "accessibility" -> "android.settings.ACCESSIBILITY_SETTINGS"
            "airplane" -> "android.settings.AIRPLANE_MODE_SETTINGS"
            "security" -> "android.settings.SECURITY_SETTINGS"
            "storage" -> "android.settings.INTERNAL_STORAGE_SETTINGS"
            "nfc" -> "android.settings.NFC_SETTINGS"
            "date", "time" -> "android.settings.DATE_SETTINGS"
            "privacy" -> "android.settings.PRIVACY_SETTINGS"
            else -> "android.settings.SETTINGS"
        }
        var opened = launch(ctx, Intent(action))
        if (!opened) opened = launch(ctx, Intent("android.settings.SETTINGS"))
        if (!opened) return err("could not open Settings")
        try { Thread.sleep(900) } catch (_: InterruptedException) {}
        LilyAccessibilityService.inst?.awaitStable()
        return ok("Settings opened. Call get_screen, then tap the option the user asked for.")
    }

    // ───────────── direct phone actions ─────────────

    private fun has(ctx: Context, perm: String) = ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    /** (display name, number) for a contact name or a typed number. */
    internal fun findNumber(ctx: Context, who: String): Pair<String, String>? {
        val q = who.trim()
        if (q.isEmpty()) return null
        if (q.none { it.isLetter() } && q.count { it.isDigit() } >= 5) return q to q.filter { it.isDigit() || it == '+' }
        if (!has(ctx, android.Manifest.permission.READ_CONTACTS)) return null
        val low = q.lowercase()
        var best: Pair<String, String>? = null
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(0) ?: continue
                val num = c.getString(1) ?: continue
                val ln = n.lowercase()
                if (ln == low) return n to num
                if (best == null && (low in ln || ln in low)) best = n to num
            }
        }
        return best
    }

    private fun call(ctx: Context, who: String): JSONObject {
        val (name, num) = findNumber(ctx, who) ?: return err("no contact or number found for \"$who\" (the contacts permission may be off)")
        val action = if (has(ctx, android.Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return if (launch(ctx, Intent(action, Uri.parse("tel:" + Uri.encode(num))))) ok("calling $name") else err("could not start the call")
    }

    /** Bangladesh numbers written 01XXXXXXXXX become 8801XXXXXXXXX for wa.me. */
    internal fun waNumber(n: String): String {
        val d = n.filter { it.isDigit() }
        return if (d.startsWith("01") && d.length == 11) "880" + d.substring(1) else d
    }

    private fun whatsapp(ctx: Context, who: String, text: String): JSONObject {
        val (name, num) = findNumber(ctx, who) ?: return err("no contact or number found for \"$who\"")
        val uri = Uri.parse("https://wa.me/${waNumber(num)}?text=" + Uri.encode(text))
        val opened = launch(ctx, Intent(Intent.ACTION_VIEW, uri).setPackage("com.whatsapp")) || launch(ctx, Intent(Intent.ACTION_VIEW, uri))
        if (!opened) return err("could not open WhatsApp")
        try { Thread.sleep(2200) } catch (_: InterruptedException) {}
        val svc = LilyAccessibilityService.inst ?: return ok("chat with $name opened with the text typed; the user must press send (Accessibility is off)")
        svc.awaitStable()
        return if (svc.clickText("Send") || svc.clickText("পাঠান")) ok("message sent to $name")
        else ok("chat with $name opened with the text typed, but the send button was not found: call get_screen and tap it")
    }

    @SuppressLint("MissingPermission")
    private fun lastLocation(ctx: Context): Location? {
        if (!has(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION) && !has(ctx, android.Manifest.permission.ACCESS_COARSE_LOCATION)) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: Exception) { null } }
            .maxByOrNull { it.time }
    }

    private fun shareLocation(ctx: Context, who: String): JSONObject {
        val loc = lastLocation(ctx) ?: return err("the location permission is off or no location is available yet")
        val link = "https://maps.google.com/?q=${loc.latitude},${loc.longitude}"
        if (who.isNotBlank()) return whatsapp(ctx, who, "আমার লোকেশন: $link")
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
        return if (launch(ctx, Intent.createChooser(send, "Location"))) ok("share sheet opened with the location link") else err("could not open the share sheet")
    }

    private fun brightness(ctx: Context, a: JSONObject): JSONObject {
        if (!Settings.System.canWrite(ctx)) {
            launch(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))
            return err("needs the 'modify system settings' permission; the page was opened for the user to allow it")
        }
        val cr = ctx.contentResolver
        val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128) * 100 / 255
        val target = (if (a.has("percent")) a.optInt("percent") else cur + a.optInt("change", 0)).coerceIn(1, 100)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, target * 255 / 100)
        return ok("brightness is now $target%")
    }

    private fun flashlight(ctx: Context, on: Boolean): JSONObject {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            ?: return err("no flashlight on this phone")
        cm.setTorchMode(id, on)
        return ok(if (on) "flashlight on" else "flashlight off")
    }

    private fun findSwitch(n: AccessibilityNodeInfo?, d: Int = 0): AccessibilityNodeInfo? {
        if (n == null || d > 25) return null
        if (n.className?.toString()?.contains("Switch") == true) return n
        for (i in 0 until n.childCount) findSwitch(n.getChild(i), d + 1)?.let { return it }
        return null
    }

    private fun clickUp(n: AccessibilityNodeInfo?): Boolean {
        var c = n
        while (c != null && !c.isClickable) c = c.parent
        return c?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    /** Android 10+ does not let apps switch Wi-Fi directly: the Wi-Fi panel is opened and its switch is pressed through Accessibility. */
    @Suppress("DEPRECATION")
    private fun wifi(ctx: Context, on: Boolean): JSONObject {
        if (Build.VERSION.SDK_INT < 29) {
            (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager).isWifiEnabled = on
            return ok(if (on) "wifi on" else "wifi off")
        }
        if (!launch(ctx, Intent(Settings.Panel.ACTION_WIFI))) return err("could not open the Wi-Fi panel")
        val svc = LilyAccessibilityService.inst ?: return ok("Wi-Fi panel opened; the user must press the switch (Accessibility is off)")
        try { Thread.sleep(1500) } catch (_: InterruptedException) {}
        svc.awaitStable()
        val sw = findSwitch(svc.root()) ?: return err("Wi-Fi panel is open but its switch was not found: call get_screen")
        val done = sw.isChecked == on || clickUp(sw)
        if (!done) return err("could not press the Wi-Fi switch: call get_screen")
        try { Thread.sleep(600) } catch (_: InterruptedException) {}
        svc.key("back")
        return ok(if (on) "wifi on" else "wifi off")
    }
}
