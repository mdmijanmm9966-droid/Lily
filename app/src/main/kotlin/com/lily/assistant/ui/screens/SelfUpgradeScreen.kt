package com.lily.assistant.ui.screens

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lily.assistant.UpdateManager
import com.lily.assistant.data.AppConfigStore
import com.lily.assistant.data.LilyLiveSkill
import com.lily.assistant.data.LilySelfUpgradeManager
import com.lily.assistant.ui.theme.CyberColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SelfUpgradeScreen(store: AppConfigStore) {
    val ctx = LocalContext.current
    val act = ctx as? Activity
    val scope = rememberCoroutineScope()

    val ver by LilySelfUpgradeManager.version.collectAsState()
    val skills = remember(ver) { LilySelfUpgradeManager.getSkills(ctx) }

    val languages = listOf("Rule", "Kotlin", "Java", "JavaScript", "JSON")
    var selectedLang by remember { mutableStateOf("Rule") }
    var upgradeTitle by remember { mutableStateOf("") }
    var triggerPhrase by remember { mutableStateOf("") }
    var upgradeInput by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }

    var apkUrl by remember { mutableStateOf(UpdateManager.getDirectApkUrl(ctx)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "✨ লিলি সেলফ-আপডেট ও কোড স্টুডিও",
            style = MaterialTheme.typography.headlineSmall,
            color = CyberColors.NeonCyan,
            fontWeight = FontWeight.Bold
        )
        Text(
            "লিলিকে মুখে বলুন অথবা এখানে নতুন নিয়ম, ফিচার বা Java/Kotlin/JS কোড পেস্ট করে সাথে সাথে লিলির ভেতরে যুক্ত করুন।",
            color = CyberColors.MutedText,
            fontSize = 12.sp
        )

        // Box 1: Live Skill / Java / Kotlin / Code Upgrade
        Surface(
            color = CyberColors.CardSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.2.dp, CyberColors.NeonBorderBright),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("১) নতুন আপডেট বা কোড যুক্ত করুন", color = CyberColors.NeonAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)

                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    languages.forEach { lang ->
                        FilterChip(
                            selected = selectedLang == lang,
                            onClick = { selectedLang = lang },
                            label = { Text(lang, fontSize = 11.5.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CyberColors.NeonCyan.copy(alpha = 0.25f),
                                selectedLabelColor = CyberColors.NeonCyan
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = upgradeTitle,
                    onValueChange = { upgradeTitle = it },
                    label = { Text("আপডেট / ফিচারের নাম (ঐচ্ছিক)") },
                    placeholder = { Text("যেমন: অফিস অটো-রিপোর্ট / কাস্টম হিসাব") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("self_upgrade_title_input")
                )

                OutlinedTextField(
                    value = triggerPhrase,
                    onValueChange = { triggerPhrase = it },
                    label = { Text("ভয়েস বা চ্যাট ট্রিগার (ঐচ্ছিক)") },
                    placeholder = { Text("যেমন: 'হিসাব দেখাও' বা 'রিপোর্ট দাও'") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("self_upgrade_trigger_input")
                )

                OutlinedTextField(
                    value = upgradeInput,
                    onValueChange = { upgradeInput = it },
                    label = {
                        Text(
                            if (selectedLang == "Rule") "লিলি কী নতুন কাজ করবে বা শিখবে তা লিখুন"
                            else "$selectedLang কোড বা লজিক এখানে পেস্ট করুন"
                        )
                    },
                    placeholder = {
                        Text(
                            if (selectedLang == "Rule") "যেমন: আমি যখন আজকের রুটিন চাইব, আগে ৩টি জরুরি কাজের তালিকা দেবে।"
                            else "fun calculateProfit(...) { ... }"
                        )
                    },
                    minLines = 4,
                    maxLines = 10,
                    textStyle = LocalTextStyle.current.copy(
                        fontFamily = if (selectedLang == "Rule") FontFamily.Default else FontFamily.Monospace,
                        fontSize = 13.sp
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("self_upgrade_code_input")
                )

                Button(
                    onClick = {
                        val content = upgradeInput.trim()
                        if (content.isBlank()) {
                            Toast.makeText(ctx, "আগে আপডেটের নির্দেশ বা কোড লিখুন", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        busy = true
                        statusMsg = "⏳ কোড/আপডেট বিশ্লেষণ ও সক্রিয় করা হচ্ছে..."
                        scope.launch {
                            try {
                                val saved = withContext(Dispatchers.IO) {
                                    LilySelfUpgradeManager.importCodeOrInstructionSync(
                                        ctx = ctx,
                                        language = selectedLang,
                                        rawInput = content,
                                        goalNote = upgradeTitle
                                    ).let { item ->
                                        if (triggerPhrase.isNotBlank()) {
                                            LilySelfUpgradeManager.upsertSkill(
                                                ctx = ctx,
                                                title = item.title,
                                                instruction = item.instruction,
                                                triggerPhrase = triggerPhrase,
                                                sourceCode = item.sourceCode,
                                                language = item.language
                                            )
                                        } else item
                                    }
                                }
                                store.recordTaskResult(true)
                                upgradeTitle = ""
                                triggerPhrase = ""
                                upgradeInput = ""
                                statusMsg = "✅ '${saved.title}' লিলিতে আপডেট ও সক্রিয় হয়েছে! এখন ভয়েস বা চ্যাটে ব্যবহার করতে পারেন।"
                            } catch (e: Exception) {
                                store.recordTaskResult(false)
                                statusMsg = "⚠ আপডেট ত্রুটি: ${e.message}"
                            }
                            busy = false
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("self_upgrade_apply_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonCyan, contentColor = CyberColors.DeepVoid)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Apply Upgrade")
                    Spacer(Modifier.width(6.dp))
                    Text(if (busy) "আপডেট হচ্ছে..." else "লিলিতে আপডেট ও সক্রিয় করুন", fontWeight = FontWeight.Bold)
                }

                if (statusMsg.isNotBlank()) {
                    Text(
                        statusMsg,
                        color = if (statusMsg.startsWith("✅")) CyberColors.NeonGreen else CyberColors.NeonAmber,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Box 2: Installed Live Upgrades List
        Surface(
            color = CyberColors.CardSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, CyberColors.NeonBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "২) সক্রিয় সেলফ-আপডেটসমূহ (${skills.size})",
                    color = CyberColors.NeonGreen,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                if (skills.isEmpty()) {
                    Text(
                        "এখনো কোনো কাস্টম আপডেট নেই। আপনি চ্যাটে বা ভয়েসেও বলতে পারেন: \"লিলি, তোমার ভেতরে এই নিয়মটা আপডেট করো...\"",
                        color = CyberColors.MutedText,
                        fontSize = 12.sp
                    )
                } else {
                    skills.forEach { skill ->
                        SkillUpgradeCard(
                            skill = skill,
                            onToggle = { enabled -> LilySelfUpgradeManager.toggleSkill(ctx, skill.id, enabled) },
                            onDelete = { LilySelfUpgradeManager.deleteSkill(ctx, skill.id) }
                        )
                    }
                }
            }
        }

        // Box 3: Full App Binary Update (APK Release Check)
        Surface(
            color = CyberColors.CardSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, CyberColors.NeonAmber.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("৩) অ্যাপ (APK) ভার্সন সেলফ-আপডেট", color = CyberColors.NeonAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    "নতুন ভার্সন (${UpdateManager.currentVersionLabel(ctx)}) থেকে আপডেট করতে চাইলে সরাসরি চেক বা APK লিংক থেকে ইনস্টল করুন।",
                    color = CyberColors.MutedText,
                    fontSize = 11.5.sp
                )
                OutlinedButton(
                    onClick = {
                        if (act != null) UpdateManager.check(act, true)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, CyberColors.NeonCyan)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Check Update", tint = CyberColors.NeonCyan)
                    Spacer(Modifier.width(6.dp))
                    Text("নতুন APK ভার্সন চেক করুন", color = CyberColors.NeonCyan, fontWeight = FontWeight.Bold)
                }
                OutlinedTextField(
                    value = apkUrl,
                    onValueChange = { apkUrl = it },
                    label = { Text("সরাসরি APK লিংক (.apk)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (act != null) UpdateManager.installFromApkUrl(act, apkUrl)
                    },
                    enabled = apkUrl.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = CyberColors.NeonGreen, contentColor = CyberColors.DeepVoid)
                ) {
                    Text("ডাউনলোড ও আপডেট ইনস্টল করুন", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SkillUpgradeCard(
    skill: LilyLiveSkill,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = Color(0xFF0A1D3B),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (skill.enabled) CyberColors.NeonGreen.copy(alpha = 0.6f) else CyberColors.NeonBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(skill.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        buildString {
                            append(skill.language)
                            if (skill.triggerPhrase.isNotBlank()) append(" • ট্রিগার: ${skill.triggerPhrase}")
                        },
                        color = CyberColors.NeonCyan,
                        fontSize = 11.sp
                    )
                }
                Switch(checked = skill.enabled, onCheckedChange = onToggle)
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete Skill", tint = Color(0xFFF87171))
                }
            }
            Text(skill.instruction, color = CyberColors.MutedText, fontSize = 11.5.sp, lineHeight = 16.sp)
        }
    }
}
