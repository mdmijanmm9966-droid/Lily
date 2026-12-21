package com.lily.assistant.data

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.util.concurrent.TimeUnit

enum class NewsCategory(val labelBn: String, val badge: String) {
    FREE_AI_APK("Free AI অ্যাপ ও নিউজ", "FREE AI"),
    BANGLADESH("বাংলাদেশ প্রধান শিরোনাম", "বাংলাদেশ"),
    SPORTS("খেলাধুলা", "খেলা")
}

data class DailyNewsItem(
    val id: String,
    val category: NewsCategory,
    val title: String,
    val summary: String,
    val source: String,
    val link: String,
    val pubDate: String
)

data class FreeAiAppTip(
    val name: String,
    val category: String,
    val highlightBn: String,
    val url: String
)

object DailyNewsManager {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    val freeAiAppsDirectory: List<FreeAiAppTip> = listOf(
        FreeAiAppTip(
            name = "Google Gemini APK",
            category = "চ্যাট • ভয়েস • ছবি • কোডিং",
            highlightBn = "ফ্রি-তেই রিয়েল-টাইম বাংলা চ্যাট, ছবি বিশ্লেষণ ও ভয়েস অ্যাসিস্ট্যান্ট ব্যবহার করা যায়।",
            url = "https://play.google.com/store/apps/details?id=com.google.android.apps.bard"
        ),
        FreeAiAppTip(
            name = "ChatGPT Android",
            category = "স্মার্ট চ্যাট ও ইমেজ",
            highlightBn = "ফ্রি টায়ারে GPT চ্যাট, ভয়েস মোড ও প্রতিদিন ফ্রি ইমেজ তৈরি করা যায়।",
            url = "https://play.google.com/store/apps/details?id=com.openai.chatgpt"
        ),
        FreeAiAppTip(
            name = "Perplexity AI",
            category = "লাইভ নিউজ ও সার্চ",
            highlightBn = "রেফারেন্সসহ যেকোনো খবর ও প্রশ্নের তাৎক্ষণিক উত্তর একদম ফ্রি।",
            url = "https://play.google.com/store/apps/details?id=ai.perplexity.app.android"
        ),
        FreeAiAppTip(
            name = "Microsoft Copilot",
            category = "ফ্রি ইমেজ ও ডকুমেন্ট",
            highlightBn = "ফ্রি-তেই DALL-E দিয়ে হাই-কোয়ালিটি ছবি ও লেখা তৈরি করা যায়।",
            url = "https://play.google.com/store/apps/details?id=com.microsoft.copilot"
        ),
        FreeAiAppTip(
            name = "CapCut / MotionStudio AI",
            category = "ভিডিও এডিটিং ও ক্যাপশন",
            highlightBn = "অটো বাংলা/ইংলিশ ক্যাপশন, রিলস ও YouTube শর্টস এডিটিং ফ্রি ফিচারসহ।",
            url = "https://motionstudio.design/editor"
        )
    )

    suspend fun fetchTopHeadlines(): List<DailyNewsItem> = withContext(Dispatchers.IO) {
        val freeAiFeed = fetchRss(
            url = "https://news.google.com/rss/search?q=free+AI+app+OR+free+AI+APK+OR+Gemini+ChatGPT&hl=en-US&gl=US&ceid=US:en",
            category = NewsCategory.FREE_AI_APK,
            limit = 4
        )
        val bdFeed = fetchRss(
            url = "https://news.google.com/rss?hl=bn&gl=BD&ceid=BD:bn",
            category = NewsCategory.BANGLADESH,
            limit = 4
        )
        val sportsFeed = fetchRss(
            url = "https://news.google.com/rss/search?q=cricket+OR+football+Bangladesh+sports&hl=bn&gl=BD&ceid=BD:bn",
            category = NewsCategory.SPORTS,
            limit = 4
        )

        val combined = mutableListOf<DailyNewsItem>()
        // Always prioritize Free AI APK & AI news first
        if (freeAiFeed.isNotEmpty()) {
            combined.addAll(freeAiFeed)
        } else {
            combined.addAll(fallbackFreeAiNews())
        }
        if (bdFeed.isNotEmpty()) {
            combined.addAll(bdFeed)
        } else {
            combined.addAll(fallbackBangladeshNews())
        }
        if (sportsFeed.isNotEmpty()) {
            combined.addAll(sportsFeed)
        } else {
            combined.addAll(fallbackSportsNews())
        }
        combined
    }

    private fun fetchRss(url: String, category: NewsCategory, limit: Int): List<DailyNewsItem> {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Android) LilyAI/2.5")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val xml = resp.body?.string().orEmpty()
                if (xml.isBlank()) return emptyList()
                parseRssItems(xml, category, limit)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseRssItems(xml: String, category: NewsCategory, limit: Int): List<DailyNewsItem> {
        val list = mutableListOf<DailyNewsItem>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        var event = parser.eventType
        var insideItem = false
        var title = ""
        var link = ""
        var pubDate = ""
        var source = ""
        var desc = ""
        var currentTag = ""

        while (event != XmlPullParser.END_DOCUMENT && list.size < limit) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name.lowercase()
                    if (currentTag == "item") {
                        insideItem = true
                        title = ""
                        link = ""
                        pubDate = ""
                        source = ""
                        desc = ""
                    }
                }
                XmlPullParser.TEXT -> {
                    if (insideItem) {
                        val txt = parser.text.orEmpty().trim()
                        when (currentTag) {
                            "title" -> title += txt
                            "link" -> link += txt
                            "pubdate" -> pubDate += txt
                            "source" -> source += txt
                            "description" -> desc += txt
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("item", ignoreCase = true) && insideItem) {
                        insideItem = false
                        val cleanTitle = cleanHtml(title)
                        if (cleanTitle.isNotBlank()) {
                            val cleanSummary = cleanHtml(desc).ifBlank {
                                if (source.isNotBlank()) "সূত্র: $source" else category.labelBn
                            }
                            list.add(
                                DailyNewsItem(
                                    id = "${category.name}_${list.size}_${cleanTitle.hashCode()}",
                                    category = category,
                                    title = cleanTitle,
                                    summary = cleanSummary.take(160),
                                    source = source.ifBlank { "Google News" },
                                    link = link.trim(),
                                    pubDate = pubDate.take(16)
                                )
                            )
                        }
                    }
                    currentTag = ""
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun cleanHtml(raw: String): String {
        return raw
            .replace(Regex("<[^>]*>"), " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun fallbackFreeAiNews(): List<DailyNewsItem> = listOf(
        DailyNewsItem(
            id = "ai_1",
            category = NewsCategory.FREE_AI_APK,
            title = "ফ্রিতে সেরা ৫টি AI অ্যাপ: Gemini, ChatGPT, Perplexity, Copilot ও CapCut",
            summary = "কোনো সাবস্ক্রিপশন ছাড়াই মোবাইলে বাংলা চ্যাট, ভয়েস অ্যাসিস্ট্যান্ট, ছবি বানানো ও ভিডিও এডিটিং করা যাচ্ছে।",
            source = "AI অ্যাপ আপডেট",
            link = "https://play.google.com/store/apps/details?id=com.google.android.apps.bard",
            pubDate = "আজ"
        ),
        DailyNewsItem(
            id = "ai_2",
            category = NewsCategory.FREE_AI_APK,
            title = "Free AI Video ও Thumbnail টুল এখন মোবাইল থেকেই এক ক্লিকে ব্যবহারযোগ্য",
            summary = "Google AI Studio ও MotionStudio ব্যবহার করে বিনা খরচে ক্রিয়েটিভ ডিজাইন ও কন্টেন্ট তৈরি করা যাচ্ছে।",
            source = "টেক ও AI ডেস্ক",
            link = "https://motionstudio.design/editor",
            pubDate = "আজ"
        )
    )

    private fun fallbackBangladeshNews(): List<DailyNewsItem> = listOf(
        DailyNewsItem(
            id = "bd_1",
            category = NewsCategory.BANGLADESH,
            title = "বাংলাদেশ প্রধান শিরোনাম: ডিজিটাল সেবা ও মোবাইল লেনদেনে নতুন গতি",
            summary = "ইন্টারনেট সংযোগ থাকলে রিফ্রেশ বোতামে চাপ দিয়ে সর্বশেষ লাইভ সংবাদ দেখুন।",
            source = "বাংলাদেশ ডেস্ক",
            link = "https://news.google.com/?hl=bn&gl=BD&ceid=BD:bn",
            pubDate = "আজ"
        )
    )

    private fun fallbackSportsNews(): List<DailyNewsItem> = listOf(
        DailyNewsItem(
            id = "sp_1",
            category = NewsCategory.SPORTS,
            title = "খেলাধুলা: বাংলাদেশ ক্রিকেট ও আন্তর্জাতিক ফুটবলের আজকের সর্বশেষ খবর",
            summary = "ম্যাচের স্কোর, অনুশীলন ও টুর্নামেন্ট আপডেট দেখতে রিফ্রেশ করুন।",
            source = "স্পোর্টস ডেস্ক",
            link = "https://news.google.com/search?q=Bangladesh+cricket&hl=bn&gl=BD&ceid=BD:bn",
            pubDate = "আজ"
        )
    )
}
