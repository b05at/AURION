package cc.szakacs.aurion.wear

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService

/** Complication: Aurion-Avatar, Anzahl offener Erinnerungen und die nächste Erinnerung */
class AvatarComplicationService : SuspendingComplicationDataSourceService() {

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        build(type, 2, WearReminder("p", "Wäsche aufhängen", 0, "heute um 18:00", false))

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val list = WearData.load(this)
        return build(request.complicationType, list.size, list.firstOrNull())
    }

    private fun text(s: String) = PlainComplicationText.Builder(s).build()

    private fun build(type: ComplicationType, count: Int, next: WearReminder?): ComplicationData? {
        val tap = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val mono = MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_stat_aurion)).build()
        val photo = SmallImage.Builder(Icon.createWithBitmap(WearData.avatarWithBadge(this, count)), SmallImageType.PHOTO).build()
        val desc = text(if (count == 0) "Aurion: keine offenen Erinnerungen" else "Aurion: $count offene Erinnerungen")
        return when (type) {
            ComplicationType.SHORT_TEXT ->
                ShortTextComplicationData.Builder(text(if (count == 0) "✓" else count.toString()), desc)
                    .setTitle(text("Aurion"))
                    .setMonochromaticImage(mono)
                    .setSmallImage(photo)
                    .setTapAction(tap)
                    .build()
            ComplicationType.LONG_TEXT ->
                LongTextComplicationData.Builder(
                    text(next?.let { "${it.text} · ${it.whenText}" } ?: "Keine offenen Erinnerungen"), desc
                )
                    .setTitle(text(if (count == 0) "Aurion" else "Aurion · $count offen"))
                    .setSmallImage(photo)
                    .setMonochromaticImage(mono)
                    .setTapAction(tap)
                    .build()
            ComplicationType.SMALL_IMAGE ->
                SmallImageComplicationData.Builder(photo, desc).setTapAction(tap).build()
            ComplicationType.MONOCHROMATIC_IMAGE ->
                MonochromaticImageComplicationData.Builder(mono, desc).setTapAction(tap).build()
            else -> null
        }
    }
}
