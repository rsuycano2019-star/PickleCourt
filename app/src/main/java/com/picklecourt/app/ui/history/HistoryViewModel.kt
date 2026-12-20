package com.picklecourt.app.ui.history

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.picklecourt.app.data.db.MatchHistoryEntity
import com.picklecourt.app.data.db.PlayerEntity
import com.picklecourt.app.data.repository.PickleRepository
import com.picklecourt.app.data.repository.PlayerRecord
import com.picklecourt.app.data.repository.playerIds
import com.picklecourt.app.util.HistoryExport
import com.picklecourt.app.util.LeaderLine
import com.picklecourt.app.util.SaveTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LeaderRow(val player: PlayerEntity, val record: PlayerRecord)

/** Result of an export, shown as a snackbar. [uri] is set when the file can be shared. */
data class ExportEvent(val message: String, val uri: Uri? = null, val mime: String = "")

class HistoryViewModel(
    private val repo: PickleRepository,
    private val appContext: Context
) : ViewModel() {

    val matches: StateFlow<List<MatchHistoryEntity>> = repo.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val leaderboard: StateFlow<List<LeaderRow>> =
        combine(repo.players, repo.playerRecords) { players, records ->
            sortLeaders(players, records)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _events = MutableSharedFlow<ExportEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ExportEvent> = _events.asSharedFlow()

    fun delete(id: Long) {
        viewModelScope.launch { repo.deleteHistory(id) }
    }

    fun clearAll() {
        viewModelScope.launch { repo.clearHistory() }
    }

    fun exportCsv() {
        if (_busy.value) return
        viewModelScope.launch {
            val list = repo.history.first()
            val players = playerLines()
            if (list.isEmpty() && players.isEmpty()) {
                _events.emit(ExportEvent("Nothing to export yet"))
                return@launch
            }
            _busy.value = true
            try {
                val result = withContext(Dispatchers.IO) {
                    val csv = HistoryExport.buildCsv(list, players)
                    HistoryExport.save(appContext, HistoryExport.csvFileName(), "text/csv", SaveTarget.DOWNLOADS) {
                        it.write(csv.toByteArray(Charsets.UTF_8))
                    }
                }
                _events.emit(
                    ExportEvent(
                        "CSV saved to ${result.location} (${players.size} players, ${list.size} matches)",
                        result.uri,
                        "text/csv"
                    )
                )
            } catch (e: Exception) {
                _events.emit(ExportEvent("CSV export failed: ${e.message ?: "unknown error"}"))
            } finally {
                _busy.value = false
            }
        }
    }

    fun exportImage() {
        if (_busy.value) return
        viewModelScope.launch {
            val list = repo.history.first()
            val leaders = playerLines()
            if (list.isEmpty() && leaders.isEmpty()) {
                _events.emit(ExportEvent("Nothing to export yet"))
                return@launch
            }
            _busy.value = true
            try {
                val result = withContext(Dispatchers.Default) {
                    val bmp = HistoryExport.renderImage(list, leaders)
                    try {
                        withContext(Dispatchers.IO) {
                            HistoryExport.save(appContext, HistoryExport.imageFileName(), "image/png", SaveTarget.PICTURES) {
                                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                            }
                        }
                    } finally {
                        bmp.recycle()
                    }
                }
                val note = if (list.size > HistoryExport.MAX_IMAGE_MATCHES)
                    " (latest ${HistoryExport.MAX_IMAGE_MATCHES} matches)" else ""
                _events.emit(ExportEvent("Image saved to ${result.location}$note", result.uri, "image/png"))
            } catch (e: Throwable) {
                _events.emit(ExportEvent("Image export failed: ${e.message ?: "unknown error"}"))
            } finally {
                _busy.value = false
            }
        }
    }

    /** Every player, ranked, with where they are right now (queue position, court, sitting out...). */
    private suspend fun playerLines(): List<LeaderLine> {
        val players = repo.players.first()
        val records = repo.playerRecords.first()
        val queue = repo.queue.first()
        val matches = repo.activeMatches.first()
        val courtNames = repo.courts.first().associate { it.id to it.name }

        val onCourt = mutableMapOf<Long, String>()
        matches.forEach { m ->
            m.session.state.playerIds().forEach { onCourt[it] = courtNames[m.courtId] ?: "Court" }
        }
        val queueStatus = mutableMapOf<Long, String>()
        var pos = 0
        queue.forEach { q ->
            queueStatus[q.player.id] = if (q.entry.isPaused) "Sitting out" else "In queue #${++pos}"
        }

        return sortLeaders(players, records).map { row ->
            val p = row.player
            LeaderLine(
                name = p.name,
                color = p.colorArgb.toInt(),
                wins = row.record.wins,
                losses = row.record.losses,
                winPct = row.record.winPct,
                skill = p.skillRating,
                status = when {
                    onCourt.containsKey(p.id) -> "On court · ${onCourt[p.id]}"
                    queueStatus.containsKey(p.id) -> queueStatus.getValue(p.id)
                    p.isResting -> "Resting"
                    else -> "Roster"
                }
            )
        }
    }

    private fun sortLeaders(players: List<PlayerEntity>, records: Map<Long, PlayerRecord>): List<LeaderRow> =
        players.map { LeaderRow(it, records[it.id] ?: PlayerRecord(it.id, 0, 0)) }
            .sortedWith(
                compareByDescending<LeaderRow> { it.record.wins }
                    .thenByDescending { it.record.winPct }
                    .thenBy { it.player.name.lowercase() }
            )
}
