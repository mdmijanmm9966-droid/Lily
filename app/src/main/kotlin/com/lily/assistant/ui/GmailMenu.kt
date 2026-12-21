package com.lily.assistant.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lily.assistant.GmailCleaner
import kotlinx.coroutines.launch

private const val PREF = "lily_gmail"
private const val K_USER = "user"
private const val K_PASS = "app_password"

/**
 * লিলির টপ বারের actions-এ বসান:
 *   TopAppBar(title = { Text("Lily") }, actions = { GmailCleanMenuButton() })
 * ৩ ডট চাপলে মেনু খুলবে, মেনু থেকে "Gmail ফালতু মেইল ক্লিন" চাপলে ডায়ালগ আসবে।
 */
@Composable
fun GmailCleanMenuButton() {
    var menuOpen by remember { mutableStateOf(false) }
    var dialogOpen by remember { mutableStateOf(false) }

    Box {
        IconButton(onClick = { menuOpen = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "মেনু")
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text("Gmail ফালতু মেইল ক্লিন") },
                onClick = {
                    menuOpen = false
                    dialogOpen = true
                }
            )
        }
    }

    if (dialogOpen) {
        GmailCleanDialog(onDismiss = { dialogOpen = false })
    }
}

/**
 * আপনার যদি আগে থেকেই ৩ ডট মেনু থাকে, ওখানে শুধু একটা DropdownMenuItem যোগ করে
 * তার onClick-এ dialogOpen = true করুন এবং এই ফাংশনটা কল করুন।
 */
@Composable
fun GmailCleanDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences(PREF, Context.MODE_PRIVATE) }

    var user by remember { mutableStateOf(prefs.getString(K_USER, "") ?: "") }
    var pass by remember { mutableStateOf(prefs.getString(K_PASS, "") ?: "") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    fun run(dry: Boolean) {
        if (busy) return
        prefs.edit().putString(K_USER, user.trim()).putString(K_PASS, pass).apply()
        busy = true
        status = if (dry) "খুঁজছি..." else "ক্লিন করছি..."
        scope.launch {
            val r = GmailCleaner.cleanJunk(user, pass, dryRun = dry)
            status = r.message
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Gmail ক্লিনার") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("Gmail ঠিকানা") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("App Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Promotions ও Spam মেইল Trash-এ যাবে, পার্মানেন্ট ডিলিট হবে না।",
                    modifier = Modifier.padding(top = 4.dp)
                )
                if (status.isNotEmpty()) Text(status)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(enabled = !busy, onClick = { run(dry = true) }) { Text("টেস্ট") }
                TextButton(enabled = !busy, onClick = { run(dry = false) }) { Text("ক্লিন করো") }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("বন্ধ") }
        }
    )
}
