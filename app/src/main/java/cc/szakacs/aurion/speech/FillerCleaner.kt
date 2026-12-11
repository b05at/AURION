package cc.szakacs.aurion.speech

/**
 * Räumt Diktate auf: Füllwörter (äh, ähm, hm, uh, um …), Verlegenheitsfloskeln,
 * versehentliche Wortwiederholungen ("ich ich") und die Zeichensetzung drumherum.
 * Bewusst vorsichtig – Wörter mit Bedeutung ("also", "halt") bleiben stehen.
 */
object FillerCleaner {
    // Laute: äh, ähm, äähm, öhm, ehm, hm, hmm, mhm, uh, uhm, um, erm
    // Achtung: deutsches "um" ist ein echtes Wort – nur "umm"/"uhm" gelten als Füllwort
    private const val F = "(?:ä+h+m*|ö+h+m*|e+h+m+|h+m+|m+h+m+|u+h+m*|u+m{2,}|e+r+m+)"
    private val sounds = Regex("(?iu)(^|[\\s,;:(])$F(?=[\\s,.;:!?)…-]|$),?")
    // ", ähm," mitten im Satz -> einfach weg
    private val between = Regex("(?iu),\\s*$F\\s*,\\s*")
    // Floskeln, die keinen Inhalt tragen
    private val phrases = Regex(
        "(?iu)(^|[\\s,])(sozusagen|quasi|weißt du|weisst du|you know)(?=[\\s,.;:!?]|$),?"
    )
    // "ich ich", "the the"
    private val repeats = Regex("(?iu)\\b(\\p{L}+)(\\s+\\1\\b)+")

    fun clean(input: String): String {
        if (input.isBlank()) return input
        var s = input
        s = between.replace(s, " ")
        repeat(2) {   // zweimal, damit "äh, ähm" vollständig verschwindet
            s = sounds.replace(s) { m -> m.groupValues[1].let { if (it.isBlank()) it else if (it == "(") it else " " } }
        }
        s = phrases.replace(s) { m -> if (m.groupValues[1].isBlank()) m.groupValues[1] else " " }
        s = repeats.replace(s) { m -> m.groupValues[1] }
        // Zeichensetzung reparieren
        s = s.replace(Regex("\\s+([,.;:!?])"), "$1")
            .replace(Regex(",\\s*,+"), ",")
            .replace(Regex(",\\s*([.!?])"), "$1")
            .replace(Regex("([.!?])\\s*,"), "$1")
            .replace(Regex("(?m)^[\\s,;:.]+"), "")
            .replace(Regex(",\\s*$"), ".")
            .replace(Regex("[ \\t]{2,}"), " ")
            .trim()
        // Satzanfänge groß
        s = Regex("(^|[.!?]\\s+)(\\p{Ll})").replace(s) { m -> m.groupValues[1] + m.groupValues[2].uppercase() }
        return s
    }
}
