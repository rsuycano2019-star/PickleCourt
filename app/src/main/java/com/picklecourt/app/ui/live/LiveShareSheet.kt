package com.picklecourt.app.ui.live

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.picklecourt.app.live.LanAddress
import com.picklecourt.app.live.LiveServer
import com.picklecourt.app.ui.components.Pill
import com.picklecourt.app.ui.components.rememberPickleApp
import com.picklecourt.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun qrBitmap(text: String, size: Int = 640): Bitmap? = try {
    val hints = mapOf(EncodeHintType.MARGIN to 1)
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        val row = y * size
        for (x in 0 until size) {
            pixels[row + x] = if (matrix[x, y]) 0xFF111418.toInt() else 0xFFFFFFFF.toInt()
        }
    }
    Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
} catch (_: Exception) {
    null
}

/** Bottom sheet to turn the local-network live scoreboard on/off and show its QR code. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveShareSheet(onDismiss: () -> Unit) {
    val app = rememberPickleApp()
    val server = app.liveServer
    val running by server.running.collectAsStateWithLifecycle()
    val port by server.port.collectAsStateWithLifecycle()
    val pin by server.pin.collectAsStateWithLifecycle()
    var forScorers by remember { mutableStateOf(false) }

    var addresses by remember { mutableStateOf(LiveServer.lanAddresses()) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    val current: LanAddress? = addresses.getOrNull(selected) ?: addresses.firstOrNull()
    val base = if (running && current != null) "http://${current.ip}:$port" else null
    val url = base?.let { if (forScorers) "$it/score" else it }
    val qr = remember(url) { url?.let { qrBitmap(it) } }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceElevated) {
        Column(
            Modifier
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Wifi, null, tint = Volt)
                Spacer(Modifier.width(10.dp))
                Text("Live scoreboard", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (running) Pill("LIVE", Emerald, filled = true)
            }
            Text(
                "People on the same Wi-Fi, or connected to this phone's hotspot, can watch courts and the queue live in their browser, and court scorers can score from their own phones. No app or internet needed.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )

            Surface(
                shape = MaterialTheme.shapes.large,
                color = Slate,
                border = BorderStroke(1.dp, if (running) Emerald else OutlineSoft),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Share on this network", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (running) "On · this phone is the host" else "Off",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (running) Emerald else TextMuted
                        )
                    }
                    Switch(
                        checked = running,
                        onCheckedChange = { on ->
                            error = null
                            scope.launch {
                                if (on) {
                                    val ok = withContext(Dispatchers.IO) { server.start() }
                                    addresses = withContext(Dispatchers.IO) { LiveServer.lanAddresses() }
                                    if (!ok) error = "Couldn't start sharing. Try again."
                                } else {
                                    withContext(Dispatchers.IO) { server.stop() }
                                }
                            }
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = Volt, checkedThumbColor = Charcoal)
                    )
                }
            }

            error?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodyMedium) }

            if (running) {
                if (addresses.isEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = Amber.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, Amber.copy(alpha = 0.5f))
                    ) {
                        Text(
                            "This phone isn't on a Wi-Fi network and its hotspot is off. Connect to Wi-Fi or turn on Hotspot, then tap Refresh.",
                            color = Amber,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .background(Slate)
                            .padding(4.dp)
                    ) {
                        listOf(false to "Viewers", true to "Scorers").forEach { (value, label) ->
                            val sel = value == forScorers
                            Surface(
                                onClick = { forScorers = value },
                                shape = MaterialTheme.shapes.small,
                                color = if (sel) Volt else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(label, style = MaterialTheme.typography.labelLarge, color = if (sel) Charcoal else TextSecondary)
                                }
                            }
                        }
                    }
                    Text(
                        if (forScorers)
                            "Court scorers scan this, enter the PIN, pick their court and score on their own phone. Every point goes through this phone, so all screens stay in sync."
                        else
                            "Players and spectators scan this to watch courts and the queue. View only, no scoring.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    if (addresses.size > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            addresses.forEachIndexed { i, a ->
                                FilterChip(
                                    selected = i == selected,
                                    onClick = { selected = i },
                                    label = { Text(a.label) }
                                )
                            }
                        }
                    }
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (qr != null) {
                            Box(
                                Modifier
                                    .size(250.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color.White)
                                    .padding(10.dp)
                            ) {
                                Image(
                                    bitmap = qr.asImageBitmap(),
                                    contentDescription = "QR code for the live scoreboard",
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Text("Scan with the camera, or open in a browser:", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        Text(
                            url ?: "",
                            color = Volt,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            "via ${current?.label ?: ""}",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (forScorers) {
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = Slate,
                                border = BorderStroke(2.dp, Amber),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("SCORER PIN", style = MaterialTheme.typography.labelMedium, color = Amber)
                                        Text(
                                            pin,
                                            fontSize = 40.sp,
                                            fontWeight = FontWeight.Black,
                                            letterSpacing = 8.sp,
                                            color = TextPrimary
                                        )
                                    }
                                    OutlinedButton(onClick = { server.regeneratePin() }, shape = MaterialTheme.shapes.medium) {
                                        Text("New PIN")
                                    }
                                }
                            }
                            Text(
                                "A new PIN logs out all scorers. Only share it with people who should score.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = { addresses = LiveServer.lanAddresses(); selected = 0 },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Filled.Refresh, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Refresh network")
                }
                Text(
                    "Keep PickleCourt open on this phone while sharing. If the phone locks or the app is closed for a long time, viewers will see \"Offline\" until you open it again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }
    }
}
