package cc.szakacs.aurion.wear

import android.content.Context
import cc.szakacs.aurion.data.Store
import cc.szakacs.aurion.reminders.Reminders
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.json.JSONArray
import org.json.JSONObject

/** Schickt die offenen Erinnerungen an die Uhr (Wear OS Data Layer) */
object WearSync {
    const val PATH_REMINDERS = "/aurion/reminders"
    const val PATH_ACK = "/aurion/ack"
    const val PATH_SYNC = "/aurion/sync"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Einmal beim App-Start: bei jeder Änderung der Erinnerungen automatisch übertragen */
    @OptIn(FlowPreview::class)
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        Store.get(app).reminders.debounce(500).onEach { push(app) }.launchIn(scope)
    }

    fun push(ctx: Context) {
        runCatching {
            val open = Store.get(ctx).reminders.value.filter { !it.acknowledged }.sortedBy { it.triggerAt }
            val arr = JSONArray()
            open.take(30).forEach { r ->
                arr.put(
                    JSONObject().put("id", r.id).put("text", r.text).put("at", r.triggerAt)
                        .put("when", Reminders.formatWhen(ctx, r.triggerAt)).put("fired", r.fired)
                )
            }
            val req = PutDataMapRequest.create(PATH_REMINDERS).apply {
                dataMap.putString("json", arr.toString())
                dataMap.putLong("ts", System.currentTimeMillis())   // erzwingt Übertragung
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(ctx).putDataItem(req)
        }
    }
}

/** Empfängt Befehle von der Uhr: Erinnerung erledigt, neu synchronisieren */
class PhoneWearService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            WearSync.PATH_ACK -> {
                val id = String(event.data, Charsets.UTF_8)
                Reminders.acknowledge(this, id)
                WearSync.push(this)
            }
            WearSync.PATH_SYNC -> {
                WatchInstaller.setWatchVersion(this, String(event.data, Charsets.UTF_8))
                WearSync.push(this)
            }
        }
    }
}
