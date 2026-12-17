package com.yogacoach.storage

import android.content.Context
import com.yogacoach.model.PracticePreferences
import com.yogacoach.model.PracticeSessionRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong

/**
 * Abstraction over local practice history, streak statistics, and coaching preferences
 * so ViewModels and Compose screens can be unit-tested cleanly without Room or Android context.
 */
interface PracticeDataSource {
    val sessionsFlow: Flow<List<PracticeSessionRecord>>
    val statsFlow: Flow<PracticeStats>
    val preferencesFlow: Flow<PracticePreferences>

    suspend fun recordSession(session: PracticeSessionRecord): Long
    suspend fun getAllSessionsOnce(): List<PracticeSessionRecord>
    suspend fun clearHistory()

    suspend fun setCameraCoachEnabled(enabled: Boolean)
    suspend fun setWaitUntilAligned(enabled: Boolean)
    suspend fun setSecondsPerBreath(seconds: Int)
    suspend fun setVoiceEnabled(enabled: Boolean)
    suspend fun setShowDiffOverlay(enabled: Boolean)
}

/**
 * Offline production repository combining Room persistence, [StreakCalculator],
 * and Jetpack Preferences DataStore.
 */
class PracticeRepository(
    private val dao: PracticeSessionDao,
    private val preferencesRepository: PracticePreferencesRepository,
    private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() },
    private val todayProvider: () -> LocalDate = { LocalDate.now(zoneIdProvider()) },
) : PracticeDataSource {

    override val sessionsFlow: Flow<List<PracticeSessionRecord>> =
        dao.observeAllDesc().map { entities -> entities.map { it.toDomain() } }

    override val statsFlow: Flow<PracticeStats> =
        sessionsFlow.map { sessions ->
            val zone = zoneIdProvider()
            StreakCalculator.calculateStats(
                sessions = sessions,
                zoneId = zone,
                today = todayProvider(),
            )
        }

    override val preferencesFlow: Flow<PracticePreferences> =
        preferencesRepository.preferencesFlow

    override suspend fun recordSession(session: PracticeSessionRecord): Long =
        dao.insert(session.toEntity())

    override suspend fun getAllSessionsOnce(): List<PracticeSessionRecord> =
        dao.getAllOnce().map { it.toDomain() }

    override suspend fun clearHistory() {
        dao.deleteAll()
    }

    override suspend fun setCameraCoachEnabled(enabled: Boolean) {
        preferencesRepository.setCameraCoachEnabled(enabled)
    }

    override suspend fun setWaitUntilAligned(enabled: Boolean) {
        preferencesRepository.setWaitUntilAligned(enabled)
    }

    override suspend fun setSecondsPerBreath(seconds: Int) {
        preferencesRepository.setSecondsPerBreath(seconds)
    }

    override suspend fun setVoiceEnabled(enabled: Boolean) {
        preferencesRepository.setVoiceEnabled(enabled)
    }

    override suspend fun setShowDiffOverlay(enabled: Boolean) {
        preferencesRepository.setShowDiffOverlay(enabled)
    }

    companion object {
        fun create(context: Context): PracticeRepository {
            val appContext = context.applicationContext
            val dao = PracticeDatabase.getInstance(appContext).practiceSessionDao()
            val prefs = PracticePreferencesRepository(appContext)
            return PracticeRepository(dao = dao, preferencesRepository = prefs)
        }
    }
}

/**
 * Lightweight in-memory [PracticeDataSource] implementation for Compose previews
 * and pure-JVM ViewModel unit tests.
 */
class InMemoryPracticeDataSource(
    initialSessions: List<PracticeSessionRecord> = emptyList(),
    initialPreferences: PracticePreferences = PracticePreferences(),
    private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() },
    private val todayProvider: () -> LocalDate = { LocalDate.now(zoneIdProvider()) },
) : PracticeDataSource {

    private val nextId = AtomicLong(
        (initialSessions.maxOfOrNull { it.id } ?: 0L) + 1L,
    )
    private val _sessions = MutableStateFlow(
        initialSessions.sortedWith(
            compareByDescending<PracticeSessionRecord> { it.completedAtEpochMs }
                .thenByDescending { it.id },
        ),
    )
    private val _preferences = MutableStateFlow(initialPreferences)

    override val sessionsFlow: Flow<List<PracticeSessionRecord>> = _sessions.asStateFlow()

    override val statsFlow: Flow<PracticeStats> = _sessions.map { sessions ->
        StreakCalculator.calculateStats(
            sessions = sessions,
            zoneId = zoneIdProvider(),
            today = todayProvider(),
        )
    }

    override val preferencesFlow: Flow<PracticePreferences> = _preferences.asStateFlow()

    override suspend fun recordSession(session: PracticeSessionRecord): Long {
        val assignedId = if (session.id > 0L) session.id else nextId.getAndIncrement()
        val stored = session.copy(id = assignedId)
        _sessions.update { current ->
            (current.filterNot { it.id == assignedId } + stored)
                .sortedWith(
                    compareByDescending<PracticeSessionRecord> { it.completedAtEpochMs }
                        .thenByDescending { it.id },
                )
        }
        return assignedId
    }

    override suspend fun getAllSessionsOnce(): List<PracticeSessionRecord> = _sessions.value

    override suspend fun clearHistory() {
        _sessions.value = emptyList()
    }

    override suspend fun setCameraCoachEnabled(enabled: Boolean) {
        _preferences.update { it.copy(cameraCoachEnabled = enabled) }
    }

    override suspend fun setWaitUntilAligned(enabled: Boolean) {
        _preferences.update { it.copy(waitUntilAligned = enabled) }
    }

    override suspend fun setSecondsPerBreath(seconds: Int) {
        val clamped = PracticePreferencesRepository.clampSecondsPerBreath(seconds)
        _preferences.update { it.copy(secondsPerBreath = clamped) }
    }

    override suspend fun setVoiceEnabled(enabled: Boolean) {
        _preferences.update { it.copy(voiceEnabled = enabled) }
    }

    override suspend fun setShowDiffOverlay(enabled: Boolean) {
        _preferences.update { it.copy(showDiffOverlay = enabled) }
    }
}
