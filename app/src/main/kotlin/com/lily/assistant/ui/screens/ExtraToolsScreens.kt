package com.lily.assistant.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.lily.assistant.Gemini
import com.lily.assistant.Prefs
import com.lily.assistant.data.AppConfigStore
import com.lily.assistant.data.BanknoteVerifyManager
import com.lily.assistant.data.HairStyleAiManager
import com.lily.assistant.data.MediaFileHelper
import com.lily.assistant.ui.theme.CyberColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// =========================================================================
// 1. APK Banano Paddhati (Java, Kotlin, Flutter, React Native)
// =========================================================================

@Composable
fun ApkBuilderGuideScreen(store: AppConfigStore) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val languages = listOf("Kotlin", "Java", "Flutter", "React Native")
    var selectedLang by remember { mutableStateOf("Kotlin") }
    var appIdea by remember { mutableStateOf("") }
    var aiPlan by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "অ্যাপ (APK) বানানোর পদ্ধতি",
            style = MaterialTheme.typography.headlineMedium,
            color = CyberColors.NeonCyan,
            fontWeight = FontWeight.Bold
        )
        Text(
            "ভাষা: Java, Kotlin, বা Flutter/React Native দিয়ে শূন্য থেকে ফাইনাল APK তৈরির সম্পূর্ণ গাইড",
            color = CyberColors.MutedText,
            fontSize = 12.5.sp
        )

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            languages.forEach { lang ->
                FilterChip(
                    selected = selectedLang == lang,
                    onClick = { selectedLang = lang },
                    label = { Text(lang, fontWeight = FontWeight.SemiBold) },
                    modifier = Modifier.testTag("apk_lang_chip_$lang"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyberColors.NeonCyan.copy(alpha = 0.25f),
                        selectedLabelColor = CyberColors.NeonCyan
                    )
                )
            }
        }

        val guideSteps = remember(selectedLang) {
            when (selectedLang) {
                "Kotlin" -> listOf(
                    "১) টুলস: Android Studio (নতুন ভার্সন) + JDK 17 বা 21 ইনস্টল করুন।",
                    "২) UI ফ্রেমওয়ার্ক: Jetpack Compose ব্যবহার করলে কম কোডে আধুনিক Material 3 ডিজাইন পাওয়া যায়।",
                    "৩) প্রজেক্ট সেটআপ: Empty Activity (Kotlin DSL - build.gradle.kts) বেছে নিয়ে applicationId সেট করুন।",
                    "৪) ফিচার কোড: ViewModel + StateFlow দিয়ে লজিক এবং AndroidManifest.xml-এ প্রয়োজনীয় পারমিশন যোগ করুন।",
                    "৫) APK বিল্ড কমান্ড: টার্মিনালে './gradlew assembleDebug' চালালে app/build/outputs/apk/debug/app-debug.apk তৈরি হবে।",
                    "৬) রিলিজ APK/AAB: Build -> Generate Signed Bundle / APK থেকে keystore দিয়ে সাইন করে Play Store-এ আপলোড করুন।"
                )
                "Java" -> listOf(
                    "১) টুলস: Android Studio + JDK 17 ইনস্টল করুন এবং No Compose / Views Activity নির্বাচন করুন।",
                    "২) লেআউট: res/layout/activity_main.xml ফাইলে XML দিয়ে বাটন, টেক্সট ও কার্ড সাজান।",
                    "৩) লজিক: MainActivity.java-তে findViewById বা ViewBinding ব্যবহার করে ক্লিক ও নেটওয়ার্ক কল লিখুন।",
                    "৪) ডিপেনডেন্সি: app/build.gradle ফাইলে Retrofit, Gson বা OkHttp যোগ করে Gradle Sync করুন।",
                    "৫) APK তৈরি: Build -> Build Bundle(s)/APK(s) -> Build APK(s) চাপুন অথবা './gradlew assembleDebug' চালান।"
                )
                "Flutter" -> listOf(
                    "১) ভাষা: Dart প্রোগ্রামিং ল্যাঙ্গুয়েজ ব্যবহার করে একটি কোডেই Android APK ও iOS অ্যাপ বানানো যায়।",
                    "২) সেটআপ: Flutter SDK + Android SDK + VS Code বা Android Studio ইনস্টল করে 'flutter doctor' চালান।",
                    "৩) নতুন প্রজেক্ট: 'flutter create my_app' চালিয়ে lib/main.dart ফাইলে MaterialApp ও Widget সাজান।",
                    "৪) প্যাকেজ: pubspec.yaml-এ http, provider, shared_preferences যোগ করুন।",
                    "৫) APK বিল্ড: 'flutter build apk --release' চালালেই build/app/outputs/flutter-apk/app-release.apk তৈরি হয়ে যাবে!"
                )
                else -> listOf(
                    "১) ভাষা: JavaScript বা TypeScript (React Native + Expo) ব্যবহার করে Android ও iOS অ্যাপ তৈরি হয়।",
                    "২) সহজ শুরু: 'npx create-expo-app@latest MyApp' দিয়ে প্রজেক্ট তৈরি করুন।",
                    "৩) কোড ও ডিজাইন: App.tsx ফাইলে View, Text, TouchableOpacity ও StyleSheet দিয়ে স্ক্রিন তৈরি করুন।",
                    "৪) ক্লাউড APK (ল্যাপটপ ছাড়াও সম্ভব): 'eas build -p android --profile preview' চালালে সরাসরি ইনস্টলযোগ্য .apk লিংক পাবেন।",
                    "৫) লোকাল APK: 'cd android && ./gradlew assembleRelease' দিয়েও সরাসরি APK বিল্ড করা যায়।"
                )
            }
        }

        Surface(
            color = CyberColors.CardSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, CyberColors.NeonBorderBright),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$selectedLang দিয়ে APK বানানোর ধাপসমূহ", color = CyberColors.NeonAmber, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                guideSteps.forEach { step ->
                    Text(step, color = Color.White, fontSize = 13.sp, lineHeight = 19.sp)
                }
            }
        }

        Surface(
            color = CyberColors.CardSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, CyberColors.NeonBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("AI দিয়ে আপনার অ্যাপের আর্কিটেকচার ও স্টার্টার কোড পান", color = CyberColors.NeonCyan, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = appIdea,
                    onValueChange = { appIdea = it },
                    label = { Text("আপনি কী ধরনের অ্যাপ বানাতে চান? (যেমন: ই-কমার্স, চ্যাট)") },
                    modifier = Modifier.fillMaxWidth().testTag("apk_idea_input")
                )
                Button(
                    onClick = {
                        if (!com.lily.assistant.data.UnifiedAiRouter.hasAnyAiKey(ctx)) {
                            aiPlan = "⚠ আগে Settings > সব API কন্ট্রোল-এ মূল Key ১ বা ব্যাকআপ Key ২ দিন।"
                            return@Button
                        }
                        if (appIdea.isBlank()) return@Button
                        busy = true
                        scope.launch {
                            aiPlan = try {
                                withContext(Dispatchers.IO) {
                                    com.lily.assistant.data.UnifiedAiRouter.chatWithTools(
                                        ctx = ctx,
                                        system = "তুমি একজন সিনিয়র মোবাইল অ্যাপ আর্কিটেক্ট। বাংলায় সহজ গাইড ও সংক্ষিপ্ত কোড দাও।",
                                        history = listOf(
                                            "user" to "$selectedLang ব্যবহার করে '${appIdea.trim()}' অ্যাপ বানানোর ফোল্ডার স্ট্রাকচার, প্রয়োজনীয় লাইব্রেরি, স্টার্টার কোড এবং APK বিল্ড করার ধাপ বাংলায় লিখে দাও।"
                                        ),
                                        useTools = false
                                    )
                                }
                            } catch (e: Exception) {
                                "⚠ ত্রুটি: ${e.message}"
                            }
                            busy = false
                        }
                    },
                    enabled = !busy && appIdea.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("apk_generate_plan_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonCyan, contentColor = CyberColors.DeepVoid)
                ) {
                    Text(if (busy) "প্ল্যান তৈরি হচ্ছে..." else "$selectedLang স্টার্টার গাইড তৈরি করুন", fontWeight = FontWeight.Bold)
                }
                if (aiPlan.isNotBlank()) {
                    Text(aiPlan, color = Color.White, fontSize = 12.5.sp, lineHeight = 18.sp)
                }
            }
        }
    }
}

// =========================================================================
// 2. AI Hair Cutting Style Studio
// =========================================================================

@Composable
fun HairStyleScreen(store: AppConfigStore) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var editedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var adviceText by remember { mutableStateOf("") }
    var selectedStyle by remember { mutableStateOf(HairStyleAiManager.styles.first()) }
    var customNote by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var savedShareFile by remember { mutableStateOf<java.io.File?>(null) }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            sourceBitmap = MediaFileHelper.decodeBitmapFromUri(ctx, uri, 1024)
            editedBitmap = null
            adviceText = ""
            savedShareFile = null
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) {
            sourceBitmap = MediaFileHelper.scaleDown(bmp, 1024)
            editedBitmap = null
            adviceText = ""
            savedShareFile = null
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "AI হেয়ার কাটিং স্টাইল স্টুডিও",
            style = MaterialTheme.typography.headlineMedium,
            color = CyberColors.NeonCyan,
            fontWeight = FontWeight.Bold
        )
        Text(
            "যেকোনো মানুষের ছবি দিয়ে পছন্দমতো হেয়ার কাটিং স্টাইল ট্রাই করুন এবং সংরক্ষণ বা শেয়ার করুন।",
            color = CyberColors.MutedText,
            fontSize = 12.5.sp
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier.weight(1f).height(48.dp).testTag("hair_pick_photo_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonCyan, contentColor = CyberColors.DeepVoid)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Pick Photo")
                Spacer(Modifier.width(6.dp))
                Text("ছবি নিন", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = { cameraLauncher.launch() },
                modifier = Modifier.weight(1f).height(48.dp).testTag("hair_camera_btn"),
                border = BorderStroke(1.dp, CyberColors.NeonBorderBright)
            ) {
                Icon(Icons.Default.Face, contentDescription = "Take Photo", tint = CyberColors.NeonCyan)
                Spacer(Modifier.width(6.dp))
                Text("ক্যামেরা", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }

        Text("হেয়ার কাটিং স্টাইল বেছে নিন:", color = CyberColors.NeonAmber, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HairStyleAiManager.styles.forEach { st ->
                val sel = st.id == selectedStyle.id
                FilterChip(
                    selected = sel,
                    onClick = { selectedStyle = st },
                    label = {
                        Column {
                            Text(st.nameBn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text(st.group, fontSize = 10.sp, color = if (sel) CyberColors.NeonCyan else CyberColors.MutedText)
                        }
                    },
                    modifier = Modifier.testTag("hair_style_${st.id}"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyberColors.NeonCyan.copy(alpha = 0.22f),
                        selectedLabelColor = CyberColors.NeonCyan
                    )
                )
            }
        }

        OutlinedTextField(
            value = customNote,
            onValueChange = { customNote = it },
            label = { Text("অতিরিক্ত পছন্দ (যেমন: হালকা দাড়ি, সিলভার কালার, ছোট সাইড)") },
            modifier = Modifier.fillMaxWidth().testTag("hair_custom_input")
        )

        Button(
            onClick = {
                val photo = sourceBitmap
                if (photo == null) {
                    Toast.makeText(ctx, "আগে একটি ছবি নির্বাচন করুন", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                val keys = com.lily.assistant.data.UnifiedAiRouter.resolveGeminiKeyChain(ctx)
                    .ifEmpty { listOf(Prefs.apiKey(ctx).ifBlank { store.corePrimaryApiKey }) }
                busy = true
                scope.launch {
                    var res = com.lily.assistant.data.HairStyleAiResult(error = "আগে Settings > সব API কন্ট্রোল-এ Gemini Key দিন।")
                    for (k in keys) {
                        if (k.isBlank()) continue
                        val attempt = HairStyleAiManager.applyHairStyle(k, photo, selectedStyle, customNote)
                        res = attempt
                        if (attempt.editedBitmap != null || attempt.adviceText.isNotBlank()) break
                    }
                    editedBitmap = res.editedBitmap
                    adviceText = buildString {
                        if (res.error.isNotBlank()) append(res.error).append("\n")
                        append(res.adviceText)
                    }.trim()
                    if (res.editedBitmap != null) {
                        savedShareFile = MediaFileHelper.saveBitmapToExternal(ctx, res.editedBitmap!!, "hair_styles", "hair")
                    }
                    store.recordTaskResult(res.editedBitmap != null || res.adviceText.isNotBlank())
                    busy = false
                }
            },
            enabled = !busy && sourceBitmap != null,
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("hair_apply_btn"),
            colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonPink, contentColor = Color.White)
        ) {
            Text(
                if (busy) "AI হেয়ার স্টাইল তৈরি হচ্ছে..." else "✨ ${selectedStyle.nameBn} অ্যাপ্লাই করুন",
                fontWeight = FontWeight.Bold
            )
        }

        if (sourceBitmap != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = CyberColors.CardSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, CyberColors.NeonBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("আগের ছবি", color = CyberColors.MutedText, fontSize = 11.sp)
                        Spacer(Modifier.height(6.dp))
                        Image(
                            bitmap = sourceBitmap!!.asImageBitmap(),
                            contentDescription = "Original Photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(10.dp))
                        )
                    }
                }
                if (editedBitmap != null) {
                    Surface(
                        color = CyberColors.CardSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.5.dp, CyberColors.NeonCyan),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("নতুন স্টাইল", color = CyberColors.NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Image(
                                bitmap = editedBitmap!!.asImageBitmap(),
                                contentDescription = "Styled Photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(10.dp))
                            )
                        }
                    }
                }
            }
        }

        if (savedShareFile != null) {
            OutlinedButton(
                onClick = {
                    val file = savedShareFile ?: return@OutlinedButton
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_TEXT, "Lily হেয়ার স্টাইল: ${selectedStyle.nameBn}")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    ctx.startActivity(Intent.createChooser(sendIntent, "ছবি শেয়ার করুন"))
                },
                modifier = Modifier.fillMaxWidth().testTag("hair_share_btn"),
                border = BorderStroke(1.dp, CyberColors.NeonGreen)
            ) {
                Icon(Icons.Default.Share, contentDescription = "Share Haircut", tint = CyberColors.NeonGreen)
                Spacer(Modifier.width(6.dp))
                Text("সেভ করা ছবি শেয়ার / WhatsApp করুন", color = CyberColors.NeonGreen, fontWeight = FontWeight.Bold)
            }
        }

        if (adviceText.isNotBlank()) {
            Surface(
                color = CyberColors.CardSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, CyberColors.NeonBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(adviceText, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
            }
        }
    }
}

// =========================================================================
// 3. Banknote Real vs Fake Inspection Screen
// =========================================================================

@Composable
fun BanknoteVerifyScreen(store: AppConfigStore) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val currencies = listOf("বাংলাদেশি টাকা (BDT ৳)", "US Dollar ($)", "Indian Rupee (₹)", "Saudi Riyal (SAR)")
    var selectedCurrency by remember { mutableStateOf(currencies.first()) }
    var noteBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var resultText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            noteBitmap = MediaFileHelper.decodeBitmapFromUri(ctx, uri, 1280)
            resultText = ""
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) {
            noteBitmap = MediaFileHelper.scaleDown(bmp, 1280)
            resultText = ""
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "টাকা আসল নাকি জাল যাচাই",
            style = MaterialTheme.typography.headlineMedium,
            color = CyberColors.NeonCyan,
            fontWeight = FontWeight.Bold
        )
        Text(
            "পর্যাপ্ত আলোতে টাকার সোজা ছবি তুলুন। AI নোটের জলছাপ, নিরাপত্তা সুতা, কালি ও প্রিন্টিং খুঁটিনাটি বিশ্লেষণ করে জানাবে।",
            color = CyberColors.MutedText,
            fontSize = 12.5.sp
        )

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            currencies.forEach { cur ->
                FilterChip(
                    selected = selectedCurrency == cur,
                    onClick = { selectedCurrency = cur },
                    label = { Text(cur, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyberColors.NeonGreen.copy(alpha = 0.22f),
                        selectedLabelColor = CyberColors.NeonGreen
                    )
                )
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { cameraLauncher.launch() },
                modifier = Modifier.weight(1f).height(48.dp).testTag("note_camera_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonGreen, contentColor = CyberColors.DeepVoid)
            ) {
                Icon(Icons.Default.Search, contentDescription = "Capture Note")
                Spacer(Modifier.width(6.dp))
                Text("ছবি তুলুন", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = { galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.weight(1f).height(48.dp).testTag("note_gallery_btn"),
                border = BorderStroke(1.dp, CyberColors.NeonBorderBright)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Pick Note Photo", tint = CyberColors.NeonCyan)
                Spacer(Modifier.width(6.dp))
                Text("গ্যালারি", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }

        if (noteBitmap != null) {
            Image(
                bitmap = noteBitmap!!.asImageBitmap(),
                contentDescription = "Selected Banknote Photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.2.dp, CyberColors.NeonCyan, RoundedCornerShape(14.dp))
            )

            Button(
                onClick = {
                    val bmp = noteBitmap ?: return@Button
                    val keys = com.lily.assistant.data.UnifiedAiRouter.resolveGeminiKeyChain(ctx)
                        .ifEmpty { listOf(Prefs.apiKey(ctx).ifBlank { store.corePrimaryApiKey }) }
                    busy = true
                    scope.launch {
                        var out = "⚠ আগে Settings > সব API কন্ট্রোল-এ Gemini API Key দিন।"
                        for (k in keys) {
                            if (k.isBlank()) continue
                            val attempt = BanknoteVerifyManager.inspectBanknote(k, bmp, selectedCurrency)
                            out = attempt
                            if (!attempt.startsWith("⚠")) break
                        }
                        resultText = out
                        store.recordTaskResult(!resultText.startsWith("⚠"))
                        busy = false
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("note_verify_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonCyan, contentColor = CyberColors.DeepVoid)
            ) {
                Text(if (busy) "নোট পরীক্ষা করা হচ্ছে..." else "🔍 আসল / জাল পরীক্ষা করুন", fontWeight = FontWeight.Bold)
            }
        }

        if (resultText.isNotBlank()) {
            Surface(
                color = CyberColors.CardSurface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.2.dp, CyberColors.NeonAmber),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ফলাফল ও নিরাপত্তা রিপোর্ট", color = CyberColors.NeonAmber, fontWeight = FontWeight.Bold)
                    Text(resultText, color = Color.White, fontSize = 13.sp, lineHeight = 19.sp)
                }
            }
        }
    }
}
