package com.lily.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun readArr(f: File): JSONArray = try { if (f.exists()) JSONArray(f.readText()) else JSONArray() } catch (_: Exception) { JSONArray() }

// ------------------------------------------------------------------ notes, code files, memory

data class NoteItem(val id: String, val text: String, val time: String)

object NotesStore {
    val version = mutableStateOf(0)
    private fun file(c: Context) = File(c.filesDir, "notes.json")
    @Synchronized fun load(c: Context): List<NoteItem> {
        val a = readArr(file(c))
        return (0 until a.length()).mapNotNull { k ->
            val o = a.optJSONObject(k) ?: return@mapNotNull null
            NoteItem(o.optString("id"), o.optString("text"), o.optString("time"))
        }.reversed()
    }
    @Synchronized private fun saveAll(c: Context, l: List<NoteItem>) {
        val a = JSONArray()
        l.reversed().forEach { a.put(JSONObject().put("id", it.id).put("text", it.text).put("time", it.time)) }
        file(c).writeText(a.toString())
        version.value = version.value + 1
    }
    @Synchronized fun add(c: Context, text: String) {
        val l = load(c).toMutableList()
        l.add(0, NoteItem(System.nanoTime().toString(), text, SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date())))
        saveAll(c, l)
    }
    @Synchronized fun delete(c: Context, id: String) = saveAll(c, load(c).filter { it.id != id })
    fun listText(c: Context): String = load(c).take(20).joinToString("\n") { "- ${it.text} (${it.time})" }.ifBlank { "no notes yet" }
}

/** Code that Lili wrote, saved as real files in files/projects/. */
object CodeStore {
    val version = mutableStateOf(0)
    fun dir(c: Context): File = File(c.filesDir, "projects").apply { mkdirs() }
    fun save(c: Context, filename: String, code: String): String {
        val safe = filename.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").trim('.').ifBlank { "code.txt" }.take(80)
        File(dir(c), safe).writeText(code)
        version.value = version.value + 1
        return safe
    }
    fun list(c: Context): List<File> = (dir(c).listFiles()?.toList() ?: emptyList()).sortedByDescending { it.lastModified() }
    fun delete(c: Context, f: File) { f.delete(); version.value = version.value + 1 }
}

/** Every chat line (typed and spoken) is kept in files/memory.json, so it is still there after the app is closed. */
object MemoryStore {
    private fun file(c: Context) = File(c.filesDir, "memory.json")
    @Synchronized fun save(c: Context) {
        try {
            val a = JSONArray()
            AppState.messages.toList().takeLast(300).forEach { a.put(JSONObject().put("role", it.role).put("text", it.text)) }
            file(c).writeText(a.toString())
        } catch (_: Exception) {}
    }
    @Synchronized fun restore(c: Context) {
        if (AppState.messages.isNotEmpty()) return
        val a = readArr(file(c))
        for (k in 0 until a.length()) {
            val o = a.optJSONObject(k) ?: continue
            AppState.messages.add(Msg(o.optString("role"), o.optString("text")))
        }
    }
}

// ------------------------------------------------------------------ screens

private val Bg = Color(0xFF0A1A3A)
private val Soft = Color(0xB3FFFFFF)
private val CardBg = Color(0x22FFFFFF)

@Composable
private fun PanelFrame(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().pointerInput(Unit) {}.background(Bg).statusBarsPadding().imePadding().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onClose) { Text("‹ Back") }
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
fun NotesScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val v = NotesStore.version.value
    val list = remember(v) { NotesStore.load(ctx) }
    var text by remember { mutableStateOf("") }
    PanelFrame("📝 Notes", onClose) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it }, modifier = Modifier.weight(1f), placeholder = { Text("নোট লেখো...") })
            Button(onClick = { if (text.isNotBlank()) { NotesStore.add(ctx, text.trim()); text = "" } }, modifier = Modifier.padding(start = 8.dp)) { Text("Add") }
        }
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.id }) { n ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardBg).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(n.text, color = Color.White)
                        Text(n.time, color = Soft, fontSize = 11.sp)
                    }
                    Text("✕", color = Soft, modifier = Modifier.clickable { NotesStore.delete(ctx, n.id) }.padding(8.dp))
                }
            }
        }
    }
}

@Composable
fun CodeScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val v = CodeStore.version.value
    val files = remember(v) { CodeStore.list(ctx) }
    var open by remember { mutableStateOf<String?>(null) }
    PanelFrame("💻 Code files", onClose) {
        if (files.isEmpty()) Text("এখনো কোনো ফাইল নেই। লিলিকে বলো: একটা স্ক্রিপ্ট বা সফটওয়্যার লিখে দাও।", color = Soft)
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(files, key = { it.name }) { f ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardBg).padding(10.dp)) {
                    Row(Modifier.fillMaxWidth().clickable { open = if (open == f.name) null else f.name }) {
                        Text("📄 ${f.name}", color = Color.White, modifier = Modifier.weight(1f))
                        Text("${f.length()} B", color = Soft, fontSize = 12.sp)
                    }
                    if (open == f.name) {
                        val code = remember(f.name, f.lastModified()) { try { f.readText() } catch (_: Exception) { "" } }
                        Text(code.take(4000), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Color(0xFF7DFF9A), modifier = Modifier.padding(vertical = 6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = {
                                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, code).putExtra(Intent.EXTRA_SUBJECT, f.name), null))
                            }) { Text("Share") }
                            OutlinedButton(onClick = {
                                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("code", code))
                            }) { Text("Copy") }
                            OutlinedButton(onClick = { CodeStore.delete(ctx, f); open = null }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }
}
