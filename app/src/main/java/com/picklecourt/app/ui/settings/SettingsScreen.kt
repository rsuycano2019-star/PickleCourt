package com.picklecourt.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.picklecourt.app.data.repository.BackupData
import com.picklecourt.app.engine.RotationMode
import com.picklecourt.app.ui.components.*
import com.picklecourt.app.ui.live.LiveShareSheet
import com.picklecourt.app.ui.theme.*
import com.picklecourt.app.util.HistoryExport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onOpenFeatures: () -> Unit = {}) {
    val app = rememberPickleApp()
    val vm: SettingsViewModel = viewModel {
        SettingsViewModel(app.repository, app.haptics, app.backup, app)
    }
    val s by vm.settings.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val pendingImport by vm.pendingImport.collectAsStateWithLifecycle()
    var showLive by remember { mutableStateOf(false) }
    val sharing by app.liveServer.running.collectAsStateWithLifecycle()

    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.readBackup(uri)
    }

    var confirmHistory by remember { mutableStateOf(false) }
    var confirmQueue by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val appVersion = remember(context) {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        } catch (_: Exception) {
            "?"
        }
    }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.events.collect { e ->
            val uri = e.uri
            val result = snackbar.showSnackbar(
                message = e.message,
                actionLabel = if (uri != null) "Share" else null,
                withDismissAction = uri == null,
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed && uri != null) {
                HistoryExport.share(context, uri, e.mime)
            }
        }
    }

    Scaffold(
        containerColor = Charcoal,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Charcoal),
                title = { Text("Settings", style = MaterialTheme.typography.headlineMedium) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionLabel("Scoring")
            SettingsCard {
                Text("Target score", style = MaterialTheme.typography.titleMedium)
                Text("Applies to new matches", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(11, 15, 21).forEach { t ->
                        val selected = s.targetScore == t
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(64.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .background(if (selected) Volt else SurfaceHigh)
                                .clickable { vm.setTarget(t) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "$t",
                                style = MaterialTheme.typography.headlineMedium,
                                color = if (selected) Charcoal else TextPrimary
                            )
                        }
                    }
                }
            }
            SettingSwitch(
                icon = Icons.Filled.Star,
                title = "Win by 2",
                subtitle = "A game must be won by at least 2 points",
                checked = s.winByTwo,
                onChange = { vm.setWinByTwo(it) }
            )
            SettingSwitch(
                icon = Icons.Filled.SwapVert,
                title = "Midpoint switch alert",
                subtitle = "Prompt to switch ends at 6 / 8 / 11",
                checked = s.midpointAlert,
                onChange = { vm.setMidpointAlert(it) }
            )

            SectionLabel("Matches")
            SettingsCard {
                Text("Default format", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                FormatToggle(isDoubles = s.defaultDoubles, onChange = { vm.setDefaultDoubles(it) })
            }

            SettingsCard {
                Text("Default after a match", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Shown as the main button when a game ends. The other options are still one tap away.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                val current = RotationMode.fromName(s.defaultRotation)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RotationMode.entries.forEach { mode ->
                        val selected = mode == current
                        Surface(
                            onClick = { vm.setDefaultRotation(mode) },
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected) VoltDim else SurfaceHigh,
                            border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Volt else OutlineSoft),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { vm.setDefaultRotation(mode) },
                                    colors = RadioButtonDefaults.colors(selectedColor = Volt)
                                )
                                Spacer(Modifier.width(6.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        mode.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (selected) Volt else TextPrimary
                                    )
                                    Text(mode.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                }
                            }
                        }
                    }
                }
            }

            SectionLabel("Feel")
            SettingSwitch(
                icon = Icons.Filled.Vibration,
                title = "Haptic feedback",
                subtitle = "Vibrate on points, side outs, game point and wins",
                checked = s.hapticsEnabled,
                onChange = { vm.setHaptics(it) }
            )
            OutlinedButton(
                onClick = { vm.testHaptics() },
                enabled = s.hapticsEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = MaterialTheme.shapes.medium
            ) { Text("Test vibration") }

            SectionLabel("Share & backup")
            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Volt, trackColor = Slate)
            ActionRow(
                icon = Icons.Filled.Wifi,
                tint = if (sharing) Emerald else Volt,
                title = if (sharing) "Live scoreboard · ON" else "Live scoreboard",
                subtitle = "Let others on the same Wi-Fi or your hotspot watch courts and the queue in their browser"
            ) { showLive = true }
            ActionRow(
                icon = Icons.Filled.Backup,
                tint = Volt,
                title = "Back up & share data",
                subtitle = "Save everything to one file, then send it by Quick Share, Bluetooth or chat"
            ) { vm.exportBackup() }
            ActionRow(
                icon = Icons.Filled.FileOpen,
                tint = Sky,
                title = "Import backup",
                subtitle = "Open a PickleCourt backup file from another phone"
            ) { pickBackup.launch("*/*") }

            SectionLabel("Data")
            DangerRow(Icons.Filled.Groups, "Clear queue", "Move everyone waiting back to the roster") { confirmQueue = true }
            DangerRow(Icons.Filled.History, "Clear match history", "Delete all matches and win/loss records") { confirmHistory = true }

            SectionLabel("About")
            ActionRow(
                icon = Icons.Filled.Info,
                tint = Volt,
                title = "What PickleCourt can do",
                subtitle = "Full list of features with descriptions"
            ) { onOpenFeatures() }
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("PickleCourt", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Pill("v$appVersion", Volt)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Works without internet. All data is stored on this phone. The live scoreboard only shares over your local Wi-Fi or hotspot, never the internet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showLive) {
        LiveShareSheet(onDismiss = { showLive = false })
    }
    pendingImport?.let { data ->
        ImportBackupDialog(
            data = data,
            onReplace = { vm.applyImport(replace = true) },
            onMerge = { vm.applyImport(replace = false) },
            onDismiss = { vm.cancelImport() }
        )
    }
    if (confirmQueue) {
        ConfirmDialog(
            title = "Clear the queue?",
            message = "Nobody is deleted. They just leave the waiting list.",
            confirmLabel = "Clear",
            destructive = true,
            onConfirm = { vm.clearQueue(); confirmQueue = false },
            onDismiss = { confirmQueue = false }
        )
    }
    if (confirmHistory) {
        ConfirmDialog(
            title = "Clear all history?",
            message = "This deletes every finished match and resets all win/loss records. It can't be undone.",
            confirmLabel = "Clear All",
            destructive = true,
            onConfirm = { vm.clearHistory(); confirmHistory = false },
            onDismiss = { confirmHistory = false }
        )
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = SurfaceElevated,
        border = BorderStroke(1.dp, OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextMuted)
        }
    }
}

@Composable
private fun ImportBackupDialog(
    data: BackupData,
    onReplace: () -> Unit,
    onMerge: () -> Unit,
    onDismiss: () -> Unit
) {
    var confirmReplace by remember { mutableStateOf(false) }
    val date = remember(data.exportedAt) {
        SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()).format(Date(data.exportedAt))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        icon = { Icon(Icons.Filled.FileOpen, null, tint = Sky) },
        title = { Text(if (confirmReplace) "Replace everything?" else "Import backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (confirmReplace) {
                    Text(
                        "All players, courts, queue, live matches, history and settings on THIS phone will be replaced by the backup. This can't be undone.",
                        color = TextSecondary
                    )
                } else {
                    Text("Backup from $date", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${data.players.size} players · ${data.courts.size} courts · ${data.queue.size} in queue · " +
                            "${data.activeMatches.size} live matches · ${data.history.size} matches in history",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Button(
                        onClick = onMerge,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(containerColor = Volt, contentColor = Charcoal)
                    ) { Text("Merge players & history") }
                    Text(
                        "Adds players you don't have yet (matched by name) and matches not already in history. Keeps your courts, queue and live matches.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    OutlinedButton(
                        onClick = { confirmReplace = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, Danger)
                    ) { Text("Replace all my data", color = Danger) }
                    Text(
                        "Makes this phone an exact copy of the backup, including courts, queue and live matches.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
            }
        },
        confirmButton = {
            if (confirmReplace) {
                TextButton(onClick = onReplace) { Text("Replace", color = Danger) }
            } else {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
        dismissButton = if (confirmReplace) {
            { TextButton(onClick = { confirmReplace = false }) { Text("Back") } }
        } else null
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = SurfaceElevated,
        border = BorderStroke(1.dp, OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun SettingSwitch(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Surface(
        onClick = { onChange(!checked) },
        shape = MaterialTheme.shapes.large,
        color = SurfaceElevated,
        border = BorderStroke(1.dp, OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Volt)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                colors = SwitchDefaults.colors(checkedTrackColor = Volt, checkedThumbColor = Charcoal)
            )
        }
    }
}

@Composable
private fun DangerRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = SurfaceElevated,
        border = BorderStroke(1.dp, Danger.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Danger)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Danger)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}
