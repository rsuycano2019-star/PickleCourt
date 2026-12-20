package com.picklecourt.app.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.picklecourt.app.data.db.MatchHistoryEntity
import com.picklecourt.app.ui.components.*
import com.picklecourt.app.ui.theme.*
import com.picklecourt.app.util.HistoryExport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen() {
    val app = rememberPickleApp()
    val vm: HistoryViewModel = viewModel { HistoryViewModel(app.repository, app) }
    val matches by vm.matches.collectAsStateWithLifecycle()
    val leaders by vm.leaderboard.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()

    var tab by remember { mutableIntStateOf(0) }
    var deleteTarget by remember { mutableStateOf<MatchHistoryEntity?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var exportMenu by remember { mutableStateOf(false) }

    val context = LocalContext.current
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
                title = {
                    Column {
                        Text("History", style = MaterialTheme.typography.headlineMedium)
                        Text("${matches.size} matches played", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { exportMenu = true }, enabled = (matches.isNotEmpty() || leaders.isNotEmpty()) && !busy) {
                            Icon(Icons.Filled.Download, contentDescription = "Download history")
                        }
                        DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text("Save as image")
                                        Text("All players + recent matches · PNG", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                },
                                leadingIcon = { Icon(Icons.Filled.Image, null, tint = Volt) },
                                onClick = { exportMenu = false; vm.exportImage() }
                            )
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text("Export as CSV")
                                        Text("All players + all matches · Excel / Sheets", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                },
                                leadingIcon = { Icon(Icons.Filled.TableChart, null, tint = Sky) },
                                onClick = { exportMenu = false; vm.exportCsv() }
                            )
                        }
                    }
                    IconButton(onClick = { confirmClear = true }, enabled = matches.isNotEmpty()) {
                        Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear history")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            TabRow(
                selectedTabIndex = tab,
                containerColor = Charcoal,
                contentColor = Volt
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Matches") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Players") })
            }
            if (busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Volt, trackColor = Slate)
            }

            if (tab == 0) {
                if (matches.isEmpty()) {
                    EmptyState(
                        icon = Icons.Filled.History,
                        title = "No matches yet",
                        message = "Finished matches show up here once you pick a rotation."
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(matches, key = { it.id }) { h ->
                            MatchCard(h, onDelete = { deleteTarget = h })
                        }
                    }
                }
            } else {
                if (leaders.isEmpty()) {
                    EmptyState(
                        icon = Icons.Filled.EmojiEvents,
                        title = "No players yet",
                        message = "Add players in the Queue tab."
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(leaders, key = { _, row -> row.player.id }) { i, row ->
                            LeaderCard(rank = i + 1, row = row)
                        }
                    }
                }
            }
        }
    }

    deleteTarget?.let { h ->
        ConfirmDialog(
            title = "Delete this match?",
            message = "It will also be removed from the players' win/loss records.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { vm.delete(h.id); deleteTarget = null },
            onDismiss = { deleteTarget = null }
        )
    }
    if (confirmClear) {
        ConfirmDialog(
            title = "Clear all history?",
            message = "Every match and win/loss record will be deleted. This can't be undone.",
            confirmLabel = "Clear All",
            destructive = true,
            onConfirm = { vm.clearAll(); confirmClear = false },
            onDismiss = { confirmClear = false }
        )
    }
}

private fun formatDate(ms: Long): String =
    SimpleDateFormat("MMM d · h:mm a", Locale.getDefault()).format(Date(ms))

@Composable
private fun MatchCard(h: MatchHistoryEntity, onDelete: () -> Unit) {
    val minutes = ((h.endedAt - h.startedAt) / 60_000L).coerceAtLeast(0)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = SurfaceElevated,
        border = BorderStroke(1.dp, OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${h.courtName} · ${if (h.format == "DOUBLES") "Doubles" else "Singles"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    modifier = Modifier.weight(1f)
                )
                Text(formatDate(h.endedAt), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete match", tint = TextMuted)
                }
            }
            HistoryTeamRow(h.teamANames, h.scoreA, h.winner == "A", TeamAColor)
            Spacer(Modifier.height(6.dp))
            HistoryTeamRow(h.teamBNames, h.scoreB, h.winner == "B", TeamBColor)
            Spacer(Modifier.height(8.dp))
            Text(
                "to ${h.targetScore}" + (if (h.winByTwo) " · win by 2" else "") + " · $minutes min" +
                    if (h.winner.isEmpty()) " · ended as a tie" else "",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun HistoryTeamRow(names: List<String>, score: Int, isWinner: Boolean, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
        Box(
            Modifier
                .size(width = 4.dp, height = 26.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            names.joinToString(" & "),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (isWinner) FontWeight.Bold else FontWeight.Normal,
            color = if (isWinner) TextPrimary else TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (isWinner) {
            Icon(Icons.Filled.EmojiEvents, null, tint = ServeGold, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            "$score",
            style = MaterialTheme.typography.headlineSmall,
            color = if (isWinner) color else TextMuted
        )
    }
}

@Composable
private fun LeaderCard(rank: Int, row: LeaderRow) {
    val r = row.record
    val medal = when (rank) {
        1 -> ServeGold
        2 -> Color(0xFFCBD5E1)
        3 -> Color(0xFFD08B5B)
        else -> TextMuted
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = SurfaceElevated,
        border = BorderStroke(1.dp, if (rank <= 3 && r.games > 0) medal.copy(alpha = 0.5f) else OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$rank",
                style = MaterialTheme.typography.titleLarge,
                color = if (r.games > 0) medal else TextMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(32.dp)
            )
            PlayerAvatar(row.player.name, row.player.colorArgb.toColor(), size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(row.player.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${r.games} games", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${r.wins}W – ${r.losses}L", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (r.games == 0) "—" else "${r.winPct}% wins",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (r.winPct >= 50 && r.games > 0) Emerald else TextSecondary
                )
            }
        }
    }
}
