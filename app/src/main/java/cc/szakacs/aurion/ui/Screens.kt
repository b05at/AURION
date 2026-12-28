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
import cc.szakacs.aurion.data.ChatMessage
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextAlign
import cc.szakacs.aurion.data.LangMode
import cc.szakacs.aurion.data.Settings
import cc.szakacs.aurion.data.Store
import cc.szakacs.aurion.llm.DownloadState
import cc.szakacs.aurion.llm.LlmEngine
import cc.szakacs.aurion.llm.ModelManager
import cc.szakacs.aurion.reminders.Reminders
import cc.szakacs.aurion.ui.theme.AurionColors
import cc.szakacs.aurion.update.UpdateInfo
import cc.szakacs.aurion.update.Updater
import cc.szakacs.aurion.voice.Speaker
import cc.szakacs.aurion.speech.Pack
import cc.szakacs.aurion.speech.PackState
import cc.szakacs.aurion.speech.Packs
import cc.szakacs.aurion.weather.WeatherService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

// ======================================================================
// Gespräch
// ======================================================================

/** Zählt bei jedem Zurückkehren in die App hoch (für Status-Prüfungen) */
val LocalResumeTick = androidx.compose.runtime.compositionLocalOf { 0 }

@Composable
fun ChatScreen(vm: AssistantViewModel, dictVm: DictationViewModel) {
    val ctx = LocalContext.current
    val chat by Store.get(ctx).chat.collectAsState()
    val st by vm.state.collectAsState()
    val dict by dictVm.state.collectAsState()
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    // Liste ist unten verankert (reverseLayout): wachsende Antworten bleiben ohne Scroll-Sprünge sichtbar.
    // Nur bei einer neuen Nachricht ganz nach unten springen.
    LaunchedEffect(chat.size) {
        if (chat.isNotEmpty()) listState.scrollToItem(0)
    }

    var showHistory by remember { mutableStateOf(false) }
    if (showHistory) HistorySheet(vm) { showHistory = false }

    Column(Modifier.fillMaxSize().imePadding()) {
        // Verlauf und neues Gespräch wie bei ChatGPT/Claude
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val convs by Store.get(ctx).conversations.collectAsState()
            Row(
                Modifier.clip(RoundedCornerShape(18.dp)).clickable { showHistory = true }.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.History, null, tint = AurionColors.TextMid, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(6.dp))
                Text(if (convs.isEmpty()) "Verlauf" else "Verlauf (${convs.size})", color = AurionColors.TextMid, fontSize = 14.sp)
            }
            Spacer(Modifier.weight(1f))
            if (chat.isNotEmpty()) {
                Row(
                    Modifier.clip(RoundedCornerShape(18.dp)).clickable { vm.newConversation(); input = "" }.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.AddComment, null, tint = AurionColors.Cyan, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Neuer Chat", color = AurionColors.Cyan, fontSize = 14.sp)
                }
            }
        }
        // Hinweis, wenn Android Aurion nach einem Update als Assistent abgemeldet hat
        val tick = LocalResumeTick.current
        val lost = remember(tick) { cc.szakacs.aurion.assist.AssistantRole.isLost(ctx).also { if (!it) cc.szakacs.aurion.assist.AssistantRole.sync(ctx) } }
        if (lost) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.linearGradient(listOf(Color(0x332F7BFF), Color(0x334FD8FF))))
                    .clickable { cc.szakacs.aurion.assist.AssistantRole.openSettings(ctx) }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Seitentaste neu verbinden", color = AurionColors.TextHigh, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Android hat Aurion nach dem Update als Assistent abgemeldet. Tippen und wieder Aurion wählen.",
                        color = AurionColors.TextMid, style = MaterialTheme.typography.bodyMedium
                    )
                }
                Text("Öffnen", color = AurionColors.Cyan, modifier = Modifier.padding(start = 8.dp))
            }
        }
        // Live-Timer
        TimerStrip(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp))
        // Diktat direkt im Chat
        if (dict.active) {
            DictationCard(dictVm, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
        }
        st.lens?.takeIf { !it.inChat }?.let { lens ->
            LensCard(lens, vm, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) { vm.closeLens() }
        }
        if (chat.isEmpty() && st.orb == OrbState.IDLE && (st.lens == null || st.lens?.inChat == true) && !dict.active) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Hallo! Ich bin Aurion.", style = MaterialTheme.typography.displaySmall, color = AurionColors.TextHigh)
                Spacer(Modifier.height(6.dp))
                Text("Womit kann ich helfen?", style = MaterialTheme.typography.bodyLarge, color = AurionColors.TextMid)
                Spacer(Modifier.height(18.dp))
                val ideas = listOf(
                    "✍️  Schreib eine freundliche Absage für das Meeting morgen",
                    "💡  Erklär mir einfach, wie eine Wärmepumpe funktioniert",
                    "🌦️  Wie wird das Wetter morgen?",
                    "⏰  Erinnere mich in 20 Minuten an die Wäsche",
                    "🛒  Setz Milch und Eier auf die Einkaufsliste",
                    "🧮  Was sind 17 % von 2340?",
                    "🌍  Übersetze „Wo ist der Bahnhof?“ ins Italienische",
                )
                ideas.forEach { idea ->
                    Text(
                        idea, color = AurionColors.TextHigh, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .padding(vertical = 4.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(AurionColors.Glass)
                            .clickable { vm.submit(idea.substringAfter("  ").trim()) }
                            .padding(horizontal = 14.dp, vertical = 11.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Du kannst auch Fotos und Dokumente anhängen – oder über die Seitentaste etwas auf dem Bildschirm einkreisen.",
                    style = MaterialTheme.typography.bodySmall, color = AurionColors.TextLow, textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom)
            ) {
                // Achtung: umgekehrte Reihenfolge – das Neueste zuerst (unten)
                if (st.streaming != null && (st.lens == null || st.lens?.inChat == true)) {
                    item(key = "streaming", contentType = "stream") { StreamingBubble(st.streaming!!) }
                } else if (st.orb != OrbState.IDLE && !(st.lens != null && st.lens?.inChat != true && st.orb == OrbState.THINKING)) {
                    item(key = "status", contentType = "status") {
                        Text(
                            when (st.orb) {
                                OrbState.LISTENING -> st.transcript.ifBlank { "Ich höre zu …" }
                                OrbState.THINKING -> "Aurion denkt nach …"
                                else -> "…"
                            },
                            color = AurionColors.TextMid,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
                st.reply?.takeIf { (it.weather != null || it.shopping != null || it.card == cc.szakacs.aurion.brain.CardKind.CALL || it.card == cc.szakacs.aurion.brain.CardKind.MESSAGE) && st.orb != OrbState.THINKING && chat.isNotEmpty() }?.let { r ->
                    item(key = "card", contentType = "card") { ReplyCard(r, Modifier.fillMaxWidth(), showText = false, onCheckItem = { vm.checkOffShopping(it) }, onConfirm = { yes -> vm.submit(if (yes) "Ja" else "Abbrechen") }) }
                }
                val reversed = chat.asReversed()
                val lastAi = chat.indexOfLast { !it.fromUser }
                val lastUser = chat.indexOfLast { it.fromUser }
                val idle = st.orb != OrbState.THINKING
                items(reversed.size, key = { i -> reversed[i].let { m -> "${chat.size - 1 - i}-${m.time}-${m.fromUser}" } }, contentType = { "msg" }) { i ->
                    val idx = chat.size - 1 - i
                    Bubble(
                        reversed[i],
                        onRead = { vm.readAloud(it) },
                        onRegenerate = if (idle && idx == lastAi && lastUser < idx) ({ vm.regenerate() }) else null,
                        onEdit = if (idle && idx == lastUser) ({ vm.editLast()?.let { input = it } }) else null,
                    )
                }
            }
        }
        st.hint?.let {
            Text(it, color = AurionColors.Amber, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp))
        }

        // Anhang wie bei ChatGPT/Claude: Vorschau am Eingabefeld, Anweisung dazuschreiben oder -sagen
        st.lens?.takeIf { it.inChat }?.let { lens ->
            AttachmentComposer(lens, onRemove = { vm.closeLens() }, onSuggestion = { vm.submit(it) })
        }

        fun send() {
            val lens = st.lens
            when {
                input.isNotBlank() -> vm.submit(input)
                lens?.inChat == true && lens.askWhat -> vm.submit(
                    if ((lens.result?.text?.length ?: 0) > 300) "Fasse das zusammen und nenne die wichtigsten Punkte."
                    else "Was ist das? Beschreibe es kurz."
                )
                else -> return
            }
            input = ""
        }

        // Anhänge
        var attachMenu by remember { mutableStateOf(false) }
        val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { vm.attach(it) } }
        val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp -> bmp?.let { vm.attachPhoto(it) } }
        val pickDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.attach(it) } }
        val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { dictVm.transcribeFile(it) } }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(28.dp))
                    .background(AurionColors.Glass),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    IconButton(onClick = { attachMenu = true }) {
                        Icon(Icons.Rounded.Add, "Anhängen", tint = AurionColors.Cyan)
                    }
                    androidx.compose.material3.DropdownMenu(
                        expanded = attachMenu,
                        onDismissRequest = { attachMenu = false },
                        containerColor = AurionColors.SurfaceHigh,
                    ) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Bild aus Galerie") },
                            leadingIcon = { Icon(Icons.Rounded.Image, null, tint = AurionColors.Cyan) },
                            onClick = {
                                attachMenu = false
                                pickImage.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        )
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Foto aufnehmen") },
                            leadingIcon = { Icon(Icons.Rounded.PhotoCamera, null, tint = AurionColors.Cyan) },
                            onClick = { attachMenu = false; takePhoto.launch(null) }
                        )
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Diktat starten") },
                            leadingIcon = { Icon(Icons.Rounded.Mic, null, tint = AurionColors.Cyan) },
                            onClick = { attachMenu = false; vm.stop(); dictVm.start() }
                        )
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Sprachnachricht / Audio transkribieren") },
                            leadingIcon = { Icon(Icons.Rounded.GraphicEq, null, tint = AurionColors.Cyan) },
                            onClick = { attachMenu = false; pickAudio.launch(arrayOf("audio/*", "video/mp4", "application/ogg")) }
                        )
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Dokument (PDF, Word, Text …)") },
                            leadingIcon = { Icon(Icons.Rounded.Description, null, tint = AurionColors.Cyan) },
                            onClick = {
                                attachMenu = false
                                pickDoc.launch(
                                    arrayOf(
                                        "application/pdf", "text/*", "application/json", "application/xml",
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                        "application/vnd.oasis.opendocument.text", "image/*",
                                    )
                                )
                            }
                        )
                    }
                }
                TextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = {
                        Text(
                            if (st.lens?.askWhat == true) "Was soll ich damit machen?" else "Nachricht an Aurion",
                            color = AurionColors.TextLow
                        )
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    maxLines = 5,
                    modifier = Modifier.weight(1f)
                )
                if (st.orb == OrbState.THINKING && input.isBlank()) {
                    IconButton(onClick = { vm.stopGeneration() }) {
                        Box(
                            Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape).background(AurionColors.TextHigh),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.Stop, "Stopp", tint = Color(0xFF0B1020), modifier = Modifier.size(20.dp)) }
                    }
                } else if (input.isNotBlank() || st.lens?.askWhat == true) {
                    IconButton(onClick = { send() }) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "Senden", tint = AurionColors.Cyan)
                    }
                }
            }
            IconButton(onClick = {
                vm.stop()
                ctx.startActivity(android.content.Intent(ctx, VoiceModeActivity::class.java))
            }) {
                Icon(Icons.Rounded.GraphicEq, "Gesprächsmodus", tint = AurionColors.Cyan)
            }
            Box(
                Modifier
                    .size(76.dp)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        if (dict.active) dictVm.toggle() else vm.toggleListening()
                    },
                contentAlignment = Alignment.Center
            ) {
                AurionOrb(
                    if (dict.active) (if (dict.recording) OrbState.LISTENING else if (dict.busy != null) OrbState.THINKING else OrbState.IDLE) else st.orb,
                    level = { if (dict.active) dict.level else vm.level.value }, size = 76.dp
                )
            }
        }
    }
}

/** Live-Antwort: schlanke Darstellung, damit das Schreiben flüssig bleibt */
@Composable
private fun StreamingBubble(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Text(
            text.ifBlank { "…" }.replace("**", "").replace(Regex("^#+\\s*", RegexOption.MULTILINE), ""),
            style = MaterialTheme.typography.bodyLarge,
            color = AurionColors.TextHigh,
            modifier = Modifier
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 6.dp, bottomEnd = 22.dp))
                .background(Brush.linearGradient(listOf(Color(0x26FFFFFF), Color(0x14FFFFFF))))
                .padding(horizontal = 16.dp, vertical = 11.dp)
        )
    }
}

/** Anhang-Vorschau über dem Eingabefeld (wie bei ChatGPT/Claude) */
@Composable
private fun AttachmentComposer(lens: LensState, onRemove: () -> Unit, onSuggestion: (String) -> Unit) {
    val isDoc = lens.image == null || (lens.result?.text?.length ?: 0) > 300 || (lens.title?.contains('.') == true && lens.title != "Foto")
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
        Row(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(AurionColors.Glass)
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x33000000)),
                contentAlignment = Alignment.Center
            ) {
                if (lens.image != null) androidx.compose.foundation.Image(
                    lens.image.asImageBitmap(), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                ) else Text("📄", fontSize = 24.sp)
            }
            Spacer(Modifier.size(10.dp))
            Column(Modifier.widthIn(max = 220.dp)) {
                Text(lens.title ?: "Anhang", color = AurionColors.TextHigh, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                when {
                    lens.analyzing || lens.progress != null -> Shimmer(lens.progress ?: "Wird gelesen …")
                    lens.askWhat -> Text("Sag oder schreib, was ich damit tun soll", color = AurionColors.TextMid, fontSize = 12.sp)
                    else -> Text("Im Gespräch – frag gern weiter", color = AurionColors.Cyan, fontSize = 12.sp)
                }
            }
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, "Anhang entfernen", tint = AurionColors.TextMid) }
        }
        if (lens.askWhat && !lens.analyzing) {
            Row(
                Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val ideas = if (isDoc) listOf(
                    "Zusammenfassen" to "Fasse das zusammen: Worum geht es, was sind die wichtigsten Punkte, gibt es Fristen, Beträge oder To-dos?",
                    "Fristen & To-dos" to "Welche Fristen, Termine, Beträge und To-dos stehen darin?",
                    "Einfach erklären" to "Erkläre den Inhalt in einfachen Worten.",
                    "Antwort schreiben" to "Formuliere eine passende, höfliche Antwort darauf.",
                    "Übersetzen" to "Übersetze den Inhalt ins Deutsche (falls er Deutsch ist: ins Englische).",
                ) else listOf(
                    "Was ist das?" to "Was ist auf dem Bild zu sehen? Beschreibe es.",
                    "Text auslesen" to "Gib den erkannten Text sauber formatiert wieder.",
                    "Übersetzen" to "Übersetze den Text auf dem Bild ins Deutsche.",
                    "Auf Einkaufsliste" to "Setz das auf die Einkaufsliste",
                )
                ideas.forEach { (label, prompt) ->
                    Text(
                        label, color = AurionColors.TextHigh, fontSize = 13.sp,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0x262F7BFF))
                            .clickable { onSuggestion(prompt) }.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Bubble(
    m: ChatMessage,
    onRead: (String) -> Unit = {},
    onRegenerate: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.fromUser) Alignment.End else Alignment.Start) {
        val shape = RoundedCornerShape(
            topStart = 22.dp, topEnd = 22.dp,
            bottomStart = if (m.fromUser) 22.dp else 6.dp,
            bottomEnd = if (m.fromUser) 6.dp else 22.dp
        )
        val mod = Modifier
            .widthIn(max = if (m.fromUser) 320.dp else 360.dp)
            .clip(shape)
            .background(
                if (m.fromUser) Brush.linearGradient(listOf(AurionColors.Blue, Color(0xFF3A66E8)))
                else Brush.linearGradient(listOf(Color(0x26FFFFFF), Color(0x14FFFFFF)))
            )
            .combinedClickable(onClick = {}, onLongClick = {
                copy(ctx, m.text)
                android.widget.Toast.makeText(ctx, "Kopiert", android.widget.Toast.LENGTH_SHORT).show()
            })
            .padding(horizontal = 16.dp, vertical = 11.dp)
        if (m.fromUser) Column(mod) {
            m.attachment?.let { a ->
                Text("📎 $a", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1,
                    modifier = Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x33000000)).padding(horizontal = 8.dp, vertical = 3.dp))
            }
            Text(m.text, style = MaterialTheme.typography.bodyLarge, color = AurionColors.TextHigh)
        }
        else MarkdownText(m.text, modifier = mod)

        // Aktionen wie bei ChatGPT/Claude
        Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable
            fun act(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
                Box(
                    Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable(onClick = onClick),
                    contentAlignment = Alignment.Center
                ) { Icon(icon, label, tint = AurionColors.TextLow, modifier = Modifier.size(17.dp)) }
            }
            if (m.fromUser) {
                onEdit?.let { act(Icons.Rounded.Edit, "Bearbeiten", it) }
            } else {
                act(Icons.Rounded.ContentCopy, "Kopieren") {
                    copy(ctx, m.text)
                    android.widget.Toast.makeText(ctx, "Kopiert", android.widget.Toast.LENGTH_SHORT).show()
                }
                act(Icons.Rounded.Share, "Teilen") {
                    val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, m.text)
                    runCatching { ctx.startActivity(android.content.Intent.createChooser(i, "Antwort teilen").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                act(Icons.AutoMirrored.Rounded.VolumeUp, "Vorlesen") { onRead(m.text) }
                onRegenerate?.let { act(Icons.Rounded.Refresh, "Neu generieren", it) }
            }
        }
    }
}

/** Frühere Gespräche durchsuchen, fortsetzen oder löschen */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(vm: AssistantViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val store = Store.get(ctx)
    val convs by store.conversations.collectAsState()
    var query by remember { mutableStateOf("") }
    val fmt = remember { java.text.SimpleDateFormat("d. MMM, HH:mm", java.util.Locale.GERMAN) }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AurionColors.SurfaceHigh,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            var confirmClean by remember { mutableStateOf(false) }
            val unpinned = convs.count { !it.pinned }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Verlauf", style = MaterialTheme.typography.titleLarge, color = AurionColors.TextHigh, modifier = Modifier.weight(1f))
                if (unpinned > 0) {
                    Text(
                        "Nicht angepinnte löschen", color = AurionColors.Amber, fontSize = 13.sp,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { confirmClean = true }.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            if (confirmClean) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { confirmClean = false },
                    title = { Text("Gespräche löschen?") },
                    text = {
                        Text(
                            "$unpinned nicht angepinnte" + (if (unpinned == 1) "s Gespräch wird" else " Gespräche werden") +
                                " gelöscht. Angepinnte (📌) und das aktuelle Gespräch bleiben erhalten."
                        )
                    },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            val n = store.deleteUnpinned()
                            confirmClean = false
                            android.widget.Toast.makeText(ctx, "$n gelöscht", android.widget.Toast.LENGTH_SHORT).show()
                        }) { Text("Löschen", color = AurionColors.Amber) }
                    },
                    dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmClean = false }) { Text("Abbrechen") } },
                    containerColor = AurionColors.SurfaceHigh,
                )
            }
            Text(
                "Tippe auf 📌, um ein Gespräch anzupinnen – es bleibt oben und wird beim Aufräumen nicht gelöscht.",
                color = AurionColors.TextLow, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp)
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Gespräche durchsuchen") },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = AurionColors.TextLow) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors()
            )
            Spacer(Modifier.height(8.dp))
            val q = query.trim().lowercase()
            val shown = (if (q.isEmpty()) convs else convs.filter { c ->
                c.title.lowercase().contains(q) || c.messages.any { it.text.lowercase().contains(q) }
            }).sortedWith(compareByDescending<cc.szakacs.aurion.data.Conversation> { it.pinned }.thenByDescending { it.updated })
            if (shown.isEmpty()) {
                Text(
                    if (convs.isEmpty()) "Noch keine früheren Gespräche. Mit „Neuer Chat“ oder beim nächsten App-Start landet das aktuelle Gespräch hier."
                    else "Nichts gefunden.",
                    color = AurionColors.TextLow, modifier = Modifier.padding(vertical = 16.dp)
                )
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                items(shown, key = { it.id }) { c ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { vm.openConversation(c.id); onDismiss() }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(c.title.ifBlank { "Gespräch" }, color = AurionColors.TextHigh, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                            val preview = c.messages.lastOrNull { !it.fromUser }?.text?.replace(Regex("[*_`#>]+"), "")?.replace('\n', ' ')?.take(80).orEmpty()
                            Text(
                                fmt.format(java.util.Date(c.updated)) + (if (preview.isNotBlank()) " · $preview" else ""),
                                color = AurionColors.TextLow, fontSize = 12.sp, maxLines = 1
                            )
                        }
                        IconButton(onClick = { store.togglePin(c.id) }) {
                            Icon(
                                if (c.pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                                if (c.pinned) "Lösen" else "Anpinnen",
                                tint = if (c.pinned) AurionColors.Cyan else AurionColors.TextLow
                            )
                        }
                        IconButton(onClick = { store.deleteConversation(c.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, "Löschen", tint = AurionColors.TextLow)
                        }
                    }
                }
            }
        }
    }
}

// ======================================================================
// Erinnerungen
// ======================================================================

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
// Gedächtnis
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

/** Eigene Anweisungen: fließen in jede Antwort ein */
@Composable
private fun InstructionsSection() {
    val ctx = LocalContext.current
    val settings = Settings.get(ctx)
    var about by remember { mutableStateOf(settings.aboutMe) }
    var style by remember { mutableStateOf(settings.replyStyle) }
    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            "Was Aurion über dich wissen soll und wie er antworten soll. Gilt für alle Gespräche, bleibt auf dem Gerät.",
            color = AurionColors.TextMid, style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = about, onValueChange = { about = it.take(800); settings.aboutMe = about },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Über mich") },
            placeholder = { Text("z. B. Ich heiße …, arbeite als …, interessiere mich für …") },
            minLines = 2, maxLines = 6,
            shape = RoundedCornerShape(14.dp),
            colors = fieldColors()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = style, onValueChange = { style = it.take(800); settings.replyStyle = style },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("So soll Aurion antworten") },
            placeholder = { Text("z. B. Kurz und direkt, duzen, metrische Einheiten …") },
            minLines = 2, maxLines = 6,
            shape = RoundedCornerShape(14.dp),
            colors = fieldColors()
        )
        Spacer(Modifier.height(6.dp))
        ToggleRow("Benachrichtigen, wenn eine Antwort im Hintergrund fertig ist", settings.notifyWhenDone) { settings.notifyWhenDone = it }
        ToggleRow("Bei Fragen nach Aktuellem automatisch im Web suchen", settings.webAuto) { settings.webAuto = it }
        Text(
            "Gesucht wird anonym über DuckDuckGo (Rückfall: Wikipedia); die Antwort schreibt das Modell auf dem Handy. Ausdrücklich geht es immer: „Such nach …“.",
            color = AurionColors.TextLow, fontSize = 12.sp
        )
    }
}

/** Gedächtnis – jetzt als Bereich in den Einstellungen */
@Composable
private fun MemorySection() {
    val ctx = LocalContext.current
    val store = Store.get(ctx)
    val mem by store.memory.collectAsState()
    var input by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }

    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            "Was Aurion sich merkt, fließt in alle Antworten ein – bleibt aber nur auf diesem Gerät. Neu per Sprache: „Merk dir, dass …“",
            color = AurionColors.TextMid, style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = input, onValueChange = { input = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Neuer Eintrag, z. B. „Ich trinke Kaffee schwarz“") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (input.isNotBlank()) { store.addMemory(input); input = "" } }),
            colors = fieldColors()
        )
        if (mem.isEmpty()) {
            Text("Noch nichts gemerkt.", color = AurionColors.TextLow, modifier = Modifier.padding(top = 10.dp))
        } else {
            Text("Gemerkt (${mem.size})", color = AurionColors.TextHigh, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            val shown = if (expanded) mem.asReversed() else mem.asReversed().take(5)
            shown.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(f.text, color = AurionColors.TextHigh, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { store.deleteMemory(f.id) }) {
                        Icon(Icons.Rounded.DeleteOutline, "Löschen", tint = AurionColors.TextLow)
                    }
                }
            }
            if (mem.size > 5) {
                Text(
                    if (expanded) "Weniger anzeigen" else "Alle ${mem.size} anzeigen",
                    color = AurionColors.Cyan, modifier = Modifier.clickable { expanded = !expanded }.padding(vertical = 6.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Alle Gespräche löschen", Modifier.fillMaxWidth()) { store.clearChat(); store.clearConversations() }
    }
}

/** Sicherung aller Daten in eine Datei – schützt bei Neuinstallation oder Handywechsel */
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
            "Erinnerungen, Gedächtnis, Transkripte und Einstellungen bleiben bei Updates automatisch erhalten. Für eine Neuinstallation oder ein neues Handy kannst du hier eine Sicherung anlegen.",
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

// ======================================================================
// Einstellungen
// ======================================================================

@Composable
fun SettingsScreen(tick: Int, dictVm: DictationViewModel, onOpenChat: () -> Unit) {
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
            StatusRow("Benachrichtigungen", if (notif) "Erlaubt" else "Nötig für Erinnerungen", notif, if (notif) null else "Erlauben") { openAppSettings(ctx) }
            val exact = remember(tick) {
                Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
            }
            StatusRow("Exakte Wecker", if (exact) "Erinnerungen kommen pünktlich" else "Für pünktliche Erinnerungen", exact, if (exact) null else "Erlauben") {
                if (Build.VERSION.SDK_INT >= 31) ctx.startActivity(
                    Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))
                )
            }
            Text(
                "Bildschirm-Lupe: In den Android-Einstellungen unter Standard-Apps › Digitaler Assistent „Screenshot verwenden“ und „Text auf dem Bildschirm verwenden“ einschalten. Dann über die Seitentaste etwas einkreisen.",
                style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextMid, modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                "Tipp (Samsung): Einstellungen › Erweiterte Funktionen › Seitentaste › Gedrückt halten › Digitaler Assistent.",
                style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextLow, modifier = Modifier.padding(top = 8.dp)
            )
        }

        // ---------- WhatsApp ----------
        SectionTitle("WhatsApp per Sprache")
        GlassCard(Modifier.fillMaxWidth()) {
            val auto = remember(tick) { cc.szakacs.aurion.assist.AutoSendService.isEnabled(ctx) }
            Text(
                "Sag z. B. „Schreib Mama auf WhatsApp, dass ich später komme“. Aurion zeigt die Nachricht, fragt „Senden?“ und schickt sie nach deinem „Ja“.",
                color = AurionColors.TextMid, style = MaterialTheme.typography.bodyMedium
            )
            StatusRow(
                "Automatisch senden",
                if (auto) "Aktiv – nach deinem „Ja“ wird direkt gesendet" else "Aus – WhatsApp öffnet sich mit fertigem Text, du tippst auf Senden",
                auto, if (auto) null else "Einrichten"
            ) {
                runCatching { ctx.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            if (!auto) Text(
                "In den Bedienungshilfen „Aurion – Nachrichten senden“ einschalten. Ist der Schalter gesperrt: App-Info von Aurion › ⋮ › „Eingeschränkte Einstellungen zulassen“ (gilt für Apps außerhalb des Play Stores). Aurion drückt nur den Senden-Knopf für Nachrichten, die du bestätigt hast, und liest keine Chats mit.",
                color = AurionColors.TextLow, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)
            )
        }

        // ---------- Persönliche Anweisungen (wie bei ChatGPT/Claude) ----------
        SectionTitle("Persönliche Anweisungen")
        InstructionsSection()

        // ---------- Gedächtnis ----------
        SectionTitle("Gedächtnis")
        MemorySection()

        SectionTitle("Gemerkte Kontakte")
        ContactAliasSection()

        // ---------- Sprache ----------
        SectionTitle("Diktat-Tastatur")
        ImeSection()

        SectionTitle("Android Auto")
        CarSection()

        SectionTitle("Uhr (Wear OS)")
        WatchSection()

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
        SectionTitle("Spracherkennung (Diktat)")
        WhisperSection()

        SectionTitle("Gespeicherte Transkripte")
        TranscriptHistory(dictVm, onOpenChat)

        // ---------- Wetter ----------
        SectionTitle("Wetter")
        WeatherSection(tick)

        // ---------- Sprachmodell ----------
        SectionTitle("Lokales Sprachmodell")
        ModelSection()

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
private fun WeatherSection(tick: Int) {
    val ctx = LocalContext.current
    val settings = Settings.get(ctx)
    val scope = rememberCoroutineScope()
    var useDevice by remember { mutableStateOf(settings.weatherUseDevice) }
    var placeName by remember { mutableStateOf(settings.weatherPlaceName) }
    var input by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    val locPerm = remember(tick) { WeatherService.hasLocationPermission(ctx) }

    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            "Kostenlos über Open-Meteo – ohne Konto, ohne API-Schlüssel. Frag z. B. „Wie wird das Wetter morgen?“ oder „Brauche ich heute einen Schirm?“",
            style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextMid
        )
        ToggleRow("Aktuellen Standort verwenden", useDevice) { useDevice = it; settings.weatherUseDevice = it }
        if (useDevice) {
            StatusRow(
                "Standort", if (locPerm) "Ungefährer Standort erlaubt" else "Berechtigung fehlt – sonst wird der feste Ort genutzt",
                locPerm, if (locPerm) null else "Erlauben"
            ) { openAppSettings(ctx) }
        }
        Text(
            if (useDevice) "Ersatz-Ort, falls kein Standort verfügbar ist:" else "Fester Ort für das Wetter:",
            color = AurionColors.TextMid, modifier = Modifier.padding(top = 10.dp)
        )
        placeName?.let { Text("Aktuell: $it", color = AurionColors.Cyan, modifier = Modifier.padding(top = 4.dp)) }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                input, { input = it }, Modifier.weight(1f), placeholder = { Text("Ort oder PLZ") }, singleLine = true,
                shape = RoundedCornerShape(14.dp), colors = fieldColors()
            )
            Spacer(Modifier.size(8.dp))
            SecondaryButton("Setzen", enabled = input.isNotBlank()) {
                scope.launch {
                    val p = WeatherService.geocode(input)
                    if (p == null) msg = "Ort nicht gefunden"
                    else {
                        settings.weatherPlaceName = p.name
                        settings.weatherLat = p.lat
                        settings.weatherLon = p.lon
                        placeName = p.name; input = ""; msg = null
                    }
                }
            }
        }
        msg?.let { Text(it, color = AurionColors.Amber, modifier = Modifier.padding(top = 6.dp)) }
    }
}

/** Zeile für ein herunterladbares Sprachpaket (Stimme oder Whisper) */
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

/** Aurion als Sprach-Tastatur (z. B. aus Gboard heraus) */
@Composable
private fun ImeSection() {
    val ctx = LocalContext.current
    val settings = Settings.get(ctx)
    val tick = LocalResumeTick.current
    val imm = ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
    val enabled = remember(tick) { imm.enabledInputMethodList.any { it.packageName == ctx.packageName } }
    val whisper = remember(tick) { Packs.firstInstalledWhisper(ctx) != null }
    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            "Nutze Aurions Diktat in jeder App: In Gboard auf die Tastatur-Umschalttaste (🌐 bzw. ⌨ unten rechts) tippen und „Aurion Diktat“ wählen – sprechen, fertig, der Text wird eingefügt und Gboard kommt zurück.",
            color = AurionColors.TextMid, style = MaterialTheme.typography.bodyMedium
        )
        @Composable
        fun step(ok: Boolean, label: String, action: String?, onClick: () -> Unit) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (ok) "✓" else "•", color = if (ok) AurionColors.Cyan else AurionColors.Amber, fontSize = 18.sp, modifier = Modifier.padding(end = 8.dp))
                Text(label, color = AurionColors.TextHigh, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (!ok && action != null) Text(action, color = AurionColors.Cyan, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(8.dp))
            }
        }
        step(whisper, "Whisper-Spracherkennung geladen", null) {}
        step(enabled, "„Aurion Diktat“ als Tastatur aktiviert", "Aktivieren") {
            runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        if (enabled) {
            SecondaryButton("Jetzt ausprobieren / Tastatur wählen", Modifier.fillMaxWidth().padding(top = 10.dp)) { imm.showInputMethodPicker() }
        }
        Spacer(Modifier.height(6.dp))
        ToggleRow("Füllwörter entfernen (äh, ähm, Wiederholungen)", settings.dictCleanup) { settings.dictCleanup = it }
        ToggleRow("Nach dem Einfügen zurück zu Gboard", settings.imeAutoReturn) { settings.imeAutoReturn = it }
        var vocab by remember { mutableStateOf(settings.dictVocabulary) }
        OutlinedTextField(
            value = vocab, onValueChange = { vocab = it; settings.dictVocabulary = it },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            label = { Text("Eigenes Wörterbuch") },
            placeholder = { Text("Homeless System => Home Assistant\nZikbitto MQTT => zigbee2mqtt") },
            minLines = 3, maxLines = 8,
            shape = RoundedCornerShape(14.dp),
            colors = fieldColors()
        )
        Text(
            "Eine Zeile pro Korrektur: „falsch => richtig“. Gilt für die Diktat-Tastatur und das Diktat im Chat.",
            color = AurionColors.TextLow, fontSize = 12.sp
        )
        Text(
            "Aurion hört nach 2 Sekunden Stille von selbst auf. Alles bleibt auf dem Handy. Gboards eigene Mikrofon-Taste lässt sich nicht umleiten – dafür ist der Tastatur-Wechsel da.",
            color = AurionColors.TextLow, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)
        )
    }
}

/** Uhren-App vom Handy aus installieren / aktualisieren (ADB über WLAN) */
@Composable
private fun WatchSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tick = LocalResumeTick.current
    val wi = cc.szakacs.aurion.wear.WatchInstaller
    var release by remember { mutableStateOf<cc.szakacs.aurion.wear.WearRelease?>(null) }
    val watchVersion = remember(tick, release) { wi.watchVersion(ctx) }
    var found by remember { mutableStateOf<List<cc.szakacs.aurion.wear.adb.FoundWatch>>(emptyList()) }
    var host by remember { mutableStateOf(wi.savedHost(ctx) ?: "") }
    var port by remember { mutableStateOf("") }
    var pairPort by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var needPair by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(tick) { release = wi.latest() }
    // Uhren mit "Debugging über WLAN" im Netz suchen
    androidx.compose.runtime.DisposableEffect(Unit) {
        val d = cc.szakacs.aurion.wear.adb.Discovery(ctx) { list ->
            scope.launch {
                found = list
                // Gefundene Ports automatisch übernehmen
                val w = list.firstOrNull { it.host == host } ?: list.firstOrNull()
                if (w != null) {
                    host = w.host
                    w.connectPort?.let { port = it.toString() }
                    w.pairingPort?.let { pairPort = it.toString() }
                }
            }
        }
        d.start()
        onDispose { d.stop() }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        val rel = release
        Text(
            when {
                rel == null -> "Suche neueste Uhren-App …"
                watchVersion == null -> "Neueste Uhren-App: ${rel.version}"
                wi.isNewer(rel.version, watchVersion) -> "Update verfügbar: $watchVersion → ${rel.version}"
                else -> "Uhren-App ist aktuell ($watchVersion)"
            },
            color = if (rel != null && wi.isNewer(rel.version, watchVersion)) AurionColors.Cyan else AurionColors.TextHigh,
            style = MaterialTheme.typography.bodyLarge
        )
        Text(
            "Auf der Uhr: Einstellungen › Entwickleroptionen › „Debugging über WLAN“ einschalten. Uhr und Handy müssen im selben WLAN sein.",
            color = AurionColors.TextMid, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp)
        )
        Text(
            if (found.isEmpty()) "Suche Uhr im WLAN …" else "Gefunden: " + found.joinToString { it.host + (it.connectPort?.let { p -> ":$p" } ?: "") },
            color = AurionColors.TextLow, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = host, onValueChange = { host = it.trim() }, modifier = Modifier.weight(1.6f),
                label = { Text("IP der Uhr") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri)
            )
            OutlinedTextField(
                value = port, onValueChange = { port = it.filter(Char::isDigit) }, modifier = Modifier.weight(1f),
                label = { Text("Port") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
            )
        }

        if (needPair || pairPort.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Einmalig koppeln: Auf der Uhr bei „Debugging über WLAN“ auf „Mit Kopplungscode koppeln“ tippen und den Code hier eingeben.",
                color = AurionColors.TextMid, style = MaterialTheme.typography.bodyMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                OutlinedTextField(
                    value = code, onValueChange = { code = it.filter(Char::isDigit).take(6) }, modifier = Modifier.weight(1.3f),
                    label = { Text("Kopplungscode") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                )
                OutlinedTextField(
                    value = pairPort, onValueChange = { pairPort = it.filter(Char::isDigit) }, modifier = Modifier.weight(1f),
                    label = { Text("Kopplungs-Port") }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                )
            }
            SecondaryButton("Koppeln", Modifier.fillMaxWidth().padding(top = 6.dp), enabled = busy == null && code.length == 6 && pairPort.isNotBlank() && host.isNotBlank()) {
                busy = "Kopple …"; msg = null
                scope.launch {
                    val ok = runCatching { wi.pair(ctx, host, pairPort.toInt(), code) }
                    busy = null
                    msg = if (ok.getOrDefault(false)) { needPair = false; code = ""; "✓ Gekoppelt – jetzt installieren" }
                    else "Kopplung fehlgeschlagen: ${ok.exceptionOrNull()?.message ?: "Code oder Port prüfen"}"
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        PrimaryButton(
            if (watchVersion == null) "Uhren-App installieren" else "Uhren-App aktualisieren",
            Modifier.fillMaxWidth(),
            enabled = busy == null && rel != null && host.isNotBlank() && port.isNotBlank()
        ) {
            val r0 = rel ?: return@PrimaryButton
            msg = null
            scope.launch {
                busy = "Starte …"
                val res = runCatching {
                    wi.install(ctx, host, port.toInt(), r0) { step, p -> scope.launch { busy = step; progress = p } }
                }
                busy = null; progress = null
                res.onSuccess { v -> msg = "✓ Uhren-App $v installiert" }
                res.onFailure { e ->
                    if (e is cc.szakacs.aurion.wear.WatchInstaller.NeedsPairing) { needPair = true; msg = "Bitte zuerst einmal koppeln (siehe oben)." }
                    else msg = e.message ?: "Fehler"
                }
            }
        }
        busy?.let { b ->
            Text(b, color = AurionColors.Cyan, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
            val p = progress
            if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = AurionColors.Cyan)
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = AurionColors.Cyan)
        }
        msg?.let { Text(it, color = if (it.startsWith("✓")) AurionColors.Cyan else AurionColors.Amber, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
        Text(
            "An der Uhr beim ersten Mal „Debugging zulassen“ bestätigen. Der Port ändert sich bei jedem Einschalten – Aurion findet ihn automatisch.",
            color = AurionColors.TextLow, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)
        )
    }
}

/** Checkliste, damit "Frag Aurion" im Auto zuhören kann */
@Composable
private fun CarSection() {
    val ctx = LocalContext.current
    val tick = LocalResumeTick.current
    val overlay = remember(tick) { android.provider.Settings.canDrawOverlays(ctx) }
    val whisper = remember(tick) { Packs.firstInstalledWhisper(ctx) != null }
    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            "Im Auto findest du Aurion als Medien-App. Damit „Frag Aurion“ und die Lenkradtasten Weiter/Zurück dich hören, braucht Aurion:",
            color = AurionColors.TextMid, style = MaterialTheme.typography.bodyMedium
        )
        @Composable
        fun check(ok: Boolean, label: String, action: String, onClick: () -> Unit) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (ok) "✓" else "•", color = if (ok) AurionColors.Cyan else AurionColors.Amber, fontSize = 18.sp, modifier = Modifier.padding(end = 8.dp))
                Text(label, color = AurionColors.TextHigh, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (!ok) Text(action, color = AurionColors.Cyan, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(8.dp))
            }
        }
        check(overlay, "Über anderen Apps anzeigen", "Erlauben") {
            runCatching {
                ctx.startActivity(
                    Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
        check(whisper, "Whisper-Spracherkennung geladen", "Unten laden") {}
        Text(
            "Die Sprachtaste am Lenkrad startet in Android Auto immer Google/Gemini – das lässt Android Auto nicht umstellen. Nutze in Aurion „Frag Aurion“ oder die Weiter/Zurück-Tasten.",
            color = AurionColors.TextLow, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp)
        )
    }
}

@Composable
private fun WhisperSection() {
    val ctx = LocalContext.current
    val packStates by Packs.states.collectAsState()
    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            "Transkribiert Diktate und Sprachnachrichten – komplett offline. Am genauesten für Deutsch ist Parakeet v3; Aurion nimmt automatisch das beste installierte Modell. Ohne Modell nutzt das Diktat die Live-Erkennung von Android.",
            style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextMid
        )
        Packs.whisper.forEach { p ->
            PackRow(pack = p, state = packStates[p.id] ?: Packs.state(ctx, p.id), onDelete = { Packs.delete(ctx, p.id) })
        }
    }
}

@Composable
private fun ModelSection() {
    val ctx = LocalContext.current
    val settings = Settings.get(ctx)
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf(settings.modelPath?.takeIf { File(it).exists() }) }
    var dl by remember { mutableStateOf<DownloadState?>(ModelManager.poll(ctx)) }
    var importing by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf(ModelManager.installed(ctx)) }
    var hfToken by remember { mutableStateOf(settings.hfToken ?: "") }
    var toDelete by remember { mutableStateOf<File?>(null) }

    fun delete(f: File) {
        if (current == f.absolutePath) {
            LlmEngine.get(ctx).release()
            settings.modelPath = null
            current = null
        }
        f.delete()
        installed = ModelManager.installed(ctx)
    }

    toDelete?.let { f ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Modell löschen?") },
            text = { Text("${f.name} (${sizeLabel(f.length())}) wird vom Gerät entfernt. Du kannst es später wieder herunterladen.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { delete(f); toDelete = null }) { Text("Löschen", color = AurionColors.Amber) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { toDelete = null }) { Text("Abbrechen") } },
            containerColor = AurionColors.SurfaceHigh,
        )
    }

    var hw by remember { mutableStateOf(settings.llmBackend) }
    val tick = LocalResumeTick.current
    var engineInfo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(tick, current, hw) {
        while (true) {
            val e = LlmEngine.get(ctx)
            engineInfo = e.backendLabel?.let { b ->
                "Läuft auf: $b" + (e.lastTokensPerSec?.let { " · ≈ ${it.toInt()} Tokens/s" } ?: "")
            }
            delay(2000)
        }
    }

    LaunchedEffect(dl?.running) {
        while (dl?.running == true) {
            delay(1000)
            dl = ModelManager.poll(ctx)
            if (dl?.done == true) {
                current = settings.modelPath
                installed = ModelManager.installed(ctx)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                runCatching { ModelManager.importFrom(ctx, uri, displayName(ctx, uri) ?: "model.task") }
                current = settings.modelPath
                installed = ModelManager.installed(ctx)
                importing = false
            }
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        StatusRow(
            "Aktives Modell",
            current?.let { File(it).name } ?: "Keins – Befehle funktionieren, freie Fragen brauchen ein Modell",
            current != null
        )
        dl?.let { d ->
            if (d.running) {
                Text("Download läuft … ${(d.progress * 100).toInt()} %", color = AurionColors.TextMid, modifier = Modifier.padding(top = 6.dp))
                LinearProgressIndicator(progress = { d.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), color = AurionColors.Cyan)
                SecondaryButton("Abbrechen") { ModelManager.cancelDownload(ctx); dl = null }
            } else if (d.failed) {
                Text("Download fehlgeschlagen – bei Gemma: Token und Lizenz-Zustimmung prüfen, sonst erneut versuchen.", color = AurionColors.Amber)
            }
        }
        if (dl?.running != true) {
            ModelManager.options.forEach { opt ->
                val file = installed.firstOrNull { it.name == opt.fileName }
                Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Text(opt.title, style = MaterialTheme.typography.titleMedium, color = AurionColors.TextHigh)
                    Text("${opt.description} · ${opt.sizeLabel}", style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextMid)
                    Spacer(Modifier.height(6.dp))
                    if (file != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                (if (current == file.absolutePath) "✓ Aktiv · " else "Installiert · ") + sizeLabel(file.length()),
                                color = if (current == file.absolutePath) AurionColors.Cyan else AurionColors.TextMid,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { toDelete = file }) {
                                Icon(Icons.Rounded.DeleteOutline, "Modell löschen", tint = AurionColors.TextMid)
                            }
                        }
                    }
                    when {
                        file != null && current == file.absolutePath -> Unit
                        file != null -> SecondaryButton("Verwenden") {
                            settings.modelPath = file.absolutePath
                            LlmEngine.get(ctx).release()
                            current = file.absolutePath
                        }
                        else -> {
                            if (opt.needsToken) {
                                Text(
                                    "Einmalig: auf huggingface.co anmelden, auf der Modellseite der Gemma-Lizenz zustimmen und unter Settings › Access Tokens einen Lese-Token erstellen.",
                                    style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextLow
                                )
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    hfToken, { hfToken = it; settings.hfToken = it.trim() }, Modifier.fillMaxWidth(),
                                    label = { Text("Hugging-Face-Token (hf_…)") }, singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    shape = RoundedCornerShape(14.dp), colors = fieldColors()
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SecondaryButton("Modellseite öffnen") {
                                        runCatching {
                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/google/gemma-3n-E2B-it-litert-preview")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    }
                                    PrimaryButton("Herunterladen", enabled = hfToken.isNotBlank()) {
                                        ModelManager.startDownload(ctx, opt)
                                        dl = DownloadState(true, 0f, false, false)
                                    }
                                }
                            } else PrimaryButton("Herunterladen") {
                                ModelManager.startDownload(ctx, opt)
                                dl = DownloadState(true, 0f, false, false)
                            }
                        }
                    }
                }
            }
            // Eigene, importierte Modelle
            installed.filter { f -> ModelManager.options.none { it.fileName == f.name } }.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, style = MaterialTheme.typography.titleMedium, color = AurionColors.TextHigh)
                        Text(
                            (if (current == f.absolutePath) "✓ Aktiv · " else "Eigenes Modell · ") + sizeLabel(f.length()),
                            color = if (current == f.absolutePath) AurionColors.Cyan else AurionColors.TextMid,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (current != f.absolutePath) SecondaryButton("Verwenden") {
                        settings.modelPath = f.absolutePath
                        LlmEngine.get(ctx).release()
                        current = f.absolutePath
                    }
                    IconButton(onClick = { toDelete = f }) {
                        Icon(Icons.Rounded.DeleteOutline, "Modell löschen", tint = AurionColors.TextMid)
                    }
                }
            }
            if (installed.isNotEmpty()) {
                val free = remember(installed) { ModelManager.modelDir(ctx).usableSpace }
                Text(
                    "Belegt: ${sizeLabel(installed.sumOf { it.length() })} · Frei: ${sizeLabel(free)}",
                    style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextLow, modifier = Modifier.padding(top = 10.dp)
                )
            }
            // ---------- Hardware / Grafikbeschleunigung ----------
            Spacer(Modifier.height(16.dp))
            Text("Beschleunigung", style = MaterialTheme.typography.titleMedium, color = AurionColors.TextHigh)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("auto" to "Automatisch", "gpu" to "Grafikchip", "cpu" to "Prozessor").forEach { (k, label) ->
                    val sel = hw == k
                    Text(
                        label, fontSize = 13.sp,
                        color = if (sel) Color(0xFF0B1020) else AurionColors.TextHigh,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) AurionColors.Cyan else Color(0x262F7BFF))
                            .clickable {
                                hw = k; settings.llmBackend = k
                                // Neu laden mit der gewählten Hardware
                                LlmEngine.get(ctx).release()
                                scope.launch { LlmEngine.get(ctx).warmUp() }
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
            Text(
                engineInfo ?: "Wird beim ersten Gebrauch geladen …",
                color = AurionColors.Cyan, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                "Automatisch nutzt den Grafikchip mit halber Genauigkeit (FP16) und Mehrwort-Vorhersage (MTP) und fällt bei Problemen auf den Prozessor zurück.",
                color = AurionColors.TextLow, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp)
            )

            Spacer(Modifier.height(16.dp))
            HfModelPicker(installed.map { it.name }.toSet()) { f ->
                ModelManager.startHfDownload(ctx, f)
                dl = DownloadState(true, 0f, false, false)
            }
            Spacer(Modifier.height(12.dp))
            SecondaryButton(if (importing) "Wird importiert …" else "Eigene Modelldatei wählen", Modifier.fillMaxWidth(), enabled = !importing) {
                picker.launch(arrayOf("*/*"))
            }
            Text(
                "Modelle laufen komplett offline auf dem Gerät (MediaPipe / LiteRT). Empfohlen: WLAN für den Download.",
                style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextLow, modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

/** Neue Modelle von Hugging Face hinzufügen: Suche, Repo-Name oder direkter Link */
@Composable
private fun HfModelPicker(installedNames: Set<String>, onDownload: (cc.szakacs.aurion.llm.HfFile) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var repos by remember { mutableStateOf<List<cc.szakacs.aurion.llm.HfRepo>>(emptyList()) }
    var repo by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf<List<cc.szakacs.aurion.llm.HfFile>>(emptyList()) }
    var confirm by remember { mutableStateOf<cc.szakacs.aurion.llm.HfFile?>(null) }
    val hub = cc.szakacs.aurion.llm.HfHub

    fun openRepo(r: String) {
        repo = r; busy = true; error = null; files = emptyList()
        scope.launch {
            runCatching { hub.files(ctx, r) }
                .onSuccess { all ->
                    files = all.filter { hub.supported(it.path) }.sortedBy { it.size }
                    if (files.isEmpty()) error = if (all.any { it.path.endsWith(".gguf", true) })
                        "Dieses Repo hat nur GGUF-Dateien. Aurion braucht LiteRT-Modelle (.litertlm oder .task) – such z. B. bei „litert-community“."
                    else "Keine passende .litertlm- oder .task-Datei in diesem Repo."
                }
                .onFailure { error = it.message }
            busy = false
        }
    }

    fun go() {
        if (query.isBlank()) return
        error = null
        when (val p = hub.parse(query)) {
            is cc.szakacs.aurion.llm.HfHub.Parsed.Direct ->
                if (hub.supported(p.file.path)) confirm = p.file else error = "Aurion lädt nur LiteRT-Modelle (.litertlm oder .task)."
            is cc.szakacs.aurion.llm.HfHub.Parsed.Repo -> { repos = emptyList(); openRepo(p.repo) }
            is cc.szakacs.aurion.llm.HfHub.Parsed.Search -> {
                busy = true; repo = null; files = emptyList()
                scope.launch {
                    runCatching { hub.search(ctx, p.query) }
                        .onSuccess { repos = it; if (it.isEmpty()) error = "Nichts gefunden." }
                        .onFailure { error = it.message ?: "Keine Verbindung" }
                    busy = false
                }
            }
        }
    }

    confirm?.let { f ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Modell herunterladen?") },
            text = {
                Text("${f.name}\n${f.repo} · ${cc.szakacs.aurion.llm.ModelManager.sizeLabelOf(f.size)}\n\nGeschützte Modelle (z. B. Gemma, Llama) brauchen den Hugging-Face-Token und deine Zustimmung zur Lizenz auf der Modellseite.")
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { onDownload(f); confirm = null }) { Text("Herunterladen") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirm = null }) { Text("Abbrechen") } },
            containerColor = AurionColors.SurfaceHigh,
        )
    }

    Text("Von Hugging Face hinzufügen", style = MaterialTheme.typography.titleMedium, color = AurionColors.TextHigh)
    Text(
        "Suchbegriff, Repo-Name (z. B. litert-community/gemma-4-E2B-it-litert-lm) oder Link zu einer .litertlm- bzw. .task-Datei.",
        style = MaterialTheme.typography.bodyMedium, color = AurionColors.TextMid
    )
    Spacer(Modifier.height(6.dp))
    OutlinedTextField(
        value = query, onValueChange = { query = it },
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("z. B. gemma, phi, llama, qwen") },
        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = AurionColors.TextLow) },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { go() }),
        colors = fieldColors()
    )
    Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("litert-community", "gemma-4", "qwen", "phi", "llama", "deepseek").forEach { q ->
            Text(
                q, color = AurionColors.TextHigh, fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0x262F7BFF))
                    .clickable { query = if (q == "litert-community") q else "litert $q"; go() }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }
    }
    if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), color = AurionColors.Cyan)
    error?.let { Text(it, color = AurionColors.Amber, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp)) }

    if (repo != null) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(repo!!, color = AurionColors.Cyan, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            if (repos.isNotEmpty()) Text("← Treffer", color = AurionColors.TextMid, fontSize = 13.sp,
                modifier = Modifier.clickable { repo = null; files = emptyList(); error = null }.padding(6.dp))
        }
        files.forEach { f ->
            val have = installedNames.contains(f.name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !have) { confirm = f }.padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(f.name, color = AurionColors.TextHigh, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        cc.szakacs.aurion.llm.ModelManager.sizeLabelOf(f.size) +
                            (if (f.name.contains("gemma-3n", true) || f.name.contains("gemma-4", true)) " · sieht Bilder" else "") + (if (have) " · installiert" else ""),
                        color = AurionColors.TextLow, fontSize = 12.sp
                    )
                }
                if (!have) Text("Laden", color = AurionColors.Cyan, fontSize = 14.sp)
            }
        }
    } else {
        repos.take(15).forEach { r ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { openRepo(r.id) }.padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(r.id, color = AurionColors.TextHigh, style = MaterialTheme.typography.bodyMedium)
                    Text("${r.downloads} Downloads · ${r.likes} ♥", color = AurionColors.TextLow, fontSize = 12.sp)
                }
                Text("Öffnen", color = AurionColors.Cyan, fontSize = 14.sp)
            }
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
