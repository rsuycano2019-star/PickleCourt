package com.picklecourt.app.engine

// ---------------------------------------------------------------------------
// Models (pure Kotlin, Gson-friendly: no Android deps, computed props only)
// ---------------------------------------------------------------------------

enum class MatchFormat { SINGLES, DOUBLES }

enum class Team {
    A, B;
    fun other(): Team = if (this == A) B else A
}

enum class CourtSide {
    RIGHT, LEFT;
    fun flip(): CourtSide = if (this == RIGHT) LEFT else RIGHT
}

enum class MatchStatus { IN_PROGRESS, FINISHED }

enum class CourtStatus { EMPTY, ACTIVE, GAME_POINT, FINISHED }

enum class RallyEvent { POINT, SECOND_SERVER, SIDE_OUT, MIDPOINT, GAME_POINT, GAME_OVER, IGNORED }

data class PlayerSlot(
    val playerId: Long,
    val name: String,
    val colorArgb: Long = 0xFFC6FF00
)

/** A team's two court positions. In singles only [right] is used. */
data class TeamState(
    val right: PlayerSlot? = null,
    val left: PlayerSlot? = null,
    val score: Int = 0
) {
    val players: List<PlayerSlot> get() = listOfNotNull(right, left)

    fun at(side: CourtSide): PlayerSlot? = if (side == CourtSide.RIGHT) right else left

    fun sideOf(playerId: Long?): CourtSide? = when {
        playerId == null -> null
        right?.playerId == playerId -> CourtSide.RIGHT
        left?.playerId == playerId -> CourtSide.LEFT
        else -> null
    }

    fun contains(playerId: Long?): Boolean = sideOf(playerId) != null

    fun swapSides(): TeamState = copy(right = left, left = right)

    fun replace(outgoingId: Long, incoming: PlayerSlot): TeamState = when (sideOf(outgoingId)) {
        CourtSide.RIGHT -> copy(right = incoming)
        CourtSide.LEFT -> copy(left = incoming)
        null -> this
    }

    fun partnerOf(playerId: Long?): PlayerSlot? = players.firstOrNull { it.playerId != playerId }

    val label: String get() = players.joinToString(" & ") { it.name }
}

data class MatchState(
    val format: MatchFormat,
    val teamA: TeamState,
    val teamB: TeamState,
    val servingTeam: Team,
    /** 1 or 2 in doubles; always 1 in singles. */
    val serverNumber: Int,
    val serverPlayerId: Long?,
    val targetScore: Int,
    val winByTwo: Boolean,
    /** Visual only: true = Team A is drawn at the top end. */
    val endsSwapped: Boolean = false,
    val midpointReached: Boolean = false,
    val status: MatchStatus = MatchStatus.IN_PROGRESS,
    val winner: Team? = null,
    val rallyCount: Int = 0,
    val startedAt: Long,
    val finishedAt: Long? = null
) {
    val isDoubles: Boolean get() = format == MatchFormat.DOUBLES
    val isFinished: Boolean get() = status == MatchStatus.FINISHED
    val receivingTeam: Team get() = servingTeam.other()

    fun team(t: Team): TeamState = if (t == Team.A) teamA else teamB
    fun withTeam(t: Team, s: TeamState): MatchState =
        if (t == Team.A) copy(teamA = s) else copy(teamB = s)

    val servingState: TeamState get() = team(servingTeam)
    val receivingState: TeamState get() = team(receivingTeam)

    val server: PlayerSlot? get() = servingState.players.firstOrNull { it.playerId == serverPlayerId }

    /** Singles: both players stand right on even server score, left on odd. */
    val singlesSide: CourtSide
        get() = if (servingState.score % 2 == 0) CourtSide.RIGHT else CourtSide.LEFT

    /** The side the active server is serving from. */
    val serverSide: CourtSide?
        get() = if (isDoubles) servingState.sideOf(serverPlayerId) else singlesSide

    /** "Serving - Receiving - Server#" (doubles) or "Serving - Receiving" (singles). */
    val scoreCall: String
        get() = if (isDoubles) "${servingState.score}-${receivingState.score}-$serverNumber"
        else "${servingState.score}-${receivingState.score}"

    /** 6 for 11, 8 for 15, 11 for 21. */
    val midpointScore: Int get() = (targetScore + 1) / 2

    fun isWinningScore(score: Int, opponent: Int): Boolean =
        score >= targetScore && (!winByTwo || score - opponent >= 2)

    /** Only the serving team can score, so only it can be on game point. */
    val gamePointTeam: Team?
        get() = if (!isFinished && isWinningScore(servingState.score + 1, receivingState.score))
            servingTeam else null

    val courtStatus: CourtStatus
        get() = when {
            isFinished -> CourtStatus.FINISHED
            gamePointTeam != null -> CourtStatus.GAME_POINT
            else -> CourtStatus.ACTIVE
        }
}

/** Persisted as JSON: current state plus full undo/redo snapshot stacks. */
data class MatchSession(
    val state: MatchState,
    val undoStack: List<MatchState> = emptyList(),
    val redoStack: List<MatchState> = emptyList()
) {
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
}

data class EngineResult(val session: MatchSession, val events: Set<RallyEvent>)

// ---------------------------------------------------------------------------
// Engine: pure, immutable transitions. Every mutation snapshots for undo.
// ---------------------------------------------------------------------------

object PickleballScoringEngine {

    const val MAX_HISTORY = 150

    /**
     * Doubles: team lists are [right, left]. Match starts at 0-0-2 with the
     * player on the RIGHT of the first serving team serving as "Server 2".
     */
    fun newMatch(
        format: MatchFormat,
        teamAPlayers: List<PlayerSlot>,
        teamBPlayers: List<PlayerSlot>,
        firstServingTeam: Team = Team.A,
        targetScore: Int = 11,
        winByTwo: Boolean = true,
        now: Long = System.currentTimeMillis()
    ): MatchSession {
        val needed = if (format == MatchFormat.DOUBLES) 2 else 1
        require(teamAPlayers.size >= needed && teamBPlayers.size >= needed) {
            "Need $needed player(s) per team"
        }
        val ids = (teamAPlayers.take(needed) + teamBPlayers.take(needed)).map { it.playerId }
        require(ids.toSet().size == ids.size) { "A player cannot be on court twice" }

        val teamA = buildTeam(teamAPlayers, format)
        val teamB = buildTeam(teamBPlayers, format)
        val serving = if (firstServingTeam == Team.A) teamA else teamB

        val state = MatchState(
            format = format,
            teamA = teamA,
            teamB = teamB,
            servingTeam = firstServingTeam,
            serverNumber = if (format == MatchFormat.DOUBLES) 2 else 1,
            serverPlayerId = serving.right?.playerId,
            targetScore = targetScore,
            winByTwo = winByTwo,
            startedAt = now
        )
        return MatchSession(state)
    }

    private fun buildTeam(players: List<PlayerSlot>, format: MatchFormat): TeamState =
        if (format == MatchFormat.DOUBLES) TeamState(right = players[0], left = players[1])
        else TeamState(right = players[0])

    private fun commit(session: MatchSession, next: MatchState): MatchSession =
        if (next == session.state) session
        else MatchSession(
            state = next,
            undoStack = (session.undoStack + session.state).takeLast(MAX_HISTORY),
            redoStack = emptyList()
        )

    // ---------------- Rally outcomes ----------------

    /** Serving team wins the rally: +1 point, and in doubles the serving pair swaps L/R. */
    fun servingTeamWinsRally(
        session: MatchSession,
        now: Long = System.currentTimeMillis()
    ): EngineResult {
        val s = session.state
        if (s.isFinished) return EngineResult(session, setOf(RallyEvent.IGNORED))

        var scored = s.servingState.copy(score = s.servingState.score + 1)
        if (s.isDoubles) scored = scored.swapSides()

        var next = s.withTeam(s.servingTeam, scored).copy(rallyCount = s.rallyCount + 1)
        val events = linkedSetOf(RallyEvent.POINT)

        if (next.isWinningScore(scored.score, next.receivingState.score)) {
            next = next.copy(status = MatchStatus.FINISHED, winner = s.servingTeam, finishedAt = now)
            events += RallyEvent.GAME_OVER
        } else {
            if (!next.midpointReached && scored.score >= next.midpointScore) {
                next = next.copy(midpointReached = true)
                events += RallyEvent.MIDPOINT
            }
            if (next.gamePointTeam != null) events += RallyEvent.GAME_POINT
        }
        return EngineResult(commit(session, next), events)
    }

    /**
     * Receiving team wins the rally (fault):
     *  - Doubles Server 1 -> Server 2 (partner serves, positions unchanged)
     *  - Doubles Server 2 (incl. opening 0-0-2) or Singles -> SIDE OUT; new team's
     *    RIGHT-side player becomes Server 1.
     */
    fun receivingTeamWinsRally(session: MatchSession): EngineResult {
        val s = session.state
        if (s.isFinished) return EngineResult(session, setOf(RallyEvent.IGNORED))

        val events = linkedSetOf<RallyEvent>()
        var next = if (s.isDoubles && s.serverNumber == 1) {
            val partner = s.servingState.partnerOf(s.serverPlayerId)
            events += RallyEvent.SECOND_SERVER
            s.copy(serverNumber = 2, serverPlayerId = partner?.playerId ?: s.serverPlayerId)
        } else {
            val newTeam = s.receivingTeam
            val ns = s.team(newTeam)
            events += RallyEvent.SIDE_OUT
            s.copy(
                servingTeam = newTeam,
                serverNumber = 1,
                serverPlayerId = (ns.right ?: ns.left)?.playerId
            )
        }
        next = next.copy(rallyCount = s.rallyCount + 1)
        if (next.gamePointTeam != null) events += RallyEvent.GAME_POINT
        return EngineResult(commit(session, next), events)
    }

    // ---------------- Undo / Redo ----------------

    fun undo(session: MatchSession): MatchSession {
        val prev = session.undoStack.lastOrNull() ?: return session
        return MatchSession(
            state = prev,
            undoStack = session.undoStack.dropLast(1),
            redoStack = (session.redoStack + session.state).takeLast(MAX_HISTORY)
        )
    }

    fun redo(session: MatchSession): MatchSession {
        val next = session.redoStack.lastOrNull() ?: return session
        return MatchSession(
            state = next,
            undoStack = (session.undoStack + session.state).takeLast(MAX_HISTORY),
            redoStack = session.redoStack.dropLast(1)
        )
    }

    // ---------------- On-court switching (no score reset) ----------------

    /** Replace an on-court player with someone from the queue/roster. Incoming takes the same L/R spot. */
    fun substitute(session: MatchSession, outgoingPlayerId: Long, incoming: PlayerSlot): MatchSession {
        val s = session.state
        if (s.teamA.contains(incoming.playerId) || s.teamB.contains(incoming.playerId)) return session
        val team = when {
            s.teamA.contains(outgoingPlayerId) -> Team.A
            s.teamB.contains(outgoingPlayerId) -> Team.B
            else -> return session
        }
        val next = s.withTeam(team, s.team(team).replace(outgoingPlayerId, incoming))
        return commit(session, repairServer(s, next))
    }

    /** Swap a Team A player with a Team B player; each takes the other's L/R position. */
    fun swapBetweenTeams(session: MatchSession, teamAPlayerId: Long, teamBPlayerId: Long): MatchSession {
        val s = session.state
        val aSlot = s.teamA.players.firstOrNull { it.playerId == teamAPlayerId } ?: return session
        val bSlot = s.teamB.players.firstOrNull { it.playerId == teamBPlayerId } ?: return session
        val next = s.copy(
            teamA = s.teamA.replace(teamAPlayerId, bSlot),
            teamB = s.teamB.replace(teamBPlayerId, aSlot)
        )
        return commit(session, repairServer(s, next))
    }

    /** Swap Left/Right positions on one team (doubles only). Server identity is kept. */
    fun switchCourtSides(session: MatchSession, team: Team): MatchSession {
        val s = session.state
        if (!s.isDoubles) return session
        return commit(session, s.withTeam(team, s.team(team).swapSides()))
    }

    /** Flip which end of the visual court each team is drawn on. */
    fun switchEnds(session: MatchSession): MatchSession {
        val s = session.state
        return commit(session, s.copy(endsSwapped = !s.endsSwapped))
    }

    /** Manual correction: set serving team, server and server number. */
    fun setServer(session: MatchSession, team: Team, playerId: Long, serverNumber: Int): MatchSession {
        val s = session.state
        if (!s.team(team).contains(playerId)) return session
        return commit(
            session,
            s.copy(
                servingTeam = team,
                serverPlayerId = playerId,
                serverNumber = if (s.isDoubles) serverNumber.coerceIn(1, 2) else 1
            )
        )
    }

    /** End a match early. Winner = higher score, or null on a tie. */
    fun finishEarly(session: MatchSession, now: Long = System.currentTimeMillis()): MatchSession {
        val s = session.state
        if (s.isFinished) return session
        val winner = when {
            s.teamA.score > s.teamB.score -> Team.A
            s.teamB.score > s.teamA.score -> Team.B
            else -> null
        }
        return commit(session, s.copy(status = MatchStatus.FINISHED, winner = winner, finishedAt = now))
    }

    /** Keep the serve with the serving team when its server leaves via sub/swap. */
    private fun repairServer(before: MatchState, after: MatchState): MatchState {
        if (after.servingState.contains(after.serverPlayerId)) return after
        val side = before.servingState.sideOf(before.serverPlayerId) ?: CourtSide.RIGHT
        val replacement = after.servingState.at(side) ?: after.servingState.players.firstOrNull()
        return after.copy(serverPlayerId = replacement?.playerId)
    }
}
