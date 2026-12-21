package com.lily.assistant

import com.sun.mail.iap.Response
import com.sun.mail.imap.IMAPFolder
import com.sun.mail.imap.protocol.IMAPResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Properties
import javax.mail.AuthenticationFailedException
import javax.mail.Folder
import javax.mail.Message
import javax.mail.Session
import javax.mail.Store

/**
 * Gmail-এর Promotions ও Spam মেইল Trash-এ পাঠায়।
 * পার্মানেন্ট ডিলিট নয়: ৩০ দিনের মধ্যে Trash থেকে ফেরত আনা যায়।
 *
 * কাজ করার জন্য লাগবে:
 *  1) Gmail-এ 2-Step Verification চালু + App Password
 *  2) Gmail Settings -> Forwarding and POP/IMAP -> IMAP Enable
 *  3) build.gradle-এ android-mail ও android-activation dependency
 *  4) AndroidManifest-এ INTERNET permission
 */

data class GmailCleanResult(
    val ok: Boolean,
    val moved: Int,
    val message: String
)

object GmailCleaner {

    private const val HOST = "imap.gmail.com"
    private const val BATCH = 100

    /** মেইল Gmail সার্চ কোয়েরি (Promotions)। Spam আলাদা ফোল্ডার থেকে নেওয়া হয়। */
    private val PROMO_QUERIES = listOf("category:promotions")

    /** লিলির ভয়েস/টেক্সট কমান্ড Gmail ক্লিন করার কি না চেক করে। */
    fun isCleanCommand(text: String): Boolean {
        val t = text.lowercase()
        val mailWord = t.contains("gmail") || t.contains("জিমেইল") ||
            t.contains("জিমেল") || t.contains("মেইল") || t.contains("mail")
        val cleanWord = t.contains("clean") || t.contains("delete") ||
            t.contains("ডিলিট") || t.contains("মুছ") || t.contains("পরিষ্কার") ||
            t.contains("ফালতু")
        return mailWord && cleanWord
    }

    /** UI থ্রেড ব্লক না করে চালানোর জন্য (coroutine থেকে কল করুন)। */
    suspend fun cleanJunk(
        user: String,
        appPassword: String,
        dryRun: Boolean = false
    ): GmailCleanResult = withContext(Dispatchers.IO) {
        cleanJunkBlocking(user, appPassword, dryRun)
    }

    fun cleanJunkBlocking(
        user: String,
        appPassword: String,
        dryRun: Boolean = false
    ): GmailCleanResult {
        if (user.isBlank() || appPassword.isBlank()) {
            return GmailCleanResult(false, 0, "Gmail ইউজার বা App Password দেওয়া হয়নি।")
        }

        var store: Store? = null
        var allMail: IMAPFolder? = null
        var spam: IMAPFolder? = null

        try {
            val props = Properties().apply {
                put("mail.store.protocol", "imaps")
                put("mail.imaps.host", HOST)
                put("mail.imaps.port", "993")
                put("mail.imaps.ssl.enable", "true")
                put("mail.imaps.connectiontimeout", "15000")
                put("mail.imaps.timeout", "60000")
            }
            val session = Session.getInstance(props)
            store = session.getStore("imaps")
            store.connect(HOST, user.trim(), appPassword.replace(" ", ""))

            val folders = store.defaultFolder.list("*").filterIsInstance<IMAPFolder>()
            allMail = findByAttribute(folders, "\\All")
            spam = findByAttribute(folders, "\\Junk")
            val trash = findByAttribute(folders, "\\Trash")
                ?: return GmailCleanResult(false, 0, "Trash ফোল্ডার পাওয়া যায়নি।")

            var total = 0

            // ১) Promotions (All Mail-এ X-GM-RAW সার্চ)
            if (allMail != null) {
                allMail.open(Folder.READ_ONLY)
                for (q in PROMO_QUERIES) {
                    val uids = searchUids(allMail, q)
                    total += uids.size
                    if (!dryRun) moveUidsToTrash(allMail, uids, trash)
                }
            }

            // ২) Spam ফোল্ডারের সব মেইল
            if (spam != null) {
                spam.open(Folder.READ_ONLY)
                val msgs = spam.messages
                total += msgs.size
                if (!dryRun) {
                    for (chunk in msgs.toList().chunked(BATCH)) {
                        spam.copyMessages(chunk.toTypedArray(), trash)
                    }
                }
            }

            val msg = if (dryRun) {
                "$total টা ফালতু মেইল পাওয়া গেছে (এখনো কিছু সরানো হয়নি)।"
            } else {
                "$total টা মেইল Trash-এ পাঠানো হয়েছে।"
            }
            return GmailCleanResult(true, total, msg)

        } catch (e: AuthenticationFailedException) {
            return GmailCleanResult(
                false, 0,
                "লগইন হয়নি। App Password ঠিক আছে কি না আর IMAP চালু আছে কি না দেখুন।"
            )
        } catch (e: Exception) {
            return GmailCleanResult(false, 0, "Gmail ক্লিন করতে সমস্যা: ${e.message}")
        } finally {
            try { if (allMail?.isOpen == true) allMail.close(false) } catch (_: Exception) {}
            try { if (spam?.isOpen == true) spam.close(false) } catch (_: Exception) {}
            try { store?.close() } catch (_: Exception) {}
        }
    }

    // ---------- helpers ----------

    private fun findByAttribute(folders: List<IMAPFolder>, attr: String): IMAPFolder? =
        folders.firstOrNull { f ->
            try {
                f.attributes.any { it.equals(attr, ignoreCase = true) }
            } catch (_: Exception) {
                false
            }
        }

    /** Gmail-এর X-GM-RAW এক্সটেনশন দিয়ে UID সার্চ। */
    private fun searchUids(folder: IMAPFolder, query: String): LongArray {
        val safe = query.replace("\\", "").replace("\"", "")
        val result = folder.doCommand(IMAPFolder.ProtocolCommand { p ->
            val uids = ArrayList<Long>()
            val responses: Array<Response> = p.command("UID SEARCH X-GM-RAW \"$safe\"", null)
            val last = responses[responses.size - 1]
            if (last.isOK) {
                for (r in responses) {
                    if (r !is IMAPResponse) continue
                    if (r.keyEquals("SEARCH")) {
                        var n = r.readLong()
                        while (n != -1L) {
                            uids.add(n)
                            n = r.readLong()
                        }
                    }
                }
            }
            p.notifyResponseHandlers(responses)
            p.handleResult(last)
            uids.toLongArray()
        })
        return result as? LongArray ?: LongArray(0)
    }

    private fun moveUidsToTrash(folder: IMAPFolder, uids: LongArray, trash: Folder) {
        for (chunk in uids.toList().chunked(BATCH)) {
            val msgs: Array<Message> = folder.getMessagesByUID(chunk.toLongArray())
                .filterNotNull()
                .toTypedArray()
            if (msgs.isNotEmpty()) folder.copyMessages(msgs, trash)
        }
    }
}
