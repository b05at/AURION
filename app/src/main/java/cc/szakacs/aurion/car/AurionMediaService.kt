package cc.szakacs.aurion.car

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.content.ContextCompat
import androidx.media.MediaBrowserServiceCompat
import cc.szakacs.aurion.R
import cc.szakacs.aurion.brain.Brain
import cc.szakacs.aurion.data.LangMode
import cc.szakacs.aurion.data.Settings
import cc.szakacs.aurion.data.Store
import cc.szakacs.aurion.speech.FloatList
import cc.szakacs.aurion.speech.Packs
import cc.szakacs.aurion.speech.WhisperEngine
import cc.szakacs.aurion.voice.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * Aurion in Android Auto als Medien-App.
 * Medien-Apps zeigt Android Auto auch dann an, wenn sie nicht aus dem Play Store stammen
 * ("Unbekannte Quellen"). Fragen kommen über die Suche / Google-Sprachsuche oder über
 * den Eintrag "Frag Aurion" (Mikrofon + Whisper); die Antwort wird vorgelesen und als
 * "Wiedergabe" mit Titel und Text angezeigt.
 */
class AurionMediaService : MediaBrowserServiceCompat() {

    private lateinit var session: MediaSessionCompat
    private lateinit var speaker: Speaker
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var focus: AudioFocusRequest? = null

    override fun onCreate() {
        super.onCreate()
        speaker = Speaker(this)
        session = MediaSessionCompat(this, "Aurion").apply {
            setCallback(callback)
            setPlaybackState(state(PlaybackStateCompat.STATE_NONE))
            isActive = true
        }
        sessionToken = session.sessionToken
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        runCatching { speaker.shutdown() }
        releaseFocus()
        session.release()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ Liste

    private val en get() = Settings.get(this).lastLang == "en"
    private fun tr(de: String, enText: String) = if (en) enText else de

    /** Aktuell gespielter Eintrag – bestimmt die Zusatztaste ("Erledigt"/"Stopp") */
    private var current: String? = null

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot =
        BrowserRoot(ROOT, Bundle().apply {
            putBoolean("android.media.browse.SEARCH_SUPPORTED", true)
            putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 2)   // Ordner als Kacheln
            putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)    // Einträge als Liste
        })

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowserCompat.MediaItem>>) {
        when (parentId) {
            ROOT -> {
                val open = Store.get(this).reminders.value.count { !it.acknowledged }
                cc.szakacs.aurion.timers.Timers.load(this)
                val timers = cc.szakacs.aurion.timers.Timers.timers.value.size
                result.sendResult(mutableListOf(
                    playable("ask", tr("Frag Aurion", "Ask Aurion"), tr("Frage einsprechen", "Speak your question"), icon("🎙", 0xFF2F7BFF)),
                    browsable(WEATHER, tr("Wetter", "Weather"), null, icon("🌤", 0xFF1FA2C9)),
                    browsable(REMINDERS, tr("Erinnerungen", "Reminders"), if (open > 0) tr("$open offen", "$open open") else null, icon("⏰", 0xFF7A5CFF)),
                    browsable(SHOPPING, tr("Einkaufsliste", "Shopping list"), null, icon("🛒", 0xFF2FB38A)),
                    browsable(TIMERS, "Timer", if (timers > 0) tr("$timers aktiv", "$timers running") else null, icon("⏱", 0xFFE0A030)),
                    browsable(RECENT, tr("Letzte Antworten", "Recent answers"), null, icon("💬", 0xFF5A6B8C)),
                ))
            }
            WEATHER -> result.sendResult(mutableListOf(
                playable("q:" + tr("Wie wird das Wetter heute?", "What's the weather today?"), tr("Heute", "Today"), null, icon("☀", 0xFF1FA2C9)),
                playable("q:" + tr("Wie wird das Wetter morgen?", "What's the weather tomorrow?"), tr("Morgen", "Tomorrow"), null, icon("⛅", 0xFF1FA2C9)),
                playable("q:" + tr("Regnet es heute noch?", "Will it rain today?"), tr("Regen heute?", "Rain today?"), null, icon("☔", 0xFF1FA2C9)),
                playable("q:" + tr("Wie wird das Wetter am Wochenende?", "What's the weather this weekend?"), tr("Wochenende", "Weekend"), null, icon("🗓", 0xFF1FA2C9)),
            ))
            REMINDERS -> {
                val list = Store.get(this).reminders.value.filter { !it.acknowledged }.sortedBy { it.triggerAt }
                val items = list.map { r ->
                    playable("rem:${r.id}", r.text.take(60), cc.szakacs.aurion.reminders.Reminders.formatWhen(this, r.triggerAt),
                        icon(if (r.fired) "🔔" else "⏰", if (r.fired) 0xFFE0A030 else 0xFF7A5CFF))
                }.toMutableList()
                items += playable("ask", tr("Neue Erinnerung", "New reminder"), tr("z. B. „Erinnere mich morgen um 8 …“", "e.g. “Remind me tomorrow at 8 …”"), icon("＋", 0xFF7A5CFF))
                if (list.isEmpty()) items.add(0, playable("q:" + tr("Welche Erinnerungen habe ich?", "Which reminders do I have?"),
                    tr("Keine offenen Erinnerungen", "No open reminders"), null, icon("✓", 0xFF2FB38A)))
                result.sendResult(items)
            }
            SHOPPING -> {
                result.detach()
                scope.launch {
                    val s = Settings.get(this@AurionMediaService)
                    val items = mutableListOf(
                        playable("q:" + tr("Was steht auf der Einkaufsliste?", "What's on my shopping list?"), tr("Liste vorlesen", "Read list"), null, icon("🔊", 0xFF2FB38A))
                    )
                    val loaded = runCatching { cc.szakacs.aurion.bring.BringClient(s).items() }
                    loaded.getOrNull()?.forEach { b ->
                        items += playable("shop:${b.name}", b.name, b.spec.ifBlank { null }, icon("🛒", 0xFF2FB38A))
                    }
                    if (loaded.isFailure) items += playable("q:" + tr("Was steht auf der Einkaufsliste?", "What's on my shopping list?"),
                        tr("Bring! nicht verbunden", "Bring! not connected"), tr("In der App verbinden", "Connect in the app"), icon("!", 0xFF5A6B8C))
                    else if (loaded.getOrNull().isNullOrEmpty()) items += playable("ask", tr("Liste ist leer", "List is empty"),
                        tr("Tippen und etwas hinzufügen", "Tap to add something"), icon("＋", 0xFF2FB38A))
                    result.sendResult(items)
                }
            }
            TIMERS -> {
                cc.szakacs.aurion.timers.Timers.load(this)
                val items = cc.szakacs.aurion.timers.Timers.timers.value.map { t ->
                    val min = ((t.remaining() + 59_999) / 60_000)
                    playable("timer:${t.id}", t.label?.ifBlank { null } ?: "Timer", tr("noch $min Min.", "$min min left"), icon("⏱", 0xFFE0A030))
                }.toMutableList()
                listOf(5, 10, 15, 30).forEach { m ->
                    items += playable("q:" + tr("Stelle einen Timer auf $m Minuten", "Set a timer for $m minutes"), tr("$m Minuten", "$m minutes"), tr("Timer starten", "Start timer"), icon("$m", 0xFFE0A030))
                }
                result.sendResult(items)
            }
            RECENT -> {
                val chat = Store.get(this).chat.value
                result.sendResult(chat.withIndex().filter { !it.value.fromUser }.toList().takeLast(10).asReversed().map { (i, m) ->
                    val q = chat.getOrNull(i - 1)?.takeIf { it.fromUser }?.text ?: "Aurion"
                    playable("msg:$i", q.take(60), plain(m.text).take(90), icon("💬", 0xFF5A6B8C))
                }.toMutableList())
            }
            else -> result.sendResult(mutableListOf())
        }
    }

    override fun onSearch(query: String, extras: Bundle?, result: Result<MutableList<MediaBrowserCompat.MediaItem>>) {
        val q = query.trim()
        result.sendResult(
            if (q.isEmpty()) mutableListOf()
            else mutableListOf(playable("q:$q", q, tr("Aurion fragen", "Ask Aurion"), icon("🎙", 0xFF2F7BFF)))
        )
    }

    // Symbole: farbiger Kreis mit Zeichen (ohne Rot), werden zwischengespeichert
    private val iconCache = HashMap<String, android.graphics.Bitmap>()

    private fun icon(symbol: String, color: Long): android.graphics.Bitmap = iconCache.getOrPut("$symbol$color") {
        val size = 144
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(0f, 0f, size.toFloat(), size.toFloat(),
            color.toInt(), android.graphics.Color.argb(255,
                (android.graphics.Color.red(color.toInt()) * 0.6).toInt(),
                (android.graphics.Color.green(color.toInt()) * 0.6).toInt(),
                (android.graphics.Color.blue(color.toInt()) * 0.6).toInt()),
            android.graphics.Shader.TileMode.CLAMP)
        c.drawCircle(size / 2f, size / 2f, size / 2f, p)
        val tp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = android.graphics.Color.WHITE
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = if (symbol.length > 2) 46f else 68f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val y = size / 2f - (tp.descent() + tp.ascent()) / 2f
        c.drawText(symbol, size / 2f, y, tp)
        bmp
    }

    /** Aurion-Avatar als Titelbild der Wiedergabe */
    private val avatar: android.graphics.Bitmap? by lazy {
        runCatching {
            val b = android.graphics.BitmapFactory.decodeResource(resources, R.drawable.aurion_emblem)
            android.graphics.Bitmap.createScaledBitmap(b, 320, 320, true)
        }.getOrNull()
    }

    private fun desc(id: String, title: String, sub: String?, bmp: android.graphics.Bitmap?) = MediaDescriptionCompat.Builder()
        .setMediaId(id)
        .setTitle(title)
        .setSubtitle(sub)
        .apply { if (bmp != null) setIconBitmap(bmp) else setIconUri(Uri.parse("android.resource://$packageName/${R.drawable.aurion_emblem}")) }
        .build()

    private fun playable(id: String, title: String, sub: String?, bmp: android.graphics.Bitmap? = null) =
        MediaBrowserCompat.MediaItem(desc(id, title, sub, bmp), MediaBrowserCompat.MediaItem.FLAG_PLAYABLE)

    private fun browsable(id: String, title: String, sub: String? = null, bmp: android.graphics.Bitmap? = null) =
        MediaBrowserCompat.MediaItem(desc(id, title, sub, bmp), MediaBrowserCompat.MediaItem.FLAG_BROWSABLE)

    // --------------------------------------------------------------- Steuerung

    private val callback = object : MediaSessionCompat.Callback() {
        override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
            val id = mediaId ?: return
            current = id
            val ctx = this@AurionMediaService
            when {
                id == "ask" -> listenAndAsk()
                id.startsWith("q:") -> ask(id.removePrefix("q:"))
                id.startsWith("msg:") -> {
                    val m = Store.get(ctx).chat.value.getOrNull(id.removePrefix("msg:").toIntOrNull() ?: -1) ?: return
                    say("Aurion", m.text, Settings.get(ctx).lastLang)
                }
                id.startsWith("rem:") -> {
                    val r = Store.get(ctx).reminder(id.removePrefix("rem:")) ?: return
                    val whenText = cc.szakacs.aurion.reminders.Reminders.formatWhen(ctx, r.triggerAt)
                    say(tr("Erinnerung", "Reminder"), tr("${r.text}. Fällig $whenText.", "${r.text}. Due $whenText."), if (en) "en" else "de")
                }
                id.startsWith("shop:") -> {
                    val name = id.removePrefix("shop:")
                    say(tr("Einkaufsliste", "Shopping list"), tr("$name steht auf der Liste.", "$name is on the list."), if (en) "en" else "de")
                }
                id.startsWith("timer:") -> {
                    cc.szakacs.aurion.timers.Timers.load(ctx)
                    val t = cc.szakacs.aurion.timers.Timers.get(ctx, id.removePrefix("timer:")) ?: return
                    val sec = t.remaining() / 1000
                    val txt = if (sec >= 60) tr("Noch ${sec / 60} Minuten und ${sec % 60} Sekunden.", "${sec / 60} minutes and ${sec % 60} seconds left.")
                    else tr("Noch $sec Sekunden.", "$sec seconds left.")
                    say(t.label?.ifBlank { null } ?: "Timer", txt, if (en) "en" else "de")
                }
            }
        }

        override fun onPlayFromSearch(query: String?, extras: Bundle?) {
            current = null
            if (query.isNullOrBlank()) listenAndAsk() else ask(query)
        }

        override fun onPlay() { current = null; listenAndAsk() }

        // Lenkradtasten (Weiter/Zurück) starten ebenfalls "Frag Aurion", solange Aurion die aktive Medienquelle ist
        override fun onSkipToNext() { current = null; listenAndAsk() }
        override fun onSkipToPrevious() { current = null; listenAndAsk() }

        override fun onPause() = stopAll()
        override fun onStop() = stopAll()

        override fun onCustomAction(action: String?, extras: Bundle?) {
            val ctx = this@AurionMediaService
            when (action) {
                ACT_ASK -> { current = null; listenAndAsk() }
                ACT_DONE -> {
                    val id = current ?: return
                    current = null
                    when {
                        id.startsWith("rem:") -> {
                            cc.szakacs.aurion.reminders.Reminders.acknowledge(ctx, id.removePrefix("rem:"))
                            notifyChildrenChanged(REMINDERS); notifyChildrenChanged(ROOT)
                            say(tr("Erinnerung", "Reminder"), tr("Erledigt.", "Done."), if (en) "en" else "de")
                        }
                        id.startsWith("shop:") -> scope.launch {
                            val name = id.removePrefix("shop:")
                            val ok = runCatching { cc.szakacs.aurion.bring.BringClient(Settings.get(ctx)).removeItem(name) }.isSuccess
                            notifyChildrenChanged(SHOPPING)
                            say(tr("Einkaufsliste", "Shopping list"),
                                if (ok) tr("$name abgehakt.", "$name checked off.") else tr("Das hat nicht geklappt.", "That didn't work."),
                                if (en) "en" else "de")
                        }
                        id.startsWith("timer:") -> {
                            cc.szakacs.aurion.timers.Timers.stop(ctx, id.removePrefix("timer:"))
                            notifyChildrenChanged(TIMERS); notifyChildrenChanged(ROOT)
                            say("Timer", tr("Timer gestoppt.", "Timer stopped."), if (en) "en" else "de")
                        }
                    }
                }
            }
        }
    }

    private fun stopAll() {
        job?.cancel()
        speaker.stop()
        releaseFocus()
        session.setPlaybackState(state(PlaybackStateCompat.STATE_STOPPED))
    }

    private fun state(s: Int, error: String? = null) = PlaybackStateCompat.Builder()
        .setActions(
            PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_STOP or
                PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
        )
        .setState(s, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f)
        // Zusatztasten im Wiedergabe-Bildschirm
        .addCustomAction(PlaybackStateCompat.CustomAction.Builder(ACT_ASK, tr("Nochmal fragen", "Ask again"), R.drawable.ic_car_mic).build())
        .apply {
            val c = current
            if (c != null && (c.startsWith("rem:") || c.startsWith("shop:") || c.startsWith("timer:"))) {
                val label = when {
                    c.startsWith("timer:") -> tr("Stopp", "Stop")
                    c.startsWith("shop:") -> tr("Abhaken", "Check off")
                    else -> tr("Erledigt", "Done")
                }
                addCustomAction(PlaybackStateCompat.CustomAction.Builder(ACT_DONE, label, R.drawable.ic_car_done).build())
            }
            if (error != null) setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, error)
        }
        .build()

    private fun show(title: String, text: String) {
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title.take(80))
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, title.take(80))
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, plain(text).take(160))
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, plain(text).take(160))
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "Aurion")
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI, "android.resource://$packageName/${R.drawable.aurion_emblem}")
                .apply { avatar?.let { putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it); putBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON, it) } }
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, -1)
                .build()
        )
    }

    /** Frage an Aurion stellen und die Antwort vorlesen */
    private fun ask(question: String) {
        job?.cancel()
        speaker.stop()
        job = scope.launch {
            show(question, "Denke nach …")
            session.setPlaybackState(state(PlaybackStateCompat.STATE_BUFFERING))
            val reply = runCatching { Brain.get(this@AurionMediaService).handle(question, spoken = true) }.getOrNull()
            if (!isActive) return@launch
            say(question, reply?.speech ?: reply?.text ?: "Das hat leider nicht geklappt.", reply?.lang ?: "de")
        }
    }

    private fun say(title: String, text: String, lang: String) {
        show(title, text)
        requestFocus()
        session.setPlaybackState(state(PlaybackStateCompat.STATE_PLAYING))
        speaker.speak(plain(text), lang) {
            releaseFocus()
            session.setPlaybackState(state(PlaybackStateCompat.STATE_PAUSED))
        }
    }

    /** Mikrofon -> Whisper (lokal) -> Aurion */
    private fun listenAndAsk() {
        val en = Settings.get(this).lastLang == "en"
        val pack = Packs.firstInstalledWhisper(this)
        if (pack == null) {
            say("Aurion", if (en) "Please download Whisper in the Aurion app under Settings, Speech recognition."
            else "Bitte lade in der Aurion-App unter Einstellungen, Spracherkennung, das Whisper-Modell.", if (en) "en" else "de")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            say("Aurion", if (en) "Please allow microphone access in the Aurion app." else "Bitte erlaube in der Aurion-App den Zugriff aufs Mikrofon.", if (en) "en" else "de")
            return
        }
        job?.cancel()
        speaker.stop()
        // 1) Aurion-Fenster direkt öffnen (braucht "Über anderen Apps anzeigen") – sichtbares Fenster = Mikrofon erlaubt,
        //    unabhängig davon, welcher Assistent gerade eingestellt ist
        val overlayOk = android.provider.Settings.canDrawOverlays(this) && runCatching {
            startActivity(
                android.content.Intent(this, cc.szakacs.aurion.ui.AssistActivity::class.java)
                    .putExtra("listen", true)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess
        // 2) sonst als Standard-Assistent zuhören
        if (overlayOk || (cc.szakacs.aurion.assist.AssistantRole.isDefault(this) &&
                cc.szakacs.aurion.assist.AurionInteractionService.launchListening())) {
            show(if (en) "Listening – speak now" else "Ich höre zu – sprich jetzt", if (en) "The answer will be read aloud" else "Die Antwort wird vorgelesen")
            session.setPlaybackState(state(PlaybackStateCompat.STATE_PAUSED))
            return
        }
        job = scope.launch {
            show(if (en) "Listening …" else "Ich höre zu …", if (en) "Ask your question" else "Stell deine Frage")
            session.setPlaybackState(state(PlaybackStateCompat.STATE_PLAYING))
            requestFocus()
            val samples = withContext(Dispatchers.IO) { record() }
            if (!isActive) return@launch
            if (samples == null) {
                say("Aurion",
                    if (en) "I couldn't hear you. You can also say: Hey Google, play weather tomorrow on Aurion."
                    else "Ich konnte dich nicht hören. Du kannst auch sagen: Hey Google, spiele Wetter morgen auf Aurion.",
                    if (en) "en" else "de")
                return@launch
            }
            show(if (en) "Understanding …" else "Verstehe …", "")
            val s = Settings.get(this@AurionMediaService)
            val lang = if (s.langMode == LangMode.AUTO) "" else s.lastLang
            val text = runCatching { WhisperEngine.transcribe(this@AurionMediaService, pack.id, samples, lang) { _, _ -> } }.getOrDefault("")
            if (!isActive) return@launch
            if (text.isBlank()) {
                say("Aurion", if (en) "Sorry, I didn't catch that." else "Das habe ich leider nicht verstanden.", if (en) "en" else "de")
                return@launch
            }
            ask(text)
        }
    }

    /** Nimmt auf, bis nach dem Sprechen ~1,2 s Stille herrscht (max. 20 s). null = niemand hat gesprochen. */
    @SuppressLint("MissingPermission")
    private suspend fun record(): FloatArray? {
        val rate = 16000
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, rate))
        }.getOrNull() ?: return null
        val out = FloatList(rate * 20)
        val buf = ShortArray(rate / 20)
        var spoke = false
        var silentMs = 0
        var totalMs = 0
        try {
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) return null
            while (kotlin.coroutines.coroutineContext.isActive) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) break
                var sum = 0.0
                for (k in 0 until n) { val v = buf[k] / 32768f; out.add(v); sum += v * v }
                val ms = n * 1000 / rate
                totalMs += ms
                val rms = sqrt(sum / n)
                if (rms > 0.02) { spoke = true; silentMs = 0 } else silentMs += ms
                if (spoke && silentMs > 1200) break
                if (!spoke && totalMs > 7000) break
                if (totalMs > 20_000) break
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
        return if (spoke) out.toArray() else null
    }

    private fun requestFocus() {
        if (focus != null) return
        val am = getSystemService(AudioManager::class.java)
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .build()
        focus = req
        am.requestAudioFocus(req)
    }

    private fun releaseFocus() {
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focus = null
    }

    private fun plain(t: String) = t.replace(Regex("```[\\s\\S]*?```"), "").replace(Regex("[*_`#>]+"), "").trim()

    companion object {
        private const val ROOT = "root"
        private const val RECENT = "recent"
        private const val WEATHER = "weather"
        private const val REMINDERS = "reminders"
        private const val SHOPPING = "shopping"
        private const val TIMERS = "timers"
        private const val ACT_ASK = "aurion.ask"
        private const val ACT_DONE = "aurion.done"
    }
}
