package com.picklecourt.app.ui.scoring

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.picklecourt.app.data.db.ActiveMatchEntity
import com.picklecourt.app.data.db.SettingsEntity
import com.picklecourt.app.data.repository.PickleRepository
import com.picklecourt.app.data.repository.playerIds
import com.picklecourt.app.engine.MatchSession
import com.picklecourt.app.engine.PickleballScoringEngine
import com.picklecourt.app.engine.RallyEvent
import com.picklecourt.app.engine.RotationMode
import com.picklecourt.app.engine.Team
import com.picklecourt.app.ui.courts.AvailablePlayer
import com.picklecourt.app.util.Haptics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class ScoringAlert { MIDPOINT }

class LiveScoringViewModel(
    private val repo: PickleRepository,
    private val haptics: Haptics,
    val courtId: Long
) : ViewModel() {

    /** In-memory source of truth for instant taps; persisted in order through [writeMutex]. */
    private val _session = MutableStateFlow<MatchSession?>(null)
    val session: StateFlow<MatchSession?> = _session.asStateFlow()

    private val _closed = MutableStateFlow(false)
    val closed: StateFlow<Boolean> = _closed.asStateFlow()

    private val _alert = MutableStateFlow<ScoringAlert?>(null)
    val alert: StateFlow<ScoringAlert?> = _alert.asStateFlow()

    val courtName: StateFlow<String> = repo.courts
        .map { list -> list.firstOrNull { it.id == courtId }?.name ?: "Court" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "Court")

    val settings: StateFlow<SettingsEntity> = repo.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsEntity())

    val subCandidates: StateFlow<List<AvailablePlayer>> =
        combine(repo.queue, repo.players, repo.activeMatches) { queue, players, matches ->
            val onCourt = matches.flatMap { it.session.state.playerIds() }.toSet()
            val queuedIds = queue.map { it.player.id }.toSet()
            queue.mapIndexed { i, qp -> AvailablePlayer(qp.player, i + 1) } +
                players.filter { it.id !in onCourt && it.id !in queuedIds && !it.isResting }
                    .map { AvailablePlayer(it, null) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var pendingWrites = 0
    private val writeMutex = Mutex()

    init {
        viewModelScope.launch {
            repo.observeMatch(courtId).collect { entity ->
                if (pendingWrites == 0) {
                    _session.value = entity?.session
                    if (entity == null) _closed.value = true
                }
            }
        }
    }

    private fun apply(next: MatchSession) {
        if (next === _session.value) return
        _session.value = next
        pendingWrites++
        viewModelScope.launch {
            try {
                writeMutex.withLock { repo.saveSession(courtId, next) }
            } finally {
                pendingWrites--
            }
        }
    }

    // ---------------- Rally controls ----------------

    fun pointForServingTeam() {
        val s = _session.value ?: return
        val result = PickleballScoringEngine.servingTeamWinsRally(s)
        apply(result.session)
        handleEvents(result.events)
    }

    fun rallyForReceivingTeam() {
        val s = _session.value ?: return
        val result = PickleballScoringEngine.receivingTeamWinsRally(s)
        apply(result.session)
        handleEvents(result.events)
    }

    private fun handleEvents(events: Set<RallyEvent>) {
        haptics.forEvents(events)
        if (RallyEvent.MIDPOINT in events && settings.value.midpointAlert) {
            _alert.value = ScoringAlert.MIDPOINT
        }
    }

    fun dismissAlert() {
        _alert.value = null
    }

    // ---------------- Undo / Redo ----------------

    fun undo() {
        val s = _session.value ?: return
        apply(PickleballScoringEngine.undo(s))
        haptics.tap()
    }

    fun redo() {
        val s = _session.value ?: return
        apply(PickleballScoringEngine.redo(s))
        haptics.tap()
    }

    // ---------------- Switching ----------------

    fun switchCourtSides(team: Team) {
        val s = _session.value ?: return
        apply(PickleballScoringEngine.switchCourtSides(s, team))
        haptics.tap()
    }

    fun switchEnds() {
        val s = _session.value ?: return
        apply(PickleballScoringEngine.switchEnds(s))
        haptics.tap()
    }

    fun swapBetweenTeams(teamAPlayerId: Long, teamBPlayerId: Long) {
        val s = _session.value ?: return
        apply(PickleballScoringEngine.swapBetweenTeams(s, teamAPlayerId, teamBPlayerId))
        haptics.tap()
    }

    fun setServer(team: Team, playerId: Long, serverNumber: Int) {
        val s = _session.value ?: return
        apply(PickleballScoringEngine.setServer(s, team, playerId, serverNumber))
        haptics.tap()
    }

    fun finishEarly() {
        val s = _session.value ?: return
        apply(PickleballScoringEngine.finishEarly(s))
        haptics.win()
    }

    fun substitute(outgoingId: Long, incomingId: Long) {
        viewModelScope.launch {
            pendingWrites++
            try {
                writeMutex.withLock { repo.substitutePlayer(courtId, outgoingId, incomingId) }
                _session.value = repo.observeMatch(courtId).first()?.session
            } finally {
                pendingWrites--
            }
            haptics.tap()
        }
    }

    // ---------------- End of match ----------------

    fun completeMatch(mode: RotationMode) {
        viewModelScope.launch {
            pendingWrites++
            var entity: ActiveMatchEntity? = null
            try {
                writeMutex.withLock { repo.completeMatch(courtId, mode) }
                entity = repo.observeMatch(courtId).first()
            } finally {
                pendingWrites--
            }
            _session.value = entity?.session
            haptics.tap()
            if (entity == null) _closed.value = true
        }
    }

    fun discardMatch() {
        viewModelScope.launch {
            pendingWrites++
            try {
                writeMutex.withLock { repo.discardMatch(courtId) }
            } finally {
                pendingWrites--
            }
            _session.value = null
            _closed.value = true
        }
    }
}
