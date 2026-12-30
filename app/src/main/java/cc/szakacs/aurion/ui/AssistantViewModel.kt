package cc.szakacs.aurion.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cc.szakacs.aurion.brain.Brain
import cc.szakacs.aurion.brain.Reply
import cc.szakacs.aurion.data.LangMode
import cc.szakacs.aurion.data.Settings
import cc.szakacs.aurion.voice.SpeechCallback
import cc.szakacs.aurion.voice.SpeechInput
import cc.szakacs.aurion.voice.Speaker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class AssistUiState(
    val orb: OrbState = OrbState.IDLE,
    val transcript: String = "",
    val reply: Reply? = null,
    val hint: String? = null,
)

class AssistantViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx = app.applicationContext
    private val settings = Settings.get(ctx)
    private val brain = Brain.get(ctx)
    private val speech = SpeechInput(ctx)
    private val speaker = Speaker(ctx)

    private val _state = MutableStateFlow(AssistUiState())
    val state: StateFlow<AssistUiState> = _state

    /** Mikrofon-Pegel separat – wird nur vom Orb pro Bild gelesen, ohne die Oberfläche neu aufzubauen */
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level

    /** Wird gesetzt, wenn eine Antwort fertig vorgelesen wurde (für Auto-Schließen im Overlay). */
    var onConversationIdle: (() -> Unit)? = null

    fun hasMicPermission() =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun toggleListening() {
        when (_state.value.orb) {
            OrbState.LISTENING -> speech.stopListening()
            OrbState.SPEAKING -> { speaker.stop(); startListening() }
            OrbState.THINKING -> Unit
            OrbState.IDLE -> startListening()
        }
    }

    fun startListening() {
        if (!hasMicPermission()) {
            _state.value = _state.value.copy(hint = "Mikrofon-Berechtigung fehlt – bitte in der App erlauben")
            return
        }
        speaker.stop()
        _state.value = _state.value.copy(orb = OrbState.LISTENING, transcript = "", hint = null)
        _level.value = 0f
        val lang = when (settings.langMode) {
            LangMode.DE -> "de"
            LangMode.EN -> "en"
            LangMode.AUTO -> null
        }
        speech.start(lang, settings.lastLang, object : SpeechCallback {
            override fun onLevel(level: Float) { _level.value = level }
            override fun onPartial(text: String) { _state.value = _state.value.copy(transcript = text) }
            override fun onFinal(text: String) { submit(text, spoken = true) }
            override fun onError(message: String) {
                _level.value = 0f
                _state.value = _state.value.copy(orb = OrbState.IDLE, hint = message)
            }
        })
    }

    fun stop() {
        speech.stop()
        speaker.stop()
        _level.value = 0f
        _state.value = _state.value.copy(orb = OrbState.IDLE)
    }

    /** App im Hintergrund: Mikrofon und Sprachausgabe anhalten */
    fun pauseAudio() {
        speech.stop()
        speaker.stop()
        _level.value = 0f
        if (_state.value.orb != OrbState.THINKING) _state.value = _state.value.copy(orb = OrbState.IDLE)
    }

    /**
     * @param spoken true = per Sprache gefragt -> Antwort wird vorgelesen
     */
    fun submit(text: String, spoken: Boolean = false) {
        if (text.isBlank()) return
        speech.stop()
        _level.value = 0f
        _state.value = _state.value.copy(orb = OrbState.THINKING, transcript = text, hint = null)
        viewModelScope.launch {
            val reply = brain.handle(text)
            _state.value = _state.value.copy(reply = reply)
            if (spoken && settings.speakReplies) {
                _state.value = _state.value.copy(orb = OrbState.SPEAKING)
                speaker.speak(reply.text, reply.lang, done = {
                    viewModelScope.launch {
                        _state.value = _state.value.copy(orb = OrbState.IDLE)
                        // Bei Rückfragen direkt wieder zuhören
                        if (reply.text.trimEnd().endsWith("?")) startListening() else onConversationIdle?.invoke()
                    }
                })
            } else {
                _state.value = _state.value.copy(orb = OrbState.IDLE)
                if (spoken && reply.text.trimEnd().endsWith("?")) startListening()
            }
        }
    }

    /** Artikel in Bring! abhaken (aus der Einkaufskarte) */
    fun checkOffShopping(name: String) {
        viewModelScope.launch {
            runCatching { cc.szakacs.aurion.bring.BringClient(settings).removeItem(name) }
                .onFailure { _state.value = _state.value.copy(hint = "Bring!: ${it.message}") }
        }
    }

    fun reset() {
        stop()
        brain.resetConversation()
        _state.value = AssistUiState()
    }

    override fun onCleared() {
        speech.stop()
        speaker.shutdown()
        super.onCleared()
    }
}
