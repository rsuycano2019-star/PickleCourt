package com.picklecourt.app.ui.queue

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.picklecourt.app.data.db.PlayerEntity
import com.picklecourt.app.data.db.QueuedPlayer
import com.picklecourt.app.data.repository.PlayerRecord
import com.picklecourt.app.ui.components.*
import com.picklecourt.app.ui.theme.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

fun formatSkill(v: Double): String =
    if (abs(v * 10 - (v * 10).roundToInt()) < 1e-6) String.format(Locale.US, "%.1f", v)
    else String.format(Locale.US, "%.2f", v)

private fun recordText(r: PlayerRecord?): String =
    if (r == null || r.games == 0) "No games yet" else "${r.wins}W – ${r.losses}L · ${r.winPct}%"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueScreen() {
    val app = rememberPickleApp()
    val vm: QueueViewModel = viewModel { QueueViewModel(app.repository, app) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val importPreview by vm.importPreview.collectAsStateWithLifecycle()

    val pickTxt = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.readImportFile(uri)
    }
    val launchImport: () -> Unit = { pickTxt.launch("text/*") }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) {
        vm.shuffled.collect { before ->
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = "Queue shuffled",
                actionLabel = "Undo",
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) vm.restoreQueueOrder(before)
        }
    }

    var editorOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PlayerEntity?>(null) }
    var pairFrom by remember { mutableStateOf<QueuedPlayer?>(null) }
    var deleteTarget by remember { mutableStateOf<PlayerEntity?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    val openEditor: (PlayerEntity?) -> Unit = { p ->
        editing = p
        editorOpen = true
    }

    Scaffold(
        containerColor = Charcoal,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Charcoal),
                title = {
                    Column {
                        Text("Queue", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "${ui.fullQueueSize} waiting · ${ui.totalPlayers} players",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                },
                actions = {
                    IconButton(onClick = launchImport) {
                        Icon(Icons.Filled.UploadFile, contentDescription = "Import names from .txt")
                    }
                    IconButton(onClick = { vm.addAllAvailable() }) {
                        Icon(Icons.Filled.GroupAdd, contentDescription = "Queue all available")
                    }
                    IconButton(onClick = { confirmClear = true }, enabled = ui.fullQueueSize > 0) {
                        Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear queue")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { openEditor(null) },
                containerColor = Volt,
                contentColor = Charcoal,
                icon = { Icon(Icons.Filled.PersonAdd, null) },
                text = { Text("Add Player") }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { vm.setQuery(it) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search players") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Filled.Close, null) }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )
            }

            if (ui.totalPlayers == 0) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Filled.Groups,
                        title = "No players yet",
                        message = "Add players to build your queue. They're saved on this device.",
                        modifier = Modifier.height(360.dp)
                    )
                }
            }

            if (ui.queue.isNotEmpty()) {
                item(key = "h-queue") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel(
                            if (ui.sittingOutCount > 0)
                                "Waiting (${ui.fullQueueSize - ui.sittingOutCount} · ${ui.sittingOutCount} sitting out)"
                            else "Waiting (${ui.fullQueueSize})",
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            onClick = { vm.shuffleQueue() },
                            enabled = ui.fullQueueSize >= 2,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = VoltDim,
                                contentColor = Volt
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Filled.Shuffle, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Shuffle")
                        }
                    }
                }
                items(ui.queue, key = { "q-${it.player.id}" }) { qp ->
                    val index = ui.queueIndex[qp.player.id] ?: 0
                    QueueRow(
                        index = index,
                        qp = qp,
                        partnerName = ui.partnerNames[qp.player.id],
                        record = ui.records[qp.player.id],
                        isFirst = index == 0,
                        isLast = index == ui.fullQueueSize - 1,
                        onUp = { vm.moveUp(qp.player.id) },
                        onDown = { vm.moveDown(qp.player.id) },
                        onFront = { vm.moveToFront(qp.player.id) },
                        onToggleNextUp = { vm.toggleNextUp(qp.player.id) },
                        onTogglePause = { vm.togglePaused(qp.player.id) },
                        onPair = { pairFrom = qp },
                        onUnpair = { vm.unpair(qp.player.id) },
                        onRemove = { vm.remove(qp.player.id) },
                        onEdit = { openEditor(qp.player) }
                    )
                }
            }

            if (ui.onCourt.isNotEmpty()) {
                item(key = "h-court") { SectionLabel("On court (${ui.onCourt.size})") }
                items(ui.onCourt, key = { "c-${it.player.id}" }) { oc ->
                    OnCourtRow(oc, ui.records[oc.player.id], onEdit = { openEditor(oc.player) })
                }
            }

            if (ui.roster.isNotEmpty()) {
                item(key = "h-roster") { SectionLabel("Roster (${ui.roster.size})") }
                items(ui.roster, key = { "r-${it.id}" }) { p ->
                    RosterRow(
                        player = p,
                        record = ui.records[p.id],
                        onQueue = { vm.addToQueue(p.id) },
                        onEdit = { openEditor(p) },
                        onToggleRest = { vm.toggleResting(p) },
                        onDelete = { deleteTarget = p }
                    )
                }
            }
        }
    }

    if (editorOpen) {
        val current = editing
        PlayerEditorDialog(
            initial = current,
            onSave = { name, skill, color, resting, addToQueue ->
                vm.savePlayer(current, name, skill, color, resting, addToQueue)
                editorOpen = false
            },
            onDelete = if (current != null) {
                {
                    editorOpen = false
                    deleteTarget = current
                }
            } else null,
            onImport = if (current == null) {
                {
                    editorOpen = false
                    launchImport()
                }
            } else null,
            onDismiss = { editorOpen = false }
        )
    }
    importPreview?.let { preview ->
        ImportPreviewDialog(
            preview = preview,
            onConfirm = { addToQueue -> vm.confirmImport(addToQueue) },
            onDismiss = { vm.cancelImport() }
        )
    }
    pairFrom?.let { from ->
        PairDialog(
            from = from,
            queue = ui.queue.filter { it.player.id != from.player.id },
            onPick = { vm.pair(from.player.id, it); pairFrom = null },
            onDismiss = { pairFrom = null }
        )
    }
    deleteTarget?.let { p ->
        ConfirmDialog(
            title = "Delete ${p.name}?",
            message = "They'll be removed from the roster and queue. Their past matches stay in History.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { vm.deletePlayer(p); deleteTarget = null },
            onDismiss = { deleteTarget = null }
        )
    }
    if (confirmClear) {
        ConfirmDialog(
            title = "Clear the queue?",
            message = "Everyone waiting moves back to the roster. Nobody is deleted.",
            confirmLabel = "Clear",
            destructive = true,
            onConfirm = { vm.clearQueue(); confirmClear = false },
            onDismiss = { confirmClear = false }
        )
    }
}

@Composable
private fun QueueRow(
    index: Int,
    qp: QueuedPlayer,
    partnerName: String?,
    record: PlayerRecord?,
    isFirst: Boolean,
    isLast: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onFront: () -> Unit,
    onToggleNextUp: () -> Unit,
    onTogglePause: () -> Unit,
    onPair: () -> Unit,
    onUnpair: () -> Unit,
    onRemove: () -> Unit,
    onEdit: () -> Unit
) {
    val p = qp.player
    val nextUp = qp.entry.isNextUp
    val paused = qp.entry.isPaused
    var menu by remember { mutableStateOf(false) }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (paused) Slate else SurfaceElevated,
        border = BorderStroke(1.dp, if (paused) Amber.copy(alpha = 0.45f) else if (nextUp) Volt else OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(start = 6.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (paused) "–" else "${index + 1}",
                style = MaterialTheme.typography.titleLarge,
                color = if (!paused && index < 4) Volt else TextMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(34.dp)
            )
            PlayerAvatar(
                p.name,
                p.colorArgb.toColor().copy(alpha = if (paused) 0.4f else 1f),
                size = 42.dp
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    p.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (paused) TextSecondary else TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("★ ${formatSkill(p.skillRating)}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    if (paused) Pill("SITTING OUT", Amber)
                    else if (nextUp) Pill("NEXT UP", Volt, filled = true)
                }
                Spacer(Modifier.height(4.dp))
                Surface(
                    onClick = onTogglePause,
                    shape = RoundedCornerShape(50),
                    color = if (paused) VoltDim else SurfaceHigh,
                    border = BorderStroke(1.dp, if (paused) Volt else OutlineGray)
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            contentDescription = null,
                            tint = if (paused) Volt else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (paused) "Back in" else "Sit out",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (paused) Volt else TextSecondary
                        )
                    }
                }
                if (partnerName != null) {
                    Text("🔗 Paired with $partnerName", style = MaterialTheme.typography.bodySmall, color = Sky, maxLines = 1)
                }
                Text(recordText(record), style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
            IconButton(onClick = onUp, enabled = !isFirst) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up")
            }
            IconButton(onClick = onDown, enabled = !isLast) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down")
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = TextSecondary)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (paused) "Back in (play again)" else "Sit out (skip for now)") },
                        leadingIcon = {
                            Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, null, tint = Amber)
                        },
                        onClick = { menu = false; onTogglePause() }
                    )
                    DropdownMenuItem(
                        text = { Text("Move to front") },
                        leadingIcon = { Icon(Icons.Filled.VerticalAlignTop, null) },
                        onClick = { menu = false; onFront() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (nextUp) "Clear Next Up" else "Mark Next Up") },
                        leadingIcon = { Icon(Icons.Filled.Star, null, tint = Volt) },
                        onClick = { menu = false; onToggleNextUp() }
                    )
                    if (partnerName == null) {
                        DropdownMenuItem(
                            text = { Text("Pair with…") },
                            leadingIcon = { Icon(Icons.Filled.Link, null) },
                            onClick = { menu = false; onPair() }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text("Unpair") },
                            leadingIcon = { Icon(Icons.Filled.LinkOff, null) },
                            onClick = { menu = false; onUnpair() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Edit player") },
                        leadingIcon = { Icon(Icons.Filled.Edit, null) },
                        onClick = { menu = false; onEdit() }
                    )
                    DropdownMenuItem(
                        text = { Text("Remove from queue", color = Danger) },
                        leadingIcon = { Icon(Icons.Filled.PersonRemove, null, tint = Danger) },
                        onClick = { menu = false; onRemove() }
                    )
                }
            }
        }
    }
}

@Composable
private fun OnCourtRow(oc: OnCourtPlayer, record: PlayerRecord?, onEdit: () -> Unit) {
    Surface(
        onClick = onEdit,
        shape = MaterialTheme.shapes.medium,
        color = Slate,
        border = BorderStroke(1.dp, OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PlayerAvatar(oc.player.name, oc.player.colorArgb.toColor(), size = 38.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(oc.player.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(recordText(record), style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
            Pill(oc.courtName, Emerald)
        }
    }
}

@Composable
private fun RosterRow(
    player: PlayerEntity,
    record: PlayerRecord?,
    onQueue: () -> Unit,
    onEdit: () -> Unit,
    onToggleRest: () -> Unit,
    onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = Slate,
        border = BorderStroke(1.dp, OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerAvatar(
                player.name,
                player.colorArgb.toColor().copy(alpha = if (player.isResting) 0.45f else 1f),
                size = 38.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        player.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (player.isResting) Pill("RESTING", TextMuted)
                }
                Text(
                    "★ ${formatSkill(player.skillRating)} · ${recordText(record)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            FilledTonalIconButton(
                onClick = onQueue,
                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = VoltDim, contentColor = Volt)
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add to queue")
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = TextSecondary)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Edit player") },
                        leadingIcon = { Icon(Icons.Filled.Edit, null) },
                        onClick = { menu = false; onEdit() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (player.isResting) "Mark active" else "Mark resting") },
                        leadingIcon = { Icon(Icons.Filled.Bedtime, null) },
                        onClick = { menu = false; onToggleRest() }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete player", color = Danger) },
                        leadingIcon = { Icon(Icons.Filled.Delete, null, tint = Danger) },
                        onClick = { menu = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerEditorDialog(
    initial: PlayerEntity?,
    onSave: (name: String, skill: Double, color: Long, resting: Boolean, addToQueue: Boolean) -> Unit,
    onDelete: (() -> Unit)?,
    onImport: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var skill by remember { mutableFloatStateOf((initial?.skillRating ?: 3.0).toFloat()) }
    var color by remember { mutableLongStateOf(initial?.colorArgb ?: PlayerColorChoices.random()) }
    var resting by remember { mutableStateOf(initial?.isResting ?: false) }
    var addToQueue by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        title = { Text(if (initial == null) "New Player" else "Edit Player") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlayerAvatar(name.ifBlank { "?" }, color.toColor(), size = 48.dp)
                    Spacer(Modifier.width(12.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Column {
                    Text("Skill rating: ${formatSkill(skill.toDouble())}", style = MaterialTheme.typography.titleSmall)
                    Slider(
                        value = skill,
                        onValueChange = { skill = (it * 4).roundToInt() / 4f },
                        valueRange = 2f..6f,
                        steps = 15,
                        colors = SliderDefaults.colors(thumbColor = Volt, activeTrackColor = Volt)
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Accent color", style = MaterialTheme.typography.titleSmall)
                    PlayerColorChoices.chunked(5).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { c ->
                                val selected = c == color
                                Box(
                                    Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(c.toColor())
                                        .border(
                                            if (selected) 3.dp else 0.dp,
                                            if (selected) Color.White else Color.Transparent,
                                            CircleShape
                                        )
                                        .clickable { color = c }
                                )
                            }
                        }
                    }
                }

                if (initial == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = addToQueue, onCheckedChange = { addToQueue = it })
                        Text("Add to the queue now")
                    }
                    if (onImport != null) {
                        HorizontalDivider(color = OutlineSoft)
                        OutlinedButton(
                            onClick = onImport,
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Icon(Icons.Filled.UploadFile, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Import names from .txt file")
                        }
                        Text(
                            "Optional: one player name per line",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Resting", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Resting players are skipped and left out of the queue",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Switch(checked = resting, onCheckedChange = { resting = it })
                    }
                    if (onDelete != null) {
                        TextButton(onClick = onDelete) {
                            Icon(Icons.Filled.Delete, null, tint = Danger)
                            Spacer(Modifier.width(6.dp))
                            Text("Delete player", color = Danger)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onSave(name.trim(), skill.toDouble(), color, resting, addToQueue) }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ImportPreviewDialog(
    preview: ImportPreview,
    onConfirm: (addToQueue: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var addToQueue by remember { mutableStateOf(true) }
    val count = preview.newNames.size
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        icon = { Icon(Icons.Filled.UploadFile, null, tint = Volt) },
        title = { Text(if (count == 0) "Nothing new to import" else "Import $count player${if (count == 1) "" else "s"}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (preview.alreadyInRoster > 0) {
                    Text(
                        "${preview.alreadyInRoster} name${if (preview.alreadyInRoster == 1) " is" else "s are"} already in your roster and will be skipped.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Amber
                    )
                }
                if (count > 0) {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(preview.newNames.size) { i ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                                Text(
                                    "${i + 1}.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted,
                                    modifier = Modifier.width(32.dp)
                                )
                                Text(preview.newNames[i], style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = addToQueue, onCheckedChange = { addToQueue = it })
                        Text("Also add them to the queue")
                    }
                    Text(
                        "Skill starts at 3.0 and colors are assigned automatically. You can edit each player later.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        },
        confirmButton = {
            if (count > 0) {
                TextButton(onClick = { onConfirm(addToQueue) }) { Text("Import") }
            } else {
                TextButton(onClick = onDismiss) { Text("OK") }
            }
        },
        dismissButton = if (count > 0) {
            { TextButton(onClick = onDismiss) { Text("Cancel") } }
        } else null
    )
}

@Composable
private fun PairDialog(
    from: QueuedPlayer,
    queue: List<QueuedPlayer>,
    onPick: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        title = { Text("Pair ${from.player.name} with…") },
        text = {
            if (queue.isEmpty()) {
                Text("No one else is in the queue.", color = TextSecondary)
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(queue, key = { it.player.id }) { qp ->
                        PlayerSelectRow(
                            name = qp.player.name,
                            color = qp.player.colorArgb.toColor(),
                            selected = false,
                            subtitle = "★ ${formatSkill(qp.player.skillRating)}",
                            onClick = { onPick(qp.player.id) }
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
