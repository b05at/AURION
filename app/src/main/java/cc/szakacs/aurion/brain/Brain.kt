package cc.szakacs.aurion.brain

import android.content.Context
import cc.szakacs.aurion.bring.BringClient
import cc.szakacs.aurion.bring.BringItem
import cc.szakacs.aurion.data.LangMode
import cc.szakacs.aurion.data.Settings
import cc.szakacs.aurion.data.Store
import cc.szakacs.aurion.reminders.Reminders
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

enum class CardKind { REMINDER, SHOPPING, TIMER, CALL, NONE }

data class Reply(
    val text: String,
    val lang: String,
    val card: CardKind = CardKind.NONE,
    val cardTitle: String? = null,
    val cardLines: List<String> = emptyList(),
    /** Einkaufsliste für die Karte: ganze Liste, neu hinzugefügte und entfernte Artikel */
    val shopping: ShoppingView? = null,
    /** Timer, der in der Karte live angezeigt wird */
    val timerId: String? = null,
    /** Kontakte zur Auswahl (Anrufe) */
    val contacts: List<ContactMatch>? = null,
    /** Anruf braucht noch Berechtigungen */
    val needsCallPermission: Boolean = false,
)

data class ShoppingView(
    val listName: String,
    val items: List<BringItem>,
    val added: Set<String> = emptySet(),
    val removed: List<String> = emptyList(),
)

/**
 * Versteht Sprachbefehle in DE/EN – regelbasiert, ohne Sprachmodell:
 * Erinnerungen, Bring!-Einkaufsliste, Anrufe und Timer.
 */
class Brain(private val ctx: Context) {

    private val store = Store.get(ctx)
    private val settings = Settings.get(ctx)
    private val bring = BringClient(settings)
    private val device = DeviceActions(ctx)

    /** Offene Rückfrage (z. B. "Wann soll ich dich erinnern?") */
    private sealed class Pending {
        data class ReminderTime(val text: String) : Pending()
        data class ReminderText(val time: LocalDateTime) : Pending()
        object ShoppingItems : Pending()
        data class TimerDuration(val label: String?) : Pending()
        /** Mehrere Kontakte gefunden – Auswahl abwarten und für [spoken] merken */
        data class ChooseContact(val spoken: String, val options: List<ContactMatch>) : Pending()
    }

    private var pending: Pending? = null

    fun resetConversation() {
        pending = null
    }

    suspend fun handle(input: String): Reply {
        val text = normalize(input.trim())
        val lang = when (settings.langMode) {
            LangMode.DE -> "de"
            LangMode.EN -> "en"
            LangMode.AUTO -> Lang.detect(text, settings.lastLang)
        }
        settings.lastLang = lang
        return try {
            route(text, lang)
        } catch (e: Exception) {
            Reply(t(lang, "Da ist etwas schiefgelaufen: ${e.message}", "Something went wrong: ${e.message}"), lang)
        }
    }

    private suspend fun route(text: String, lang: String): Reply {
        val l = text.lowercase(Locale.ROOT)

        // --- Offene Rückfragen ---
        (pending as? Pending.ChooseContact)?.let { p ->
            pending = null
            if (Regex("^(abbrechen|keine?[nrs]?|niemand|nein|cancel|none|nobody)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text.trim()))
                return Reply(t(lang, "Okay, abgebrochen.", "Okay, cancelled."), lang)
            ContactAliases.pick(text, p.options)?.let { c -> return contactChosen(p, c, lang) }
            // Keine Auswahl erkannt -> ganz normal weiter
        }
        pending?.let { p ->
            pending = null
            if (!isCancel(l)) when (p) {
                is Pending.ReminderTime -> {
                    val r = TimeParser.parse(text)
                    if (r.dateTime != null) return createReminder(p.text, r.dateTime, lang)
                }
                is Pending.ReminderText -> return createReminder(cleanReminderText(text), p.time, lang)
                Pending.ShoppingItems -> return addShopping(parseItems(text), lang)
                is Pending.TimerDuration -> {
                    val d = DurationParser.parse(text)
                    if (d != null) return startTimer(d.ms, p.label, lang)
                }
                is Pending.ChooseContact -> Unit
            } else return Reply(t(lang, "Okay, abgebrochen.", "Okay, cancelled."), lang)
        }

        // --- Timer ---
        if (Regex("\\b(timer\\w*|countdown|kurzzeitwecker|eieruhr|stoppuhr)\\b").containsMatchIn(l)) return timerIntent(text, l, lang)

        // --- Anrufen ---
        Regex("^(bitte\\s+)?(ruf\\w*|anrufen|telefonier\\w*(\\s+mit)?|call|phone|ring|dial|wähl\\w*)\\s+(.+?)(\\s+an)?[.!?]*$").find(l)?.let { m ->
            if (!Regex("^(an|mich|mir)$").matches(m.groupValues[4].trim())) return callIntent(text, m.groupValues[4], lang)
        }

        // --- Erinnerungen auflisten ---
        if (Regex("(welche|meine|offene|zeig\\w*|liste?)\\s+(\\w+\\s+)?erinnerungen|what reminders|my reminders|list (my )?reminders|show (my )?reminders").containsMatchIn(l)) {
            return listReminders(lang)
        }

        // --- Erinnerung anlegen ---
        if (Regex("\\b(erinner\\w*|remind\\w*|reminder)\\b").containsMatchIn(l)) {
            return reminderIntent(text, lang)
        }

        // --- Einkaufsliste ---
        val mentionsList = Regex("einkaufsliste|einkaufszettel|bring!?|shopping ?list|grocery ?list|\\bliste\\b|\\blist\\b").containsMatchIn(l)
        if (mentionsList && Regex("^(was|what|zeig|show|lies|read)|was steht|what's on|what is on|was brauchen|what do (i|we) need").containsMatchIn(l)) {
            return readShopping(lang)
        }
        if (mentionsList && Regex("\\b(lösch\\w*|entfern\\w*|streich\\w*|nimm|remove|delete|take)\\b").containsMatchIn(l)) {
            val items = parseItems(text)
            if (items.isNotEmpty()) {
                items.forEach { bring.removeItem(it.name) }
                val rest = runCatching { bring.items() }.getOrDefault(emptyList())
                return Reply(t(lang, "${joinNames(items, lang)} von der Liste genommen.", "Removed ${joinNames(items, lang)} from the list."), lang,
                    CardKind.SHOPPING, "Bring!", items.map { "– ${it.name}" },
                    shopping = ShoppingView(settings.bringListName ?: "Bring!", rest, removed = items.map { it.name }))
            }
        }
        if (mentionsList || Regex("^(kauf\\w*|wir brauchen|ich brauche|we need|i need|buy)\\b").containsMatchIn(l)) {
            val items = parseItems(text)
            if (items.isEmpty()) {
                pending = Pending.ShoppingItems
                return Reply(t(lang, "Was soll ich auf die Einkaufsliste setzen?", "What should I add to the shopping list?"), lang)
            }
            return addShopping(items, lang)
        }

        // --- Alles andere ---
        return Reply(
            t(lang,
                "Das kann ich nicht. Ich kann Erinnerungen stellen, die Einkaufsliste führen, anrufen und Timer stellen – z. B. „Erinnere mich um 18 Uhr an die Wäsche“.",
                "I can't do that. I can set reminders, manage your shopping list, place calls and set timers – e.g. “Remind me at 6 pm to do the laundry”."),
            lang
        )
    }

    // ================= Erinnerungen =================

    private fun reminderIntent(text: String, lang: String): Reply {
        val parsed = TimeParser.parse(text)
        var body = cleanReminderText(parsed.rest)
        if (Regex("^(daran|das|dies|this|that|it)$", RegexOption.IGNORE_CASE).matches(body)) body = ""
        if (parsed.dateTime != null) {
            if (body.isBlank()) {
                pending = Pending.ReminderText(parsed.dateTime)
                return Reply(t(lang, "Woran soll ich dich erinnern?", "What should I remind you about?"), lang)
            }
            return createReminder(body, parsed.dateTime, lang)
        }
        if (body.isBlank()) return Reply(t(lang, "Woran und wann soll ich dich erinnern?", "What and when should I remind you?"), lang)
        pending = Pending.ReminderTime(body)
        return Reply(t(lang, "Wann soll ich dich an „$body“ erinnern?", "When should I remind you to $body?"), lang)
    }

    private fun createReminder(what: String, time: LocalDateTime, lang: String): Reply {
        val millis = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val r = Reminders.create(ctx, what, millis)
        val whenText = Reminders.formatWhen(ctx, r.triggerAt)
        return Reply(
            t(lang, "Ich erinnere dich $whenText: $what.", "I'll remind you $whenText: $what."), lang,
            CardKind.REMINDER, what, listOf(whenText)
        )
    }

    private fun listReminders(lang: String): Reply {
        val open = store.reminders.value.filter { !it.acknowledged }
        if (open.isEmpty()) return Reply(t(lang, "Du hast keine offenen Erinnerungen.", "You have no open reminders."), lang)
        return Reply(
            t(lang, "Du hast ${open.size} offene Erinnerung${if (open.size == 1) "" else "en"}.",
                "You have ${open.size} open reminder${if (open.size == 1) "" else "s"}."), lang,
            CardKind.REMINDER, t(lang, "Erinnerungen", "Reminders"),
            open.map { "${it.text} · ${Reminders.formatWhen(ctx, it.triggerAt)}" }
        )
    }

    private fun cleanReminderText(s: String): String {
        var r = s.trim()
        val prefixes = listOf(
            "^(hey\\s+|hallo\\s+|hi\\s+)?(aurion[,!]?\\s+)?",
            "^(bitte\\s+|please\\s+|kannst du\\s+|can you\\s+|could you\\s+)?",
            "^(mich\\s+)?(erinnere|erinner|erinnern|remind)\\s+(mich|uns|me|us)\\s*",
            "^(set\\s+a\\s+reminder|create\\s+a\\s+reminder|neue\\s+erinnerung|erstelle?\\s+(eine\\s+)?erinnerung|erinnerung)\\s*(:|for|to|that|about|an|für|zu|dass)?\\s*",
            "^(bitte\\s+|please\\s+)?",
            "^(daran|dran)\\s*,?\\s*",
            "^(dass|das|that|to|about|of|an|zu|wegen)\\s+",
        )
        prefixes.forEach { r = r.replace(Regex(it, RegexOption.IGNORE_CASE), "") }
        r = r.replace(Regex("\\s+(zu\\s+erinnern|erinnern|bitte|please)\\s*[.!?]*$", RegexOption.IGNORE_CASE), "")
        r = r.trim().trim(',', '.', '!', '?', ':').trim()
        return r.replaceFirstChar { it.uppercase() }
    }

    // ================= Einkaufsliste =================

    private suspend fun addShopping(items: List<BringItem>, lang: String): Reply {
        if (!bring.isConfigured) {
            return Reply(
                t(lang, "Bring! ist noch nicht verbunden. Melde dich in den Einstellungen an.",
                    "Bring! isn't connected yet. Please sign in under settings."), lang
            )
        }
        bring.addItems(items)
        val list = settings.bringListName ?: "Bring!"
        return Reply(
            t(lang, "${joinNames(items, lang)} ${if (items.size == 1) "steht" else "stehen"} jetzt auf der Liste.",
                "Added ${joinNames(items, lang)} to your list."), lang,
            CardKind.SHOPPING, list, items.map { if (it.spec.isBlank()) it.name else "${it.name} · ${it.spec}" },
            shopping = ShoppingView(
                list,
                runCatching { bring.items() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: items,
                added = items.map { it.name.lowercase() }.toSet()
            )
        )
    }

    private suspend fun readShopping(lang: String): Reply {
        if (!bring.isConfigured) return Reply(t(lang, "Bring! ist noch nicht verbunden.", "Bring! isn't connected yet."), lang)
        val items = bring.items()
        if (items.isEmpty()) return Reply(t(lang, "Die Einkaufsliste ist leer.", "Your shopping list is empty."), lang)
        return Reply(
            t(lang, "Auf der Liste: ${joinNames(items, lang)}.", "On your list: ${joinNames(items, lang)}."), lang,
            CardKind.SHOPPING, settings.bringListName ?: "Bring!",
            items.map { if (it.spec.isBlank()) it.name else "${it.name} · ${it.spec}" },
            shopping = ShoppingView(settings.bringListName ?: "Bring!", items)
        )
    }

    private val fillerWords = setOf(
        // de
        "bitte", "noch", "mal", "auf", "die", "meine", "unsere", "zur", "zu", "der", "den", "einkaufsliste", "einkaufszettel",
        "liste", "bring", "bring!", "hinzu", "drauf", "dazu", "setz", "setze", "setzen", "schreib", "schreibe", "schreiben",
        "füg", "füge", "fügen", "pack", "packe", "tu", "gib", "kannst", "du", "könntest", "ich", "wir", "brauche", "brauchen",
        "kaufen", "kauf", "auch", "von", "nimm", "lösche", "lösch", "entferne", "entfern", "streiche", "streich", "runter",
        "hey", "aurion", "hallo", "mir", "uns", "einkaufen", "das", "dies", "diese", "dieses", "es", "alles", "hier",
        // en
        "add", "put", "please", "to", "on", "my", "our", "the", "shopping", "grocery", "list", "can", "you", "could", "i",
        "we", "need", "buy", "also", "remove", "delete", "take", "off", "from", "get", "some", "this", "that", "it", "these",
    )

    fun parseItems(text: String): List<BringItem> {
        val parts = text.replace(Regex("[.!?]"), " ")
            .split(Regex(",|;|\\s+und\\s+|\\s+and\\s+|\\s+sowie\\s+|\\s*&\\s*|\\s+plus\\s+", RegexOption.IGNORE_CASE))
        val unit = "(kg|g|gramm|l|liter|ml|stück|stk|packung|packungen|pkg|flaschen?|dosen?|becher|gläser|glas|bund|x|pieces?|packs?|bottles?|cans?)"
        return parts.mapNotNull { raw ->
            val words = raw.trim().split(Regex("\\s+")).filter { it.isNotBlank() && it.lowercase(Locale.ROOT) !in fillerWords }
            if (words.isEmpty()) return@mapNotNull null
            var phrase = words.joinToString(" ")
            var spec = ""
            Regex("^(\\d+(?:[.,]\\d+)?|ein|eine|einen|zwei|drei|vier|fünf|sechs|a|one|two|three|four|five|six)\\s*$unit?\\s+(.+)$", RegexOption.IGNORE_CASE)
                .find(phrase)?.let { m ->
                    spec = (m.groupValues[1] + " " + m.groupValues[2]).trim()
                    phrase = m.groupValues[3]
                    if (spec.lowercase() in setOf("ein", "eine", "einen", "a", "one")) spec = ""
                }
            val name = phrase.trim().replaceFirstChar { it.uppercase() }
            if (name.length < 2) null else BringItem(name, spec)
        }.distinctBy { it.name.lowercase() }
    }

    private fun joinNames(items: List<BringItem>, lang: String): String {
        val names = items.map { it.name }
        return when (names.size) {
            0 -> ""
            1 -> names[0]
            else -> names.dropLast(1).joinToString(", ") + t(lang, " und ", " and ") + names.last()
        }
    }

    // ================= Timer =================

    private fun startTimer(ms: Long, label: String?, lang: String): Reply {
        val timer = cc.szakacs.aurion.timers.Timers.start(ctx, ms, label)
        val d = DurationParser.speak(ms, lang == "en")
        return Reply(
            t(lang, "Timer für $d gestartet" + (label?.let { " – $it" } ?: "") + ".", "Timer set for $d" + (label?.let { " – $it" } ?: "") + "."),
            lang, CardKind.TIMER, timerId = timer.id
        )
    }

    private fun timerIntent(text: String, l: String, lang: String): Reply {
        val en = lang == "en"
        val list = cc.szakacs.aurion.timers.Timers.timers.value.also { cc.szakacs.aurion.timers.Timers.load(ctx) }
        val all = cc.szakacs.aurion.timers.Timers.timers.value
        fun pick() = all.firstOrNull { tm -> tm.label != null && l.contains(tm.label.lowercase()) } ?: all.firstOrNull { it.ringing } ?: all.lastOrNull()

        when {
            Regex("\\b(stopp\\w*|stop|beend\\w*|abbrech\\w*|brich|lösch\\w*|cancel|aus|ausschalten|entfern\\w*|dismiss)\\b").containsMatchIn(l) -> {
                if (all.isEmpty()) return Reply(t(lang, "Es läuft gerade kein Timer.", "There's no timer running."), lang)
                if (Regex("\\b(alle|all)\\b").containsMatchIn(l)) {
                    cc.szakacs.aurion.timers.Timers.stopAll(ctx)
                    return Reply(t(lang, "Alle Timer gestoppt.", "All timers stopped."), lang)
                }
                val tm = pick()!!
                cc.szakacs.aurion.timers.Timers.stop(ctx, tm.id)
                return Reply(t(lang, "Timer${tm.label?.let { " „$it“" } ?: ""} gestoppt.", "Timer${tm.label?.let { " \"$it\"" } ?: ""} stopped."), lang)
            }
            Regex("\\b(pausier\\w*|pause|anhalten|halt\\w* an)\\b").containsMatchIn(l) -> {
                val tm = pick() ?: return Reply(t(lang, "Es läuft gerade kein Timer.", "There's no timer running."), lang)
                cc.szakacs.aurion.timers.Timers.pause(ctx, tm.id)
                return Reply(t(lang, "Timer pausiert.", "Timer paused."), lang, CardKind.TIMER, timerId = tm.id)
            }
            Regex("\\b(weiter\\w*|fortsetz\\w*|resume|continue)\\b").containsMatchIn(l) -> {
                val tm = all.firstOrNull { it.paused } ?: return Reply(t(lang, "Kein Timer ist pausiert.", "No timer is paused."), lang)
                cc.szakacs.aurion.timers.Timers.resume(ctx, tm.id)
                return Reply(t(lang, "Timer läuft weiter.", "Timer resumed."), lang, CardKind.TIMER, timerId = tm.id)
            }
            Regex("wie lange|wieviel zeit|wie viel zeit|restzeit|how long|how much time|time left|läuft noch|welche timer|meine timer|my timers").containsMatchIn(l) && DurationParser.parse(text) == null -> {
                if (all.isEmpty()) return Reply(t(lang, "Es läuft gerade kein Timer.", "There's no timer running."), lang)
                val parts = all.map { tm ->
                    val rem = DurationParser.speak((tm.remaining() / 1000 * 1000).coerceAtLeast(1000), en)
                    (tm.label?.let { "$it: " } ?: "") + if (tm.ringing) t(lang, "abgelaufen", "finished") else rem
                }
                return Reply(
                    t(lang, if (all.size == 1) "Noch ${parts[0]}." else "Laufende Timer: ${parts.joinToString(", ")}.",
                        if (all.size == 1) "${parts[0]} left." else "Running timers: ${parts.joinToString(", ")}."),
                    lang, CardKind.TIMER, timerId = all.last().id
                )
            }
            Regex("\\b(plus|mehr|verlänger\\w*|add|more|extend)\\b").containsMatchIn(l) && all.isNotEmpty() -> {
                val d = DurationParser.parse(text) ?: DurationParser.Result(60_000, "")
                val tm = pick()!!
                cc.szakacs.aurion.timers.Timers.addTime(ctx, tm.id, d.ms)
                return Reply(t(lang, "${DurationParser.speak(d.ms, false)} hinzugefügt.", "Added ${DurationParser.speak(d.ms, true)}."), lang, CardKind.TIMER, timerId = tm.id)
            }
        }
        // Neuen Timer stellen
        val d = DurationParser.parse(text)
        val label = timerLabel(d?.rest ?: l)
        if (d == null) {
            pending = Pending.TimerDuration(label)
            return Reply(t(lang, "Wie lange soll der Timer laufen?", "How long should the timer run?"), lang)
        }
        if (d.ms > 24 * 3600_000L) return Reply(t(lang, "Timer gehen bis 24 Stunden – für längere Zeiten nimm lieber eine Erinnerung.", "Timers go up to 24 hours – use a reminder for longer."), lang)
        list.size // (geladen)
        return startTimer(d.ms, label, lang)
    }

    private fun timerLabel(rest: String): String? {
        Regex("\\b(für|fuer|for|namens|called|named)\\s+(den |die |das |the |my |meine?n? )?(.+)$", RegexOption.IGNORE_CASE).find(rest)?.let {
            val v = it.groupValues[3].trim().trimEnd('.', '!', '?')
            if (v.isNotBlank() && v.length < 40) return v.replaceFirstChar { c -> c.uppercase() }
        }
        val filler = setOf("stell", "stelle", "starte", "start", "setz", "setze", "mach", "mache", "einen", "ein", "eine", "timer", "auf", "bitte",
            "mir", "set", "a", "for", "the", "please", "countdown", "kurzzeitwecker", "eieruhr", "hey", "aurion", "neuen", "new", "von", "über", "in")
        val words = rest.split(Regex("\\s+")).map { it.trim(',', '.', '!', '?') }.filter { it.isNotBlank() && it.lowercase() !in filler }
        return words.joinToString(" ").takeIf { it.length in 2..39 }?.replaceFirstChar { it.uppercase() }
    }

    // ================= Anrufe =================

    private fun callIntent(text: String, who: String, lang: String): Reply {
        var name = who.trim()
            .replace(Regex("^(bei|die nummer|the number|nummer|number|meine?n?|my)\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+(an|bitte|please|now|jetzt)$", RegexOption.IGNORE_CASE), "")
            .trim()
        // Nummer direkt
        if (Regex("^[+\\d][\\d /()-]{3,}$").matches(name)) {
            later { device.call(name) }
            return Reply(t(lang, "Ich rufe $name an.", "Calling $name."), lang, CardKind.CALL,
                contacts = listOf(ContactMatch(name, name, "Telefon")))
        }
        if (!device.canReadContacts() || !device.canCall()) {
            return Reply(
                t(lang, "Damit ich anrufen kann, erlaube bitte den Zugriff auf Kontakte und Telefon.", "To place calls, please allow access to contacts and phone."),
                lang, CardKind.CALL, cardTitle = name, needsCallPermission = true
            )
        }
        // Original-Schreibweise für die Suche verwenden
        val original = Regex(Regex.escape(name), RegexOption.IGNORE_CASE).find(text)?.value ?: name
        name = original
        // Früher ausgewählt? Dann direkt anrufen
        ContactAliases.get(ctx, name)?.let { c ->
            later { device.call(c.number) }
            return Reply(t(lang, "Ich rufe ${c.name} an.", "Calling ${c.name}."), lang, CardKind.CALL, contacts = listOf(c))
        }
        val found = device.findContacts(name)
        if (found.isEmpty()) {
            return Reply(t(lang, "Ich habe niemanden namens „$name“ in deinen Kontakten gefunden.", "I couldn't find \"$name\" in your contacts."), lang)
        }
        val sameName = found.map { it.name }.distinct()
        if (sameName.size == 1) {
            // ein Kontakt (ggf. mehrere Nummern -> beste nehmen)
            val c = found.first()
            later { device.call(c.number) }
            return Reply(t(lang, "Ich rufe ${c.name} an.", "Calling ${c.name}."), lang, CardKind.CALL, contacts = listOf(c))
        }
        return askContact(name, found, lang)
    }

    /** Mehrere Treffer: vorlesen, antippen oder per Sprache wählen lassen */
    private fun askContact(spoken: String, found: List<ContactMatch>, lang: String): Reply {
        val options = found.take(6)
        pending = Pending.ChooseContact(spoken, options)
        val dupNames = options.groupBy { it.name }.filter { it.value.size > 1 }.keys
        val list = options.mapIndexed { i, c -> "${i + 1}. ${c.name}" + (if (c.name in dupNames) " (${c.type})" else "") }
        return Reply(
            t(lang, "Ich habe mehrere Kontakte für „$spoken“: ${list.joinToString(", ")}. Welchen meinst du? Ich merke mir das.",
                "I found several contacts for \"$spoken\": ${list.joinToString(", ")}. Which one? I'll remember it."),
            lang, CardKind.CALL, contacts = options, cardTitle = spoken
        )
    }

    /** Auswahl getroffen: merken und anrufen */
    private fun contactChosen(p: Pending.ChooseContact, c: ContactMatch, lang: String): Reply {
        ContactAliases.save(ctx, p.spoken, c)
        val note = t(lang, " Ich merke mir: „${p.spoken}“ ist ${c.name}.", " Got it: \"${p.spoken}\" is ${c.name}.")
        later { device.call(c.number) }
        return Reply(t(lang, "Ich rufe ${c.name} an.", "Calling ${c.name}.") + note, lang, CardKind.CALL, contacts = listOf(c))
    }

    /** Anruf leicht verzögert starten, damit die Ansage nicht in den Anruf läuft */
    private fun later(block: () -> Unit) {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { block() } }, 1400)
    }

    /** Häufige Tippfehler bei Befehlswörtern korrigieren, damit Befehle trotzdem erkannt werden */
    private fun normalize(t: String): String {
        var r = t
        val fixes = listOf(
            "\\be+r+i+n+e*r+(?=[a-zäöü]|\\b)" to "erinner",          // errinnere, erinere, erinnner …
            "\\bre+m+i+n+d" to "remind",                                // remmind, reminnd
            "\\beinkau?f?s?l[iue]?s?t?e\\b" to "einkaufsliste",         // einkausliste, einkaufslste
            "\\beinkaufsz[ae]t+el\\b" to "einkaufszettel",
        )
        for ((pat, rep) in fixes) {
            r = Regex(pat, RegexOption.IGNORE_CASE).replace(r) { m ->
                if (m.value.first().isUpperCase()) rep.replaceFirstChar { it.uppercase() } else rep
            }
        }
        return r
    }

    private fun isCancel(l: String) = Regex("^(abbrechen|abbruch|stopp?|nichts|vergiss es|cancel|never ?mind|nothing)\\b").containsMatchIn(l)

    private fun t(lang: String, de: String, en: String) = if (lang == "en") en else de

    companion object {
        @Volatile private var instance: Brain? = null
        fun get(ctx: Context): Brain = instance ?: synchronized(this) {
            instance ?: Brain(ctx.applicationContext).also { instance = it }
        }
    }
}
