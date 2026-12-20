package com.picklecourt.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.picklecourt.app.engine.CourtSide
import com.picklecourt.app.engine.MatchState
import com.picklecourt.app.engine.Team
import com.picklecourt.app.ui.theme.*

private val CourtSurface = Color(0xFF1C3554)
private val KitchenSurface = Color(0xFF244870)
private val CourtLine = Color(0xCCFFFFFF)

fun teamColor(team: Team): Color = if (team == Team.A) TeamAColor else TeamBColor

/**
 * Top-down court. The bottom team faces up (their Right = screen right);
 * the top team faces down (their Right = screen left). The active server
 * glows gold. Team A is at the bottom unless ends are switched.
 */
@Composable
fun MiniCourt(state: MatchState, modifier: Modifier = Modifier) {
    val topTeam = if (state.endsSwapped) Team.A else Team.B
    val bottomTeam = topTeam.other()

    val transition = rememberInfiniteTransition(label = "serveGlow")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse"
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(CourtSurface)
            .border(2.dp, CourtLine, RoundedCornerShape(18.dp))
            .padding(4.dp)
    ) {
        HalfCourt(state, topTeam, facingDown = true, pulse = pulse, modifier = Modifier.weight(1f))
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .background(Color.White)
        )
        HalfCourt(state, bottomTeam, facingDown = false, pulse = pulse, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TeamLabel(state: MatchState, team: Team) {
    Text(
        text = "TEAM ${team.name}  ·  ${state.team(team).score}",
        color = teamColor(team),
        fontSize = 11.sp,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp),
        maxLines = 1
    )
}

@Composable
private fun HalfCourt(
    state: MatchState,
    team: Team,
    facingDown: Boolean,
    pulse: Float,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth()) {
        if (facingDown) TeamLabel(state, team) else Kitchen()
        Row(
            Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val screenLeft = if (facingDown) CourtSide.RIGHT else CourtSide.LEFT
            PositionCell(state, team, screenLeft, pulse, Modifier.weight(1f).fillMaxHeight())
            Box(
                Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(CourtLine)
            )
            PositionCell(state, team, screenLeft.flip(), pulse, Modifier.weight(1f).fillMaxHeight())
        }
        if (facingDown) Kitchen() else TeamLabel(state, team)
    }
}

@Composable
private fun Kitchen() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
            .background(KitchenSurface),
        contentAlignment = Alignment.Center
    ) {
        Text("KITCHEN", fontSize = 9.sp, color = Color.White.copy(alpha = 0.45f))
    }
}

@Composable
private fun PositionCell(
    state: MatchState,
    team: Team,
    side: CourtSide,
    pulse: Float,
    modifier: Modifier = Modifier
) {
    val ts = state.team(team)
    val player = if (state.isDoubles) ts.at(side)
    else if (side == state.singlesSide) ts.right else null

    val isServer = player != null &&
        !state.isFinished &&
        state.servingTeam == team &&
        player.playerId == state.serverPlayerId

    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .padding(4.dp)
            .clip(shape)
            .background(if (isServer) ServeGold.copy(alpha = 0.10f + 0.18f * pulse) else Color.Transparent)
            .border(
                width = if (isServer) 2.dp else 1.dp,
                color = if (isServer) ServeGold.copy(alpha = pulse) else Color.White.copy(alpha = 0.12f),
                shape = shape
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (side == CourtSide.RIGHT) "RIGHT" else "LEFT",
                fontSize = 9.sp,
                color = TextSecondary
            )
            if (player != null) {
                Spacer(Modifier.height(2.dp))
                PlayerAvatar(player.name, player.colorArgb.toColor(), size = 30.dp)
                Text(
                    player.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                if (isServer) {
                    Text(
                        if (state.isDoubles) "● SERVING · S${state.serverNumber}" else "● SERVING",
                        fontSize = 10.sp,
                        color = ServeGold
                    )
                }
            } else {
                Text("—", color = TextMuted)
            }
        }
    }
}
