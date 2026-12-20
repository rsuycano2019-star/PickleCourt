package com.picklecourt.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.picklecourt.app.engine.MatchSession

@Entity(tableName = "players")
data class PlayerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val skillRating: Double = 3.0,
    val colorArgb: Long = 0xFFC6FF00,
    val isResting: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "courts")
data class CourtEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "queue_entries",
    foreignKeys = [
        ForeignKey(
            entity = PlayerEntity::class,
            parentColumns = ["id"],
            childColumns = ["playerId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["playerId"], unique = true)]
)
data class QueueEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playerId: Long,
    val position: Int,
    val isNextUp: Boolean = false,
    /** Players sharing the same non-null tag are kept together as a pair. */
    val groupTag: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    /** Sitting out: keeps their place in line but is skipped when filling courts. */
    @ColumnInfo(defaultValue = "0") val isPaused: Boolean = false
)

/** Queue row joined with its player. */
data class QueuedPlayer(
    @Embedded val entry: QueueEntryEntity,
    @Relation(parentColumn = "playerId", entityColumn = "id")
    val player: PlayerEntity
)

/** One live match per court. The full engine session (state + undo/redo) is stored as Gson JSON. */
@Entity(
    tableName = "active_matches",
    foreignKeys = [
        ForeignKey(
            entity = CourtEntity::class,
            parentColumns = ["id"],
            childColumns = ["courtId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ActiveMatchEntity(
    @PrimaryKey val courtId: Long,
    val session: MatchSession,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "match_history")
data class MatchHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courtName: String,
    val format: String,
    val teamAPlayerIds: List<Long>,
    val teamBPlayerIds: List<Long>,
    val teamANames: List<String>,
    val teamBNames: List<String>,
    val scoreA: Int,
    val scoreB: Int,
    /** "A", "B", or "" when ended early as a tie. */
    val winner: String,
    val targetScore: Int,
    val winByTwo: Boolean,
    val startedAt: Long,
    val endedAt: Long
)

@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 1,
    val targetScore: Int = 11,
    val winByTwo: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val midpointAlert: Boolean = true,
    val defaultDoubles: Boolean = true,
    /** RotationMode name shown as the main choice when a game ends. */
    @ColumnInfo(defaultValue = "'ALL_TO_QUEUE'") val defaultRotation: String = "ALL_TO_QUEUE"
)
