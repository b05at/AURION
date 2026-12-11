package cc.szakacs.aurion.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import kotlinx.coroutines.launch

private val Cyan = Color(0xFF33D6F5)
private val Violet = Color(0xFF7A5CFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Versehentlich aufs Handy installiert? Dann zur Handy-App leiten statt die Uhren-Oberfläche zu zeigen
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_WATCH)) {
            setContent { MaterialTheme { WrongDeviceScreen() } }
            return
        }
        WearData.load(this)
        setContent { MaterialTheme { ReminderScreen() } }
    }
}

@Composable
private fun ReminderScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val list by WearData.reminders.collectAsState()
    var status by remember { mutableStateOf<String?>(null) }
    var pendingDone by remember { mutableStateOf<String?>(null) }
    val state = rememberScalingLazyListState()

    // Beim Öffnen frische Daten vom Handy holen
    LaunchedEffect(Unit) {
        if (!WearData.requestSync(ctx)) status = "Handy nicht verbunden"
    }

    Scaffold(timeText = { TimeText() }, positionIndicator = { PositionIndicator(state) }) {
        ScalingLazyColumn(state = state, modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Image(
                        WearData.avatarWithBadge(ctx, list.size).asImageBitmap(), "Aurion",
                        modifier = Modifier.size(56.dp).clip(CircleShape)
                    )
                    Text(
                        when (list.size) {
                            0 -> "Alles erledigt"
                            1 -> "1 offene Erinnerung"
                            else -> "${list.size} offene Erinnerungen"
                        },
                        color = Cyan, fontSize = 13.sp, textAlign = TextAlign.Center
                    )
                    status?.let { Text(it, color = Color.Gray, fontSize = 11.sp, textAlign = TextAlign.Center) }
                }
            }
            items(list, key = { it.id }) { r ->
                val confirming = pendingDone == r.id
                Chip(
                    onClick = {
                        if (!confirming) pendingDone = r.id
                        else scope.launch {
                            pendingDone = null
                            if (!WearData.acknowledge(ctx, r.id)) status = "Handy nicht erreichbar"
                        }
                    },
                    label = {
                        Text(if (confirming) "Als erledigt markieren?" else r.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    secondaryLabel = { Text(if (confirming) "Nochmal tippen" else r.whenText, maxLines = 1) },
                    icon = { Text(if (confirming) "✓" else if (r.fired) "🔔" else "⏰", fontSize = 16.sp) },
                    colors = ChipDefaults.chipColors(backgroundColor = if (confirming) Cyan.copy(alpha = 0.35f) else Violet.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                )
            }
            item {
                CompactChip(
                    onClick = {
                        scope.launch { status = if (WearData.requestSync(ctx)) "Aktualisiert" else "Handy nicht verbunden" }
                    },
                    label = { Text("Aktualisieren") },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }
        }
    }
}


@Composable
private fun WrongDeviceScreen() {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Das ist die Uhren-App", color = Cyan, fontSize = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 120.dp))
        Text(
            "Auf dem Handy brauchst du „Aurion-….apk“ (ohne „Wear“). Lade sie herunter und installiere sie – deine Daten bleiben erhalten.",
            color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center
        )
        Chip(
            onClick = {
                runCatching {
                    ctx.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/b05at/AURION/releases/latest"))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            },
            label = { Text("Handy-App herunterladen") },
            colors = ChipDefaults.chipColors(backgroundColor = Violet),
        )
    }
}
