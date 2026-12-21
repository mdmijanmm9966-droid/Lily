package com.lily.assistant.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lily.assistant.Prefs
import com.lily.assistant.data.AppConfigStore
import com.lily.assistant.data.MetaConnectManager
import com.lily.assistant.ui.theme.CyberColors
import kotlinx.coroutines.launch

@Composable
fun MetaAutomationScreen(store: AppConfigStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Meta Master API Key & App Credentials
    var metaApiKey by remember { mutableStateOf(store.metaApiKey) }
    var showMetaKey by remember { mutableStateOf(false) }
    var metaAppId by remember { mutableStateOf(store.metaAppId) }
    var metaAppSecret by remember { mutableStateOf(store.metaAppSecret) }
    var metaVerifyToken by remember { mutableStateOf(store.metaVerifyToken) }
    var smartAiReply by remember { mutableStateOf(store.autoAiSmartReplyEnabled) }
    var showGuide by remember { mutableStateOf(true) }

    // Facebook Page & Messenger Credentials & State
    var fbPageId by remember { mutableStateOf(store.messengerPageId) }
    var fbToken by remember { mutableStateOf(store.messengerAccessToken) }
    var fbAuto by remember { mutableStateOf(store.messengerAutoReplyEnabled) }
    var fbPrompt by remember { mutableStateOf(store.messengerAutoReplyPrompt) }
    var fbConnected by remember { mutableStateOf(store.messengerConnected) }
    var fbAccountName by remember { mutableStateOf(store.messengerAccountName) }
    var showFbToken by remember { mutableStateOf(false) }

    // WhatsApp Business (WABA ID) & Messages API Key State
    var waWabaId by remember { mutableStateOf(store.whatsappBusinessAccountId) }
    var waPhoneId by remember { mutableStateOf(store.whatsappPhoneNumberId) }
    var waToken by remember { mutableStateOf(store.whatsappAccessToken) }
    var waAuto by remember { mutableStateOf(store.whatsappAutoReplyEnabled) }
    var waPrompt by remember { mutableStateOf(store.whatsappAutoReplyPrompt) }
    var waConnected by remember { mutableStateOf(store.whatsappConnected) }
    var waDisplayPhone by remember { mutableStateOf(store.whatsappDisplayPhone) }
    var showWaToken by remember { mutableStateOf(false) }

    // Test Send Controls
    var testPlatform by remember { mutableStateOf("whatsapp") }
    var testRecipient by remember { mutableStateOf("") }
    var testIncomingMsg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf("") }

    fun saveAllMetaCredentials() {
        store.metaApiKey = metaApiKey
        store.metaAppId = metaAppId
        store.metaAppSecret = metaAppSecret
        store.metaVerifyToken = metaVerifyToken
        store.autoAiSmartReplyEnabled = smartAiReply
        store.messengerPageId = fbPageId
        store.messengerAccessToken = fbToken
        store.messengerAutoReplyEnabled = fbAuto
        store.messengerAutoReplyPrompt = fbPrompt
        store.whatsappBusinessAccountId = waWabaId
        store.whatsappPhoneNumberId = waPhoneId
        store.whatsappAccessToken = waToken
        store.whatsappAutoReplyEnabled = waAuto
        store.whatsappAutoReplyPrompt = waPrompt
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Banner
        Card(
            colors = CardDefaults.cardColors(containerColor = CyberColors.CardSurface),
            border = BorderStroke(1.dp, CyberColors.NeonBorderBright),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Meta API • WABA ID & Facebook Page",
                    style = MaterialTheme.typography.titleLarge,
                    color = CyberColors.NeonCyan
                )
                Text(
                    "সহজে WABA ID, Facebook Page ID, Meta API Key এবং WhatsApp Messages API Key বসিয়ে সরাসরি কানেক্ট করুন।",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CyberColors.MutedText
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { MetaConnectManager.openMetaDevelopersPortal(context) },
                        modifier = Modifier.weight(1f).testTag("open_meta_portal_btn"),
                        border = BorderStroke(1.dp, CyberColors.NeonBorder)
                    ) {
                        Text("Meta Portal", fontSize = 12.sp, color = CyberColors.NeonCyan)
                    }
                    OutlinedButton(
                        onClick = { showGuide = !showGuide },
                        modifier = Modifier.weight(1f).testTag("toggle_meta_guide_btn"),
                        border = BorderStroke(1.dp, CyberColors.NeonAmber)
                    ) {
                        Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(15.dp), tint = CyberColors.NeonAmber)
                        Spacer(Modifier.width(4.dp))
                        Text(if (showGuide) "গাইড লুকান" else "কী দিতে হবে?", fontSize = 12.sp, color = CyberColors.NeonAmber)
                    }
                }
                Button(
                    onClick = {
                        saveAllMetaCredentials()
                        statusBanner = "✅ সব Meta, WABA ID, Facebook Page ID ও WhatsApp API Key সেভ হয়েছে।"
                    },
                    modifier = Modifier.fillMaxWidth().testTag("save_meta_all_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonCyan, contentColor = CyberColors.DeepVoid)
                ) {
                    Text("সব API Key ও ID সেভ করুন", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Clear Bangla Step-by-Step Guide Card ("কী দিতে হবে")
        AnimatedVisibility(visible = showGuide) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0A2142)),
                border = BorderStroke(1.dp, CyberColors.NeonAmber.copy(alpha = 0.7f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "📌 কোথায় কী দিতে হবে? (সহজ নিয়ম)",
                        fontWeight = FontWeight.Bold,
                        color = CyberColors.NeonAmber,
                        fontSize = 14.sp
                    )
                    Text(
                        "১. Meta API Key: Meta Developers (developers.facebook.com) > আপনার App > API Setup থেকে Access Token কপি করে দিন। চাইলে এটি দিয়েই Messenger ও WhatsApp দুইটাই চলবে।",
                        color = Color.White,
                        fontSize = 12.sp
                    )
                    Text(
                        "২. Facebook Page ID: আপনার পেজের About > Page Transparency-তে পাওয়া সংখ্যার ID দিন (অথবা খালি রেখে Connect চাপলেও টোকেন থেকে অটো খুঁজে নেবে)।",
                        color = Color.White,
                        fontSize = 12.sp
                    )
                    Text(
                        "৩. WABA ID (WhatsApp Business Account ID): WhatsApp > API Setup পেজে 'WhatsApp Business Account ID' লেখা সংখ্যাটি দিন — এটি দিলে Phone Number ID অটো চলে আসবে!",
                        color = Color.White,
                        fontSize = 12.sp
                    )
                    Text(
                        "৪. WhatsApp Messages API Key: মেসেজ পাঠানো ও অটো-রিপ্লাইয়ের জন্য আলাদা WhatsApp API Key (খালি রাখলে উপরের Meta API Key নেবে)।",
                        color = Color.White,
                        fontSize = 12.sp
                    )
                }
            }
        }

        if (statusBanner.isNotBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = CyberColors.CardSurfaceElevated),
                border = BorderStroke(1.dp, CyberColors.NeonCyan),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    statusBanner,
                    color = CyberColors.PureWhite,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // 1. Meta Master API Key & App Config
        Card(
            colors = CardDefaults.cardColors(containerColor = CyberColors.CardSurface),
            border = BorderStroke(1.dp, CyberColors.NeonBorder),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. Meta API Key & App সেটিংস", fontWeight = FontWeight.Bold, color = CyberColors.NeonCyan, fontSize = 15.sp)

                OutlinedTextField(
                    value = metaApiKey,
                    onValueChange = { metaApiKey = it },
                    label = { Text("Meta API Key (প্রধান Meta Access Token)") },
                    placeholder = { Text("EAAG... বা Meta System/User Token দিন") },
                    singleLine = true,
                    visualTransformation = if (showMetaKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showMetaKey = !showMetaKey }) {
                            Icon(Icons.Default.Lock, contentDescription = "Toggle Meta API Key", tint = CyberColors.NeonCyan)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("meta_master_api_key_input")
                )

                OutlinedButton(
                    onClick = {
                        if (metaApiKey.isBlank()) {
                            statusBanner = "⚠ আগে উপরে Meta API Key দিন।"
                        } else {
                            if (fbToken.isBlank()) fbToken = metaApiKey
                            if (waToken.isBlank()) waToken = metaApiKey
                            saveAllMetaCredentials()
                            statusBanner = "✅ Meta API Key-টি Messenger ও WhatsApp-এ অটো বসানো হয়েছে।"
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("apply_meta_key_both_btn"),
                    border = BorderStroke(1.dp, CyberColors.NeonCyan)
                ) {
                    Text("এই Meta API Key দিয়ে WhatsApp ও Messenger সেট করুন", fontSize = 12.sp, color = CyberColors.NeonCyan)
                }

                OutlinedTextField(
                    value = metaAppId,
                    onValueChange = { metaAppId = it },
                    label = { Text("Meta App ID (ঐচ্ছিক)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("meta_app_id_input")
                )
                OutlinedTextField(
                    value = metaAppSecret,
                    onValueChange = { metaAppSecret = it },
                    label = { Text("Meta App Secret (ঐচ্ছিক)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().testTag("meta_app_secret_input")
                )
                OutlinedTextField(
                    value = metaVerifyToken,
                    onValueChange = { metaVerifyToken = it },
                    label = { Text("Webhook Verify Token") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("meta_verify_token_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Smart AI Auto-Reply (Gemini/OpenRouter)", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("চালু থাকলে প্রম্পট অনুযায়ী AI দিয়ে স্মার্ট উত্তর বানাবে", color = CyberColors.MutedText, fontSize = 11.sp)
                    }
                    Switch(
                        checked = smartAiReply,
                        onCheckedChange = { smartAiReply = it; store.autoAiSmartReplyEnabled = it }
                    )
                }
            }
        }

        // 2. Facebook Page ID & Messenger Connect
        Card(
            colors = CardDefaults.cardColors(containerColor = CyberColors.CardSurface),
            border = BorderStroke(1.dp, if (fbConnected) CyberColors.NeonGreen else CyberColors.NeonBorder),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("2. Facebook Page ID ও Messenger কানেক্ট", fontWeight = FontWeight.Bold, color = CyberColors.ElectricBlue, fontSize = 15.sp)
                        Text(
                            if (fbConnected) "✅ Connected: $fbAccountName" else "⚪ এখনো কানেক্ট হয়নি",
                            color = if (fbConnected) CyberColors.NeonGreen else CyberColors.MutedText,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = fbAuto,
                        onCheckedChange = { fbAuto = it; store.messengerAutoReplyEnabled = it },
                        modifier = Modifier.testTag("messenger_auto_switch")
                    )
                }

                OutlinedTextField(
                    value = fbPageId,
                    onValueChange = { fbPageId = it },
                    label = { Text("Facebook Page ID") },
                    placeholder = { Text("যেমন: 109283746554321 (খালি রাখলে অটো খুঁজবে)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("messenger_page_id_input")
                )

                OutlinedTextField(
                    value = fbToken,
                    onValueChange = { fbToken = it },
                    label = { Text("Messenger API Key (খালি রাখলে Meta API Key নেবে)") },
                    singleLine = true,
                    visualTransformation = if (showFbToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showFbToken = !showFbToken }) {
                            Icon(Icons.Default.Lock, contentDescription = "Toggle token visibility", tint = CyberColors.NeonCyan)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("messenger_api_key_input")
                )

                OutlinedTextField(
                    value = fbPrompt,
                    onValueChange = { fbPrompt = it; store.messengerAutoReplyPrompt = it },
                    label = { Text("Messenger অটো-রিপ্লাই প্রম্পট") },
                    modifier = Modifier.fillMaxWidth().testTag("messenger_prompt_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            val effectiveToken = fbToken.trim().ifBlank { metaApiKey.trim() }
                            saveAllMetaCredentials()
                            busy = true
                            statusBanner = "Facebook Page ID ও Messenger API যাচাই হচ্ছে..."
                            scope.launch {
                                val res = MetaConnectManager.verifyMessengerConnection(fbPageId, effectiveToken, store.metaGraphVersion)
                                fbConnected = res.success
                                if (res.success) {
                                    if (res.resolvedId.isNotBlank()) {
                                        fbPageId = res.resolvedId
                                        store.messengerPageId = res.resolvedId
                                    }
                                    if (res.resolvedToken.isNotBlank()) {
                                        fbToken = res.resolvedToken
                                        store.messengerAccessToken = res.resolvedToken
                                    }
                                    fbAccountName = res.title
                                    store.messengerConnected = true
                                    store.messengerAccountName = res.title
                                    store.recordTaskResult(true)
                                    statusBanner = "✅ Facebook Page কানেক্ট হয়েছে: ${res.title} (${res.detail})"
                                } else {
                                    store.messengerConnected = false
                                    store.recordTaskResult(false)
                                    statusBanner = "⚠ ${res.title}: ${res.detail}"
                                }
                                busy = false
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f).testTag("connect_messenger_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = CyberColors.ElectricBlue, contentColor = CyberColors.DeepVoid)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Connect Page", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            val launched = MetaConnectManager.openMessengerApp(context)
                            statusBanner = if (launched) "Messenger অ্যাপ খোলা হয়েছে।" else "Messenger ওয়েব খোলা হয়েছে।"
                        },
                        modifier = Modifier.weight(1f).testTag("open_messenger_app_btn"),
                        border = BorderStroke(1.dp, CyberColors.NeonBorder)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = CyberColors.NeonCyan)
                        Spacer(Modifier.width(6.dp))
                        Text("Open App", fontSize = 12.sp, color = CyberColors.NeonCyan)
                    }
                }
            }
        }

        // 3. WABA ID & WhatsApp Messages API Key Card
        Card(
            colors = CardDefaults.cardColors(containerColor = CyberColors.CardSurface),
            border = BorderStroke(1.dp, if (waConnected) CyberColors.NeonGreen else CyberColors.NeonBorder),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("3. WABA ID ও WhatsApp Messages API", fontWeight = FontWeight.Bold, color = CyberColors.NeonGreen, fontSize = 15.sp)
                        Text(
                            if (waConnected) "✅ Connected: $waDisplayPhone" else "⚪ এখনো কানেক্ট হয়নি",
                            color = if (waConnected) CyberColors.NeonGreen else CyberColors.MutedText,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = waAuto,
                        onCheckedChange = { waAuto = it; store.whatsappAutoReplyEnabled = it },
                        modifier = Modifier.testTag("whatsapp_auto_switch")
                    )
                }

                OutlinedTextField(
                    value = waWabaId,
                    onValueChange = { waWabaId = it },
                    label = { Text("WABA ID (WhatsApp Business Account ID)") },
                    placeholder = { Text("যেমন: 345678901234567") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("whatsapp_waba_id_input")
                )

                OutlinedTextField(
                    value = waToken,
                    onValueChange = { waToken = it },
                    label = { Text("WhatsApp Messages API Key (Meta Token)") },
                    placeholder = { Text("খালি রাখলে উপরের Meta API Key নেবে") },
                    singleLine = true,
                    visualTransformation = if (showWaToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showWaToken = !showWaToken }) {
                            Icon(Icons.Default.Lock, contentDescription = "Toggle token visibility", tint = CyberColors.NeonCyan)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("whatsapp_api_key_input")
                )

                OutlinedTextField(
                    value = waPhoneId,
                    onValueChange = { waPhoneId = it },
                    label = { Text("Phone Number ID (ঐচ্ছিক — WABA ID দিলে অটো আসবে)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("whatsapp_phone_id_input")
                )

                OutlinedTextField(
                    value = waPrompt,
                    onValueChange = { waPrompt = it; store.whatsappAutoReplyPrompt = it },
                    label = { Text("WhatsApp অটো-রিপ্লাই প্রম্পট") },
                    modifier = Modifier.fillMaxWidth().testTag("whatsapp_prompt_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            val effectiveToken = waToken.trim().ifBlank { metaApiKey.trim() }
                            saveAllMetaCredentials()
                            busy = true
                            statusBanner = "WABA ID ও WhatsApp API যাচাই হচ্ছে..."
                            scope.launch {
                                val res = MetaConnectManager.verifyWhatsAppConnection(waPhoneId, waWabaId, effectiveToken, store.metaGraphVersion)
                                waConnected = res.success
                                if (res.success) {
                                    if (res.resolvedId.isNotBlank()) {
                                        waPhoneId = res.resolvedId
                                        store.whatsappPhoneNumberId = res.resolvedId
                                    }
                                    if (waToken.isBlank() && effectiveToken.isNotBlank()) {
                                        waToken = effectiveToken
                                        store.whatsappAccessToken = effectiveToken
                                    }
                                    waDisplayPhone = res.title
                                    store.whatsappConnected = true
                                    store.whatsappDisplayPhone = res.title
                                    store.recordTaskResult(true)
                                    statusBanner = "✅ WhatsApp কানেক্ট হয়েছে: ${res.title} (${res.detail})"
                                } else {
                                    store.whatsappConnected = false
                                    store.recordTaskResult(false)
                                    statusBanner = "⚠ ${res.title}: ${res.detail}"
                                }
                                busy = false
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f).testTag("connect_whatsapp_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonGreen, contentColor = CyberColors.DeepVoid)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Connect WABA", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            val launched = MetaConnectManager.openWhatsAppApp(context)
                            statusBanner = if (launched) "WhatsApp অ্যাপ খোলা হয়েছে।" else "WhatsApp ওয়েব খোলা হয়েছে।"
                        },
                        modifier = Modifier.weight(1f).testTag("open_whatsapp_app_btn"),
                        border = BorderStroke(1.dp, CyberColors.NeonBorder)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = CyberColors.NeonCyan)
                        Spacer(Modifier.width(6.dp))
                        Text("Open App", fontSize = 12.sp, color = CyberColors.NeonCyan)
                    }
                }
            }
        }

        // 4. Send / Auto-Reply Live Dispatch Test Card
        Card(
            colors = CardDefaults.cardColors(containerColor = CyberColors.CardSurface),
            border = BorderStroke(1.dp, CyberColors.NeonBorder),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("4. WhatsApp / Messenger মেসেজ পাঠান ও টেস্ট", fontWeight = FontWeight.Bold, color = CyberColors.NeonAmber, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = testPlatform == "whatsapp",
                        onClick = { testPlatform = "whatsapp" },
                        label = { Text("WhatsApp") }
                    )
                    FilterChip(
                        selected = testPlatform == "messenger",
                        onClick = { testPlatform = "messenger" },
                        label = { Text("Messenger") }
                    )
                }
                OutlinedTextField(
                    value = testRecipient,
                    onValueChange = { testRecipient = it },
                    label = { Text(if (testPlatform == "whatsapp") "প্রাপকের নাম্বার (যেমন: 8801XXXXXXXXX)" else "প্রাপকের PSID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("meta_test_recipient_input")
                )
                OutlinedTextField(
                    value = testIncomingMsg,
                    onValueChange = { testIncomingMsg = it },
                    label = { Text("ইনকামিং মেসেজ বা সরাসরি উত্তর লিখুন") },
                    modifier = Modifier.fillMaxWidth().testTag("meta_test_message_input")
                )
                Button(
                    onClick = {
                        val effectiveWaToken = waToken.trim().ifBlank { metaApiKey.trim() }
                        val effectiveFbToken = fbToken.trim().ifBlank { metaApiKey.trim() }
                        saveAllMetaCredentials()
                        busy = true
                        statusBanner = "Auto-Reply প্রস্তুত ও পাঠানো হচ্ছে..."
                        scope.launch {
                            val effectiveStore = store
                            if (effectiveStore.geminiApiKey.isBlank()) {
                                val prefKey = Prefs.apiKey(context)
                                if (prefKey.isNotBlank()) effectiveStore.geminiApiKey = prefKey
                            }
                            val replyBody = if (testPlatform == "whatsapp") {
                                MetaConnectManager.generateAutoReplyText(context, effectiveStore, "WhatsApp", testIncomingMsg, waPrompt)
                            } else {
                                MetaConnectManager.generateAutoReplyText(context, effectiveStore, "Messenger", testIncomingMsg, fbPrompt)
                            }
                            val res = if (testPlatform == "whatsapp") {
                                MetaConnectManager.sendWhatsAppMessage(waPhoneId, effectiveWaToken, testRecipient, replyBody, store.metaGraphVersion)
                            } else {
                                MetaConnectManager.sendMessengerMessage(effectiveFbToken, testRecipient, replyBody, store.metaGraphVersion)
                            }
                            store.recordTaskResult(res.success)
                            statusBanner = if (res.success) {
                                "✅ ${res.title} (${res.detail})\nReply sent: $replyBody"
                            } else {
                                "⚠ ${res.title}: ${res.detail}"
                            }
                            busy = false
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("send_meta_test_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonCyan, contentColor = CyberColors.DeepVoid)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (busy) "পাঠানো হচ্ছে..." else "Auto-Reply তৈরি ও পাঠান", fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(Modifier.height(20.dp))
    }
}
