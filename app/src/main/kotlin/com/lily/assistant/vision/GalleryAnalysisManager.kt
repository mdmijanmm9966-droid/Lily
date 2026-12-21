package com.lily.assistant

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore

/**
 * গ্যালারির ছবি দেখা ও বিশ্লেষণ।
 * দরকার: READ_MEDIA_IMAGES (Android 13+) বা READ_EXTERNAL_STORAGE (পুরোনো)।
 */
object GalleryAnalysisManager {

    data class Photo(val uri: Uri, val name: String, val dateAdded: Long)

    fun recent(ctx: Context, limit: Int = 30): List<Photo> {
        val out = mutableListOf<Photo>()
        val proj = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED
        )
        try {
            ctx.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, null, null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val id = c.getLong(0)
                    out.add(
                        Photo(
                            ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                            c.getString(1) ?: "", c.getLong(2)
                        )
                    )
                }
            }
        } catch (e: SecurityException) {
            // পারমিশন নেই
        }
        return out
    }

    fun load(ctx: Context, uri: Uri, maxSide: Int = 1024): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    } catch (e: Exception) {
        null
    }

    /** একটা ছবি সম্পর্কে বাংলায় বর্ণনা (AI), সাথে ছবির লেখা। */
    suspend fun analyze(ctx: Context, photo: Photo): String {
        val bmp = load(ctx, photo.uri) ?: return "ছবি খোলা গেল না।"
        return VisualQuestionAnswerManager.ask(
            bmp,
            "Describe this photo briefly: people/objects/place, and mention any visible text."
        )
    }

    suspend fun askAbout(ctx: Context, photo: Photo, question: String): String {
        val bmp = load(ctx, photo.uri) ?: return "ছবি খোলা গেল না।"
        return VisualQuestionAnswerManager.ask(bmp, question)
    }

    /** সাম্প্রতিক scan সংখ্যক ছবির লেবেল ও লেখায় query খোঁজে (অফলাইন, ইংরেজি শব্দে ভালো)। */
    suspend fun findByText(ctx: Context, query: String, scan: Int = 30): List<Photo> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val hits = mutableListOf<Photo>()
        for (p in recent(ctx, scan)) {
            val bmp = load(ctx, p.uri, 768) ?: continue
            val labels = ObjectRecognitionManager.detect(bmp).joinToString(" ") { it.label.lowercase() }
            val text = OCRManager.read(bmp, useAI = false).lowercase()
            if (p.name.lowercase().contains(q) || labels.contains(q) || text.contains(q)) hits.add(p)
        }
        return hits
    }
}
