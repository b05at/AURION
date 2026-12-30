package cc.szakacs.aurion.ui

import android.app.AlarmManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.szakacs.aurion.BuildConfig
import cc.szakacs.aurion.bring.BringClient
import cc.szakacs.aurion.bring.BringList
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextAlign
import cc.szakacs.aurion.data.LangMode
import cc.szakacs.aurion.data.Settings
import cc.szakacs.aurion.data.Store
import cc.szakacs.aurion.reminders.Reminders
import cc.szakacs.aurion.ui.theme.AurionColors
import cc.szakacs.aurion.update.UpdateInfo
import cc.szakacs.aurion.update.Updater
import cc.szakacs.aurion.voice.Speaker
import cc.szakacs.aurion.speech.Pack
import cc.szakacs.aurion.speech.PackState
import cc.szakacs.aurion.speech.Packs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File


/** Zählt bei jedem Zurückkehren in die App hoch (für Status-Prüfungen) */
val LocalResumeTick = androidx.compose.runtime.compositionLocalOf { 0 }

// ======================================================================
// Start: Orb zum Sprechen, Antwortkarte, Texteingabe
// ======================================================================

@Composable
fun HomeScreen(vm: AssistantViewModel) {
    val st by vm.state.collectAsState()
    var input by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().padding(16.dp).imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            st.reply?.let { reply ->
                ReplyCard(reply, Modifier.fillMaxWidth(), onCheckItem = { vm.checkOffShopping(it) })
                Spacer(Modifier.height(14.dp))
            }
            val shown = st.transcript.ifBlank { st.hint ?: "" }
            if (shown.isNotEmpty()) {
                Text(
                    shown, style = MaterialTheme.typography.titleMedium,
                    color = if (st.transcript.isNotBlank()) AurionColors.TextHigh else AurionColors.TextMid,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp)
                )
            }
            if (st.reply == null && shown.isEmpty()) {
                Spacer(Modifier.height(24.dp))
                Text("Tippe auf den Orb und sprich", color = AurionColors.TextMid, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                listOf(
                    "Erinnere mich morgen um 8 an den Müll",
                    "Setz Milch und Brot auf die Einkaufsliste",
                    "Ruf Oma an",
                    "Timer 10 Minuten"
                ).forEach { s ->
                    Text(
                        "„$s“", color = AurionColors.TextLow, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(4.dp).clickable { vm.submit(s) }
                    )
                }
            }
        }
        Box(
            Modifier.size(150.dp).clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null
            ) { vm.toggleListening() },
            contentAlignment = Alignment.Center
        ) { AurionOrb(st.orb, level = { vm.level.value }, size = 140.dp) }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = input, onValueChange = { input = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Oder hier tippen …") },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (input.isNotBlank()) { vm.submit(input); input = "" } }),
            colors = fieldColors()
        )
    }
}

@Composable
fun RemindersScreen(vm: AssistantViewModel) {
    val ctx = LocalContext.current
    val all by Store.get(ctx).reminders.collectAsState()
    val open = all.filter { !it.acknowledged }
    // Früher quittierte Erinnerungen einmalig aufräumen
    LaunchedEffect(Unit) { if (all.any { it.acknowledged }) Store.get(ctx).clearAcknowledged() }
    var input by remember { mutableStateOf("") }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("z. B. morgen um 8 Müll rausbringen") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (input.isNotBlank()) { vm.submit("Erinnere mich $input"); input = "" }
                }),
                colors = fieldColors()
            )
        }
        item { SectionTitle("Offen (${open.size})") }
        if (open.isEmpty()) item { Text("Keine offenen Erinnerungen.", color = AurionColors.TextMid, modifier = Modifier.padding(6.dp)) }
        items(open, key = { it.id }) { r ->
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.text, style = MaterialTheme.typography.titleMedium, color = AurionColors.TextHigh)
                        Text(
                            Reminders.formatWhen(ctx, r.triggerAt) + if (r.fired) " · fällig" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (r.fired) AurionColors.Amber else AurionColors.TextMid
                        )
                    }
                    if (r.fired) IconButton(onClick = { Reminders.snooze(ctx, r.id) }) {
                        Icon(Icons.Rounded.Snooze, "Später", tint = AurionColors.TextMid)
                    }
                    IconButton(onClick = { Reminders.acknowledge(ctx, r.id) }) {
                        Icon(Icons.Rounded.Check, "Quittieren", tint = AurionColors.Cyan)
                    }
                    IconButton(onClick = { Reminders.delete(ctx, r.id) }) {
                        Icon(Icons.Rounded.DeleteOutline, "Löschen", tint = AurionColors.TextLow)
                    }
                }
            }
        }
    }
}

// ======================================================================
// Einstellungen
// ======================================================================

/** Kontakte, die Aurion sich bei mehreren Treffern gemerkt hat ("Oma" -> Oma Maria) */
@Composable
private fun ContactAliasSection() {
    val ctx = LocalContext.current
    val all by cc.szakacs.aurion.brain.ContactAliases.all.collectAsState()
    LaunchedEffect(Unit) { cc.szakacs.aurion.brain.ContactAliases.list(ctx) }
    GlassCard(Modifier.fillMaxWidth()) {
        if (all.isEmpty()) {
            Text(
                "Noch keine. Wenn du z. B. „Ruf Oma an“ sagst und mehrere Kontakte passen, wählst du einen aus – Aurion merkt sich das für das nächste Mal.",
                color = AurionColors.TextMid, style = MaterialTheme.typography.bodyMedium
            )
        }
        all.entries.sortedBy { it.key }.forEach { (k, c) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("„${k.replaceFirstChar { it.uppercase() }}“ → ${c.name}", color = AurionColors.TextHigh, style = MaterialTheme.typography.bodyLarge)
                    Text("${c.type} · ${c.number}", color = AurionColors.TextLow, fontSize = 12.sp)
                }
                IconButton(onClick = { cc.szakacs.aurion.brain.ContactAliases.remove(ctx, k) }) {
                    Icon(Icons.Rounded.DeleteOutline, "Vergessen", tint = AurionColors.TextLow)
                }
            }
        }
    }
}

@Composable
private fun BackupSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch { msg = runCatching { cc.szakacs.aurion.data.Backup.export(ctx, uri) }.fold({ "Gesichert ✓" }, { "Fehler: ${it.message}" }) }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { msg = runCatching { cc.szakacs.aurion.data.Backup.import(ctx, uri) }.fold({ it }, { "Fehler: ${it.message}" }) }
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            "Erinnerungen, gemerkte Kontakte und Einstellungen bleiben bei Updates automatisch erhalten. Für eine Neuinstallation oder ein neues Handy kannst du hier eine Sicherung anlegen.",
            color = AurionColors.TextMid, style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Sichern", Modifier.weight(1f)) { exportLauncher.launch("aurion-sicherung.json") }
            SecondaryButton("Wiederherstellen", Modifier.weight(1f)) { importLauncher.launch(arrayOf("application/json", "*/*")) }
        }
        msg?.let { Text(it, color = AurionColors.Cyan, modifier = Modifier.padding(top = 8.dp)) }
    }
}

@Composable
fun SettingsScreen(tick: Int) {
    val ctx = LocalContext.current
    val settings = Settings.get(ctx)
    val scope = rememberCoroutineScope()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).imePadding()
    ) {
        // ---------- Assistent ----------
        SectionTitle("Assistent")
        GlassCard(Modifier.fillMaxWidth()) {
            val isDefault = remember(tick) { cc.szakacs.aurion.assist.AssistantRole.sync(ctx) }
            StatusRow(
                "Standard-Assistent",
                if (isDefault) "Aurion startet über Seitentaste / Assistent-Geste" else "Unter „Digitaler Assistent“ Aurion wählen",
                isDefault, if (isDefault) null else "Öffnen"
            ) { cc.szakacs.aurion.assist.AssistantRole.openSettings(ctx) }
            val mic = remember(tick) { hasPerm(ctx, android.Manifest.permission.RECORD_AUDIO) }
            StatusRow("Mikrofon", if (mic) "Erlaubt" else "Wird für Spracheingabe benötigt", mic, if (mic) null else "Erlauben") { openAppSettings(ctx) }
            val notif = remember(tick) {
                Build.VERSION.SDK_INT < 33 || hasPerm(ctx, android.Manifest.permission.POST_NOTIFICATIONS)
            }
            StatusRow("Benachrichtigungen", if (notif) "Erlaubt" else "Nötig für Erinnerungen und Timer", notif, if (notif) null else "Erlauben") { openAppSettings(ctx) }
            val exact = remember(tick) {
                Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
            }
            StatusRow("Exakte Wecker", if (exact) "Erinnerungen kommen pünktlich" else "Für pünktliche Erinnerungen", exact, if (exact) null else "Erlauben") {
                if (Build.VERSION.SDK_INT >= 31) ctx.startActivity(
                    Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))
                )
            }
            Text(
                "Tipp (Samsung): Einstellungen › Erweiterte Funktionen › Seitentaste › Gedrückt halten › Digitaler Assistent.",
                style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextLow, modifier = Modifier.padding(top = 8.dp)
            )
        }

        SectionTitle("Gemerkte Kontakte")
        ContactAliasSection()

        SectionTitle("Sprache")
        GlassCard(Modifier.fillMaxWidth()) {
            var mode by remember { mutableStateOf(settings.langMode) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(LangMode.AUTO to "Automatisch", LangMode.DE to "Deutsch", LangMode.EN to "English").forEach { (m, label) ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { mode = m; settings.langMode = m },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0x332F7BFF), selectedLabelColor = AurionColors.Cyan
                        )
                    )
                }
            }
            Text(
                "Automatisch erkennt Deutsch und Englisch (Spracherkennung ab Android 14, Antworten immer in deiner Sprache).",
                style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextLow, modifier = Modifier.padding(top = 6.dp)
            )
            ToggleRow("Antworten vorlesen", settings.speakReplies) { settings.speakReplies = it }
            ToggleRow("Beim Öffnen sofort zuhören", settings.listenOnOpen) { settings.listenOnOpen = it }
        }

        // ---------- Stimme ----------
        SectionTitle("Stimme")
        VoiceSection()

        // ---------- Spracherkennung (Whisper) ----------
        SectionTitle("Spracherkennung")
        WhisperSection()

        // ---------- Bring! ----------
        SectionTitle("Bring! Einkaufsliste")
        BringSection()

        // ---------- Sicherung ----------
        SectionTitle("Daten sichern")
        BackupSection()

        // ---------- Update ----------
        SectionTitle("App")
        GlassCard(Modifier.fillMaxWidth()) {
            var info by remember { mutableStateOf<UpdateInfo?>(null) }
            var status by remember { mutableStateOf("Version ${BuildConfig.VERSION_NAME}") }
            var progress by remember { mutableStateOf<Float?>(null) }
            Text(status, color = AurionColors.TextMid)
            progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), color = AurionColors.Cyan) }
            Spacer(Modifier.height(10.dp))
            if (info == null) {
                SecondaryButton("Nach Updates suchen", Modifier.fillMaxWidth()) {
                    status = "Suche …"
                    scope.launch {
                        info = Updater.check()
                        status = info?.let { "Update ${it.versionName} verfügbar" } ?: "Aurion ist aktuell (${BuildConfig.VERSION_NAME})"
                    }
                }
            } else {
                PrimaryButton("Update ${info!!.versionName} installieren", Modifier.fillMaxWidth()) {
                    scope.launch {
                        runCatching { Updater.downloadAndInstall(ctx, info!!) { progress = it } }
                            .onFailure { status = "Download fehlgeschlagen: ${it.message}" }
                    }
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun VoiceSection() {
    val ctx = LocalContext.current
    val settings = Settings.get(ctx)
    val speaker = remember { Speaker(ctx) }
    DisposableEffect(Unit) { onDispose { speaker.shutdown() } }
    val ready by speaker.ready.collectAsState()
    var lang by remember { mutableStateOf(if (settings.lastLang == "en") "en" else "de") }
    var selDe by remember { mutableStateOf(settings.voiceDe) }
    var selEn by remember { mutableStateOf(settings.voiceEn) }
    var rate by remember { mutableFloatStateOf(settings.speechRate) }
    var showOnline by remember { mutableStateOf(false) }

    val sample = if (lang == "en") "Hi, I'm Aurion. This is how I sound." else "Hallo, ich bin Aurion. So klinge ich."
    fun choose(name: String?) {
        if (lang == "en") { selEn = name; settings.voiceEn = name } else { selDe = name; settings.voiceDe = name }
        speaker.speak(sample, lang, voiceName = name)
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("de" to "Deutsch", "en" to "English").forEach { (code, label) ->
                FilterChip(
                    selected = lang == code,
                    onClick = { lang = code },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0x332F7BFF), selectedLabelColor = AurionColors.Cyan
                    )
                )
            }
        }
        // ---- Natürliche neuronale Stimmen ----
        val packStates by Packs.states.collectAsState()
        val selectedNow = if (lang == "en") selEn else selDe
        Text(
            "✨ Natürliche Stimmen (neuronal, offline)",
            style = MaterialTheme.typography.titleMedium, color = AurionColors.TextHigh, modifier = Modifier.padding(top = 14.dp)
        )
        Text(
            "Klingen deutlich menschlicher als die Systemstimmen. Einmal laden, danach komplett offline.",
            style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextLow, modifier = Modifier.padding(bottom = 4.dp)
        )
        Packs.voices.filter { it.lang == lang || it.lang == "multi" }.forEach { p ->
            val id = Speaker.NEURAL + p.id
            val pState = packStates[p.id] ?: Packs.state(ctx, p.id)
            val inPack = selectedNow?.substringBefore('#') == id
            PackRow(
                pack = p,
                state = pState,
                selected = if (p.speakers > 1) inPack else selectedNow == id,
                onSelect = { choose(if (p.speakers > 1) "$id#0" else id) },
                onDelete = {
                    Packs.delete(ctx, p.id)
                    if (selDe?.substringBefore('#') == id) { selDe = null; settings.voiceDe = null }
                    if (selEn?.substringBefore('#') == id) { selEn = null; settings.voiceEn = null }
                },
            )
            // Mehrere Sprecher: einzeln anhören und wählen
            if (p.speakers > 1 && pState is PackState.Ready) {
                Row(
                    Modifier.padding(start = 4.dp, bottom = 6.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    (0 until p.speakers).forEach { i ->
                        val vid = "$id#$i"
                        val sel = selectedNow == vid
                        Text(
                            "Stimme ${i + 1}", fontSize = 13.sp,
                            color = if (sel) Color(0xFF0B1020) else AurionColors.TextHigh,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (sel) AurionColors.Cyan else Color(0x262F7BFF))
                                .clickable { choose(vid) }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
        Text(
            "Android-Stimmen",
            style = MaterialTheme.typography.titleMedium, color = AurionColors.TextHigh, modifier = Modifier.padding(top = 16.dp)
        )
        if (!ready) {
            Text("Stimmen werden geladen …", color = AurionColors.TextMid, modifier = Modifier.padding(top = 10.dp))
        } else {
            val all = remember(ready, lang) { speaker.voices(lang) }
            val voices = if (showOnline) all else all.filterNot { it.isNetworkConnectionRequired }
            val selected = if (lang == "en") selEn else selDe
            Text(
                "Tippe auf eine Stimme, um sie zu hören und auszuwählen.",
                style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextLow, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
            )
            VoiceRow("Systemstandard", "Stimme aus den Android-Einstellungen", selected == null) { choose(null) }
            voices.forEachIndexed { i, v ->
                val region = v.locale.getDisplayCountry(java.util.Locale.GERMAN).ifBlank { v.locale.displayName }
                val quality = when {
                    v.quality >= 500 -> "sehr hohe Qualität"
                    v.quality >= 400 -> "hohe Qualität"
                    else -> "normale Qualität"
                }
                VoiceRow(
                    "Stimme ${i + 1} · $region",
                    "$quality · ${if (v.isNetworkConnectionRequired) "online" else "offline"}",
                    selected == v.name
                ) { choose(v.name) }
            }
            if (voices.isEmpty()) {
                Text("Keine Offline-Stimme für diese Sprache installiert.", color = AurionColors.Amber, modifier = Modifier.padding(top = 6.dp))
            }
            if (all.any { it.isNetworkConnectionRequired }) {
                ToggleRow("Online-Stimmen anzeigen", showOnline) { showOnline = it }
            }
        }

        Text("Sprechtempo: ${"%.2f".format(rate)}×", color = AurionColors.TextHigh, modifier = Modifier.padding(top = 14.dp))
        Slider(
            value = rate,
            onValueChange = { rate = it },
            onValueChangeFinished = {
                settings.speechRate = rate
                speaker.speak(sample, lang)
            },
            valueRange = 0.7f..1.5f,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AurionColors.Blue)
        )
        SecondaryButton("Weitere Stimmen installieren", Modifier.fillMaxWidth()) {
            val ok = runCatching { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
            if (!ok) runCatching { ctx.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}

@Composable
private fun VoiceRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0x262F7BFF) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (selected) "●" else "○", color = if (selected) AurionColors.Cyan else AurionColors.TextLow)
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = AurionColors.TextHigh, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, color = AurionColors.TextMid, style = MaterialTheme.typography.bodyMedium)
        }
        Icon(Icons.Rounded.PlayArrow, "Anhören", tint = AurionColors.TextMid)
    }
}

@Composable
fun PackRow(pack: Pack, state: PackState, selected: Boolean = false, onSelect: (() -> Unit)? = null, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Color(0x262F7BFF) else Color.Transparent)
            .then(if (state is PackState.Ready && onSelect != null) Modifier.clickable { onSelect() } else Modifier)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onSelect != null) {
                Text(
                    if (selected) "●" else "○",
                    color = if (selected) AurionColors.Cyan else if (state is PackState.Ready) AurionColors.TextMid else AurionColors.TextLow
                )
                Spacer(Modifier.size(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(pack.title, color = AurionColors.TextHigh, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (state is PackState.Ready) "${pack.description} · ${sizeLabel(Packs.sizeOnDisk(ctx, pack.id))}" else "${pack.description} · ${pack.sizeLabel}",
                    color = AurionColors.TextMid, style = MaterialTheme.typography.bodyMedium
                )
            }
            when (state) {
                is PackState.Ready -> {
                    if (onSelect != null) IconButton(onClick = { onSelect() }) {
                        Icon(Icons.Rounded.PlayArrow, "Anhören", tint = AurionColors.Cyan)
                    }
                    IconButton(onClick = onDelete) { Icon(Icons.Rounded.DeleteOutline, "Löschen", tint = AurionColors.TextLow) }
                }
                is PackState.Downloading, PackState.Extracting -> IconButton(onClick = { Packs.cancel(ctx, pack.id) }) {
                    Icon(Icons.Rounded.Close, "Abbrechen", tint = AurionColors.TextMid)
                }
                else -> SecondaryButton("Laden") { Packs.download(ctx, pack) }
            }
        }
        when (state) {
            is PackState.Downloading -> LinearProgressIndicator(
                progress = { state.progress }, color = AurionColors.Cyan,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            )
            PackState.Extracting -> {
                LinearProgressIndicator(color = AurionColors.Cyan, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                Text("Wird installiert …", color = AurionColors.TextMid, fontSize = 12.sp)
            }
            is PackState.Failed -> Text(state.message, color = AurionColors.Amber, fontSize = 12.sp)
            else -> Unit
        }
    }
}

@Composable
private fun WhisperSection() {
    val ctx = LocalContext.current
    val packStates by Packs.states.collectAsState()
    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            "Versteht deine Sprachbefehle komplett offline. Am genauesten für Deutsch ist Parakeet v3; Aurion nimmt automatisch das beste installierte Modell. Ohne Modell nutzt Aurion die Spracherkennung von Android.",
            style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextMid
        )
        Packs.whisper.forEach { p ->
            PackRow(pack = p, state = packStates[p.id] ?: Packs.state(ctx, p.id), onDelete = { Packs.delete(ctx, p.id) })
        }
    }
}

@Composable
private fun BringSection() {
    val ctx = LocalContext.current
    val settings = Settings.get(ctx)
    val client = remember { BringClient(settings) }
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf(settings.bringEmail ?: "") }
    var pw by remember { mutableStateOf("") }
    var connected by remember { mutableStateOf(client.isConfigured) }
    var lists by remember { mutableStateOf<List<BringList>>(emptyList()) }
    var selected by remember { mutableStateOf(settings.bringListUuid) }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(connected) {
        if (connected) runCatching { client.lists() }.onSuccess { lists = it }.onFailure { msg = it.message }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        if (!connected) {
            Text("Mit deinem Bring!-Konto anmelden:", color = AurionColors.TextMid)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                email, { email = it }, Modifier.fillMaxWidth(), label = { Text("E-Mail") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), shape = RoundedCornerShape(14.dp), colors = fieldColors()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                pw, { pw = it }, Modifier.fillMaxWidth(), label = { Text("Passwort") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = RoundedCornerShape(14.dp), colors = fieldColors()
            )
            Spacer(Modifier.height(12.dp))
            PrimaryButton(if (busy) "Verbinde …" else "Verbinden", Modifier.fillMaxWidth(), enabled = !busy && email.isNotBlank() && pw.isNotBlank()) {
                busy = true; msg = null
                scope.launch {
                    runCatching { client.login(email.trim(), pw) }
                        .onSuccess { lists = it; connected = true; selected = settings.bringListUuid; pw = "" }
                        .onFailure { msg = it.message ?: "Anmeldung fehlgeschlagen" }
                    busy = false
                }
            }
        } else {
            StatusRow("Verbunden", settings.bringEmail ?: "", true)
            if (lists.isNotEmpty()) {
                Text("Liste für Aurion:", color = AurionColors.TextMid, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                lists.forEach { l ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                selected = l.uuid
                                settings.bringListUuid = l.uuid
                                settings.bringListName = l.name
                            }
                            .padding(vertical = 10.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (selected == l.uuid) "●" else "○", color = if (selected == l.uuid) AurionColors.Cyan else AurionColors.TextLow)
                        Spacer(Modifier.size(10.dp))
                        Text(l.name, color = AurionColors.TextHigh)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Abmelden", Modifier.fillMaxWidth()) {
                settings.clearBring(); connected = false; lists = emptyList()
            }
        }
        msg?.let { Text(it, color = AurionColors.Amber, modifier = Modifier.padding(top = 8.dp)) }
    }
}

@Composable
private fun ToggleRow(label: String, initial: Boolean, onChange: (Boolean) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = AurionColors.TextHigh, modifier = Modifier.weight(1f))
        Switch(
            checked = v, onCheckedChange = { v = it; onChange(it) },
            colors = SwitchDefaults.colors(checkedTrackColor = AurionColors.Blue, checkedThumbColor = Color.White)
        )
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AurionColors.Cyan,
    unfocusedBorderColor = AurionColors.GlassBorder,
    focusedTextColor = AurionColors.TextHigh,
    unfocusedTextColor = AurionColors.TextHigh,
    cursorColor = AurionColors.Cyan,
)

// ---------- Helfer ----------

private fun hasPerm(ctx: Context, p: String) =
    androidx.core.content.ContextCompat.checkSelfPermission(ctx, p) == android.content.pm.PackageManager.PERMISSION_GRANTED

private fun isDefaultAssistant(ctx: Context): Boolean = runCatching {
    if (Build.VERSION.SDK_INT >= 29) {
        val rm = ctx.getSystemService(RoleManager::class.java)
        rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) && rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
    } else {
        AndroidSettings.Secure.getString(ctx.contentResolver, "assistant")?.contains(ctx.packageName) == true
    }
}.getOrDefault(false)

private fun openAssistantSettings(ctx: Context) {
    val intents = listOf(
        Intent(AndroidSettings.ACTION_VOICE_INPUT_SETTINGS),
        Intent(AndroidSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Intent(AndroidSettings.ACTION_SETTINGS),
    )
    for (i in intents) {
        if (runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

private fun openAppSettings(ctx: Context) {
    ctx.startActivity(
        Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

fun sizeLabel(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> "%.1f GB".format(bytes / 1e9)
    bytes >= 1_000_000L -> "%.0f MB".format(bytes / 1e6)
    else -> "%.0f KB".format(bytes / 1e3)
}

fun displayName(ctx: Context, uri: Uri): String? = runCatching {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()
