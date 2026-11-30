package cc.szakacs.aurion.llm

import android.content.Context
import cc.szakacs.aurion.data.Settings
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.genai.llminference.GraphOptions
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig

data class Turn(val user: Boolean, val text: String)

/**
 * On-Device-LLM über MediaPipe LLM Inference (.task-Modelle, z. B. Qwen2.5 / Gemma 3).
 * Läuft vollständig lokal – keine Daten verlassen das Gerät.
 */
class LlmEngine private constructor(private val ctx: Context) {

    private var llm: LlmInference? = null
    private var loadedPath: String? = null
    private val mutex = Mutex()

    @Volatile private var stopFlag = false
    @Volatile private var activeSession: LlmInferenceSession? = null

    // LiteRT-LM (.litertlm, z. B. Gemma 4) – Googles neue, schnellere Laufzeit
    private var lm: Engine? = null
    private var lmPath: String? = null
    @Volatile private var activeConversation: com.google.ai.edge.litertlm.Conversation? = null
    /** Welche Hardware gerade rechnet (für die Einstellungen) */
    @Volatile var backendLabel: String? = null
        private set

    /** Laufende Antwort abbrechen (Stopp-Knopf). Der bisher geschriebene Text bleibt erhalten. */
    fun stopGeneration() {
        stopFlag = true
        activeConversation?.let { c -> runCatching { c.cancelProcess() } }
        activeSession?.let { s ->
            // Je nach MediaPipe-Version vorhanden – daher per Reflexion
            runCatching { s.javaClass.getMethod("cancelGenerateResponseAsync").invoke(s) }
        }
    }

    val modelPath: String? get() = Settings.get(ctx).modelPath?.takeIf { File(it).exists() }
    val isAvailable: Boolean get() = modelPath != null

    /** Gemma 3n und Gemma 4 können Bilder direkt verstehen */
    val supportsVision: Boolean
        get() = modelPath?.let { File(it).name.lowercase().let { n ->
            n.contains("gemma-3n") || n.contains("gemma3n") || n.contains("gemma-4") || n.contains("gemma4")
        } } == true

    private fun isLiteRtLm(path: String) = path.endsWith(".litertlm", ignoreCase = true)

    /** LiteRT-LM laden: zuerst Grafikchip (schnell), sonst Prozessor */
    private fun ensureLm(): Engine {
        val path = modelPath ?: throw IllegalStateException("Kein Sprachmodell installiert")
        lm?.let { if (lmPath == path) return it }
        release()
        val vision = supportsVision
        var last: Throwable? = null
        for (gpu in listOf(true, false)) {
            try {
                val cfg = EngineConfig(
                    modelPath = path,
                    backend = if (gpu) Backend.GPU() else Backend.CPU(),
                    visionBackend = if (vision) (if (gpu) Backend.GPU() else Backend.CPU()) else null,
                    maxNumTokens = 4096,
                    cacheDir = ctx.cacheDir.absolutePath,
                )
                val e = Engine(cfg)
                e.initialize()
                lm = e; lmPath = path
                backendLabel = if (gpu) "Grafikchip (GPU)" else "Prozessor (CPU)"
                return e
            } catch (t: Throwable) {
                last = t
            }
        }
        throw IllegalStateException("Modell konnte nicht geladen werden: ${last?.message}")
    }

    private fun maxTokensFor(path: String): Int =
        Regex("ekv(\\d+)").find(File(path).name.lowercase())?.groupValues?.get(1)?.toIntOrNull()?.coerceAtMost(4096) ?: 2048

    private fun ensureLoaded(): LlmInference {
        val path = modelPath ?: throw IllegalStateException("Kein Sprachmodell installiert")
        llm?.let { if (loadedPath == path) return it }
        llm?.close()
        val builder = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(path)
            .setMaxTokens(maxTokensFor(path))
            .setMaxTopK(64)
        if (supportsVision) builder.setMaxNumImages(1)
        return LlmInference.createFromOptions(ctx, builder.build()).also {
            llm = it
            loadedPath = path
        }
    }

    /** Vorab laden, damit die erste Antwort schneller kommt */
    suspend fun warmUp() = withContext(Dispatchers.IO) {
        mutex.withLock { runCatching { if (modelPath?.let { isLiteRtLm(it) } == true) ensureLm() else ensureLoaded() } }
    }

    /**
     * Erzeugt eine Antwort. [history] enthält den bisherigen Verlauf (ohne aktuelle Nachricht).
     * [image] wird nur bei Vision-Modellen (Gemma 3n) verwendet. [onPartial] liefert den Text live mit.
     */
    suspend fun chat(
        system: String,
        history: List<Turn>,
        user: String,
        temperature: Float = 0.6f,
        image: Bitmap? = null,
        onPartial: ((String) -> Unit)? = null,
    ): String = withContext(Dispatchers.IO + NonCancellable) {
        // NonCancellable: eine laufende Generierung wird immer sauber zu Ende geführt,
        // auch wenn das Overlay geschlossen wird – sonst blockiert MediaPipe die nächste Anfrage.
        mutex.withLock {
            var attempt = 0
            while (true) {
                try {
                    return@withLock if (modelPath?.let { isLiteRtLm(it) } == true)
                        generateLm(system, history, user, temperature, image, onPartial)
                    else generate(system, history, user, temperature, image, onPartial)
                } catch (e: Exception) {
                    val busy = e.message?.contains("still processing", ignoreCase = true) == true ||
                        e.message?.contains("done=true", ignoreCase = true) == true
                    if (!busy || attempt >= 12) throw e
                    attempt++
                    // Kurz warten; hängt es weiter, Modell neu laden
                    if (attempt == 6) release()
                    delay(350L * attempt.coerceAtMost(4))
                }
            }
            @Suppress("UNREACHABLE_CODE")
            ""
        }
    }

    private fun generate(
        system: String,
        history: List<Turn>,
        user: String,
        temperature: Float,
        image: Bitmap?,
        onPartial: ((String) -> Unit)?,
    ): String {
        val engine = ensureLoaded()
        val prompt = buildPrompt(system, history, user)
        val useImage = image != null && supportsVision
        val ob = LlmInferenceSession.LlmInferenceSessionOptions.builder()
            .setTopK(40)
            .setTemperature(temperature)
        if (useImage) ob.setGraphOptions(GraphOptions.builder().setEnableVisionModality(true).build())
        val session = LlmInferenceSession.createFromOptions(engine, ob.build())
        var closeHere = true
        stopFlag = false
        activeSession = session
        try {
            session.addQueryChunk(prompt)
            if (useImage) session.addImage(BitmapImageBuilder(scaled(image!!)).build())
            return if (onPartial == null) {
                clean(session.generateResponse())
            } else {
                val sb = StringBuilder()
                val future = session.generateResponseAsync { partial, _ ->
                    if (stopFlag) return@generateResponseAsync
                    if (partial != null) synchronized(sb) { sb.append(partial) }
                    runCatching { onPartial(clean(synchronized(sb) { sb.toString() })) }
                }
                // Warten, bis MediaPipe fertig ist – oder der Nutzer auf Stopp drückt
                while (!future.isDone && !stopFlag) Thread.sleep(25)
                if (stopFlag && !future.isDone) {
                    val t0 = System.currentTimeMillis()
                    while (!future.isDone && System.currentTimeMillis() - t0 < 1500) Thread.sleep(25)
                    if (!future.isDone) {
                        // Abbrechen wird nicht unterstützt: im Hintergrund auslaufen lassen, dann schließen
                        closeHere = false
                        Thread {
                            runCatching { future.get() }
                            runCatching { session.close() }
                        }.start()
                    }
                }
                val result = if (future.isDone) runCatching { future.get() }.getOrNull() else null
                val text = clean(synchronized(sb) { sb.toString() }.ifBlank { if (stopFlag) "" else result.orEmpty() })
                if (stopFlag) text.ifBlank { "⏹ Abgebrochen." } else text
            }
        } finally {
            activeSession = null
            if (closeHere) runCatching { session.close() }
        }
    }

    /** Antwort mit LiteRT-LM: echtes Chat-Format mit Systemanweisung und Verlauf */
    private fun generateLm(
        system: String,
        history: List<Turn>,
        user: String,
        temperature: Float,
        image: Bitmap?,
        onPartial: ((String) -> Unit)?,
    ): String {
        val engine = ensureLm()
        var budget = 6000
        val trimmed = ArrayList<Turn>()
        for (t in history.asReversed()) {
            budget -= t.text.length
            if (budget < 0) break
            trimmed.add(0, t)
        }
        // Verlauf muss mit dem Nutzer beginnen und sich abwechseln
        val msgs = ArrayList<Message>()
        var expectUser = true
        for (t in trimmed) {
            if (t.user != expectUser) continue
            msgs += if (t.user) Message.user(t.text) else Message.model(t.text)
            expectUser = !expectUser
        }
        if (!expectUser) msgs.removeAt(msgs.size - 1)

        val conv = engine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(system.trim()),
                initialMessages = msgs,
                samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = temperature.toDouble()),
            )
        )
        stopFlag = false
        activeConversation = conv
        try {
            val parts = ArrayList<Content>()
            if (image != null && supportsVision) {
                val bos = java.io.ByteArrayOutputStream()
                scaled(image).compress(Bitmap.CompressFormat.JPEG, 90, bos)
                parts += Content.ImageBytes(bos.toByteArray())
            }
            parts += Content.Text(user)
            val sb = StringBuilder()
            val done = CountDownLatch(1)
            var error: Throwable? = null
            conv.sendMessageAsync(Contents.of(parts), object : MessageCallback {
                override fun onMessage(message: Message) {
                    if (stopFlag) return
                    val chunk = message.toString()
                    if (chunk.isEmpty()) return
                    synchronized(sb) { sb.append(chunk) }
                    onPartial?.let { cb -> runCatching { cb(clean(synchronized(sb) { sb.toString() })) } }
                }
                override fun onDone() { done.countDown() }
                override fun onError(throwable: Throwable) { error = throwable; done.countDown() }
            })
            // Warten bis fertig (max. 3 Minuten), Stopp bricht sofort ab
            val t0 = System.currentTimeMillis()
            while (!done.await(50, TimeUnit.MILLISECONDS)) {
                if (stopFlag) { runCatching { conv.cancelProcess() }; done.await(2, TimeUnit.SECONDS); break }
                if (System.currentTimeMillis() - t0 > 180_000) { runCatching { conv.cancelProcess() }; break }
            }
            val text = clean(synchronized(sb) { sb.toString() })
            if (stopFlag) return text.ifBlank { "⏹ Abgebrochen." }
            if (text.isBlank() && error != null) throw IllegalStateException(error?.message ?: "Fehler im Sprachmodell")
            return text
        } finally {
            activeConversation = null
            runCatching { conv.close() }
        }
    }

    private fun scaled(b: Bitmap): Bitmap {
        val max = 768
        val f = max.toFloat() / maxOf(b.width, b.height)
        return if (f >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * f).toInt(), (b.height * f).toInt(), true)
    }

    /**
     * Die .task-Bundles bringen ihr eigenes Chat-Template (Prefix/Suffix) mit,
     * daher wird hier nur reiner Text übergeben.
     */
    private fun buildPrompt(system: String, history: List<Turn>, user: String): String {
        var budget = 3000
        val trimmed = ArrayList<Turn>()
        for (t in history.asReversed()) {
            budget -= t.text.length
            if (budget < 0) break
            trimmed.add(0, t)
        }
        val sb = StringBuilder()
        sb.append(system.trim()).append("\n\n")
        if (trimmed.isNotEmpty()) {
            sb.append("Bisheriges Gespräch / Conversation so far:\n")
            trimmed.forEach { sb.append(if (it.user) "User: " else "Aurion: ").append(it.text).append('\n') }
            sb.append('\n')
        }
        sb.append("User: ").append(user).append("\nAurion:")
        return sb.toString()
    }

    private fun clean(s: String): String = s
        .replace(Regex("<think>[\\s\\S]*?</think>"), "")
        .replace(Regex("<\\|channel\\|?>?thought[\\s\\S]*?<channel\\|>"), "")
        .replace("<|im_end|>", "").replace("<end_of_turn>", "").replace("<|endoftext|>", "")
        // Manche Modelle schreiben Zeilenumbrüche als Text "\\n"
        .replace("\\r\\n", "\n").replace("\\n", "\n").replace("\\t", "  ")
        .trim()
        .removePrefix("Aurion:").trim()
        .substringBefore("\nUser:")
        .trim()

    fun release() {
        llm?.close()
        llm = null
        loadedPath = null
        runCatching { lm?.close() }
        lm = null
        lmPath = null
        backendLabel = null
    }

    companion object {
        const val MAX_TOKENS = 2048
        @Volatile private var instance: LlmEngine? = null
        fun get(ctx: Context): LlmEngine = instance ?: synchronized(this) {
            instance ?: LlmEngine(ctx.applicationContext).also { instance = it }
        }
    }
}
