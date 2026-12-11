package cc.szakacs.aurion.wear

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await
import org.json.JSONArray

data class WearReminder(val id: String, val text: String, val at: Long, val whenText: String, val fired: Boolean)

/** Lokale Kopie der Erinnerungen vom Handy */
object WearData {
    const val PATH_REMINDERS = "/aurion/reminders"
    const val PATH_ACK = "/aurion/ack"
    const val PATH_SYNC = "/aurion/sync"

    private val _reminders = MutableStateFlow<List<WearReminder>>(emptyList())
    val reminders: StateFlow<List<WearReminder>> = _reminders
    private var loaded = false

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aurion_wear", Context.MODE_PRIVATE)

    fun load(ctx: Context): List<WearReminder> {
        if (!loaded) {
            _reminders.value = parse(prefs(ctx).getString("json", "[]") ?: "[]")
            loaded = true
        }
        return _reminders.value
    }

    fun lastSync(ctx: Context): Long = prefs(ctx).getLong("ts", 0)

    fun save(ctx: Context, json: String) {
        prefs(ctx).edit().putString("json", json).putLong("ts", System.currentTimeMillis()).apply()
        _reminders.value = parse(json)
        loaded = true
        refreshComplications(ctx)
    }

    private fun parse(json: String): List<WearReminder> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            WearReminder(o.getString("id"), o.getString("text"), o.optLong("at"), o.optString("when"), o.optBoolean("fired"))
        }
    }.getOrDefault(emptyList())

    fun refreshComplications(ctx: Context) {
        runCatching {
            ComplicationDataSourceUpdateRequester.create(ctx, ComponentName(ctx, AvatarComplicationService::class.java))
                .requestUpdateAll()
        }
    }

    /** Erinnerung erledigt: sofort lokal entfernen, Handy quittiert sie */
    suspend fun acknowledge(ctx: Context, id: String): Boolean {
        _reminders.value = _reminders.value.filterNot { it.id == id }
        refreshComplications(ctx)
        return send(ctx, PATH_ACK, id.toByteArray())
    }

    /** Handy um aktuelle Daten bitten */
    suspend fun requestSync(ctx: Context): Boolean = send(ctx, PATH_SYNC, BuildConfig.VERSION_NAME.toByteArray())

    private suspend fun send(ctx: Context, path: String, data: ByteArray): Boolean = runCatching {
        val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
        if (nodes.isEmpty()) return false
        nodes.forEach { n -> Wearable.getMessageClient(ctx).sendMessage(n.id, path, data).await() }
        true
    }.getOrDefault(false)

    // ---------- Avatar ----------

    private var avatarCache: Bitmap? = null

    fun avatar(ctx: Context): Bitmap = avatarCache ?: run {
        val src = BitmapFactory.decodeResource(ctx.resources, R.drawable.aurion_emblem)
        val size = 192
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val clip = Path().apply { addOval(RectF(0f, 0f, size.toFloat(), size.toFloat()), Path.Direction.CW) }
        c.clipPath(clip)
        c.drawBitmap(Bitmap.createScaledBitmap(src, size, size, true), 0f, 0f, null)
        out.also { avatarCache = it }
    }

    /** Avatar mit Zähler-Plakette (türkis, kein Rot) */
    fun avatarWithBadge(ctx: Context, count: Int): Bitmap {
        val base = avatar(ctx)
        if (count <= 0) return base
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        val s = out.width.toFloat()
        val r = s * 0.2f
        val cx = s - r - 2
        val cy = r + 2
        c.drawCircle(cx, cy, r + 4, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK })
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0x33, 0xD6, 0xF5) })
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0x05, 0x07, 0x0D); textAlign = Paint.Align.CENTER
            textSize = r * (if (count > 9) 1.0f else 1.3f); typeface = Typeface.DEFAULT_BOLD
        }
        c.drawText(if (count > 99) "99" else count.toString(), cx, cy - (tp.descent() + tp.ascent()) / 2, tp)
        return out
    }
}

/** Empfängt die Erinnerungen vom Handy */
class PhoneSyncService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        events.forEach { e ->
            if (e.dataItem.uri.path == WearData.PATH_REMINDERS) {
                val json = DataMapItem.fromDataItem(e.dataItem).dataMap.getString("json") ?: "[]"
                WearData.save(this, json)
            }
        }
    }
}
