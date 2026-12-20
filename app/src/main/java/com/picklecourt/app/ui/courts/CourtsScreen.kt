package com.picklecourt.app.ui.courts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.picklecourt.app.data.db.CourtEntity
import com.picklecourt.app.engine.CourtStatus
import com.picklecourt.app.engine.MatchState
import com.picklecourt.app.engine.Team
import com.picklecourt.app.ui.components.*
import com.picklecourt.app.ui.live.LiveShareSheet
import com.picklecourt.app.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourtsScreen(onOpenCourt: (Long) -> Unit) {
    val app = rememberPickleApp()
    val vm: CourtsViewModel = viewModel { CourtsViewModel(app.repository) }
    val courts by vm.courts.collectAsStateWithLifecycle()
    val queueCount by vm.queueCount.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val available by vm.available.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    var showAdd by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<CourtEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<CourtEntity?>(null) }
    var discardTarget by remember { mutableStateOf<CourtEntity?>(null) }
    var startTarget by remember { mutableStateOf<CourtEntity?>(null) }
    var customTarget by remember { mutableStateOf<Pair<CourtEntity, Boolean>?>(null) }

    val liveCount = courts.count { it.session != null }
    var showLive by remember { mutableStateOf(false) }
    val sharing by app.liveServer.running.collectAsStateWithLifecycle()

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
                        Text("Courts", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "$liveCount live · $queueCount waiting",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                },
                actions = {
                    if (sharing) {
                        FilledTonalButton(
                            onClick = { showLive = true },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Emerald.copy(alpha = 0.18f),
                                contentColor = Emerald
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Filled.Wifi, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("LIVE")
                        }
                    } else {
                        IconButton(onClick = { showLive = true }) {
                            Icon(Icons.Filled.Wifi, contentDescription = "Share live scoreboard")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                containerColor = Volt,
                contentColor = Charcoal,
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Add Court") }
            )
        }
    ) { padding ->
        if (courts.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.SportsTennis,
                title = "No courts yet",
                message = "Add a court to start running games.",
                modifier = Modifier.padding(padding)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(courts, key = { it.court.id }) { ui ->
                    CourtCard(
                        ui = ui,
                        onClick = {
                            if (ui.session != null) onOpenCourt(ui.court.id) else startTarget = ui.court
                        },
                        onRename = { renameTarget = ui.court },
                        onDelete = { deleteTarget = ui.court },
                        onDiscard = { discardTarget = ui.court }
                    )
                }
            }
        }
    }

    if (showLive) {
        LiveShareSheet(onDismiss = { showLive = false })
    }
    if (showAdd) {
        TextInputDialog(
            title = "New Court",
            initial = "Court ${courts.size + 1}",
            label = "Court name",
            confirmLabel = "Add",
            onConfirm = { vm.addCourt(it); showAdd = false },
            onDismiss = { showAdd = false }
        )
    }
    renameTarget?.let { court ->
        TextInputDialog(
            title = "Rename Court",
            initial = court.name,
            label = "Court name",
            onConfirm = { vm.renameCourt(court, it); renameTarget = null },
            onDismiss = { renameTarget = null }
        )
    }
    deleteTarget?.let { court ->
        ConfirmDialog(
            title = "Delete ${court.name}?",
            message = "Any players on this court go back to the front of the queue.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { vm.deleteCourt(court); deleteTarget = null },
            onDismiss = { deleteTarget = null }
        )
    }
    discardTarget?.let { court ->
        ConfirmDialog(
            title = "Discard match?",
            message = "The score won't be saved to history. Players return to the front of the queue.",
            confirmLabel = "Discard",
            destructive = true,
            onConfirm = { vm.discardMatch(court); discardTarget = null },
            onDismiss = { discardTarget = null }
        )
    }
    startTarget?.let { court ->
        StartMatchSheet(
            courtName = court.name,
            defaultDoubles = settings.defaultDoubles,
            queueCount = queueCount,
            onSendNext = { doubles ->
                vm.sendToCourt(court.id, doubles) { onOpenCourt(court.id) }
                startTarget = null
            },
            onPickPlayers = { doubles ->
                customTarget = court to doubles
                startTarget = null
            },
            onDismiss = { startTarget = null }
        )
    }
    customTarget?.let { (court, doubles) ->
        PickPlayersDialog(
            available = available,
            isDoubles = doubles,
            onStart = { a, b ->
                vm.startCustom(court.id, doubles, a, b) { onOpenCourt(court.id) }
                customTarget = null
            },
            onDismiss = { customTarget = null }
        )
    }
}

@Composable
private fun CourtCard(
    ui: CourtUi,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onDiscard: () -> Unit
) {
    val state = ui.session?.state
    val accent = statusColor(ui.status)
    var menuOpen by remember { mutableStateOf(false) }

    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
        border = BorderStroke(1.dp, accent.copy(alpha = if (ui.status == CourtStatus.EMPTY) 0.25f else 0.6f))
    ) {
        Column(Modifier.padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    ui.court.name,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                StatusBadge(ui.status)
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Court options", tint = TextSecondary)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = { Icon(Icons.Filled.Edit, null) },
                            onClick = { menuOpen = false; onRename() }
                        )
                        if (state != null) {
                            DropdownMenuItem(
                                text = { Text("Discard match") },
                                leadingIcon = { Icon(Icons.Filled.Close, null) },
                                onClick = { menuOpen = false; onDiscard() }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Delete court", color = Danger) },
                            leadingIcon = { Icon(Icons.Filled.Delete, null, tint = Danger) },
                            onClick = { menuOpen = false; onDelete() }
                        )
                    }
                }
            }

            if (state == null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Icon(Icons.Filled.PlayArrow, null, tint = Volt)
                    Spacer(Modifier.width(6.dp))
                    Text("Tap to start a match", color = TextSecondary)
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 10.dp)
                ) {
                    Text(
                        state.scoreCall,
                        style = MaterialTheme.typography.displaySmall,
                        color = if (ui.status == CourtStatus.GAME_POINT) Amber else TextPrimary
                    )
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            if (state.isDoubles) "Doubles" else "Singles",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                        Text(
                            "to ${state.targetScore}" + if (state.winByTwo) " · win by 2" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                TeamLine(state, Team.A)
                Spacer(Modifier.height(6.dp))
                TeamLine(state, Team.B)
                if (state.isFinished) {
                    Spacer(Modifier.height(10.dp))
                    Text("Tap to rotate players →", color = Sky, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun TeamLine(state: MatchState, team: Team) {
    val ts = state.team(team)
    val color = teamColor(team)
    val serving = !state.isFinished && state.servingTeam == team
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 10.dp)) {
        Box(
            Modifier
                .size(width = 4.dp, height = 28.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            ts.label.ifEmpty { "Team ${team.name}" },
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (serving) {
            Pill(if (state.isDoubles) "SERVE · S${state.serverNumber}" else "SERVE", ServeGold, filled = true)
            Spacer(Modifier.width(8.dp))
        }
        if (state.winner == team) {
            Icon(Icons.Filled.EmojiEvents, null, tint = ServeGold)
            Spacer(Modifier.width(6.dp))
        }
        Text("${ts.score}", style = MaterialTheme.typography.headlineSmall, color = color)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartMatchSheet(
    courtName: String,
    defaultDoubles: Boolean,
    queueCount: Int,
    onSendNext: (Boolean) -> Unit,
    onPickPlayers: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var doubles by remember { mutableStateOf(defaultDoubles) }
    val needed = if (doubles) 4 else 2

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceElevated) {
        Column(
            Modifier
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Start match on $courtName", style = MaterialTheme.typography.titleLarge)
            FormatToggle(isDoubles = doubles, onChange = { doubles = it })
            Text(
                "$queueCount waiting in queue · need $needed",
                color = if (queueCount >= needed) Emerald else Amber,
                style = MaterialTheme.typography.bodyMedium
            )
            BigActionButton(
                text = "SEND NEXT UP",
                subText = "Load the next $needed players from the queue",
                icon = Icons.Filled.PlayArrow,
                enabled = queueCount >= needed,
                onClick = { onSendNext(doubles) }
            )
            OutlinedButton(
                onClick = { onPickPlayers(doubles) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = MaterialTheme.shapes.large
            ) {
                Icon(Icons.Filled.Groups, null)
                Spacer(Modifier.width(8.dp))
                Text("Pick players manually")
            }
        }
    }
}

@Composable
private fun PickPlayersDialog(
    available: List<AvailablePlayer>,
    isDoubles: Boolean,
    onStart: (List<Long>, List<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    val slots = if (isDoubles) listOf("A · Right", "A · Left", "B · Right", "B · Left")
    else listOf("Team A", "Team B")
    val picked = remember { mutableStateListOf<Long>() }
    val half = slots.size / 2

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        title = { Text("Pick ${slots.size} players") },
        text = {
            Column {
                Text(
                    "Tap in order: " + slots.joinToString(" → "),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                if (available.isEmpty()) {
                    Text("No available players. Add some in the Queue tab.", color = Amber)
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(available, key = { it.player.id }) { ap ->
                            val idx = picked.indexOf(ap.player.id)
                            val slotTrailing: (@Composable () -> Unit)? = if (idx >= 0) {
                                {
                                    Pill(
                                        slots[idx],
                                        if (idx < half) TeamAColor else TeamBColor,
                                        filled = true
                                    )
                                }
                            } else null
                            PlayerSelectRow(
                                name = ap.player.name,
                                color = ap.player.colorArgb.toColor(),
                                selected = idx >= 0,
                                subtitle = ap.queuePosition?.let { "In queue · #$it" } ?: "Roster",
                                onClick = {
                                    if (idx >= 0) picked.remove(ap.player.id)
                                    else if (picked.size < slots.size) picked.add(ap.player.id)
                                },
                                trailing = slotTrailing
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = picked.size == slots.size,
                onClick = { onStart(picked.take(half), picked.drop(half)) }
            ) { Text("Start") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
