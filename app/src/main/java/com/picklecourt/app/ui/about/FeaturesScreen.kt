package com.picklecourt.app.ui.about

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picklecourt.app.ui.components.Pill
import com.picklecourt.app.ui.theme.*

private data class Feature(val title: String, val detail: String)

private data class FeatureGroup(
    val title: String,
    val icon: ImageVector,
    val color: Color,
    val features: List<Feature>
)

private val GROUPS = listOf(
    FeatureGroup(
        "Court management", Icons.Filled.SportsTennis, Volt, listOf(
            Feature("Multiple courts", "Create, rename and delete as many courts as you need."),
            Feature("Live court cards", "Each court shows EMPTY, ACTIVE, GAME POINT or FINISHED, the score call, both teams and who is serving."),
            Feature("One-tap start", "Load the next 4 players (doubles) or 2 (singles) from the queue, or pick players by hand.")
        )
    ),
    FeatureGroup(
        "Official scoring", Icons.Filled.Flag, Amber, listOf(
            Feature("0-0-2 start", "Doubles start at 0-0-2, so the first serving team gets only one fault."),
            Feature("Point", "Adds 1 to the serving team and swaps their left and right positions automatically."),
            Feature("Fault and side out", "Server 1 passes to Server 2. After Server 2 it's a side out and the serve goes to the other team."),
            Feature("Score call", "Large Serving – Receiving – Server # display, for example 4-2-1."),
            Feature("Undo and redo", "Full rally history. Mistakes are fixed without breaking the server order or positions."),
            Feature("Game point and wins", "Play to 11, 15 or 21 with optional win by 2, and a GAME POINT alert."),
            Feature("Midpoint reminder", "Prompt to switch ends at 6, 8 or 11."),
            Feature("Singles and doubles", "Both formats are supported.")
        )
    ),
    FeatureGroup(
        "On-court switching", Icons.Filled.SwapHoriz, Sky, listOf(
            Feature("Substitute a player", "Swap anyone on court with a player from the queue or roster, without resetting the score."),
            Feature("Swap between teams", "Exchange a Team A player with a Team B player."),
            Feature("Switch left and right", "Change court positions on either team."),
            Feature("Switch ends", "Flip which side each team is drawn on."),
            Feature("Set server", "Correct who is serving without changing the score."),
            Feature("Mini court diagram", "Live top-down court with every player's position and a glowing highlight on the server.")
        )
    ),
    FeatureGroup(
        "Players and queue", Icons.Filled.Groups, Emerald, listOf(
            Feature("Player profiles", "Name, skill rating (2.0 to 6.0) and an accent color."),
            Feature("Search", "Find any player quickly."),
            Feature("Import from .txt", "Add a whole player list at once, one name per line. Duplicates are skipped."),
            Feature("Reorder", "Move players up or down, or straight to the front."),
            Feature("Next Up", "Give a player priority for the next court."),
            Feature("Pairs", "Pair two players so they go on court as partners."),
            Feature("Shuffle", "Randomize the queue. Pairs stay together, and Undo is available."),
            Feature("Sit out / back in", "Keep a player's place in line but skip them until they're ready."),
            Feature("Resting", "Mark players who are taking a break.")
        )
    ),
    FeatureGroup(
        "Rotation after each game", Icons.Filled.Autorenew, Volt, listOf(
            Feature("All to Queue (default)", "Everyone goes to the back and the next group takes the court."),
            Feature("Winners Stay", "Winners hold the court and the next challengers come on."),
            Feature("Losers to Queue", "Winners split up and each partners with a new player."),
            Feature("Rematch", "Same teams run it back from 0-0-2."),
            Feature("Your default", "Choose which option is the big one-tap button in Settings.")
        )
    ),
    FeatureGroup(
        "History and records", Icons.Filled.History, Sky, listOf(
            Feature("Match history", "Every finished game with court, teams, score, winner, date and duration."),
            Feature("Player standings", "Wins, losses and win % for every player."),
            Feature("Save as image", "Shareable PNG of all players and recent matches."),
            Feature("Export to CSV", "All players and all matches, ready for Excel or Google Sheets.")
        )
    ),
    FeatureGroup(
        "Sharing (same Wi-Fi or hotspot)", Icons.Filled.Wifi, Emerald, listOf(
            Feature("Live scoreboard", "Others scan a QR code and watch courts, scores and the queue in their browser. No app or internet needed."),
            Feature("Multi-phone scoring", "Each court's scorer scores from their own phone with a 4-digit PIN. Every point goes through this phone, so all screens stay in sync."),
            Feature("Backup and transfer", "Save everything to one file, send it by Quick Share, Bluetooth or chat, then merge or restore it on another phone.")
        )
    ),
    FeatureGroup(
        "Built for the court", Icons.Filled.Bolt, Amber, listOf(
            Feature("Works without internet", "All data is stored on this phone and kept after restarts."),
            Feature("Outdoor-friendly design", "Dark, high-contrast screens with large one-handed buttons."),
            Feature("Haptic feedback", "Vibration for points, side outs, game point and wins."),
            Feature("Screen stays on", "The display won't sleep while you're scoring."),
            Feature("Safe updates", "New versions install over the old one without losing players or history.")
        )
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeaturesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember(context) {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (_: Exception) {
            ""
        }
    }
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
                title = { Text("Features", style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = Slate,
                    border = BorderStroke(1.dp, Volt.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Volt)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "PickleCourt",
                                style = MaterialTheme.typography.headlineMedium,
                                color = Volt,
                                modifier = Modifier.weight(1f)
                            )
                            if (version.isNotEmpty()) Pill("v$version", Volt)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Pickleball court manager, player queue and live scoring, all in one app that works without internet.",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Run several courts smoothly: manage who plays next, keep official scores, rotate players after each game and keep a record of every match.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            }
            items(GROUPS) { group -> GroupCard(group) }
        }
    }
}

@Composable
private fun GroupCard(group: FeatureGroup) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = SurfaceElevated,
        border = BorderStroke(1.dp, OutlineSoft),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(group.color.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(group.icon, null, tint = group.color, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(group.title, style = MaterialTheme.typography.titleMedium)
            }
            group.features.forEach { f ->
                Row {
                    Box(
                        Modifier
                            .padding(top = 7.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(group.color)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(f.title, style = MaterialTheme.typography.titleSmall)
                        Text(f.detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }
        }
    }
}
