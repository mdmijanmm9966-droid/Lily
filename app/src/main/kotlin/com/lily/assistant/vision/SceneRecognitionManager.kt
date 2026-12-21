package com.lily.assistant

import android.graphics.Bitmap

/** ছবিটা কোন জায়গা/পরিবেশের (ঘর, রাস্তা, দোকান, প্রকৃতি...) তা বলে। */
object SceneRecognitionManager {

    suspend fun recognize(bitmap: Bitmap): String {
        if (VisualQuestionAnswerManager.apiKey.isNotBlank()) {
            return VisualQuestionAnswerManager.ask(
                bitmap,
                "What place or scene is this (indoor/outdoor, type of place, time of day, what is happening)? Describe in 2 sentences."
            )
        }
        // AI ছাড়া: লেবেল থেকে আন্দাজ
        val labels = ObjectRecognitionManager.detect(bitmap).map { it.label.lowercase() }
        if (labels.isEmpty()) return "জায়গাটা চিনতে পারিনি।"
        val guess = when {
            labels.any { it in listOf("sky", "tree", "plant", "mountain", "river", "beach", "field") } -> "খোলা জায়গা / প্রকৃতি"
            labels.any { it in listOf("road", "street", "car", "building", "city") } -> "রাস্তা / শহর"
            labels.any { it in listOf("room", "furniture", "couch", "table", "bed", "kitchen") } -> "ঘরের ভেতর"
            labels.any { it in listOf("shop", "store", "market") } -> "দোকান / বাজার"
            else -> "ঠিক বোঝা যায়নি"
        }
        return "$guess (পাওয়া গেছে: ${labels.take(5).joinToString(", ")})"
    }
}
