package com.yogacoach.storage

import com.yogacoach.model.PracticeSessionRecord
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

data class PracticeStats(
    val currentStreakDays: Int,
    val totalSessions: Int,
    val totalMinutes: Int,
    val averageAlignmentPercent: Int?,
    val cameraSessionsCount: Int = 0,
)

/**
 * Pure-Kotlin calculator for daily practice streaks and summary metrics.
 * Accepts explicit [zoneId] and [today] parameters for deterministic unit testing.
 */
object StreakCalculator {

    fun calculateStats(
        sessions: List<PracticeSessionRecord>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zoneId),
    ): PracticeStats {
        if (sessions.isEmpty()) {
            return PracticeStats(
                currentStreakDays = 0,
                totalSessions = 0,
                totalMinutes = 0,
                averageAlignmentPercent = null,
                cameraSessionsCount = 0,
            )
        }

        val streakDays = calculateStreakDays(
            sessions = sessions,
            zoneId = zoneId,
            today = today,
        )
        val totalSeconds = sessions.sumOf { it.durationSeconds.coerceAtLeast(0) }
        val totalMinutes = totalSeconds / 60

        val cameraAlignments = sessions.mapNotNull { record ->
            if (record.usedCameraCoach) {
                record.averageAlignmentPercent?.coerceIn(0, 100)
            } else {
                null
            }
        }
        val avgAlignment = if (cameraAlignments.isEmpty()) {
            null
        } else {
            cameraAlignments.average().roundToInt()
        }

        return PracticeStats(
            currentStreakDays = streakDays,
            totalSessions = sessions.size,
            totalMinutes = totalMinutes,
            averageAlignmentPercent = avgAlignment,
            cameraSessionsCount = cameraAlignments.size,
        )
    }

    /**
     * Counts consecutive local calendar days with at least one completed session,
     * anchored at [today] if practiced today, or [today] minus 1 day if the streak
     * is still active from yesterday. Multiple sessions on the same calendar day
     * count as a single streak day.
     */
    fun calculateStreakDays(
        sessions: List<PracticeSessionRecord>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zoneId),
    ): Int {
        if (sessions.isEmpty()) return 0

        val practiceDays: Set<LocalDate> = sessions
            .map { Instant.ofEpochMilli(it.completedAtEpochMs).atZone(zoneId).toLocalDate() }
            .filter { !it.isAfter(today) }
            .toSet()

        val anchorDay = when {
            today in practiceDays -> today
            today.minusDays(1) in practiceDays -> today.minusDays(1)
            else -> return 0
        }

        var streak = 0
        var cursor = anchorDay
        while (cursor in practiceDays) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }
}
