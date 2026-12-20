package com.picklecourt.app.ui.courts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.picklecourt.app.data.db.CourtEntity
import com.picklecourt.app.data.db.PlayerEntity
import com.picklecourt.app.data.db.SettingsEntity
import com.picklecourt.app.data.repository.PickleRepository
import com.picklecourt.app.data.repository.playerIds
import com.picklecourt.app.engine.CourtStatus
import com.picklecourt.app.engine.MatchFormat
import com.picklecourt.app.engine.MatchSession
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CourtUi(val court: CourtEntity, val session: MatchSession?) {
    val status: CourtStatus get() = session?.state?.courtStatus ?: CourtStatus.EMPTY
}

/** A player who can be put on a court: queued (with position) or idle roster. */
data class AvailablePlayer(val player: PlayerEntity, val queuePosition: Int?)

class CourtsViewModel(private val repo: PickleRepository) : ViewModel() {

    val courts: StateFlow<List<CourtUi>> =
        combine(repo.courts, repo.activeMatches) { courts, matches ->
            val byCourt = matches.associateBy { it.courtId }
            courts.map { CourtUi(it, byCourt[it.id]?.session) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Players ready to play (sitting-out players don't count). */
    val queueCount: StateFlow<Int> = repo.queue.map { q -> q.count { !it.entry.isPaused } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val settings: StateFlow<SettingsEntity> = repo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsEntity())

    val available: StateFlow<List<AvailablePlayer>> =
        combine(repo.queue, repo.players, repo.activeMatches) { queue, players, matches ->
            val onCourt = matches.flatMap { it.session.state.playerIds() }.toSet()
            val queuedIds = queue.map { it.player.id }.toSet()
            val queued = queue.mapIndexed { i, qp -> AvailablePlayer(qp.player, i + 1) }
            val roster = players
                .filter { it.id !in onCourt && it.id !in queuedIds && !it.isResting }
                .map { AvailablePlayer(it, null) }
            queued + roster
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun addCourt(name: String?) {
        viewModelScope.launch { repo.addCourt(name) }
    }

    fun renameCourt(court: CourtEntity, name: String) {
        viewModelScope.launch { repo.renameCourt(court, name) }
    }

    fun deleteCourt(court: CourtEntity) {
        viewModelScope.launch {
            repo.deleteCourt(court)
            _messages.emit("${court.name} deleted")
        }
    }

    fun discardMatch(court: CourtEntity) {
        viewModelScope.launch {
            repo.discardMatch(court.id)
            _messages.emit("Match discarded. Players returned to the front of the queue.")
        }
    }

    fun sendToCourt(courtId: Long, doubles: Boolean, onStarted: () -> Unit) {
        viewModelScope.launch {
            val format = if (doubles) MatchFormat.DOUBLES else MatchFormat.SINGLES
            if (repo.sendToCourt(courtId, format)) onStarted()
            else _messages.emit("Need ${if (doubles) 4 else 2} players in the queue")
        }
    }

    fun startCustom(
        courtId: Long,
        doubles: Boolean,
        teamA: List<Long>,
        teamB: List<Long>,
        onStarted: () -> Unit
    ) {
        viewModelScope.launch {
            val format = if (doubles) MatchFormat.DOUBLES else MatchFormat.SINGLES
            if (repo.startCustomMatch(courtId, format, teamA, teamB)) onStarted()
            else _messages.emit("Couldn't start. A player may already be on another court.")
        }
    }
}
