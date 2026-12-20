package com.picklecourt.app.ui.scoring

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.picklecourt.app.engine.CourtSide
import com.picklecourt.app.engine.MatchState
import com.picklecourt.app.engine.RotationMode
import com.picklecourt.app.engine.Team
import com.picklecourt.app.ui.components.*
import com.picklecourt.app.ui.courts.AvailablePlayer
import com.picklecourt.app.ui.theme.*

private enum class ScoreDialog { SUBSTITUTE, SWAP_TEAMS, SET_SERVER, END_EARLY, DISCARD }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveScoringScreen(courtId: Long, onBack: () -> Unit) {
    val app = rememberPickleApp()
    val vm: LiveScoringViewModel = viewModel(key = "score-$courtId") {
        LiveScoringViewModel(app.repository, app.haptics, courtId)
    }
    val session by vm.session.collectAsStateWithLifecycle()
    val closed by vm.closed.collectAsStateWithLifecycle()
    val courtName by vm.courtName.collectAsStateWithLifecycle()
    val alert by vm.alert.collectAsStateWithLifecycle()
    val candidates by vm.subCandidates.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()

    var left by remember { mutableStateOf(false) }
    LaunchedEffect(closed) {
        if (closed && !left) {
            left = true
            onBack()
        }
    }

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    var dialog by remember { mutableStateOf<ScoreDialog?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Charcoal,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Charcoal),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text(courtName, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        session?.state?.let { s ->
                            Text(
                                (if (s.isDoubles) "Doubles" else "Singles") +
                                    " · to ${s.targetScore}" + if (s.winByTwo) " · win by 2" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { vm.undo() }, enabled = session?.canUndo == true) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                    }
                    IconButton(onClick = { vm.redo() }, enabled = session?.canRedo == true) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Set server") },
                                leadingIcon = { Icon(Icons.Filled.SportsTennis, null) },
                                onClick = { menuOpen = false; dialog = ScoreDialog.SET_SERVER }
                            )
                            if (session?.state?.isFinished == false) {
                                DropdownMenuItem(
                                    text = { Text("End match early") },
                                    leadingIcon = { Icon(Icons.Filled.Flag, null) },
                                    onClick = { menuOpen = false; dialog = ScoreDialog.END_EARLY }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Discard match", color = Danger) },
                                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = Danger) },
                                onClick = { menuOpen = false; dialog = ScoreDialog.DISCARD }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        val s = session?.state
        if (s == null) {
            Box(
                Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator(color = Volt) }
        } else {
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ScoreHeader(s)

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TeamScoreCard(s, Team.A, Modifier.weight(1f))
                    TeamScoreCard(s, Team.B, Modifier.weight(1f))
                }

                if (s.isFinished) {
                    FinishedPanel(
                        s,
                        defaultMode = RotationMode.fromName(settings.defaultRotation),
                        onRotate = { vm.completeMatch(it) }
                    )
                } else {
                    RallyControls(
                        s,
                        onPoint = { vm.pointForServingTeam() },
                        onFault = { vm.rallyForReceivingTeam() }
                    )
                }

                SectionLabel("Court positions")
                MiniCourt(
                    state = s,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ControlTile(
                        label = "Team A\nLeft ⇄ Right",
                        icon = Icons.AutoMirrored.Filled.CompareArrows,
                        tint = TeamAColor,
                        enabled = s.isDoubles,
                        onClick = { vm.switchCourtSides(Team.A) },
                        modifier = Modifier.weight(1f)
                    )
                    ControlTile(
                        label = "Team B\nLeft ⇄ Right",
                        icon = Icons.AutoMirrored.Filled.CompareArrows,
                        tint = TeamBColor,
                        enabled = s.isDoubles,
                        onClick = { vm.switchCourtSides(Team.B) },
                        modifier = Modifier.weight(1f)
                    )
                    ControlTile(
                        label = "Switch\nEnds",
                        icon = Icons.Filled.SwapVert,
                        onClick = { vm.switchEnds() },
                        modifier = Modifier.weight(1f)
                    )
                }

                SectionLabel("Player switching")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ControlTile(
                        label = "Substitute\nPlayer",
                        icon = Icons.Filled.Autorenew,
                        onClick = { dialog = ScoreDialog.SUBSTITUTE },
                        modifier = Modifier.weight(1f)
                    )
                    ControlTile(
                        label = "Swap\nA ⇄ B",
                        icon = Icons.Filled.SwapHoriz,
                        onClick = { dialog = ScoreDialog.SWAP_TEAMS },
                        modifier = Modifier.weight(1f)
                    )
                    ControlTile(
                        label = "Set\nServer",
                        icon = Icons.Filled.SportsTennis,
                        tint = ServeGold,
                        onClick = { dialog = ScoreDialog.SET_SERVER },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(24.dp))
            }

            when (dialog) {
                ScoreDialog.SUBSTITUTE -> SubstituteDialog(
                    state = s,
                    candidates = candidates,
                    onConfirm = { out, inc -> vm.substitute(out, inc); dialog = null },
                    onDismiss = { dialog = null }
                )
                ScoreDialog.SWAP_TEAMS -> SwapTeamsDialog(
                    state = s,
                    onConfirm = { a, b -> vm.swapBetweenTeams(a, b); dialog = null },
                    onDismiss = { dialog = null }
                )
                ScoreDialog.SET_SERVER -> SetServerDialog(
                    state = s,
                    onConfirm = { t, id, n -> vm.setServer(t, id, n); dialog = null },
                    onDismiss = { dialog = null }
                )
                ScoreDialog.END_EARLY -> ConfirmDialog(
                    title = "End match now?",
                    message = "The higher score wins. A tie ends with no winner. You can still undo.",
                    confirmLabel = "End Match",
                    onConfirm = { vm.finishEarly(); dialog = null },
                    onDismiss = { dialog = null }
                )
                ScoreDialog.DISCARD -> ConfirmDialog(
                    title = "Discard match?",
                    message = "Nothing is saved to history. Players return to the front of the queue.",
                    confirmLabel = "Discard",
                    destructive = true,
                    onConfirm = { dialog = null; vm.discardMatch() },
                    onDismiss = { dialog = null }
                )
                null -> Unit
            }

            if (alert == ScoringAlert.MIDPOINT) {
                AlertDialog(
                    onDismissRequest = { vm.dismissAlert() },
                    containerColor = SurfaceElevated,
                    icon = { Icon(Icons.Filled.SwapVert, null, tint = Amber) },
                    title = { Text("Midpoint: switch ends") },
                    text = {
                        Text(
                            "A team reached ${s.midpointScore}. Switch ends now?",
                            color = TextSecondary
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { vm.switchEnds(); vm.dismissAlert() }) {
                            Text("Switch Ends", color = Volt)
                        }
                    },
                    dismissButton = { TextButton(onClick = { vm.dismissAlert() }) { Text("Later") } }
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------

@Composable
private fun ScoreHeader(s: MatchState) {
    val gamePoint = s.gamePointTeam
    Surface(
        shape = MaterialTheme.shapes.large,
        color = Slate,
        border = BorderStroke(1.dp, if (gamePoint != null) Amber else OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.padding(vertical = 16.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                if (s.isDoubles) "SERVING · RECEIVING · SERVER" else "SERVING · RECEIVING",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
            Text(
                s.scoreCall,
                style = MaterialTheme.typography.displayLarge,
                color = if (gamePoint != null) Amber else TextPrimary,
                textAlign = TextAlign.Center
            )
            when {
                s.isFinished -> Pill("FINISHED", Sky, filled = true)
                gamePoint != null -> Pill("GAME POINT · TEAM ${gamePoint.name}", Amber, filled = true)
                else -> {
                    val sideText = when (s.serverSide) {
                        CourtSide.RIGHT -> "right"
                        CourtSide.LEFT -> "left"
                        null -> "?"
                    }
                    Text(
                        "${s.server?.name ?: "—"} serving from the $sideText" +
                            if (s.isDoubles) " · Server ${s.serverNumber}" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ServeGold,
                        textAlign = TextAlign.Center
                    )
                }
            }
            if (!s.isFinished && s.midpointReached) {
                Spacer(Modifier.height(4.dp))
                Text("Midpoint passed", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
        }
    }
}

@Composable
private fun TeamScoreCard(s: MatchState, team: Team, modifier: Modifier = Modifier) {
    val ts = s.team(team)
    val color = teamColor(team)
    val serving = !s.isFinished && s.servingTeam == team
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = SurfaceElevated,
        border = BorderStroke(if (serving) 2.dp else 1.dp, if (serving) ServeGold else OutlineSoft)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(color)
                )
                Spacer(Modifier.width(6.dp))
                Text("TEAM ${team.name}", style = MaterialTheme.typography.labelMedium, color = color)
                Spacer(Modifier.weight(1f))
                if (serving) Pill("SERVE", ServeGold, filled = true)
                if (s.winner == team) Icon(Icons.Filled.EmojiEvents, null, tint = ServeGold)
            }
            Text("${ts.score}", style = MaterialTheme.typography.displayMedium, color = TextPrimary)
            Text(
                ts.label,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RallyControls(s: MatchState, onPoint: () -> Unit, onFault: () -> Unit) {
    val serving = "Team ${s.servingTeam.name}"
    val receiving = "Team ${s.receivingTeam.name}"
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BigActionButton(
            text = "POINT · $serving",
            subText = if (s.isDoubles) "Serving team won the rally · +1 & swap sides"
            else "Serving team won the rally · +1",
            icon = Icons.Filled.Add,
            height = 100.dp,
            onClick = onPoint
        )
        val secondServer = s.isDoubles && s.serverNumber == 1
        BigActionButton(
            text = if (secondServer) "FAULT · 2ND SERVER" else "SIDE OUT",
            subText = if (secondServer) "Receiving team won the rally · partner serves"
            else "Receiving team won the rally · serve to $receiving",
            icon = Icons.Filled.SwapHoriz,
            containerColor = Amber,
            contentColor = Charcoal,
            height = 84.dp,
            onClick = onFault
        )
    }
}

@Composable
private fun FinishedPanel(s: MatchState, defaultMode: RotationMode, onRotate: (RotationMode) -> Unit) {
    val winner = s.winner
    Surface(
        shape = MaterialTheme.shapes.large,
        color = Slate,
        border = BorderStroke(2.dp, ServeGold),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Filled.EmojiEvents, null, tint = ServeGold, modifier = Modifier.size(44.dp))
            Text(
                if (winner != null) "TEAM ${winner.name} WINS" else "MATCH ENDED · TIE",
                style = MaterialTheme.typography.headlineMedium,
                color = if (winner != null) teamColor(winner) else TextPrimary
            )
            Text(
                "${s.teamA.score} – ${s.teamB.score}",
                style = MaterialTheme.typography.displaySmall
            )
            if (winner != null) {
                Text(s.team(winner).label, color = TextSecondary, textAlign = TextAlign.Center)
            }
            HorizontalDivider(color = OutlineSoft)
            Text("WHAT'S NEXT?", style = MaterialTheme.typography.labelMedium, color = TextSecondary)

            // Default choice: big, one tap.
            Surface(
                onClick = { onRotate(defaultMode) },
                shape = MaterialTheme.shapes.large,
                color = Volt,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 88.dp)
            ) {
                Row(
                    Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.PlayArrow, null, tint = Charcoal, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                defaultMode.label.uppercase(),
                                style = MaterialTheme.typography.titleLarge,
                                color = Charcoal
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("DEFAULT", style = MaterialTheme.typography.labelSmall, color = Charcoal.copy(alpha = 0.6f))
                        }
                        Text(
                            defaultMode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = Charcoal.copy(alpha = 0.75f)
                        )
                    }
                }
            }

            Text("or choose", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            val others = RotationMode.entries.filter { it != defaultMode }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                others.forEach { mode ->
                    Surface(
                        onClick = { onRotate(mode) },
                        shape = MaterialTheme.shapes.medium,
                        color = SurfaceElevated,
                        border = BorderStroke(1.dp, OutlineSoft),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 64.dp)
                    ) {
                        Box(Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
                            Text(
                                mode.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
            Text(
                "Change the default in Settings.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
            Text(
                "Wrong final rally? Tap Undo at the top.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }
    }
}

// ---------------- Switching dialogs ----------------

@Composable
private fun SubstituteDialog(
    state: MatchState,
    candidates: List<AvailablePlayer>,
    onConfirm: (Long, Long) -> Unit,
    onDismiss: () -> Unit
) {
    var outgoing by remember { mutableStateOf<Long?>(null) }
    val out = outgoing
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        title = { Text(if (out == null) "Who's coming off?" else "Who's going in?") },
        text = {
            if (out == null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Team.entries.forEach { team ->
                        SectionLabel("Team ${team.name}")
                        state.team(team).players.forEach { p ->
                            PlayerSelectRow(
                                name = p.name,
                                color = p.colorArgb.toColor(),
                                selected = false,
                                subtitle = when (state.team(team).sideOf(p.playerId)) {
                                    CourtSide.RIGHT -> "Right side"
                                    CourtSide.LEFT -> "Left side"
                                    null -> null
                                },
                                onClick = { outgoing = p.playerId }
                            )
                        }
                    }
                }
            } else if (candidates.isEmpty()) {
                Text("No available players. Add players in the Queue tab.", color = Amber)
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(candidates, key = { it.player.id }) { ap ->
                        PlayerSelectRow(
                            name = ap.player.name,
                            color = ap.player.colorArgb.toColor(),
                            selected = false,
                            subtitle = ap.queuePosition?.let { "In queue · #$it" } ?: "Roster",
                            onClick = { onConfirm(out, ap.player.id) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (out != null) outgoing = null else onDismiss() }) {
                Text(if (out != null) "Back" else "Cancel")
            }
        }
    )
}

@Composable
private fun SwapTeamsDialog(
    state: MatchState,
    onConfirm: (Long, Long) -> Unit,
    onDismiss: () -> Unit
) {
    var aId by remember { mutableStateOf<Long?>(null) }
    var bId by remember { mutableStateOf<Long?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        title = { Text("Swap players between teams") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Each player takes the other's court position. The score stays the same.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                SectionLabel("From Team A")
                state.teamA.players.forEach { p ->
                    PlayerSelectRow(
                        name = p.name,
                        color = p.colorArgb.toColor(),
                        selected = aId == p.playerId,
                        onClick = { aId = p.playerId }
                    )
                }
                SectionLabel("From Team B")
                state.teamB.players.forEach { p ->
                    PlayerSelectRow(
                        name = p.name,
                        color = p.colorArgb.toColor(),
                        selected = bId == p.playerId,
                        onClick = { bId = p.playerId }
                    )
                }
            }
        },
        confirmButton = {
            val a = aId
            val b = bId
            TextButton(
                enabled = a != null && b != null,
                onClick = { if (a != null && b != null) onConfirm(a, b) }
            ) { Text("Swap") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetServerDialog(
    state: MatchState,
    onConfirm: (Team, Long, Int) -> Unit,
    onDismiss: () -> Unit
) {
    var team by remember { mutableStateOf(state.servingTeam) }
    var playerId by remember { mutableStateOf(state.serverPlayerId) }
    var number by remember { mutableIntStateOf(state.serverNumber) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        title = { Text("Set server") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Fix who's serving without changing the score.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Team.entries.forEach { t ->
                    SectionLabel("Team ${t.name}")
                    state.team(t).players.forEach { p ->
                        PlayerSelectRow(
                            name = p.name,
                            color = p.colorArgb.toColor(),
                            selected = team == t && playerId == p.playerId,
                            onClick = { team = t; playerId = p.playerId }
                        )
                    }
                }
                if (state.isDoubles) {
                    SectionLabel("Server number")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf(1, 2).forEach { n ->
                            FilterChip(
                                selected = number == n,
                                onClick = { number = n },
                                label = { Text("Server $n") }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            val pid = playerId
            TextButton(
                enabled = pid != null,
                onClick = { if (pid != null) onConfirm(team, pid, number) }
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
