package cc.szakacs.aurion.speech

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import cc.szakacs.aurion.data.LangMode
import cc.szakacs.aurion.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Aurion als Sprach-Tastatur: In Gboard (oder jeder anderen Tastatur) auf Aurion umschalten,
 * sprechen – Whisper transkribiert lokal, Füllwörter werden entfernt, der Text eingefügt
 * und es geht zurück zur vorherigen Tastatur.
 */
class AurionVoiceIme : InputMethodService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())
    private var recorder: PcmRecorder? = null
    private var job: Job? = null
    private lateinit var orb: OrbView
    private lateinit var status: TextView
    private lateinit var doneBtn: TextView
    private var spokeAt = 0L
    private var startedAt = 0L
    private var heardVoice = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreateInputView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.rgb(0x0B, 0x10, 0x20))
            setPadding(dp(16), dp(12), dp(16), dp(14))
        }
        status = TextView(this).apply {
            setTextColor(Color.rgb(0xC9, 0xD3, 0xEA)); textSize = 15f; gravity = Gravity.CENTER
            maxLines = 3
        }
        orb = OrbView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96)).apply { topMargin = dp(6); bottomMargin = dp(8) }
            setOnClickListener { if (recorder != null) finishRecording() else startRecording() }
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun button(label: String, accent: Boolean, onClick: () -> Unit) = TextView(this).apply {
            text = label; textSize = 15f; gravity = Gravity.CENTER
            setTextColor(if (accent) Color.rgb(0x0B, 0x10, 0x20) else Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(if (accent) Color.rgb(0x33, 0xD6, 0xF5) else Color.argb(0x33, 0x2F, 0x7B, 0xFF))
            }
            setPadding(dp(18), dp(10), dp(18), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6); marginEnd = dp(6) }
            setOnClickListener { onClick() }
        }
        row.addView(button("⌨", false) { cancelRecording(); back() })
        val langBtn = button(Settings.get(this).imeLang.uppercase(), false) {}
        langBtn.setOnClickListener {
            val s = Settings.get(this)
            s.imeLang = if (s.imeLang == "de") "en" else "de"
            langBtn.text = s.imeLang.uppercase()
            status.text = if (s.imeLang == "de") "Sprache: Deutsch" else "Language: English"
        }
        row.addView(langBtn)
        row.addView(button("⌫", false) { currentInputConnection?.deleteSurroundingText(1, 0) })
        doneBtn = button("Fertig", true) { finishRecording() }
        row.addView(doneBtn)
        row.addView(button("↵", false) { sendEnter() })
        root.addView(status)
        root.addView(orb)
        root.addView(row)
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (!restarting) startRecording()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        cancelRecording()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        cancelRecording()
        scope.cancel()
        super.onDestroy()
    }

    private fun startRecording() {
        if (recorder != null || job?.isActive == true) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.text = "Bitte in der Aurion-App das Mikrofon erlauben."
            return
        }
        if (Packs.firstInstalledWhisper(this) == null) {
            status.text = "Bitte in Aurion unter Einstellungen › Spracherkennung ein Whisper-Modell laden."
            return
        }
        status.text = "Ich höre zu …"
        doneBtn.text = "Fertig"
        heardVoice = false
        startedAt = SystemClock.uptimeMillis()
        spokeAt = startedAt
        orb.listening = true
        recorder = PcmRecorder().also { r ->
            r.start { level ->
                main.post {
                    orb.level = level
                    val now = SystemClock.uptimeMillis()
                    if (level > 0.12f) { spokeAt = now; heardVoice = true }
                    // Nach dem Sprechen 2 s Stille -> automatisch fertig; ohne Sprache nach 12 s
                    if (recorder != null && ((heardVoice && now - spokeAt > 2000) || (!heardVoice && now - startedAt > 12_000))) finishRecording()
                }
            }
        }
    }

    private fun cancelRecording() {
        runCatching { recorder?.stop() }
        recorder = null
        job?.cancel()
        if (::orb.isInitialized) { orb.listening = false; orb.level = 0f }
    }

    private fun finishRecording() {
        val r = recorder ?: return
        recorder = null
        val samples = r.stop()
        orb.listening = false; orb.level = 0f
        if (!heardVoice || samples.size < WhisperEngine.SR / 2) {
            status.text = "Nichts gehört – tippe auf den Kreis, um es nochmal zu versuchen."
            return
        }
        val pack = Packs.firstInstalledWhisper(this) ?: return
        orb.thinking = true
        status.text = "Schreibe …"
        val s = Settings.get(this)
        // Feste Sprache wie beim Diktat in der App – automatische Erkennung rät bei kurzen Sätzen oft falsch
        val lang = s.imeLang
        job = scope.launch {
            val text = runCatching {
                WhisperEngine.transcribe(this@AurionVoiceIme, pack.id, samples, lang) { p, _ -> main.post { status.text = "Schreibe … ${(p * 100).toInt()} %" } }
            }.getOrElse { e -> status.text = "Fehler: ${e.message}"; orb.thinking = false; return@launch }
            orb.thinking = false
            val clean = Vocabulary.apply(this@AurionVoiceIme, if (s.dictCleanup) FillerCleaner.clean(text) else text).trim()
            if (clean.isEmpty()) { status.text = "Nichts verstanden – nochmal versuchen?"; return@launch }
            insert(clean)
            status.text = "✓ " + clean.take(80)
            if (s.imeAutoReturn) main.postDelayed({ back() }, 350)
            else doneBtn.text = "Weiter"
        }
    }

    /** Text einfügen – mit Leerzeichen, falls direkt davor ein Wort steht */
    private fun insert(text: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        var t = text
        if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in "([\"„") t = " $t"
        ic.commitText(t, 1)
    }

    private fun sendEnter() {
        val ic = currentInputConnection ?: return
        val action = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED &&
            (currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_FLAG_NO_ENTER_ACTION) ?: 0) == 0
        ) ic.performEditorAction(action) else ic.commitText("\n", 1)
    }

    /** Zurück zu Gboard bzw. der vorherigen Tastatur */
    private fun back() {
        if (!switchToPreviousInputMethod()) runCatching { switchToNextInputMethod(false) }
    }

    /** Pulsierender Aurion-Kreis */
    private class OrbView(ctx: Context) : View(ctx) {
        var level = 0f
            set(v) { field = v; invalidate() }
        var listening = false
            set(v) { field = v; invalidate() }
        var thinking = false
            set(v) { field = v; invalidate() }
        private var phase = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2400; repeatCount = ValueAnimator.INFINITE
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
        }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
        override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f; val cy = height / 2f
            val base = minOf(width, height) / 2f
            val pulse = when {
                thinking -> 0.82f + 0.06f * kotlin.math.sin(phase * 2 * Math.PI.toFloat() * 2)
                listening -> 0.74f + 0.22f * level.coerceIn(0f, 1f) + 0.03f * kotlin.math.sin(phase * 2 * Math.PI.toFloat())
                else -> 0.72f
            }
            val r = base * pulse
            // Glühen
            paint.shader = RadialGradient(cx, cy, base, intArrayOf(Color.argb(if (listening) 120 else 50, 0x33, 0xD6, 0xF5), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, base, paint)
            // Kern
            paint.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.3f, r * 1.3f,
                intArrayOf(Color.rgb(0xB8, 0xF2, 0xFF), Color.rgb(0x2F, 0x7B, 0xFF), Color.rgb(0x3A, 0x1F, 0x9E)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, r, paint)
            paint.shader = null
            // Mikrofon-Symbol, solange nicht zugehört wird
            if (!listening && !thinking) {
                paint.color = Color.WHITE
                paint.textAlign = Paint.Align.CENTER
                paint.textSize = r * 0.8f
                canvas.drawText("🎙", cx, cy - (paint.descent() + paint.ascent()) / 2, paint)
            }
        }
    }
}
