package cc.szakacs.aurion.speech

import android.content.Context
import cc.szakacs.aurion.data.Settings

/**
 * Eigenes Wörterbuch fürs Diktat: "falsch => richtig" pro Zeile.
 * Korrigiert Begriffe, die die Spracherkennung regelmäßig falsch schreibt (z. B. Produktnamen).
 */
object Vocabulary {
    fun rules(raw: String): List<Pair<Regex, String>> = raw.lines().mapNotNull { line ->
        val parts = line.split(Regex("\\s*(=>|->|→|=)\\s*"), limit = 2)
        if (parts.size != 2) return@mapNotNull null
        val from = parts[0].trim(); val to = parts[1].trim()
        if (from.isEmpty() || to.isEmpty()) return@mapNotNull null
        // Ganze Wörter, Groß/klein egal, Leerzeichen flexibel
        val pattern = from.split(Regex("\\s+")).joinToString("\\s+") { Regex.escape(it) }
        Regex("(?iu)(?<![\\p{L}\\d])$pattern(?![\\p{L}\\d])") to to
    }

    fun apply(ctx: Context, text: String): String {
        var s = text
        rules(Settings.get(ctx).dictVocabulary).forEach { (re, to) -> s = re.replace(s) { to } }
        return s
    }
}
