package cc.szakacs.aurion

import android.app.Application
import cc.szakacs.aurion.reminders.Reminders

class AurionApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Reminders.createChannels(this)
        // Falls die App aktualisiert/neu gestartet wurde: offene Erinnerungen sicherstellen
        Reminders.restoreAll(this)
        // Laufende Timer nach Neustart/Update wiederherstellen
        cc.szakacs.aurion.timers.Timers.restore(this)
        // Offene Erinnerungen an die Uhr übertragen (Wear OS)
        cc.szakacs.aurion.wear.WearSync.start(this)
    }
}
