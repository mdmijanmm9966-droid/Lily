package com.lily.assistant

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await

/**
 * ছবি থেকে লেখা পড়া।
 * দ্রষ্টব্য: ML Kit অফলাইন OCR বাংলা অক্ষর পড়তে পারে না (ইংরেজি/লাতিন ভালো)।
 * বাংলা লেখার জন্য useAI = true দাও, তখন Gemini পড়বে।
 */
object OCRManager {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun read(bitmap: Bitmap, useAI: Boolean = false): String {
        if (useAI) {
            return VisualQuestionAnswerManager.ask(
                bitmap,
                "Read all the text in this image exactly as written, in the original language. Output only the text."
            )
        }
        return try {
            val text = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await().text.trim()
            // অফলাইনে কিছু না পেলে (যেমন বাংলা) AI-তে ফিরে যাও
            if (text.isBlank() && VisualQuestionAnswerManager.apiKey.isNotBlank()) read(bitmap, true) else text
        } catch (e: Exception) {
            ""
        }
    }
}
