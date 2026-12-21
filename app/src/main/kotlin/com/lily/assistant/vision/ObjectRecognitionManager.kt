package com.lily.assistant

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.tasks.await

/** ছবিতে কী কী জিনিস আছে তার তালিকা (অফলাইন, ML Kit)। লেবেল ইংরেজিতে আসে। */
object ObjectRecognitionManager {

    data class Item(val label: String, val confidence: Float)

    private val labeler by lazy {
        ImageLabeling.getClient(
            ImageLabelerOptions.Builder().setConfidenceThreshold(0.6f).build()
        )
    }

    suspend fun detect(bitmap: Bitmap): List<Item> = try {
        labeler.process(InputImage.fromBitmap(bitmap, 0)).await()
            .map { Item(it.text, it.confidence) }
            .sortedByDescending { it.confidence }
    } catch (e: Exception) {
        emptyList()
    }

    /** AI-র সাহায্যে বাংলায় বলে দেয় কী কী আছে। AI না পেলে ইংরেজি লেবেল ফেরত দেয়। */
    suspend fun describe(bitmap: Bitmap, useAI: Boolean = true): String {
        if (useAI && VisualQuestionAnswerManager.apiKey.isNotBlank()) {
            return VisualQuestionAnswerManager.ask(bitmap, "List the main objects in this image.")
        }
        val items = detect(bitmap)
        return if (items.isEmpty()) "কিছু চিনতে পারিনি।" else items.joinToString(", ") { it.label }
    }
}
