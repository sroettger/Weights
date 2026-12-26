package com.tsuro.weights.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

@Entity(tableName = "coach_state")
data class CoachStateEntity(
    @PrimaryKey val id: Int = 1,
    val stateJson: String,
    val updatedAt: Long,
    val localMutationSeq: Long,
)

@Entity(tableName = "workout_logs")
data class WorkoutLogEntity(
    @PrimaryKey val id: String,
    val date: Long,
    val splitName: String,
    val totalSets: Int,
    val durationMin: Int,
    val payloadJson: String,
)

@Entity(tableName = "sync_outbox")
data class SyncOutboxEntity(
    @PrimaryKey(autoGenerate = true) val seqId: Long = 0,
    val kind: String, // "drive_state" | "google_health_workout"
    val refId: String,
    val createdAt: Long,
)

@Dao
interface WeightsDao {
    @Query("SELECT * FROM coach_state WHERE id = 1 LIMIT 1")
    suspend fun getCoachState(): CoachStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveCoachState(entity: CoachStateEntity)

    @Query("SELECT * FROM workout_logs ORDER BY date DESC LIMIT 80")
    suspend fun listWorkoutLogs(): List<WorkoutLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorkoutLogs(logs: List<WorkoutLogEntity>)

    @Query("DELETE FROM workout_logs WHERE id = :id")
    suspend fun deleteWorkoutLog(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueOutbox(entry: SyncOutboxEntity)

    @Query("DELETE FROM sync_outbox WHERE kind = :kind AND refId = :refId")
    suspend fun deleteOutboxByKey(kind: String, refId: String)

    @Query("SELECT * FROM sync_outbox ORDER BY seqId ASC LIMIT 25")
    suspend fun peekOutbox(): List<SyncOutboxEntity>

    @Query("DELETE FROM sync_outbox WHERE seqId = :seqId")
    suspend fun removeOutbox(seqId: Long)

    @Query("DELETE FROM coach_state")
    suspend fun clearState()

    @Query("DELETE FROM workout_logs")
    suspend fun clearLogs()

    @Query("DELETE FROM sync_outbox WHERE createdAt <= :cutoffMs")
    suspend fun deleteOutboxUpTo(cutoffMs: Long)

    @Query("DELETE FROM sync_outbox")
    suspend fun clearOutbox()
}

@Database(
    entities = [
        CoachStateEntity::class,
        WorkoutLogEntity::class,
        SyncOutboxEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class WeightsDatabase : RoomDatabase() {
    abstract fun dao(): WeightsDao

    companion object {
        @Volatile
        private var INSTANCE: WeightsDatabase? = null

        fun getInstance(context: Context): WeightsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WeightsDatabase::class.java,
                    "weights_coach.db",
                )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
