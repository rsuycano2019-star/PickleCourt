package com.picklecourt.app.data.repository

import androidx.room.withTransaction
import com.google.gson.Gson
import com.picklecourt.app.data.db.ActiveMatchEntity
import com.picklecourt.app.data.db.AppDatabase
import com.picklecourt.app.data.db.CourtEntity
import com.picklecourt.app.data.db.MatchHistoryEntity
import com.picklecourt.app.data.db.PlayerEntity
import com.picklecourt.app.data.db.QueueEntryEntity
import com.picklecourt.app.data.db.SettingsEntity

/** Everything in the app, as one JSON file. */
data class BackupData(
    val app: String = BACKUP_APP_ID,
    val format: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val players: List<PlayerEntity> = emptyList(),
    val courts: List<CourtEntity> = emptyList(),
    val queue: List<QueueEntryEntity> = emptyList(),
    val activeMatches: List<ActiveMatchEntity> = emptyList(),
    val history: List<MatchHistoryEntity> = emptyList(),
    val settings: SettingsEntity? = null
)

data class MergeResult(val playersAdded: Int, val matchesAdded: Int)

const val BACKUP_APP_ID = "PickleCourt"

class BackupManager(private val db: AppDatabase) {

    private val dao = db.backupDao()
    private val gson = Gson()

    suspend fun export(): BackupData = db.withTransaction {
        BackupData(
            players = dao.players(),
            courts = dao.courts(),
            queue = dao.queue(),
            activeMatches = dao.matches(),
            history = dao.history(),
            settings = dao.settings()
        )
    }

    fun toJson(data: BackupData): String = gson.toJson(data)

    /** Parses a backup file. Throws with a readable message if it isn't a PickleCourt backup. */
    fun parse(json: String): BackupData {
        val data = try {
            gson.fromJson(json.removePrefix("\uFEFF"), BackupData::class.java)
        } catch (e: Exception) {
            null
        }
        if (data == null || data.app != BACKUP_APP_ID || data.players == null) {
            error("This isn't a PickleCourt backup file")
        }
        // Gson can leave missing lists as null; normalise them.
        return data.copy(
            players = data.players ?: emptyList(),
            courts = data.courts ?: emptyList(),
            queue = data.queue ?: emptyList(),
            activeMatches = data.activeMatches ?: emptyList(),
            history = data.history ?: emptyList()
        )
    }

    /** Replaces ALL data on this phone with the backup. */
    suspend fun restore(data: BackupData) {
        db.withTransaction {
            dao.clearMatches()
            dao.clearQueue()
            dao.clearHistory()
            dao.clearCourts()
            dao.clearPlayers()
            dao.insertPlayers(data.players)
            dao.insertCourts(data.courts)
            val playerIds = data.players.map { it.id }.toSet()
            val courtIds = data.courts.map { it.id }.toSet()
            dao.insertQueue(data.queue.filter { it.playerId in playerIds })
            dao.insertMatches(data.activeMatches.filter { it.courtId in courtIds })
            dao.insertHistory(data.history)
            data.settings?.let { dao.insertSettings(it.copy(id = 1)) }
        }
    }

    /**
     * Adds players this phone doesn't have yet (matched by name) and matches that
     * aren't already in history. Courts, queue and live matches here stay as they are.
     */
    suspend fun merge(data: BackupData): MergeResult = db.withTransaction {
        val byName = dao.players().associate { it.name.trim().lowercase() to it.id }.toMutableMap()
        val idMap = mutableMapOf<Long, Long>()
        var playersAdded = 0
        data.players.forEach { p ->
            val key = p.name.trim().lowercase()
            val existing = byName[key]
            if (existing != null) {
                idMap[p.id] = existing
            } else {
                val newId = db.playerDao().insert(p.copy(id = 0, isResting = false))
                idMap[p.id] = newId
                byName[key] = newId
                playersAdded++
            }
        }

        fun key(h: MatchHistoryEntity) = "${h.startedAt}|${h.endedAt}|${h.scoreA}|${h.scoreB}"
        val have = dao.history().map { key(it) }.toMutableSet()
        val toAdd = data.history.filter { have.add(key(it)) }.map { h ->
            h.copy(
                id = 0,
                teamAPlayerIds = h.teamAPlayerIds.map { idMap[it] ?: -1L },
                teamBPlayerIds = h.teamBPlayerIds.map { idMap[it] ?: -1L }
            )
        }
        if (toAdd.isNotEmpty()) dao.insertHistory(toAdd)
        MergeResult(playersAdded, toAdd.size)
    }
}
