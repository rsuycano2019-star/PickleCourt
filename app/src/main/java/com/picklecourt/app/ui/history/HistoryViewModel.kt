package com.picklecourt.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.picklecourt.app.data.db.MatchHistoryEntity
import com.picklecourt.app.data.db.PlayerEntity
import com.picklecourt.app.data.repository.PickleRepository
import com.picklecourt.app.data.repository.PlayerRecord
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LeaderRow(val player: PlayerEntity, val record: PlayerRecord)

class HistoryViewModel(private val repo: PickleRepository) : ViewModel() {

    val matches: StateFlow<List<MatchHistoryEntity>> = repo.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val leaderboard: StateFlow<List<LeaderRow>> =
        combine(repo.players, repo.playerRecords) { players, records ->
            players.map { LeaderRow(it, records[it.id] ?: PlayerRecord(it.id, 0, 0)) }
                .sortedWith(
                    compareByDescending<LeaderRow> { it.record.wins }
                        .thenByDescending { it.record.winPct }
                        .thenBy { it.player.name.lowercase() }
                )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun delete(id: Long) {
        viewModelScope.launch { repo.deleteHistory(id) }
    }

    fun clearAll() {
        viewModelScope.launch { repo.clearHistory() }
    }
}
