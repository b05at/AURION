package cc.szakacs.aurion.data

import android.content.Context
import java.io.File

/**
 * Räumt einmalig Daten entfernter Funktionen weg (Sprachmodelle, Chatverlauf, Gedächtnis,
 * Diktate, Uhren-Kopplung) – gibt mehrere Gigabyte Speicher frei.
 */
object Cleanup {
    private const val VERSION = 1

    fun run(ctx: Context) {
        val prefs = ctx.getSharedPreferences("aurion", Context.MODE_PRIVATE)
        if (prefs.getInt("cleanupVersion", 0) >= VERSION) return
        Thread {
            runCatching {
                // Sprachmodelle (Gemma, Qwen, LiteRT …)
                listOfNotNull(ctx.getExternalFilesDir(null), ctx.filesDir).forEach { File(it, "models").deleteRecursively() }
                // Chat, Gedächtnis, Diktate, Verlauf
                listOf("memory.json", "chat.json", "transcripts.json", "conversations.json", "chat_id.txt",
                    "wear_adb.key", "wear_adb.crt", "wake_keywords.txt").forEach { File(ctx.filesDir, it).delete() }
                // GPU-/Modell-Cache
                ctx.cacheDir.listFiles()?.forEach { if (it.name.endsWith(".bin") || it.name.contains("litert") || it.name.endsWith(".cache")) it.deleteRecursively() }
                runCatching { ctx.deleteSharedPreferences("aurion_wear_install") }
                prefs.edit().remove("modelPath").remove("hfToken").remove("aboutMe").remove("replyStyle")
                    .remove("webAuto").remove("llmBackend").remove("dictVocab").remove("dictCleanup").remove("imeLang")
                    .remove("imeAutoReturn").remove("notifyDone").remove("llmTrying")
                    .putInt("cleanupVersion", VERSION).apply()
            }
        }.start()
    }
}
