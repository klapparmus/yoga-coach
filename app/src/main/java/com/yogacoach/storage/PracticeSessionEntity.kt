package com.yogacoach.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.yogacoach.model.Chapter
import com.yogacoach.model.PracticeSessionRecord

@Entity(tableName = "practice_sessions")
data class PracticeSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "routine_id")
    val routineId: String,
    @ColumnInfo(name = "routine_title")
    val routineTitle: String,
    @ColumnInfo(name = "chapter")
    val chapterName: String,
    @ColumnInfo(name = "completed_at_epoch_ms")
    val completedAtEpochMs: Long,
    @ColumnInfo(name = "duration_seconds")
    val durationSeconds: Int,
    @ColumnInfo(name = "average_alignment_percent")
    val averageAlignmentPercent: Int?,
    @ColumnInfo(name = "used_camera_coach")
    val usedCameraCoach: Boolean,
)

fun PracticeSessionEntity.toDomain(): PracticeSessionRecord = PracticeSessionRecord(
    id = id,
    routineId = routineId,
    routineTitle = routineTitle,
    chapter = Chapter.entries.firstOrNull { it.name == chapterName } ?: Chapter.MORNING,
    completedAtEpochMs = completedAtEpochMs,
    durationSeconds = durationSeconds,
    averageAlignmentPercent = averageAlignmentPercent,
    usedCameraCoach = usedCameraCoach,
)

fun PracticeSessionRecord.toEntity(): PracticeSessionEntity = PracticeSessionEntity(
    id = id,
    routineId = routineId,
    routineTitle = routineTitle,
    chapterName = chapter.name,
    completedAtEpochMs = completedAtEpochMs,
    durationSeconds = durationSeconds,
    averageAlignmentPercent = averageAlignmentPercent,
    usedCameraCoach = usedCameraCoach,
)
