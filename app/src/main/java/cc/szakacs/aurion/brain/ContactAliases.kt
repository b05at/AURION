package cc.szakacs.aurion.brain

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * Gemerkte Kontakte: "oma" -> Oma Maria (+43…). Wird gespeichert, wenn bei mehreren Treffern
 * einer ausgewählt wurde, und beim nächsten Mal ohne Rückfrage verwendet.
 */
object ContactAliases {
    private const val PREF = "aurion_contact_aliases"
    private val _all = MutableStateFlow<Map<String, ContactMatch>>(emptyMap())
    val all: StateFlow<Map<String, ContactMatch>> = _all
    private var loaded = false

    /** "meine Oma" / "Oma" / "der Oma" -> "oma" */
    fun key(spoken: String): String = spoken.lowercase()
        .replace(Regex("^(meine[mnrs]?|meiner|die|der|den|dem|my|the)\\s+"), "")
        .replace(Regex("[^\\p{L}\\d ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun load(ctx: Context) {
        if (loaded) return
        val js = runCatching { JSONObject(prefs(ctx).getString("json", "{}") ?: "{}") }.getOrDefault(JSONObject())
        _all.value = js.keys().asSequence().mapNotNull { k ->
            val o = js.optJSONObject(k) ?: return@mapNotNull null
            k to ContactMatch(o.optString("name"), o.optString("number"), o.optString("type"))
        }.toMap()
        loaded = true
    }

    private fun persist(ctx: Context) {
        val js = JSONObject()
        _all.value.forEach { (k, c) -> js.put(k, JSONObject().put("name", c.name).put("number", c.number).put("type", c.type)) }
        prefs(ctx).edit().putString("json", js.toString()).apply()
    }

    fun get(ctx: Context, spoken: String): ContactMatch? {
        load(ctx)
        return _all.value[key(spoken)]
    }

    fun save(ctx: Context, spoken: String, c: ContactMatch) {
        load(ctx)
        val k = key(spoken)
        if (k.isBlank()) return
        _all.value = _all.value + (k to c)
        persist(ctx)
    }

    fun remove(ctx: Context, spoken: String) {
        load(ctx)
        _all.value = _all.value - key(spoken)
        persist(ctx)
    }

    fun list(ctx: Context): Map<String, ContactMatch> { load(ctx); return _all.value }

    /** Auswahl aus einer Antwort lesen: "die zweite", "2", "Maria", "die mobile Nummer" */
    fun pick(answer: String, options: List<ContactMatch>): ContactMatch? {
        val a = answer.lowercase().trim().trimEnd('.', '!', '?')
        val ordinals = listOf(
            listOf("1", "eins", "erste", "ersten", "erster", "erstes", "first", "one"),
            listOf("2", "zwei", "zweite", "zweiten", "zweiter", "second", "two"),
            listOf("3", "drei", "dritte", "dritten", "dritter", "third", "three"),
            listOf("4", "vier", "vierte", "vierten", "fourth", "four"),
            listOf("5", "fünf", "fünfte", "fünften", "fifth", "five"),
            listOf("6", "sechs", "sechste", "sechsten", "sixth", "six"),
        )
        val words = a.split(Regex("[^\\p{L}\\d]+")).filter { it.isNotBlank() }
        ordinals.forEachIndexed { i, ws -> if (i < options.size && words.any { it in ws }) return options[i] }
        if (words.any { it in setOf("letzte", "letzten", "last") }) return options.lastOrNull()
        // Nach Name oder Nummerntyp
        val meaningful = words.filter { it.length > 2 && it !in setOf("die", "der", "den", "das", "von", "mit", "bitte", "nimm", "nummer", "the", "please") }
        val byName = options.filter { o -> meaningful.any { w -> o.name.lowercase().contains(w) } }
        if (byName.map { it.name }.distinct().size == 1 && byName.isNotEmpty()) {
            if (byName.size == 1) return byName.first()
            val byType = byName.filter { o -> meaningful.any { w -> o.type.lowercase().contains(w) } }
            return byType.singleOrNull() ?: byName.first()
        }
        val byType = options.filter { o -> meaningful.any { w -> o.type.lowercase().contains(w) || w.contains(o.type.lowercase()) } }
        if (byType.size == 1) return byType.first()
        // Ziffern einer Nummer
        val digits = a.filter { it.isDigit() }
        if (digits.length >= 3) options.filter { it.number.filter(Char::isDigit).endsWith(digits) }.singleOrNull()?.let { return it }
        return null
    }
}
