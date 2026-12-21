package com.lily.assistant

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * ফোনের স্ক্রিনে এখন কী আছে তা দেখা/পড়া/প্রশ্নের উত্তর।
 *
 * AccessibilityService-এর ভেতর থেকে ডাকো: ScreenVisionManager.describe(this)
 * দরকার: accessibility_service_config.xml-এ  android:canTakeScreenshot="true"
 *        এবং  android:canRetrieveWindowContent="true"  (স্ক্রিনশট Android 11+ এ)
 */
object ScreenVisionManager {

    suspend fun capture(service: AccessibilityService): Bitmap? {
        if (Build.VERSION.SDK_INT < 30) return null
        return suspendCancellableCoroutine { cont ->
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                service.mainExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        val bmp = try {
                            Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                                ?.copy(Bitmap.Config.ARGB_8888, false)
                        } catch (e: Exception) {
                            null
                        } finally {
                            result.hardwareBuffer.close()
                        }
                        if (cont.isActive) cont.resume(bmp)
                    }

                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            )
        }
    }

    /** স্ক্রিনের সব লেখা (স্ক্রিনশট ছাড়াই, দ্রুত)। */
    fun screenTexts(service: AccessibilityService): List<String> {
        val out = mutableListOf<String>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            n.text?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
            n.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(service.rootInActiveWindow)
        return out.distinct()
    }

    /** স্ক্রিনের লেখা পড়ে শোনানোর জন্য: আগে node থেকে, না পেলে OCR। */
    suspend fun readText(service: AccessibilityService): String {
        val texts = screenTexts(service)
        if (texts.isNotEmpty()) return texts.joinToString("\n")
        val shot = capture(service) ?: return "স্ক্রিন পড়া গেল না।"
        return OCRManager.read(shot, useAI = true)
    }

    suspend fun describe(service: AccessibilityService): String = ask(service, "Describe what is on this phone screen.")

    suspend fun ask(service: AccessibilityService, question: String): String {
        val shot = capture(service) ?: return "স্ক্রিনশট নেওয়া গেল না (Android 11+ ও পারমিশন লাগবে)।"
        return VisualQuestionAnswerManager.ask(shot, question)
    }
}
