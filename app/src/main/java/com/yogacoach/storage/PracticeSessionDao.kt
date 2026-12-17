package com.yogacoach.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PracticeSessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: PracticeSessionEntity): Long

    @Query("SELECT * FROM practice_sessions ORDER BY completed_at_epoch_ms DESC, id DESC")
    fun observeAllDesc(): Flow<List<PracticeSessionEntity>>

    @Query("SELECT * FROM practice_sessions ORDER BY completed_at_epoch_ms DESC, id DESC")
    suspend fun getAllOnce(): List<PracticeSessionEntity>

    @Query("DELETE FROM practice_sessions")
    suspend fun deleteAll()
}
