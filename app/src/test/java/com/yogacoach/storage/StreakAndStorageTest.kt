package com.yogacoach.storage

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.yogacoach.model.Chapter
import com.yogacoach.model.PracticePreferences
import com.yogacoach.model.PracticeSessionRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StreakAndStorageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: PracticeDatabase
    private lateinit var dao: PracticeSessionDao
    private lateinit var dataStoreScope: CoroutineScope

    private val utc: ZoneId = ZoneId.of("UTC")
    private val fixedToday: LocalDate = LocalDate.of(2026, 5, 20)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, PracticeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.practiceSessionDao()
        dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }

    @After
    fun tearDown() {
        database.close()
        dataStoreScope.cancel()
    }

    private fun epochAt(date: LocalDate, hour: Int = 8, zoneId: ZoneId = utc): Long =
        date.atTime(hour, 0).atZone(zoneId).toInstant().toEpochMilli()

    private fun session(
        date: LocalDate,
        hour: Int = 8,
        durationSeconds: Int = 600,
        alignment: Int? = 88,
        usedCamera: Boolean = alignment != null,
        chapter: Chapter = Chapter.MORNING,
        routineId: String = "morning_sun_salutation_a",
        routineTitle: String = "Sun Salutation A",
        zoneId: ZoneId = utc,
    ): PracticeSessionRecord = PracticeSessionRecord(
        routineId = routineId,
        routineTitle = routineTitle,
        chapter = chapter,
        completedAtEpochMs = epochAt(date, hour, zoneId),
        durationSeconds = durationSeconds,
        averageAlignmentPercent = alignment,
        usedCameraCoach = usedCamera,
    )

    @Test
    fun emptySessionsProduceZeroStreakAndNullAlignment() {
        val stats = StreakCalculator.calculateStats(
            sessions = emptyList(),
            zoneId = utc,
            today = fixedToday,
        )
        assertEquals(0, stats.currentStreakDays)
        assertEquals(0, stats.totalSessions)
        assertEquals(0, stats.totalMinutes)
        assertNull(stats.averageAlignmentPercent)
        assertEquals(0, stats.cameraSessionsCount)
    }

    @Test
    fun singleSessionTodayCountsAsOneDayStreak() {
        val stats = StreakCalculator.calculateStats(
            sessions = listOf(session(fixedToday, durationSeconds = 720, alignment = 91)),
            zoneId = utc,
            today = fixedToday,
        )
        assertEquals(1, stats.currentStreakDays)
        assertEquals(1, stats.totalSessions)
        assertEquals(12, stats.totalMinutes)
        assertEquals(91, stats.averageAlignmentPercent)
    }

    @Test
    fun singleSessionYesterdayKeepsActiveOneDayStreak() {
        val stats = StreakCalculator.calculateStats(
            sessions = listOf(session(fixedToday.minusDays(1), alignment = 84)),
            zoneId = utc,
            today = fixedToday,
        )
        assertEquals(1, stats.currentStreakDays)
    }

    @Test
    fun consecutiveDaysCountStopsAtFirstGap() {
        val sessions = listOf(
            session(fixedToday),
            session(fixedToday.minusDays(1)),
            session(fixedToday.minusDays(2)),
            // Gap on minusDays(3)
            session(fixedToday.minusDays(4)),
            session(fixedToday.minusDays(5)),
        )
        val streak = StreakCalculator.calculateStreakDays(
            sessions = sessions,
            zoneId = utc,
            today = fixedToday,
        )
        assertEquals(3, streak)
    }

    @Test
    fun missedYesterdayAndTodayResetsStreakToZero() {
        val sessions = listOf(
            session(fixedToday.minusDays(2)),
            session(fixedToday.minusDays(3)),
            session(fixedToday.minusDays(4)),
        )
        val streak = StreakCalculator.calculateStreakDays(
            sessions = sessions,
            zoneId = utc,
            today = fixedToday,
        )
        assertEquals(0, streak)
    }

    @Test
    fun multipleSessionsOnSameDayCountAsSingleStreakDay() {
        val sessions = listOf(
            session(fixedToday, hour = 7, durationSeconds = 600),
            session(fixedToday, hour = 13, durationSeconds = 720),
            session(fixedToday, hour = 20, durationSeconds = 900),
            session(fixedToday.minusDays(1), hour = 8, durationSeconds = 600),
            session(fixedToday.minusDays(1), hour = 19, durationSeconds = 600),
        )
        val stats = StreakCalculator.calculateStats(
            sessions = sessions,
            zoneId = utc,
            today = fixedToday,
        )
        assertEquals(2, stats.currentStreakDays)
        assertEquals(5, stats.totalSessions)
        assertEquals((600 + 720 + 900 + 600 + 600) / 60, stats.totalMinutes)
    }

    @Test
    fun averageAlignmentIgnoresAudioOnlyNullSessions() {
        val sessions = listOf(
            session(fixedToday, hour = 7, durationSeconds = 600, alignment = 80, usedCamera = true),
            session(fixedToday, hour = 12, durationSeconds = 600, alignment = null, usedCamera = false),
            session(fixedToday.minusDays(1), hour = 8, durationSeconds = 600, alignment = 90, usedCamera = true),
            session(fixedToday.minusDays(1), hour = 21, durationSeconds = 600, alignment = null, usedCamera = false),
        )
        val stats = StreakCalculator.calculateStats(
            sessions = sessions,
            zoneId = utc,
            today = fixedToday,
        )
        assertEquals(85, stats.averageAlignmentPercent)
        assertEquals(2, stats.cameraSessionsCount)
        assertEquals(4, stats.totalSessions)
        assertEquals(40, stats.totalMinutes)

        val audioOnlyStats = StreakCalculator.calculateStats(
            sessions = listOf(
                session(fixedToday, alignment = null, usedCamera = false),
            ),
            zoneId = utc,
            today = fixedToday,
        )
        assertNull(audioOnlyStats.averageAlignmentPercent)
        assertEquals(0, audioOnlyStats.cameraSessionsCount)
    }

    @Test
    fun streakUsesInjectedLocalTimezoneCalendarDays() {
        val pacific = ZoneId.of("America/Los_Angeles")
        // 2026-05-20 02:00 UTC is 2026-05-19 19:00 Pacific (yesterday in Pacific!)
        val lateUtcSession = session(
            date = LocalDate.of(2026, 5, 20),
            hour = 2,
            zoneId = utc,
        )
        val todayPacificSession = session(
            date = LocalDate.of(2026, 5, 20),
            hour = 9,
            zoneId = pacific,
        )
        val streakPacific = StreakCalculator.calculateStreakDays(
            sessions = listOf(lateUtcSession, todayPacificSession),
            zoneId = pacific,
            today = LocalDate.of(2026, 5, 20),
        )
        assertEquals(2, streakPacific)
    }

    @Test
    fun roomDaoPersistsQueriesInDescendingOrderAndClears() = runBlocking {
        val older = session(
            date = fixedToday.minusDays(1),
            hour = 9,
            durationSeconds = 900,
            alignment = null,
            usedCamera = false,
            chapter = Chapter.RESTORE,
            routineId = "restore_soulful_self_care",
            routineTitle = "Soulful Self-Care",
        )
        val newer = session(
            date = fixedToday,
            hour = 7,
            durationSeconds = 600,
            alignment = 93,
            usedCamera = true,
            chapter = Chapter.MORNING,
            routineId = "morning_sun_salutation_a",
            routineTitle = "Sun Salutation A",
        )

        val id1 = dao.insert(older.toEntity())
        val id2 = dao.insert(newer.toEntity())
        assertTrue(id1 > 0L)
        assertTrue(id2 > 0L)

        val once = dao.getAllOnce().map { it.toDomain() }
        assertEquals(2, once.size)
        assertEquals("morning_sun_salutation_a", once[0].routineId)
        assertEquals(Chapter.MORNING, once[0].chapter)
        assertEquals(93, once[0].averageAlignmentPercent)
        assertTrue(once[0].usedCameraCoach)

        assertEquals("restore_soulful_self_care", once[1].routineId)
        assertEquals(Chapter.RESTORE, once[1].chapter)
        assertNull(once[1].averageAlignmentPercent)
        assertFalse(once[1].usedCameraCoach)

        val observed = dao.observeAllDesc().first().map { it.toDomain() }
        assertEquals(once, observed)

        dao.deleteAll()
        assertTrue(dao.getAllOnce().isEmpty())
    }

    @Test
    fun preferencesRepositoryPersistsValuesAndClampsSecondsPerBreath() = runBlocking {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { tempFolder.newFile("prefs_test.preferences_pb") },
        )
        val repo = PracticePreferencesRepository(dataStore)

        val defaults = repo.preferencesFlow.first()
        assertEquals(PracticePreferences(), defaults)

        repo.setCameraCoachEnabled(false)
        repo.setWaitUntilAligned(false)
        repo.setVoiceEnabled(false)
        repo.setShowDiffOverlay(false)
        repo.setSecondsPerBreath(2) // Should clamp to 4

        val updatedLow = repo.preferencesFlow.first()
        assertFalse(updatedLow.cameraCoachEnabled)
        assertFalse(updatedLow.waitUntilAligned)
        assertFalse(updatedLow.voiceEnabled)
        assertFalse(updatedLow.showDiffOverlay)
        assertEquals(4, updatedLow.secondsPerBreath)

        repo.setSecondsPerBreath(6)
        assertEquals(6, repo.preferencesFlow.first().secondsPerBreath)

        repo.setSecondsPerBreath(15) // Should clamp to 6
        assertEquals(6, repo.preferencesFlow.first().secondsPerBreath)

        repo.setSecondsPerBreath(5)
        assertEquals(5, repo.preferencesFlow.first().secondsPerBreath)
    }

    @Test
    fun practiceRepositoryFacadeCombinesRoomStatsAndPreferences() = runBlocking {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { tempFolder.newFile("facade_prefs.preferences_pb") },
        )
        val repository = PracticeRepository(
            dao = dao,
            preferencesRepository = PracticePreferencesRepository(dataStore),
            zoneIdProvider = { utc },
            todayProvider = { fixedToday },
        )

        repository.recordSession(session(fixedToday.minusDays(1), durationSeconds = 720, alignment = 82))
        repository.recordSession(session(fixedToday, durationSeconds = 600, alignment = 92))
        repository.recordSession(session(fixedToday, hour = 19, durationSeconds = 480, alignment = null, usedCamera = false))

        val stats = repository.statsFlow.first()
        assertEquals(2, stats.currentStreakDays)
        assertEquals(3, stats.totalSessions)
        assertEquals(30, stats.totalMinutes)
        assertEquals(87, stats.averageAlignmentPercent)

        repository.setSecondsPerBreath(4)
        assertEquals(4, repository.preferencesFlow.first().secondsPerBreath)

        repository.clearHistory()
        assertEquals(0, repository.statsFlow.first().totalSessions)
    }

    @Test
    fun inMemoryPracticeDataSourceSupportsViewModelTesting() = runBlocking {
        val dataSource = InMemoryPracticeDataSource(
            zoneIdProvider = { utc },
            todayProvider = { fixedToday },
        )
        dataSource.recordSession(session(fixedToday, durationSeconds = 600, alignment = 95))
        dataSource.setWaitUntilAligned(false)
        dataSource.setSecondsPerBreath(9)

        assertEquals(1, dataSource.statsFlow.first().currentStreakDays)
        assertEquals(95, dataSource.statsFlow.first().averageAlignmentPercent)
        assertFalse(dataSource.preferencesFlow.first().waitUntilAligned)
        assertEquals(6, dataSource.preferencesFlow.first().secondsPerBreath)
    }
}
