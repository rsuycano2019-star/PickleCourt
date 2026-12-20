package com.picklecourt.app.data.repository

import androidx.room.withTransaction
import com.picklecourt.app.data.db.ActiveMatchEntity
import com.picklecourt.app.data.db.AppDatabase
import com.picklecourt.app.data.db.CourtEntity
import com.picklecourt.app.data.db.MatchHistoryEntity
import com.picklecourt.app.data.db.PlayerEntity
import com.picklecourt.app.data.db.QueueEntryEntity
import com.picklecourt.app.data.db.QueuedPlayer
import com.picklecourt.app.data.db.SettingsEntity
import com.picklecourt.app.engine.MatchFormat
import com.picklecourt.app.engine.MatchSession
import com.picklecourt.app.engine.MatchState
import com.picklecourt.app.engine.PickleballScoringEngine
import com.picklecourt.app.engine.PlayerSlot
import com.picklecourt.app.engine.QueueCandidate
import com.picklecourt.app.engine.QueueRotation
import com.picklecourt.app.engine.RotationMode
import com.picklecourt.app.engine.Team
import com.picklecourt.app.engine.TeamState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class PlayerRecord(val playerId: Long, val wins: Int, val losses: Int) {
    val games: Int get() = wins + losses
    val winPct: Int get() = if (games == 0) 0 else wins * 100 / games
}

fun PlayerEntity.toSlot(): PlayerSlot = PlayerSlot(id, name, colorArgb)

fun MatchState.playerIds(): List<Long> =
    (teamA.players + teamB.players).map { it.playerId }

class PickleRepository(private val db: AppDatabase) {

    private val playerDao = db.playerDao()
    private val courtDao = db.courtDao()
    private val queueDao = db.queueDao()
    private val activeMatchDao = db.activeMatchDao()
    private val historyDao = db.historyDao()
    private val settingsDao = db.settingsDao()

    // ---------------- Streams ----------------

    val players: Flow<List<PlayerEntity>> = playerDao.observeAll()
    val courts: Flow<List<CourtEntity>> = courtDao.observeAll()
    val queue: Flow<List<QueuedPlayer>> = queueDao.observeQueue()
    val activeMatches: Flow<List<ActiveMatchEntity>> = activeMatchDao.observeAll()
    val history: Flow<List<MatchHistoryEntity>> = historyDao.observeAll()
    val settings: Flow<SettingsEntity> = settingsDao.observe().map { it ?: SettingsEntity() }
    val playerRecords: Flow<Map<Long, PlayerRecord>> = history.map { computeRecords(it) }

    fun searchPlayers(query: String): Flow<List<PlayerEntity>> =
        if (query.isBlank()) playerDao.observeAll() else playerDao.search(query.trim())

    fun observeMatch(courtId: Long): Flow<ActiveMatchEntity?> = activeMatchDao.observe(courtId)

    // ---------------- Setup & settings ----------------

    suspend fun ensureDefaults() {
        if (settingsDao.get() == null) {
            settingsDao.upsert(SettingsEntity())
            if (courtDao.count() == 0) {
                courtDao.insert(CourtEntity(name = "Court 1", sortOrder = 1))
                courtDao.insert(CourtEntity(name = "Court 2", sortOrder = 2))
            }
        }
    }

    suspend fun getSettings(): SettingsEntity = settingsDao.get() ?: SettingsEntity()

    suspend fun updateSettings(transform: (SettingsEntity) -> SettingsEntity) {
        settingsDao.upsert(transform(getSettings()).copy(id = 1))
    }

    // ---------------- Players ----------------

    suspend fun addPlayer(name: String, skill: Double, color: Long, addToQueue: Boolean): Long {
        val id = playerDao.insert(
            PlayerEntity(name = name.trim(), skillRating = skill, colorArgb = color)
        )
        if (addToQueue) addToQueue(id)
        return id
    }

    /**
     * Adds many players at once (e.g. from a .txt file). Names already in the roster
     * (case-insensitive) are skipped. Returns how many were added.
     */
    suspend fun addPlayersBulk(names: List<String>, addToQueue: Boolean): Int = db.withTransaction {
        val existing = playerDao.getAllOnce().map { it.name.trim().lowercase() }.toMutableSet()
        var colorIndex = existing.size
        val newIds = mutableListOf<Long>()
        names.forEach { raw ->
            val name = raw.trim()
            if (name.isNotEmpty() && existing.add(name.lowercase())) {
                val color = BULK_COLORS[colorIndex++ % BULK_COLORS.size]
                newIds += playerDao.insert(PlayerEntity(name = name, colorArgb = color))
            }
        }
        if (addToQueue && newIds.isNotEmpty()) writeQueueOrder(queueIds() + newIds)
        newIds.size
    }

    /** Updates a player and refreshes their name/color inside any live match. */
    suspend fun updatePlayer(player: PlayerEntity) {
        db.withTransaction {
            playerDao.update(player)
            if (player.isResting) {
                writeQueueOrder(queueIds() - player.id)
            }
            val slot = player.toSlot()
            activeMatchDao.getAll().forEach { m ->
                if (player.id in m.session.state.playerIds()) {
                    val updated = m.session.mapSlots { if (it.playerId == player.id) slot else it }
                    activeMatchDao.upsert(m.copy(session = updated, updatedAt = System.currentTimeMillis()))
                }
            }
        }
    }

    suspend fun setResting(player: PlayerEntity, resting: Boolean) =
        updatePlayer(player.copy(isResting = resting))

    /** Returns false if the player is currently on a court. */
    suspend fun deletePlayer(player: PlayerEntity): Boolean = db.withTransaction {
        if (player.id in onCourtPlayerIds()) {
            false
        } else {
            playerDao.delete(player) // queue row cascades
            writeQueueOrder(queueIds())
            true
        }
    }

    suspend fun onCourtPlayerIds(): Set<Long> =
        activeMatchDao.getAll().flatMap { it.session.state.playerIds() }.toSet()

    // ---------------- Queue ----------------

    private suspend fun queueIds(): List<Long> = queueDao.getAll().map { it.playerId }

    /** Rewrites the queue to exactly this order (keeps Next Up / pair flags). Call inside a transaction. */
    private suspend fun writeQueueOrder(order: List<Long>) {
        val distinct = order.distinct()
        val existing = queueDao.getAll().associateBy { it.playerId }
        val toRemove = existing.keys - distinct.toSet()
        if (toRemove.isNotEmpty()) queueDao.removePlayers(toRemove.toList())

        val updates = mutableListOf<QueueEntryEntity>()
        distinct.forEachIndexed { index, pid ->
            val e = existing[pid]
            if (e == null) {
                queueDao.insert(QueueEntryEntity(playerId = pid, position = index))
            } else if (e.position != index) {
                updates += e.copy(position = index)
            }
        }
        if (updates.isNotEmpty()) queueDao.updateAll(updates)
    }

    suspend fun addToQueue(playerId: Long) {
        db.withTransaction {
            val ids = queueIds()
            if (playerId in ids || playerId in onCourtPlayerIds()) return@withTransaction
            val p = playerDao.getById(playerId) ?: return@withTransaction
            if (p.isResting) playerDao.update(p.copy(isResting = false))
            writeQueueOrder(ids + playerId)
        }
    }

    /** Adds every active (not resting) player who isn't queued or on a court. */
    suspend fun addAllAvailableToQueue() {
        db.withTransaction {
            val ids = queueIds()
            val onCourt = onCourtPlayerIds()
            val toAdd = playerDao.getAllOnce()
                .filter { !it.isResting && it.id !in ids && it.id !in onCourt }
                .sortedBy { it.name.lowercase() }
                .map { it.id }
            if (toAdd.isNotEmpty()) writeQueueOrder(ids + toAdd)
        }
    }

    suspend fun removeFromQueue(playerId: Long) {
        db.withTransaction { writeQueueOrder(queueIds() - playerId) }
    }

    suspend fun moveInQueue(playerId: Long, delta: Int) {
        db.withTransaction {
            val ids = queueIds().toMutableList()
            val from = ids.indexOf(playerId)
            if (from < 0) return@withTransaction
            val to = (from + delta).coerceIn(0, ids.lastIndex)
            if (from == to) return@withTransaction
            ids.add(to, ids.removeAt(from))
            writeQueueOrder(ids)
        }
    }

    suspend fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        db.withTransaction {
            val ids = queueIds().toMutableList()
            if (fromIndex !in ids.indices) return@withTransaction
            val to = toIndex.coerceIn(0, ids.lastIndex)
            ids.add(to, ids.removeAt(fromIndex))
            writeQueueOrder(ids)
        }
    }

    suspend fun moveToFront(playerId: Long) {
        db.withTransaction {
            val ids = queueIds()
            if (playerId !in ids) return@withTransaction
            writeQueueOrder(listOf(playerId) + (ids - playerId))
        }
    }

    suspend fun toggleNextUp(playerId: Long) {
        db.withTransaction {
            val e = queueDao.getAll().firstOrNull { it.playerId == playerId } ?: return@withTransaction
            queueDao.updateAll(listOf(e.copy(isNextUp = !e.isNextUp)))
        }
    }

    /** Groups two queued players as a pair and places the second right after the first. */
    suspend fun pairPlayers(firstId: Long, secondId: Long) {
        if (firstId == secondId) return
        db.withTransaction {
            val entries = queueDao.getAll()
            val a = entries.firstOrNull { it.playerId == firstId } ?: return@withTransaction
            val b = entries.firstOrNull { it.playerId == secondId } ?: return@withTransaction
            val oldTags = setOfNotNull(a.groupTag, b.groupTag)
            val cleared = entries.filter { it.groupTag != null && it.groupTag in oldTags }
                .map { it.copy(groupTag = null) }
            if (cleared.isNotEmpty()) queueDao.updateAll(cleared)

            val tag = "g${System.currentTimeMillis()}"
            val fresh = queueDao.getAll().associateBy { it.playerId }
            queueDao.updateAll(
                listOfNotNull(
                    fresh[firstId]?.copy(groupTag = tag),
                    fresh[secondId]?.copy(groupTag = tag)
                )
            )
            val ids = queueIds().toMutableList()
            ids.remove(secondId)
            ids.add(ids.indexOf(firstId) + 1, secondId)
            writeQueueOrder(ids)
        }
    }

    suspend fun unpair(playerId: Long) {
        db.withTransaction {
            val entries = queueDao.getAll()
            val tag = entries.firstOrNull { it.playerId == playerId }?.groupTag ?: return@withTransaction
            queueDao.updateAll(entries.filter { it.groupTag == tag }.map { it.copy(groupTag = null) })
        }
    }

    /**
     * Randomly reorders the queue. Paired players move together and stay side by side.
     * Returns the order from before the shuffle so it can be undone.
     */
    suspend fun shuffleQueue(): List<Long> = db.withTransaction {
        val entries = queueDao.getAll()
        val before = entries.map { it.playerId }
        val units = mutableListOf<List<Long>>()
        val seenTags = mutableSetOf<String>()
        entries.forEach { e ->
            val tag = e.groupTag
            if (tag == null) {
                units += listOf(e.playerId)
            } else if (seenTags.add(tag)) {
                units += entries.filter { it.groupTag == tag }.map { it.playerId }
            }
        }
        if (units.size > 1) {
            var shuffled = units.shuffled()
            var tries = 0
            while (shuffled == units && tries < 5) {
                shuffled = units.shuffled()
                tries++
            }
            writeQueueOrder(shuffled.flatten())
        }
        before
    }

    /** Puts the queue back in a saved order. Anyone added since keeps their place at the end. */
    suspend fun restoreQueueOrder(order: List<Long>) {
        db.withTransaction {
            val current = queueIds()
            val currentSet = current.toSet()
            val orderSet = order.toSet()
            writeQueueOrder(order.filter { it in currentSet } + current.filter { it !in orderSet })
        }
    }

    suspend fun clearQueue() = queueDao.clear()

    /** Sit out / back in: the player keeps their place but is skipped when filling courts. */
    suspend fun togglePaused(playerId: Long) {
        db.withTransaction {
            val e = queueDao.getAll().firstOrNull { it.playerId == playerId } ?: return@withTransaction
            queueDao.updateAll(listOf(e.copy(isPaused = !e.isPaused)))
        }
    }

    /** Players who can be sent to a court (sitting-out players are skipped). */
    private suspend fun queueCandidates(): List<QueueCandidate> =
        queueDao.getAll().filter { !it.isPaused }.map {
            QueueCandidate(it.playerId, it.position, it.isNextUp, it.groupTag)
        }

    // ---------------- Courts ----------------

    suspend fun addCourt(name: String?): Long {
        val order = courtDao.maxSortOrder() + 1
        val trimmed = name?.trim().orEmpty()
        val finalName = if (trimmed.isEmpty()) "Court ${courtDao.count() + 1}" else trimmed
        return courtDao.insert(CourtEntity(name = finalName, sortOrder = order))
    }

    suspend fun renameCourt(court: CourtEntity, name: String) {
        if (name.isNotBlank()) courtDao.update(court.copy(name = name.trim()))
    }

    /** Deletes a court; anyone playing on it goes back to the FRONT of the queue. */
    suspend fun deleteCourt(court: CourtEntity) {
        db.withTransaction {
            activeMatchDao.get(court.id)?.let { m ->
                writeQueueOrder(m.session.state.playerIds() + queueIds())
            }
            courtDao.delete(court)
        }
    }

    // ---------------- Matches ----------------

    /** Loads the next 4 (doubles) or 2 (singles) queued players onto an empty court. */
    suspend fun sendToCourt(courtId: Long, format: MatchFormat): Boolean = db.withTransaction {
        if (activeMatchDao.get(courtId) != null) {
            false
        } else {
            val teams = QueueRotation.fillTeams(queueCandidates(), format)
            if (teams == null) {
                false
            } else {
                startMatch(courtId, format, teams.first, teams.second, Team.A)
                true
            }
        }
    }

    /** Starts a match with hand-picked players (ids in right, left order). */
    suspend fun startCustomMatch(
        courtId: Long,
        format: MatchFormat,
        teamAIds: List<Long>,
        teamBIds: List<Long>,
        firstServing: Team = Team.A
    ): Boolean = db.withTransaction {
        val onCourt = onCourtPlayerIds()
        if (activeMatchDao.get(courtId) != null || (teamAIds + teamBIds).any { it in onCourt }) {
            false
        } else {
            startMatch(courtId, format, teamAIds, teamBIds, firstServing)
            true
        }
    }

    private suspend fun startMatch(
        courtId: Long,
        format: MatchFormat,
        teamAIds: List<Long>,
        teamBIds: List<Long>,
        firstServing: Team
    ) {
        val byId = playerDao.getByIds(teamAIds + teamBIds).associateBy { it.id }
        val aSlots = teamAIds.mapNotNull { byId[it]?.toSlot() }
        val bSlots = teamBIds.mapNotNull { byId[it]?.toSlot() }
        val s = getSettings()
        val session = PickleballScoringEngine.newMatch(
            format = format,
            teamAPlayers = aSlots,
            teamBPlayers = bSlots,
            firstServingTeam = firstServing,
            targetScore = s.targetScore,
            winByTwo = s.winByTwo
        )
        activeMatchDao.upsert(ActiveMatchEntity(courtId = courtId, session = session))
        writeQueueOrder(queueIds() - (teamAIds + teamBIds).toSet())
    }

    /**
     * Atomic read-modify-write of a court's live match. Used by the host screen and by
     * remote scorers, so taps from different phones are applied one after another on
     * the latest score and never overwrite each other. Returns null if the court has no match.
     */
    suspend fun <T> mutateMatch(
        courtId: Long,
        block: (MatchSession) -> Pair<MatchSession, T>
    ): Pair<MatchSession, T>? = db.withTransaction {
        val m = activeMatchDao.get(courtId)
        if (m == null) {
            null
        } else {
            val result = block(m.session)
            if (result.first !== m.session) {
                activeMatchDao.upsert(
                    ActiveMatchEntity(courtId = courtId, session = result.first, updatedAt = System.currentTimeMillis())
                )
            }
            result
        }
    }

    suspend fun saveSession(courtId: Long, session: MatchSession) {
        activeMatchDao.upsert(
            ActiveMatchEntity(courtId = courtId, session = session, updatedAt = System.currentTimeMillis())
        )
    }

    /** Swaps an on-court player for a queued/roster player. The outgoing player goes to the back of the queue. */
    suspend fun substitutePlayer(
        courtId: Long,
        outgoingId: Long,
        incomingId: Long,
        returnOutgoingToQueue: Boolean = true
    ): Boolean = db.withTransaction {
        val m = activeMatchDao.get(courtId)
        val incoming = playerDao.getById(incomingId)
        if (m == null || incoming == null || incomingId in onCourtPlayerIds()) {
            false
        } else {
            val updated = PickleballScoringEngine.substitute(m.session, outgoingId, incoming.toSlot())
            if (updated === m.session) {
                false
            } else {
                saveSession(courtId, updated)
                var order = queueIds() - incomingId
                if (returnOutgoingToQueue) order = order + outgoingId
                writeQueueOrder(order)
                if (incoming.isResting) playerDao.update(incoming.copy(isResting = false))
                true
            }
        }
    }

    /**
     * Saves the finished match to history, then applies the rotation.
     * If there aren't enough queued players for the next match, the court is
     * left empty and any players who would have stayed go to the FRONT of the queue.
     */
    suspend fun completeMatch(courtId: Long, mode: RotationMode): Boolean = db.withTransaction {
        val m = activeMatchDao.get(courtId)
        if (m == null || !m.session.state.isFinished) {
            false
        } else {
            val s = m.session.state
            val courtName = courtDao.getById(courtId)?.name ?: "Court"
            historyDao.insert(s.toHistory(courtName))

            val plan = QueueRotation.plan(s, mode)
            activeMatchDao.delete(courtId)
            val stayers = plan.fixedA + plan.fixedB

            if (plan.isRematch) {
                startMatch(courtId, s.format, plan.fixedA, plan.fixedB, plan.firstServing)
            } else {
                writeQueueOrder(queueIds() + plan.toQueue)
                val teams = QueueRotation.fillTeams(queueCandidates(), s.format, plan.fixedA, plan.fixedB)
                if (teams != null) {
                    startMatch(courtId, s.format, teams.first, teams.second, plan.firstServing)
                } else if (stayers.isNotEmpty()) {
                    writeQueueOrder(stayers + queueIds())
                }
            }
            true
        }
    }

    /** Cancels a match without saving history. Players return to the FRONT of the queue. */
    suspend fun discardMatch(courtId: Long) {
        db.withTransaction {
            val m = activeMatchDao.get(courtId) ?: return@withTransaction
            activeMatchDao.delete(courtId)
            writeQueueOrder(m.session.state.playerIds() + queueIds())
        }
    }

    // ---------------- History ----------------

    suspend fun deleteHistory(id: Long) = historyDao.delete(id)
    suspend fun clearHistory() = historyDao.clearAll()

    private fun MatchState.toHistory(courtName: String): MatchHistoryEntity =
        MatchHistoryEntity(
            courtName = courtName,
            format = format.name,
            teamAPlayerIds = teamA.players.map { it.playerId },
            teamBPlayerIds = teamB.players.map { it.playerId },
            teamANames = teamA.players.map { it.name },
            teamBNames = teamB.players.map { it.name },
            scoreA = teamA.score,
            scoreB = teamB.score,
            winner = winner?.name ?: "",
            targetScore = targetScore,
            winByTwo = winByTwo,
            startedAt = startedAt,
            endedAt = finishedAt ?: System.currentTimeMillis()
        )

    private fun computeRecords(history: List<MatchHistoryEntity>): Map<Long, PlayerRecord> {
        val wins = mutableMapOf<Long, Int>()
        val losses = mutableMapOf<Long, Int>()
        history.forEach { h ->
            val (w, l) = when (h.winner) {
                "A" -> h.teamAPlayerIds to h.teamBPlayerIds
                "B" -> h.teamBPlayerIds to h.teamAPlayerIds
                else -> return@forEach
            }
            w.forEach { wins[it] = (wins[it] ?: 0) + 1 }
            l.forEach { losses[it] = (losses[it] ?: 0) + 1 }
        }
        return (wins.keys + losses.keys).associateWith {
            PlayerRecord(it, wins[it] ?: 0, losses[it] ?: 0)
        }
    }
}

/** Accent colors handed out round-robin to imported players. */
private val BULK_COLORS = listOf(
    0xFFC6FF00, 0xFF10B981, 0xFF38BDF8, 0xFFFFB020, 0xFFFF5A5F,
    0xFFA78BFA, 0xFFF472B6, 0xFF2DD4BF, 0xFFFB923C, 0xFFE2E8F0
)

// ---------------- Slot mapping helpers (rename/recolor live players) ----------------

private fun TeamState.mapSlots(f: (PlayerSlot) -> PlayerSlot): TeamState =
    copy(right = right?.let(f), left = left?.let(f))

private fun MatchState.mapSlots(f: (PlayerSlot) -> PlayerSlot): MatchState =
    copy(teamA = teamA.mapSlots(f), teamB = teamB.mapSlots(f))

private fun MatchSession.mapSlots(f: (PlayerSlot) -> PlayerSlot): MatchSession =
    MatchSession(
        state = state.mapSlots(f),
        undoStack = undoStack.map { it.mapSlots(f) },
        redoStack = redoStack.map { it.mapSlots(f) }
    )
