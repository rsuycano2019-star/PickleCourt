package com.picklecourt.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/** Whole-table reads and writes used by backup export / restore. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM players")
    suspend fun players(): List<PlayerEntity>

    @Query("SELECT * FROM courts")
    suspend fun courts(): List<CourtEntity>

    @Query("SELECT * FROM queue_entries")
    suspend fun queue(): List<QueueEntryEntity>

    @Query("SELECT * FROM active_matches")
    suspend fun matches(): List<ActiveMatchEntity>

    @Query("SELECT * FROM match_history")
    suspend fun history(): List<MatchHistoryEntity>

    @Query("SELECT * FROM settings WHERE id = 1")
    suspend fun settings(): SettingsEntity?

    @Query("DELETE FROM active_matches")
    suspend fun clearMatches()

    @Query("DELETE FROM queue_entries")
    suspend fun clearQueue()

    @Query("DELETE FROM match_history")
    suspend fun clearHistory()

    @Query("DELETE FROM courts")
    suspend fun clearCourts()

    @Query("DELETE FROM players")
    suspend fun clearPlayers()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlayers(items: List<PlayerEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCourts(items: List<CourtEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQueue(items: List<QueueEntryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMatches(items: List<ActiveMatchEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(items: List<MatchHistoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSettings(item: SettingsEntity)
}
