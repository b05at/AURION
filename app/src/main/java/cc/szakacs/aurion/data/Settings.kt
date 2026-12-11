package cc.szakacs.aurion.data

import android.content.Context
import android.content.SharedPreferences

enum class LangMode { AUTO, DE, EN }

/** App-Einstellungen (SharedPreferences). */
class Settings private constructor(private val p: SharedPreferences) {

    var langMode: LangMode
        get() = runCatching { LangMode.valueOf(p.getString("lang", "AUTO")!!) }.getOrDefault(LangMode.AUTO)
        set(v) = p.edit().putString("lang", v.name).apply()

    /** Sprache der letzten Eingabe – wird im Auto-Modus für Erkennung/Antwort genutzt */
    var lastLang: String
        get() = p.getString("lastLang", "de")!!
        set(v) = p.edit().putString("lastLang", v).apply()

    var speakReplies: Boolean
        get() = p.getBoolean("speak", true)
        set(v) = p.edit().putBoolean("speak", v).apply()

    var listenOnOpen: Boolean
        get() = p.getBoolean("listenOnOpen", true)
        set(v) = p.edit().putBoolean("listenOnOpen", v).apply()

    /** Name der gewählten TTS-Stimme (null = Systemstandard) */
    var voiceDe: String?
        get() = p.getString("voiceDe", null)
        set(v) = p.edit().putString("voiceDe", v).apply()

    var voiceEn: String?
        get() = p.getString("voiceEn", null)
        set(v) = p.edit().putString("voiceEn", v).apply()

    var speechRate: Float
        get() = p.getFloat("speechRate", 1.05f)
        set(v) = p.edit().putFloat("speechRate", v).apply()

    // ---- Wetter ----
    var weatherUseDevice: Boolean
        get() = p.getBoolean("wxDevice", true)
        set(v) = p.edit().putBoolean("wxDevice", v).apply()

    var weatherPlaceName: String?
        get() = p.getString("wxName", null)
        set(v) = p.edit().putString("wxName", v).apply()

    var weatherLat: Double
        get() = p.getString("wxLat", "0")!!.toDouble()
        set(v) = p.edit().putString("wxLat", v.toString()).apply()

    var weatherLon: Double
        get() = p.getString("wxLon", "0")!!.toDouble()
        set(v) = p.edit().putString("wxLon", v.toString()).apply()

    /** Eigene Anweisungen wie bei ChatGPT/Claude: was Aurion über dich wissen soll */
    var aboutMe: String
        get() = p.getString("aboutMe", "")!!
        set(v) = p.edit().putString("aboutMe", v).apply()

    /** Eigene Anweisungen: wie Aurion antworten soll */
    var replyStyle: String
        get() = p.getString("replyStyle", "")!!
        set(v) = p.edit().putString("replyStyle", v).apply()

    /** Diktat: Füllwörter (äh, ähm …) und Wiederholungen entfernen */
    var dictCleanup: Boolean
        get() = p.getBoolean("dictCleanup", true)
        set(v) = p.edit().putBoolean("dictCleanup", v).apply()

    /** Eigenes Wörterbuch fürs Diktat ("falsch => richtig" je Zeile) */
    var dictVocabulary: String
        get() = p.getString("dictVocab", "")!!
        set(v) = p.edit().putString("dictVocab", v).apply()

    /** Diktat-Tastatur: Sprache ("de"/"en") */
    var imeLang: String
        get() = p.getString("imeLang", "de")!!
        set(v) = p.edit().putString("imeLang", v).apply()

    /** Diktat-Tastatur: nach dem Einfügen zurück zur vorherigen Tastatur */
    var imeAutoReturn: Boolean
        get() = p.getBoolean("imeAutoReturn", true)
        set(v) = p.edit().putBoolean("imeAutoReturn", v).apply()

    /** Websuche automatisch bei Fragen nach Aktuellem */
    var webAuto: Boolean
        get() = p.getBoolean("webAuto", true)
        set(v) = p.edit().putBoolean("webAuto", v).apply()

    /** Hardware fürs Sprachmodell: "auto", "gpu" oder "cpu" */
    var llmBackend: String
        get() = p.getString("llmBackend", "auto")!!
        set(v) = p.edit().putString("llmBackend", v).apply()

    /** Zuletzt funktionierende Ladeart je Modell (gilt bis zum nächsten App-Update) */
    fun llmPlanFor(path: String): String? {
        val v = p.getString("llmPlan:" + java.io.File(path).name, null) ?: return null
        return v.substringAfter('|').takeIf { v.substringBefore('|') == appVersion() }
    }

    fun setLlmPlanFor(path: String, plan: String) {
        p.edit().putString("llmPlan:" + java.io.File(path).name, appVersion() + "|" + plan).apply()
    }

    /** Absturzschutz: Ladeart, die gerade versucht wird ("datei|plan") */
    var llmTrying: String?
        get() = p.getString("llmTrying", null)
        set(v) { p.edit().putString("llmTrying", v).commit() }

    private fun appVersion(): String = runCatching {
        val c = appCtx!!
        c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode.toString()
    }.getOrDefault("0")

    /** Benachrichtigung, wenn eine Antwort im Hintergrund fertig ist */
    var notifyWhenDone: Boolean
        get() = p.getBoolean("notifyDone", true)
        set(v) = p.edit().putBoolean("notifyDone", v).apply()

    /** Hugging-Face-Token für lizenzpflichtige Modelle (Gemma) */
    var hfToken: String?
        get() = p.getString("hfToken", null)
        set(v) = p.edit().putString("hfToken", v).apply()

    var modelPath: String?
        get() = p.getString("modelPath", null)
        set(v) = p.edit().putString("modelPath", v).apply()

    var downloadId: Long
        get() = p.getLong("downloadId", -1L)
        set(v) = p.edit().putLong("downloadId", v).apply()

    var downloadTarget: String?
        get() = p.getString("downloadTarget", null)
        set(v) = p.edit().putString("downloadTarget", v).apply()

    // ---- Bring! ----
    var bringEmail: String?
        get() = p.getString("bringEmail", null)
        set(v) = p.edit().putString("bringEmail", v).apply()

    var bringPassword: String?
        get() = p.getString("bringPw", null)
        set(v) = p.edit().putString("bringPw", v).apply()

    var bringUserUuid: String?
        get() = p.getString("bringUuid", null)
        set(v) = p.edit().putString("bringUuid", v).apply()

    var bringToken: String?
        get() = p.getString("bringToken", null)
        set(v) = p.edit().putString("bringToken", v).apply()

    var bringTokenExpiry: Long
        get() = p.getLong("bringExp", 0L)
        set(v) = p.edit().putLong("bringExp", v).apply()

    var bringListUuid: String?
        get() = p.getString("bringList", null)
        set(v) = p.edit().putString("bringList", v).apply()

    var bringListName: String?
        get() = p.getString("bringListName", null)
        set(v) = p.edit().putString("bringListName", v).apply()

    fun clearBring() {
        p.edit().remove("bringEmail").remove("bringPw").remove("bringUuid").remove("bringToken")
            .remove("bringExp").remove("bringList").remove("bringListName").apply()
    }

    companion object {
        @Volatile private var instance: Settings? = null
        @Volatile private var appCtx: Context? = null

        fun get(ctx: Context): Settings {
            if (appCtx == null) appCtx = ctx.applicationContext
            return instance ?: synchronized(this) {
                instance ?: Settings(ctx.applicationContext.getSharedPreferences("aurion", Context.MODE_PRIVATE))
                    .also { instance = it }
            }
        }
    }
}
