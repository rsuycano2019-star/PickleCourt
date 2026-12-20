package com.picklecourt.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PlayerDao {
    @Query("SELECT * FROM players ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<PlayerEntity>>

    @Query("SELECT * FROM players WHERE name LIKE '%' || :query || '%' ORDER BY name COLLATE NOCASE")
    fun search(query: String): Flow<List<PlayerEntity>>

    @Query("SELECT * FROM players WHERE id = :id")
    suspend fun getById(id: Long): PlayerEntity?

    @Query("SELECT * FROM players WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<PlayerEntity>

    @Query("SELECT * FROM players ORDER BY name COLLATE NOCASE")
    suspend fun getAllOnce(): List<PlayerEntity>

    @Insert
    suspend fun insert(player: PlayerEntity): Long

    @Update
    suspend fun update(player: PlayerEntity)

    @Delete
    suspend fun delete(player: PlayerEntity)
}

@Dao
interface CourtDao {
    @Query("SELECT * FROM courts ORDER BY sortOrder, id")
    fun observeAll(): Flow<List<CourtEntity>>

    @Query("SELECT * FROM courts WHERE id = :id")
    suspend fun getById(id: Long): CourtEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM courts")
    suspend fun maxSortOrder(): Int

    @Query("SELECT COUNT(*) FROM courts")
    suspend fun count(): Int

    @Insert
    suspend fun insert(court: CourtEntity): Long

    @Update
    suspend fun update(court: CourtEntity)

    @Delete
    suspend fun delete(court: CourtEntity)
}

@Dao
interface QueueDao {
    @Transaction
    @Query("SELECT * FROM queue_entries ORDER BY position, id")
    fun observeQueue(): Flow<List<QueuedPlayer>>

    @Query("SELECT * FROM queue_entries ORDER BY position, id")
    suspend fun getAll(): List<QueueEntryEntity>

    @Query("SELECT COALESCE(MAX(position), -1) FROM queue_entries")
    suspend fun maxPosition(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entry: QueueEntryEntity): Long

    @Update
    suspend fun updateAll(entries: List<QueueEntryEntity>)

    @Query("DELETE FROM queue_entries WHERE playerId IN (:playerIds)")
    suspend fun removePlayers(playerIds: List<Long>)

    @Query("DELETE FROM queue_entries")
    suspend fun clear()
}

@Dao
interface ActiveMatchDao {
    @Query("SELECT * FROM active_matches")
    fun observeAll(): Flow<List<ActiveMatchEntity>>

    @Query("SELECT * FROM active_matches WHERE courtId = :courtId")
    fun observe(courtId: Long): Flow<ActiveMatchEntity?>

    @Query("SELECT * FROM active_matches WHERE courtId = :courtId")
    suspend fun get(courtId: Long): ActiveMatchEntity?

    @Query("SELECT * FROM active_matches")
    suspend fun getAll(): List<ActiveMatchEntity>

    @Upsert
    suspend fun upsert(match: ActiveMatchEntity)

    @Query("DELETE FROM active_matches WHERE courtId = :courtId")
    suspend fun delete(courtId: Long)
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM match_history ORDER BY endedAt DESC")
    fun observeAll(): Flow<List<MatchHistoryEntity>>

    @Insert
    suspend fun insert(entry: MatchHistoryEntity): Long

    @Query("DELETE FROM match_history WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM match_history")
    suspend fun clearAll()
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 1")
    fun observe(): Flow<SettingsEntity?>

    @Query("SELECT * FROM settings WHERE id = 1")
    suspend fun get(): SettingsEntity?

    @Upsert
    suspend fun upsert(settings: SettingsEntity)
}
