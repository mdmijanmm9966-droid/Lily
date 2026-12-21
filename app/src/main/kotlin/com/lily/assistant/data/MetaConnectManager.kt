package com.lily.assistant.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class MetaConnectionResult(
    val success: Boolean,
    val title: String,
    val detail: String,
    val resolvedId: String = "",
    val resolvedToken: String = ""
)

object MetaConnectManager {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private fun graphBase(version: String = "v21.0"): String {
        val v = version.trim().ifBlank { "v21.0" }.let { if (it.startsWith("v")) it else "v$it" }
        return "https://graph.facebook.com/$v"
    }

    suspend fun verifyMessengerConnection(
        pageId: String,
        accessToken: String,
        graphVersion: String = "v21.0"
    ): MetaConnectionResult = withContext(Dispatchers.IO) {
        val base = graphBase(graphVersion)
        val token = accessToken.trim()
        if (token.isBlank()) {
            return@withContext MetaConnectionResult(
                false,
                "API Key নেই",
                "Meta API Key অথবা Messenger Page Access Token বসান।"
            )
        }
        try {
            val cleanPageId = pageId.trim()
            val encToken = URLEncoder.encode(token, "UTF-8")

            if (cleanPageId.isNotBlank()) {
                val req = Request.Builder()
                    .url("$base/$cleanPageId?fields=id,name,access_token&access_token=$encToken")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    val json = runCatching { JSONObject(body) }.getOrNull()
                    if (resp.isSuccessful && json != null && json.has("id")) {
                        val name = json.optString("name", "Facebook Page")
                        val id = json.optString("id", cleanPageId)
                        val pageTok = json.optString("access_token", "").ifBlank { token }
                        return@withContext MetaConnectionResult(
                            true,
                            name,
                            "Facebook Page ID: $id Connected",
                            resolvedId = id,
                            resolvedToken = pageTok
                        )
                    }
                    // যদি ইউজার User Token দিয়ে থাকেন তাহলে /me/accounts থেকে Page ID বের করার চেষ্টা করি
                    val fallbackErr = json?.optJSONObject("error")?.optString("message") ?: "HTTP ${resp.code}: $body"
                    val accountsRes = fetchFacebookPageFromAccounts(encToken, cleanPageId, base)
                    if (accountsRes != null) return@withContext accountsRes
                    return@withContext MetaConnectionResult(false, "Facebook Page Verify Failed", fallbackErr)
                }
            }

            // Page ID খালি থাকলে প্রথমে /me/accounts তারপর /me দিয়ে অটো খুঁজে বের করি
            val accountsRes = fetchFacebookPageFromAccounts(encToken, "", base)
            if (accountsRes != null) return@withContext accountsRes

            val meReq = Request.Builder()
                .url("$base/me?fields=id,name&access_token=$encToken")
                .get()
                .build()
            client.newCall(meReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (resp.isSuccessful && json != null && json.has("id")) {
                    val name = json.optString("name", "Facebook Page")
                    val id = json.optString("id", "")
                    MetaConnectionResult(
                        true,
                        name,
                        "Facebook Page ID: $id (Auto-detected)",
                        resolvedId = id,
                        resolvedToken = token
                    )
                } else {
                    val errMsg = json?.optJSONObject("error")?.optString("message") ?: "HTTP ${resp.code}: $body"
                    MetaConnectionResult(false, "Messenger Verify Failed", errMsg)
                }
            }
        } catch (e: Exception) {
            MetaConnectionResult(false, "Network Error", e.localizedMessage ?: "Connection failed")
        }
    }

    private fun fetchFacebookPageFromAccounts(encToken: String, preferredPageId: String, base: String = graphBase()): MetaConnectionResult? {
        return try {
            val req = Request.Builder()
                .url("$base/me/accounts?fields=id,name,access_token&access_token=$encToken")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
                if (!resp.isSuccessful) return null
                val data = json.optJSONArray("data") ?: return null
                if (data.length() == 0) return null
                var chosen = data.optJSONObject(0)
                if (preferredPageId.isNotBlank()) {
                    for (i in 0 until data.length()) {
                        val p = data.optJSONObject(i) ?: continue
                        if (p.optString("id") == preferredPageId) {
                            chosen = p
                            break
                        }
                    }
                }
                if (chosen == null) return null
                val id = chosen.optString("id", "")
                val name = chosen.optString("name", "Facebook Page")
                val pageToken = chosen.optString("access_token", "")
                if (id.isBlank()) null
                else MetaConnectionResult(
                    true,
                    name,
                    "Facebook Page ID: $id Connected",
                    resolvedId = id,
                    resolvedToken = pageToken
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun sendMessengerMessage(
        accessToken: String,
        recipientPsid: String,
        messageText: String,
        graphVersion: String = "v21.0"
    ): MetaConnectionResult = withContext(Dispatchers.IO) {
        val base = graphBase(graphVersion)
        val token = accessToken.trim()
        val psid = recipientPsid.trim()
        val text = messageText.trim()
        if (token.isBlank() || psid.isBlank() || text.isBlank()) {
            return@withContext MetaConnectionResult(false, "Missing Fields", "Messenger API Key, Recipient PSID এবং মেসেজ দিন।")
        }
        try {
            val payload = JSONObject().apply {
                put("recipient", JSONObject().put("id", psid))
                put("messaging_type", "RESPONSE")
                put("message", JSONObject().put("text", text))
            }
            val encToken = URLEncoder.encode(token, "UTF-8")
            val req = Request.Builder()
                .url("$base/me/messages?access_token=$encToken")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (resp.isSuccessful && json != null) {
                    val msgId = json.optString("message_id", "sent")
                    MetaConnectionResult(true, "Messenger Sent", "Message ID: $msgId")
                } else {
                    val errMsg = json?.optJSONObject("error")?.optString("message") ?: "HTTP ${resp.code}: $body"
                    MetaConnectionResult(false, "Send Failed", errMsg)
                }
            }
        } catch (e: Exception) {
            MetaConnectionResult(false, "Network Error", e.localizedMessage ?: "Send failed")
        }
    }

    /**
     * সহজে WhatsApp কানেক্ট:
     * ১. Phone Number ID দেওয়া থাকলে সরাসরি সেটি যাচাই করে।
     * ২. Phone Number ID না দিলেও শুধুমাত্র WABA ID + API Key দিলে নিজে থেকেই Phone Number ID বের করে আনে!
     */
    suspend fun verifyWhatsAppConnection(
        phoneNumberId: String,
        wabaId: String,
        accessToken: String,
        graphVersion: String = "v21.0"
    ): MetaConnectionResult = withContext(Dispatchers.IO) {
        val base = graphBase(graphVersion)
        var pid = phoneNumberId.trim()
        val cleanWaba = wabaId.trim()
        val token = accessToken.trim()
        if (token.isBlank()) {
            return@withContext MetaConnectionResult(
                false,
                "API Key নেই",
                "WhatsApp API Key অথবা Meta API Key বসান।"
            )
        }
        if (pid.isBlank() && cleanWaba.isBlank()) {
            return@withContext MetaConnectionResult(
                false,
                "ID দরকার",
                "WABA ID অথবা WhatsApp Phone Number ID বসান।"
            )
        }
        try {
            if (pid.isBlank() && cleanWaba.isNotBlank()) {
                val wabaPhonesReq = Request.Builder()
                    .url("$base/$cleanWaba/phone_numbers?fields=id,display_phone_number,verified_name")
                    .addHeader("Authorization", "Bearer $token")
                    .get()
                    .build()
                client.newCall(wabaPhonesReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    val json = runCatching { JSONObject(body) }.getOrNull()
                    val firstPhone = json?.optJSONArray("data")?.optJSONObject(0)
                    if (resp.isSuccessful && firstPhone != null && firstPhone.has("id")) {
                        pid = firstPhone.optString("id", "")
                        val phone = firstPhone.optString("display_phone_number", pid)
                        val verified = firstPhone.optString("verified_name", "WhatsApp Business")
                        return@withContext MetaConnectionResult(
                            true,
                            "$verified ($phone)",
                            "WABA ID: $cleanWaba • Phone ID Auto-Connected",
                            resolvedId = pid
                        )
                    } else {
                        val wabaSelfReq = Request.Builder()
                            .url("$base/$cleanWaba?fields=id,name")
                            .addHeader("Authorization", "Bearer $token")
                            .get()
                            .build()
                        client.newCall(wabaSelfReq).execute().use { wResp ->
                            val wBody = wResp.body?.string().orEmpty()
                            val wJson = runCatching { JSONObject(wBody) }.getOrNull()
                            if (wResp.isSuccessful && wJson != null && wJson.has("id")) {
                                val wName = wJson.optString("name", "WhatsApp Business Account")
                                return@withContext MetaConnectionResult(
                                    true,
                                    "$wName (WABA: $cleanWaba)",
                                    "WABA Connected! মেসেজ পাঠাতে Phone Number ID দিন।"
                                )
                            }
                            val errMsg = wJson?.optJSONObject("error")?.optString("message")
                                ?: json?.optJSONObject("error")?.optString("message")
                                ?: "HTTP ${resp.code}: $body"
                            return@withContext MetaConnectionResult(false, "WABA Verify Failed", errMsg)
                        }
                    }
                }
            }

            val req = Request.Builder()
                .url("$base/$pid?fields=display_phone_number,verified_name")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (resp.isSuccessful && json != null) {
                    val phone = json.optString("display_phone_number", pid)
                    val verified = json.optString("verified_name", "WhatsApp Business")
                    MetaConnectionResult(
                        true,
                        "$verified ($phone)",
                        if (cleanWaba.isNotBlank()) "WABA $cleanWaba • Cloud API Connected" else "WhatsApp Cloud API Connected",
                        resolvedId = pid
                    )
                } else {
                    val errMsg = json?.optJSONObject("error")?.optString("message") ?: "HTTP ${resp.code}: $body"
                    MetaConnectionResult(false, "WhatsApp Verify Failed", errMsg)
                }
            }
        } catch (e: Exception) {
            MetaConnectionResult(false, "Network Error", e.localizedMessage ?: "Connection failed")
        }
    }

    suspend fun sendWhatsAppMessage(
        phoneNumberId: String,
        accessToken: String,
        toPhone: String,
        messageText: String,
        graphVersion: String = "v21.0"
    ): MetaConnectionResult = withContext(Dispatchers.IO) {
        val base = graphBase(graphVersion)
        val pid = phoneNumberId.trim()
        val token = accessToken.trim()
        val to = toPhone.trim().replace("+", "").replace(" ", "")
        val text = messageText.trim()
        if (pid.isBlank() || token.isBlank() || to.isBlank() || text.isBlank()) {
            return@withContext MetaConnectionResult(
                false,
                "Missing Fields",
                "Phone Number ID, WhatsApp/Meta API Key, প্রাপকের নাম্বার এবং মেসেজ দিন।"
            )
        }
        try {
            val payload = JSONObject().apply {
                put("messaging_product", "whatsapp")
                put("recipient_type", "individual")
                put("to", to)
                put("type", "text")
                put("text", JSONObject().put("preview_url", false).put("body", text))
            }
            val req = Request.Builder()
                .url("$base/$pid/messages")
                .addHeader("Authorization", "Bearer $token")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (resp.isSuccessful && json != null) {
                    val msgId = json.optJSONArray("messages")?.optJSONObject(0)?.optString("id") ?: "sent"
                    MetaConnectionResult(true, "WhatsApp Sent", "Message ID: $msgId")
                } else {
                    val errMsg = json?.optJSONObject("error")?.optString("message") ?: "HTTP ${resp.code}: $body"
                    MetaConnectionResult(false, "Send Failed", errMsg)
                }
            }
        } catch (e: Exception) {
            MetaConnectionResult(false, "Network Error", e.localizedMessage ?: "Send failed")
        }
    }

    suspend fun generateAutoReplyText(
        context: Context,
        store: AppConfigStore,
        platform: String,
        incomingMessage: String,
        fallbackTemplate: String
    ): String = withContext(Dispatchers.IO) {
        if (!store.autoAiSmartReplyEnabled || !UnifiedAiRouter.hasAnyAiKey(context) || incomingMessage.isBlank()) {
            return@withContext fallbackTemplate
        }
        val sys = "You are Lily auto-replying on $platform on behalf of Boss. Instruction: $fallbackTemplate. Reply politely and concisely in the sender's language (Bangla/English)."
        return@withContext try {
            UnifiedAiRouter.chatWithTools(
                ctx = context,
                system = sys,
                history = listOf("user" to incomingMessage),
                useTools = false,
                overrideModel = store.metaAiModel.ifBlank { null }
            )
        } catch (_: Exception) {
            fallbackTemplate
        }
    }

    fun openMessengerApp(context: Context): Boolean {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage("com.facebook.orca")
            ?: pm.getLaunchIntentForPackage("com.facebook.mlite")
        return if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } else {
            val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.messenger.com")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(web)
            false
        }
    }

    fun openWhatsAppApp(context: Context): Boolean {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage("com.whatsapp")
            ?: pm.getLaunchIntentForPackage("com.whatsapp.w4b")
        return if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } else {
            val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://web.whatsapp.com")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(web)
            false
        }
    }

    fun openMetaDevelopersPortal(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://developers.facebook.com/apps/")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
