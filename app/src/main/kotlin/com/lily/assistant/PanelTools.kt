package com.lily.assistant

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject

/** Lili's voice tools for the Notes pad, saved code files and opening her own screens. PhoneTools hands every call to handle() first. */
object PanelTools {
    private fun ok(m: String) = JSONObject().put("result", m)
    private fun err(m: String) = JSONObject().put("error", m)

    fun declare(arr: JSONArray, behavior: String?) {
        fun f(n: String, d: String, p: Map<String, Pair<String, String>> = emptyMap(), r: List<String> = emptyList()) = PhoneTools.fn(n, d, behavior, p, r)
        arr.put(f("note_add", "Write a note into the Notes pad of the app.", mapOf("text" to ("STRING" to "the note text")), listOf("text")))
        arr.put(f("note_list", "Read the saved notes."))
        arr.put(f("save_code_file", "Save software you wrote as a real file in the app's Code files. Write COMPLETE, runnable code.", mapOf(
            "filename" to ("STRING" to "file name with extension, for example calc.py"), "code" to ("STRING" to "the full source code")), listOf("filename", "code")))
        arr.put(f("delegate_agent", "Give a job to a silent sub-agent. They work in the background and report back; only YOU speak to the user. browser: 'open https://...' or 'read'. task: 'minutes|text' for a reminder. code: 'file.txt|content' or a description of the file.", mapOf(
            "agent" to ("STRING" to "browser|task|code"), "payload" to ("STRING" to "the command for that agent")), listOf("agent", "payload")))
        arr.put(f("open_panel", "Open one of Lili's own screens.", mapOf("name" to ("STRING" to "notes|code|agents|cctv|taskbox")), listOf("name")))
    }

    fun handle(ctx: Context, name: String, a: JSONObject): JSONObject? = when (name) {
        "note_add" -> if (a.optString("text").isBlank()) err("empty note") else { NotesStore.add(ctx, a.optString("text").trim()); ok("note saved") }
        "note_list" -> ok(NotesStore.listText(ctx))
        "save_code_file" -> if (a.optString("code").isBlank()) err("no code given") else ok("saved as " + CodeStore.save(ctx, a.optString("filename"), a.optString("code")) + " in Code files")
        "delegate_agent" -> {
            val ag = a.optString("agent").lowercase().trim()
            if (ag !in setOf("browser", "task", "code")) err("agent must be browser, task or code")
            else { LiliHub.start(ctx); if (LiliHub.dispatch(ag, a.optString("payload"))) ok("sent to the $ag agent. It will report back; then tell the user the result.") else err("could not send the job") }
        }
        "open_panel" -> openPanel(ctx, a.optString("name").lowercase().trim())
        else -> null
    }

    private fun openPanel(ctx: Context, n: String): JSONObject {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        when (n) {
            "agents", "ten_action" -> { try { ctx.startActivity(Intent(ctx, AgentsActivity::class.java).addFlags(flags)) } catch (_: Exception) {}; return ok("opened the Agents screen") }
        }
        if (n !in setOf("notes", "code", "cctv", "taskbox")) return err("name must be notes, code, agents, cctv or taskbox")
        AppState.openPanel.value = n
        try { ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) } catch (_: Exception) {}
        return ok("opened $n")
    }
}
