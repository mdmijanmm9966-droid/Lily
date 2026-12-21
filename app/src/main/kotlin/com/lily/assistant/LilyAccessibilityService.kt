package com.lily.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The "hands" of Lili: reads the screen tree and performs taps, swipes, typing and system keys. Adapted from the tested Lili service. */
class LilyAccessibilityService : AccessibilityService() {
    companion object { @Volatile var inst: LilyAccessibilityService? = null }

    /** Time of the last real UI change in an app window; used to wait until a screen has settled. */
    @Volatile var lastEventAt = 0L
        private set

    override fun onServiceConnected() { inst = this }
    override fun onUnbind(intent: Intent?): Boolean { if (inst === this) inst = null; return super.onUnbind(intent) }
    override fun onDestroy() { if (inst === this) inst = null; super.onDestroy() }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val p = event.packageName?.toString() ?: return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && Prefs.get(this, "mic_yield") != "0") {
            MicYield.onForeground(applicationContext, p)
        }
        if (p == "com.android.systemui" || p == packageName) return   // clock ticks etc. must not look like "screen still changing"
        lastEventAt = SystemClock.uptimeMillis()
    }

    /** The active window; waits a moment while the phone is switching windows. */
    fun root(waitMs: Long = 1500): AccessibilityNodeInfo? {
        val end = SystemClock.uptimeMillis() + waitMs
        while (true) {
            rootInActiveWindow?.let { return it }
            if (SystemClock.uptimeMillis() >= end) return null
            try { Thread.sleep(120) } catch (_: InterruptedException) { return null }
        }
    }

    /** Blocks until the screen has been quiet for [quietMs] (a page finished loading). */
    fun awaitStable(quietMs: Long = 350, timeoutMs: Long = 3500) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (SystemClock.uptimeMillis() - lastEventAt >= quietMs) return
            try { Thread.sleep(80) } catch (_: InterruptedException) { return }
        }
    }

    private fun gesture(p: Path, dur: Long): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, dur.coerceAtLeast(1))).build()
        val posted = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { ok = true; latch.countDown() }
            override fun onCancelled(d: GestureDescription?) { latch.countDown() }
        }, null)
        if (!posted) return false
        latch.await(4, TimeUnit.SECONDS)
        return ok
    }

    fun tap(x: Float, y: Float): Boolean {
        LilyDoll.reachAndWait(x, y)   // পুতুলের হাত লম্বা হয়ে আগে ওখানে যায়
        return gesture(Path().apply { moveTo(x, y) }, 50)
    }
    fun longPress(x: Float, y: Float): Boolean {
        LilyDoll.reachAndWait(x, y)
        return gesture(Path().apply { moveTo(x, y) }, 700)
    }
    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) =
        gesture(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, ms)

    /** direction = which way the CONTENT should move into view: "down" shows what is further down the page. */
    fun scroll(direction: String): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        return when (direction.lowercase()) {
            "down" -> swipe(w / 2, h * 0.72f, w / 2, h * 0.28f, 350)
            "up" -> swipe(w / 2, h * 0.28f, w / 2, h * 0.72f, 350)
            "left" -> swipe(w * 0.8f, h / 2, w * 0.2f, h / 2, 350)
            "right" -> swipe(w * 0.2f, h / 2, w * 0.8f, h / 2, 350)
            else -> false
        }
    }

    private fun labelOf(n: AccessibilityNodeInfo): String = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()

    private fun clickNode(n: AccessibilityNodeInfo): Boolean {
        val box = Rect()
        n.getBoundsInScreen(box)
        LilyDoll.reachAndWait(box.exactCenterX(), box.exactCenterY())
        var c: AccessibilityNodeInfo? = n
        var depth = 0
        while (c != null && !(c.isClickable && c.isEnabled) && depth < 6) { c = c.parent; depth++ }
        if (c != null && c.isClickable && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val r = Rect()
        n.getBoundsInScreen(r)
        return tap(r.exactCenterX(), r.exactCenterY())   // not clickable by itself: tap where it is
    }

    fun clickText(text: String): Boolean {
        val root = root() ?: return false
        val q = text.trim()
        if (q.isEmpty()) return false
        val hits = root.findAccessibilityNodeInfosByText(q).filter { it.isVisibleToUser }
        if (hits.isEmpty()) return false
        fun score(n: AccessibilityNodeInfo): Int {
            val l = labelOf(n)
            var s = 0
            if (l.equals(q, true)) s += 100 else if (l.startsWith(q, true)) s += 40
            if (n.isClickable) s += 20
            if (n.isEditable) s -= 200
            s -= (l.length - q.length).coerceIn(0, 30)
            return s
        }
        val best = hits.maxByOrNull { score(it) } ?: return false
        return clickNode(best)
    }

    private fun findEditable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (n.isEditable && n.isVisibleToUser) return n
        for (i in 0 until n.childCount) {
            n.getChild(i)?.let { c -> findEditable(c)?.let { return it } }
        }
        return null
    }

    private fun setNodeText(n: AccessibilityNodeInfo, text: String): Boolean {
        if (!n.isFocused) {
            n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    /** Types into the focused text field (or the first one on screen). Returns "ok" or a reason it failed. Password fields are never filled. */
    fun typeText(text: String, replace: Boolean): String {
        val root = root() ?: return "no active window"
        val n = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable } ?: findEditable(root)
            ?: return "no text field on screen: tap the field first, then type"
        if (n.isPassword) return "this is a password field: ask the user to type it themselves"
        val cur = if (replace || n.isShowingHintText) "" else (n.text?.toString() ?: "")
        return if (setNodeText(n, cur + text)) "ok" else "the field refused the text"
    }

    fun pressEnter(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        val n = root()?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        return n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    }

    fun key(name: String): Boolean = when (name.lowercase().trim()) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        "lock" -> android.os.Build.VERSION.SDK_INT >= 28 && performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        "enter" -> pressEnter()
        else -> false
    }

    /** Text of the focused field, or null. */
    fun focusedText(): String? =
        root()?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { !it.isPassword }?.text?.toString()

    /** All visible (non-password) text on screen. */
    fun visibleText(max: Int): String {
        val root = root() ?: return ""
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo) {
            if (sb.length >= max) return
            if (n.isVisibleToUser && !n.isPassword) {
                val t = n.text?.toString()
                if (!t.isNullOrBlank()) sb.append(t).append('\n')
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it) }
        }
        walk(root)
        return sb.toString().take(max)
    }

    /** The on-screen text block that contains [query]. */
    fun nodeTextFor(query: String): String? {
        if (query.isBlank()) return null
        val root = root() ?: return null
        val hit = root.findAccessibilityNodeInfosByText(query).firstOrNull { it.isVisibleToUser && !it.isPassword } ?: return null
        return (hit.text ?: hit.contentDescription)?.toString()
    }

    /** Pastes the clipboard into the focused (or first) text field; falls back to typing [fallback]. */
    fun pasteIntoFocus(fallback: String?): Boolean {
        val root = root() ?: return false
        val n = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditable(root) ?: return false
        if (n.isPassword) return false
        if (!n.isFocused) n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (n.performAction(AccessibilityNodeInfo.ACTION_PASTE)) return true
        return fallback != null && typeText(fallback, false) == "ok"
    }

    /** A numbered-by-position text list of everything visible: "[x,y] Class "label" click edit scroll". The model uses x,y to tap. */
    fun dumpScreen(max: Int): String {
        val root = root(800) ?: return "No active window (screen may be locked or changing)"
        val dm = resources.displayMetrics
        val sb = StringBuilder("screen=${dm.widthPixels}x${dm.heightPixels} app=${root.packageName}\n")
        var count = 0
        fun walk(n: AccessibilityNodeInfo) {
            if (count >= max) return
            val label = (n.text ?: n.contentDescription ?: n.hintText)?.toString()?.replace("\n", " ")?.take(100)
            if (n.isVisibleToUser && (label != null || n.isClickable || n.isEditable)) {
                val r = Rect()
                n.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0) {
                    sb.append("[${r.centerX()},${r.centerY()}] ")
                    sb.append((n.className?.toString() ?: "").substringAfterLast('.'))
                    if (label != null) sb.append(" \"$label\"")
                    if (n.isClickable) sb.append(" click")
                    if (n.isEditable) sb.append(" edit")
                    if (n.isScrollable) sb.append(" scroll")
                    if (n.isChecked) sb.append(" checked")
                    sb.append('\n')
                    count++
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it) }
        }
        walk(root)
        return sb.toString()
    }
}
