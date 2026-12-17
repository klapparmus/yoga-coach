package com.yogacoach.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.yogacoach.model.PracticePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.practicePreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "yoga_coach_preferences",
)

/**
 * Jetpack Preferences DataStore repository backing offline practice coaching preferences.
 * Accepts an explicit [DataStore] for deterministic unit testing and provides a
 * [Context] constructor for Android runtime usage.
 */
class PracticePreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {
    constructor(context: Context) : this(context.applicationContext.practicePreferencesDataStore)

    val preferencesFlow: Flow<PracticePreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            PracticePreferences(
                cameraCoachEnabled = prefs[KEY_CAMERA_COACH_ENABLED] ?: DEFAULT_CAMERA_COACH_ENABLED,
                waitUntilAligned = prefs[KEY_WAIT_UNTIL_ALIGNED] ?: DEFAULT_WAIT_UNTIL_ALIGNED,
                secondsPerBreath = clampSecondsPerBreath(
                    prefs[KEY_SECONDS_PER_BREATH] ?: DEFAULT_SECONDS_PER_BREATH,
                ),
                voiceEnabled = prefs[KEY_VOICE_ENABLED] ?: DEFAULT_VOICE_ENABLED,
                showDiffOverlay = prefs[KEY_SHOW_DIFF_OVERLAY] ?: DEFAULT_SHOW_DIFF_OVERLAY,
            )
        }

    suspend fun setCameraCoachEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_CAMERA_COACH_ENABLED] = enabled
        }
    }

    suspend fun setWaitUntilAligned(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_WAIT_UNTIL_ALIGNED] = enabled
        }
    }

    suspend fun setSecondsPerBreath(seconds: Int) {
        val clamped = clampSecondsPerBreath(seconds)
        dataStore.edit { prefs ->
            prefs[KEY_SECONDS_PER_BREATH] = clamped
        }
    }

    suspend fun setVoiceEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_VOICE_ENABLED] = enabled
        }
    }

    suspend fun setShowDiffOverlay(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_SHOW_DIFF_OVERLAY] = enabled
        }
    }

    companion object {
        private val KEY_CAMERA_COACH_ENABLED = booleanPreferencesKey("camera_coach_enabled")
        private val KEY_WAIT_UNTIL_ALIGNED = booleanPreferencesKey("wait_until_aligned")
        private val KEY_SECONDS_PER_BREATH = intPreferencesKey("seconds_per_breath")
        private val KEY_VOICE_ENABLED = booleanPreferencesKey("voice_enabled")
        private val KEY_SHOW_DIFF_OVERLAY = booleanPreferencesKey("show_diff_overlay")

        private const val DEFAULT_CAMERA_COACH_ENABLED = true
        private const val DEFAULT_WAIT_UNTIL_ALIGNED = true
        private const val DEFAULT_SECONDS_PER_BREATH = 5
        private const val DEFAULT_VOICE_ENABLED = true
        private const val DEFAULT_SHOW_DIFF_OVERLAY = true

        const val MIN_SECONDS_PER_BREATH = 4
        const val MAX_SECONDS_PER_BREATH = 6

        fun clampSecondsPerBreath(seconds: Int): Int =
            seconds.coerceIn(MIN_SECONDS_PER_BREATH, MAX_SECONDS_PER_BREATH)
    }
}
