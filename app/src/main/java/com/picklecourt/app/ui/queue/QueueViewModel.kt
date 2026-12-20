package com.picklecourt.app.ui.queue

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import com.picklecourt.app.data.db.PlayerEntity
import com.picklecourt.app.data.db.QueuedPlayer
import com.picklecourt.app.data.repository.PickleRepository
import com.picklecourt.app.data.repository.PlayerRecord
import com.picklecourt.app.data.repository.playerIds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class OnCourtPlayer(val player: PlayerEntity, val courtName: String)

private val LIST_MARKER = Regex("""^\s*(\d+\s*[.)\-:]\s*|[-*•·]\s*)""")

/**
 * One name per line. Strips "1." / "2)" / "-" / "•" style prefixes, trims spaces,
 * drops blank lines and duplicates (case-insensitive), and caps each name at 40 characters.
 */
fun parseNames(text: String): List<String> {
    val seen = mutableSetOf<String>()
    return text.removePrefix("\uFEFF")
        .lines()
        .map { it.replace(LIST_MARKER, "").replace(Regex("\\s+"), " ").trim().take(40) }
        .filter { it.isNotEmpty() && seen.add(it.lowercase()) }
}

data class QueueUiState(
    val queue: List<QueuedPlayer> = emptyList(),
    val fullQueueSize: Int = 0,
    val sittingOutCount: Int = 0,
    val queueIndex: Map<Long, Int> = emptyMap(),
    val partnerNames: Map<Long, String> = emptyMap(),
    val onCourt: List<OnCourtPlayer> = emptyList(),
    val roster: List<PlayerEntity> = emptyList(),
    val records: Map<Long, PlayerRecord> = emptyMap(),
    val totalPlayers: Int = 0
)

/** Names found in a .txt file, before the user confirms the import. */
data class ImportPreview(val newNames: List<String>, val alreadyInRoster: Int)

class QueueViewModel(
    private val repo: PickleRepository,
    private val appContext: Context
) : ViewModel() {

    private val _importPreview = MutableStateFlow<ImportPreview?>(null)
    val importPreview: StateFlow<ImportPreview?> = _importPreview.asStateFlow()

    /** Reads a picked .txt file: one name per line; numbering/bullets and blank lines are ignored. */
    fun readImportFile(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readBytes()
                        if (bytes.size > 1_000_000) error("File is too large (max 1 MB)")
                        String(bytes, Charsets.UTF_8)
                    } ?: error("Couldn't open the file")
                }
                val parsed = parseNames(text)
                if (parsed.isEmpty()) {
                    _messages.emit("No names found. Put one name per line in the .txt file.")
                    return@launch
                }
                val existing = repo.players.first().map { it.name.trim().lowercase() }.toSet()
                val fresh = parsed.filter { it.lowercase() !in existing }
                _importPreview.value = ImportPreview(fresh, parsed.size - fresh.size)
            } catch (e: Exception) {
                _messages.emit("Couldn't read the file: ${e.message ?: "unknown error"}")
            }
        }
    }

    fun confirmImport(addToQueue: Boolean) {
        val preview = _importPreview.value ?: return
        _importPreview.value = null
        viewModelScope.launch {
            val added = repo.addPlayersBulk(preview.newNames, addToQueue)
            _messages.emit(
                "Added $added player${if (added == 1) "" else "s"}" +
                    if (addToQueue && added > 0) " to the roster and queue" else ""
            )
        }
    }

    fun cancelImport() {
        _importPreview.value = null
    }

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val onCourtNames: Flow<Map<Long, String>> =
        combine(repo.activeMatches, repo.courts) { matches, courts ->
            val names = courts.associate { it.id to it.name }
            val result = mutableMapOf<Long, String>()
            matches.forEach { m ->
                m.session.state.playerIds().forEach { result[it] = names[m.courtId] ?: "Court" }
            }
            result.toMap()
        }

    val ui: StateFlow<QueueUiState> =
        combine(repo.queue, repo.players, onCourtNames, repo.playerRecords, _query) { queue, players, onCourt, records, q ->
            val needle = q.trim().lowercase()
            fun matches(p: PlayerEntity) = needle.isEmpty() || p.name.lowercase().contains(needle)

            val queuedIds = queue.map { it.player.id }.toSet()
            val partners = mutableMapOf<Long, String>()
            queue.filter { it.entry.groupTag != null }
                .groupBy { it.entry.groupTag }
                .values
                .forEach { group ->
                    if (group.size >= 2) {
                        partners[group[0].player.id] = group[1].player.name
                        partners[group[1].player.id] = group[0].player.name
                    }
                }

            QueueUiState(
                queue = queue.filter { matches(it.player) },
                fullQueueSize = queue.size,
                sittingOutCount = queue.count { it.entry.isPaused },
                queueIndex = queue.mapIndexed { i, qp -> qp.player.id to i }.toMap(),
                partnerNames = partners,
                onCourt = players.filter { it.id in onCourt && matches(it) }
                    .map { OnCourtPlayer(it, onCourt[it.id] ?: "Court") },
                roster = players.filter { it.id !in onCourt && it.id !in queuedIds && matches(it) },
                records = records,
                totalPlayers = players.size
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), QueueUiState())

    fun setQuery(q: String) {
        _query.value = q
    }

    fun savePlayer(
        initial: PlayerEntity?,
        name: String,
        skill: Double,
        color: Long,
        resting: Boolean,
        addToQueue: Boolean
    ) {
        viewModelScope.launch {
            if (initial == null) {
                repo.addPlayer(name, skill, color, addToQueue)
            } else {
                repo.updatePlayer(
                    initial.copy(name = name.trim(), skillRating = skill, colorArgb = color, isResting = resting)
                )
            }
        }
    }

    fun deletePlayer(p: PlayerEntity) {
        viewModelScope.launch {
            if (!repo.deletePlayer(p)) {
                _messages.emit("${p.name} is on a court. Finish the match or sub them out first.")
            }
        }
    }

    fun toggleResting(p: PlayerEntity) {
        viewModelScope.launch { repo.setResting(p, !p.isResting) }
    }

    fun addToQueue(id: Long) {
        viewModelScope.launch { repo.addToQueue(id) }
    }

    fun addAllAvailable() {
        viewModelScope.launch {
            repo.addAllAvailableToQueue()
            _messages.emit("All available players added to the queue")
        }
    }

    fun remove(id: Long) {
        viewModelScope.launch { repo.removeFromQueue(id) }
    }

    fun moveUp(id: Long) {
        viewModelScope.launch { repo.moveInQueue(id, -1) }
    }

    fun moveDown(id: Long) {
        viewModelScope.launch { repo.moveInQueue(id, 1) }
    }

    fun moveToFront(id: Long) {
        viewModelScope.launch { repo.moveToFront(id) }
    }

    fun togglePaused(id: Long) {
        viewModelScope.launch { repo.togglePaused(id) }
    }

    fun toggleNextUp(id: Long) {
        viewModelScope.launch { repo.toggleNextUp(id) }
    }

    fun pair(a: Long, b: Long) {
        viewModelScope.launch { repo.pairPlayers(a, b) }
    }

    fun unpair(id: Long) {
        viewModelScope.launch { repo.unpair(id) }
    }

    private val _shuffled = MutableSharedFlow<List<Long>>(extraBufferCapacity = 2)
    /** Emits the pre-shuffle order after each shuffle, for the Undo action. */
    val shuffled: SharedFlow<List<Long>> = _shuffled.asSharedFlow()

    fun shuffleQueue() {
        viewModelScope.launch {
            if (ui.value.fullQueueSize < 2) {
                _messages.emit("Need at least 2 players in the queue to shuffle")
                return@launch
            }
            val before = repo.shuffleQueue()
            _shuffled.emit(before)
        }
    }

    fun restoreQueueOrder(order: List<Long>) {
        viewModelScope.launch { repo.restoreQueueOrder(order) }
    }

    fun clearQueue() {
        viewModelScope.launch { repo.clearQueue() }
    }
}
