package com.lily.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.cos

/**
 * ভাসমান লিলি পুতুল (মেসেঞ্জারের চ্যাট-হেডের মতো)।
 *
 *  • অ্যাপ মিনিমাইজ করলে পুতুলটা স্ক্রিনের এক কোণায় ভাসে (res/drawable-nodpi/lily_doll.png)।
 *  • লিলি কথা বললে মুখ খোলে-বন্ধ হয় এবং দুই হাত নড়ে।
 *  • লিলি অন্য অ্যাপে ক্লিক/টাচ করলে হাত লম্বা হয়ে ওই জায়গায় গিয়ে টোকা দেয়।
 *  • পুতুলকে ধরে টানলে নিচে মাঝখানে (×) আসে। (×) এর উপর ছেড়ে দিলে পুতুল বন্ধ হয়ে যায়।
 *  • একবার ট্যাপ = লিলি অ্যাপ খোলে, ধরে রাখলে = মিউট/আনমিউট।
 *
 * "অন্য অ্যাপের উপরে দেখানো" (overlay) পারমিশন লাগে।
 * Bubble.kt এই ফাইলকে ডাকে, আর LilyAccessibilityService ক্লিকের আগে reachAndWait() ডাকে।
 */
object LilyDoll {
    private val main = Handler(Looper.getMainLooper())
    private var sprite: Bitmap? = null
    private var wm: WindowManager? = null

    @Volatile private var doll: DollView? = null
    private var dollLp: WindowManager.LayoutParams? = null
    private var zone: ZoneView? = null
    private var reach: ReachView? = null
    @Volatile private var lastReach = 0L

    fun isShowing(): Boolean = doll != null

    // ------------------------------------------------------------------ দেখানো / লুকানো
    @SuppressLint("ClickableViewAccessibility")
    fun show(ctx: Context) {
        val app = ctx.applicationContext
        main.post {
            if (doll != null) return@post
            if (!Settings.canDrawOverlays(app)) return@post
            val bmp = sprite ?: BitmapFactory.decodeResource(
                app.resources, R.drawable.lily_doll,
                BitmapFactory.Options().apply { inScaled = false }
            )?.also { sprite = it } ?: return@post

            val manager = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val (sw, sh) = screenSize(manager)
            val d = app.resources.displayMetrics.density

            // ১. নিচের (×) জোন, টানার সময়ই শুধু দেখা যায়
            val zoneSize = (76 * d).toInt()
            val z = ZoneView(app).apply { visibility = View.GONE }
            val zp = WindowManager.LayoutParams(
                zoneSize, zoneSize, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = (48 * d).toInt() }

            // ২. পুতুল
            val v = DollView(app, bmp)
            val lp = WindowManager.LayoutParams(
                v.viewW, v.viewH, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = sw - v.viewW + (v.padX * 0.5f).toInt()
                y = sh / 3
            }

            attachTouch(app, manager, v, lp, z, sw, sh, zoneSize, d)

            try {
                manager.addView(z, zp)
                manager.addView(v, lp)
            } catch (_: Exception) {
                try { manager.removeView(z) } catch (_: Exception) {}
                return@post
            }
            wm = manager; zone = z; doll = v; dollLp = lp
        }
    }

    fun hide() {
        main.post {
            try { doll?.let { wm?.removeView(it) } } catch (_: Exception) {}
            try { zone?.let { wm?.removeView(it) } } catch (_: Exception) {}
            try { reach?.let { wm?.removeView(it) } } catch (_: Exception) {}
            doll = null; zone = null; reach = null; dollLp = null
        }
    }

    /** পুতুল নিজেই প্রতি ফ্রেমে AppState পড়ে, তাই এখানে শুধু আবার আঁকতে বলা হয়। */
    fun refresh() { main.post { doll?.invalidate() } }

    // ------------------------------------------------------------------ টানা, ফেলা, ট্যাপ
    @SuppressLint("ClickableViewAccessibility")
    private fun attachTouch(
        app: Context, manager: WindowManager, v: DollView, lp: WindowManager.LayoutParams,
        z: ZoneView, sw: Int, sh: Int, zoneSize: Int, d: Float
    ) {
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var moved = false; var longFired = false; var over = false
        val slop = ViewConfiguration.get(app).scaledTouchSlop
        val longPress = Runnable { if (!moved) { longFired = true; Assistant.toggleMute() } }
        // (×) এর কেন্দ্র
        val zx = sw / 2f
        val zy = sh - 48 * d - zoneSize / 2f

        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                    moved = false; longFired = false; over = false
                    main.postDelayed(longPress, 600)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) {
                        moved = true
                        main.removeCallbacks(longPress)
                        z.visibility = View.VISIBLE
                    }
                    if (moved) {
                        lp.x = (startX + dx).toInt().coerceIn((-v.padX).toInt(), sw - v.viewW + v.padX.toInt())
                        lp.y = (startY + dy).toInt().coerceIn(0, sh - v.viewH)
                        try { manager.updateViewLayout(v, lp) } catch (_: Exception) {}
                        val cx = lp.x + v.viewW / 2f
                        val cy = lp.y + v.viewH * 0.7f
                        over = hypot(cx - zx, cy - zy) < 95 * d
                        z.active = over
                        v.shrink = over
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longPress)
                    z.visibility = View.GONE
                    v.shrink = false
                    if (moved) {
                        if (over && e.action == MotionEvent.ACTION_UP) {
                            dismiss(app)
                        } else {
                            // সবচেয়ে কাছের পাশে গিয়ে বসে
                            val half = v.padX * 0.5f
                            lp.x = if (lp.x + v.viewW / 2 < sw / 2) (-half).toInt() else (sw - v.viewW + half).toInt()
                            try { manager.updateViewLayout(v, lp) } catch (_: Exception) {}
                        }
                    } else if (!longFired && e.action == MotionEvent.ACTION_UP) {
                        openApp(app)
                    }
                }
            }
            true
        }
    }

    private fun dismiss(app: Context) {
        Prefs.put(app, "bubble", "0")   // আবার না আসা পর্যন্ত বন্ধ। সেটিংসের "Show floating bubble" থেকে চালু হবে
        hide()
        Toast.makeText(app, "লিলি আইকন বন্ধ। সেটিংস থেকে আবার চালু করা যাবে।", Toast.LENGTH_LONG).show()
    }

    private fun openApp(app: Context) {
        try {
            app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(it)
            }
        } catch (_: Exception) {}
    }

    // ------------------------------------------------------------------ লম্বা হাতে ক্লিক
    /**
     * লিলি যখন (x, y) এ টোকা দেয়, পুতুলের হাত লম্বা হয়ে সেখানে যায়।
     * পেছনের থ্রেড থেকে ডাকা যায়। হাত পৌঁছাতে ~২৬০ms লাগে, তাই এই ফাংশন ততক্ষণ অপেক্ষা করে।
     * পুতুল দেখা না গেলে কিছুই করে না।
     */
    fun reachAndWait(x: Float, y: Float) {
        if (doll == null) return
        val now = SystemClock.uptimeMillis()
        if (now - lastReach < 700) return          // পরপর ক্লিকে বারবার নয়, মাঝে মাঝে
        lastReach = now
        main.post { startReach(x, y) }
        try { Thread.sleep(260) } catch (_: InterruptedException) {}
    }

    private fun startReach(tx: Float, ty: Float) {
        val manager = wm ?: return
        val v = doll ?: return
        val lp = dollLp ?: return
        val d = v.d
        val (sw, sh) = screenSize(manager)

        // যে পাশের হাত টার্গেটের কাছে, সেই হাতা থেকে শুরু
        val s = v.spriteH / v.spriteBmpH
        val rightSide = tx > lp.x + v.viewW / 2f
        val fx = lp.x + v.padX + (if (rightSide) 232f else 60f) * s
        val fy = lp.y + v.padTop + 342f * s

        try { reach?.let { manager.removeView(it) } } catch (_: Exception) {}
        val r = ReachView(v.context, d, fx, fy, tx, ty)
        val p = WindowManager.LayoutParams(
            sw, sh, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0; y = 0
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try { manager.addView(r, p) } catch (_: Exception) { return }
        reach = r
        main.postDelayed({
            try { manager.removeView(r) } catch (_: Exception) {}
            if (reach === r) reach = null
        }, ReachView.TOTAL_MS + 80L)
    }

    // ------------------------------------------------------------------ সাহায্যকারী
    private fun overlayType() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun screenSize(m: WindowManager): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) {
            val b = m.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION") m.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }

    // ================================================================== পুতুলের ভিউ
    private class DollView(ctx: Context, val sprite: Bitmap) : View(ctx) {
        val d = ctx.resources.displayMetrics.density
        val spriteBmpH = sprite.height.toFloat()
        val spriteH = 150f * d
        val spriteW = spriteH * sprite.width / sprite.height
        val padX = 36f * d            // দুই পাশে হাত নড়ার জায়গা
        val padTop = 14f * d
        val viewW = (spriteW + 2 * padX).toInt()
        val viewH = (spriteH + padTop + 10f * d).toInt()

        var shrink = false
        private var mouth = 0f
        private var arm = 0f
        private val dst = RectF()
        private val spritePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val grey = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0.2f) })
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

        private val tick = object : Runnable {
            override fun run() {
                invalidate()
                if (isAttachedToWindow) postOnAnimation(this)
            }
        }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); postOnAnimation(tick) }
        override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(viewW, viewH)

        override fun onDraw(c: Canvas) {
            val now = SystemClock.uptimeMillis()
            val t = now / 1000f
            val muted = AppState.muted.value
            val speaking = !muted && now - AppState.outAt < 350
            val lvl = AppState.outLevel.value

            // মুখ ও হাতের "কতটা" মান, নরম করে বদলায়
            val mouthTarget = if (speaking) max(0.3f + 0.5f * abs(sin(t * 11f)), lvl * 1.6f).coerceIn(0f, 1f) else 0f
            mouth += (mouthTarget - mouth) * 0.5f
            arm += ((if (speaking) 1f else 0f) - arm) * 0.12f

            val bob = sin(t * 2.6f) * 3f * d     // হালকা ভাসা
            val left = padX
            val top = padTop + bob
            val s = spriteH / spriteBmpH         // ছবির ১ পিক্সেল = s স্ক্রিন-পিক্সেল

            c.save()
            val k = if (shrink) 0.85f else 1f
            c.scale(k, k, width / 2f, height * 0.7f)

            spritePaint.colorFilter = if (muted) grey else null
            spritePaint.alpha = if (muted) 170 else 255
            dst.set(left, top, left + spriteW, top + spriteH)
            c.drawBitmap(sprite, null, dst, spritePaint)

            if (arm > 0.04f) {
                drawArm(c, left + 60f * s, top + 342f * s, -1f, t)
                drawArm(c, left + 232f * s, top + 342f * s, 1f, t + 1.3f)
            }
            if (mouth > 0.03f) drawMouth(c, left + 150f * s, top + 182f * s, s)
            c.restore()
        }

        /** হাতা থেকে বেরিয়ে আসা হাত: কথার সাথে উপর-নিচ দোলে। */
        private fun drawArm(c: Canvas, px: Float, py: Float, side: Float, t: Float) {
            val len = 30f * d * arm
            val th = Math.toRadians((65.0 + 45.0 * sin(t * 9f)))
            val hx = px + side * len * sin(th).toFloat()
            val hy = py + len * cos(th).toFloat()
            line.color = 0xFF4FA98A.toInt(); line.strokeWidth = 12f * d
            c.drawLine(px, py, hx, hy, line)
            line.color = 0xFFA8E8CF.toInt(); line.strokeWidth = 9f * d
            c.drawLine(px, py, hx, hy, line)
            fill.style = Paint.Style.FILL; fill.color = 0xFFFFE3D0.toInt()
            c.drawCircle(hx, hy, 6.5f * d, fill)
            fill.style = Paint.Style.STROKE; fill.strokeWidth = 1.3f * d; fill.color = 0xFFD3A18B.toInt()
            c.drawCircle(hx, hy, 6.5f * d, fill)
        }

        private fun drawMouth(c: Canvas, cx: Float, cy: Float, s: Float) {
            val w = 15f * s
            val h = (2f + 13f * mouth) * s
            fill.style = Paint.Style.FILL
            fill.color = 0xFF7A2E3B.toInt()
            c.drawOval(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, fill)
            if (mouth > 0.4f) {
                fill.color = 0xFFE5707F.toInt()
                c.drawOval(cx - w * 0.32f, cy + h * 0.05f, cx + w * 0.32f, cy + h * 0.42f, fill)
            }
        }
    }

    // ================================================================== নিচের (×) জোন
    private class ZoneView(ctx: Context) : View(ctx) {
        var active: Boolean = false
            set(value) { if (field != value) { field = value; invalidate() } }
        private val circle = Paint(Paint.ANTI_ALIAS_FLAG)
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = 0xEEFFFFFF.toInt() }
        private val cross = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 5.5f; color = 0xFFFFFFFF.toInt(); strokeCap = Paint.Cap.ROUND
        }

        override fun onDraw(c: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val base = min(width, height) / 2f - 6f
            val r = if (active) base + 4f else base * 0.88f
            circle.color = if (active) 0xE6EF4444.toInt() else 0xCC181824.toInt()
            c.drawCircle(cx, cy, r, circle)
            c.drawCircle(cx, cy, r, border)
            val o = r * 0.36f
            c.drawLine(cx - o, cy - o, cx + o, cy + o, cross)
            c.drawLine(cx + o, cy - o, cx - o, cy + o, cross)
        }
    }

    // ================================================================== লম্বা হাত + টোকার ঢেউ
    private class ReachView(
        ctx: Context, val d: Float,
        val fx: Float, val fy: Float, val tx: Float, val ty: Float
    ) : View(ctx) {
        companion object { const val TOTAL_MS = 640L }

        private val t0 = SystemClock.uptimeMillis()
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()

        private val tick = object : Runnable {
            override fun run() { invalidate(); if (isAttachedToWindow) postOnAnimation(this) }
        }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); postOnAnimation(tick) }
        override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

        override fun onDraw(c: Canvas) {
            val ms = SystemClock.uptimeMillis() - t0
            // ০-২৬০ বাড়ে, ২৬০-৩৬০ চেপে ধরে, ৩৬০-৬০০ ফিরে আসে
            val p = when {
                ms < 260 -> { val x = ms / 260f; 1f - (1f - x) * (1f - x) }
                ms < 360 -> 1f
                ms < 600 -> { val x = (ms - 360) / 240f; 1f - x * x }
                else -> 0f
            }
            if (p <= 0.01f && ms > 300) return
            val hx = fx + (tx - fx) * p
            val hy = fy + (ty - fy) * p

            // রবারের মতো সামান্য বাঁকা হাত
            val dist = hypot(tx - fx, ty - fy)
            val nx = if (dist > 0) -(ty - fy) / dist else 0f
            val ny = if (dist > 0) (tx - fx) / dist else 0f
            val sag = 0.10f * dist * sin(Math.PI.toFloat() * p)
            path.reset()
            path.moveTo(fx, fy)
            path.quadTo((fx + hx) / 2 + nx * sag, (fy + hy) / 2 + ny * sag, hx, hy)

            line.color = 0xFF4FA98A.toInt(); line.strokeWidth = 14f * d
            c.drawPath(path, line)
            line.color = 0xFFA8E8CF.toInt(); line.strokeWidth = 10.5f * d
            c.drawPath(path, line)

            val press = if (ms in 260..360) 0.85f else 1f
            fill.style = Paint.Style.FILL; fill.color = 0xFFFFE3D0.toInt()
            c.drawCircle(hx, hy, 9f * d * press, fill)
            fill.style = Paint.Style.STROKE; fill.strokeWidth = 1.6f * d; fill.color = 0xFFD3A18B.toInt()
            c.drawCircle(hx, hy, 9f * d * press, fill)

            // টোকার ঢেউ
            if (ms in 260..620) {
                val k = (ms - 260) / 360f
                fill.style = Paint.Style.STROKE
                fill.strokeWidth = 2.5f * d
                fill.color = (((1f - k) * 255).toInt() shl 24) or 0x0000E5FF
                c.drawCircle(tx, ty, (8f + 26f * k) * d, fill)
            }
        }
    }
}
