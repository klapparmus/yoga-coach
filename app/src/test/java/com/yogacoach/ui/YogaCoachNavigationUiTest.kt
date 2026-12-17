package com.yogacoach.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.yogacoach.model.Chapter
import com.yogacoach.model.PracticePreferences
import com.yogacoach.model.PracticeSessionRecord
import com.yogacoach.storage.InMemoryPracticeDataSource
import com.yogacoach.ui.navigation.YogaCoachApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class YogaCoachNavigationUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun homeScreen_rendersFiveChapterTabsAndSwitchesSignatureRoutines() {
        val repository = InMemoryPracticeDataSource()
        composeRule.setContent {
            YogaCoachApp(repository = repository)
        }

        // Verify all 5 chapter tabs exist and display their chapter names, switching signature routines cleanly.
        composeRule.onNodeWithTag("chapter_tab_MORNING").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Morning", ignoreCase = true).assertIsDisplayed()
        composeRule.onNodeWithText("Sun Salutation A", ignoreCase = true).assertIsDisplayed()

        composeRule.onNodeWithTag("chapter_tab_AFTERNOON").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Midday Pick-Me-Up", ignoreCase = true).assertIsDisplayed()

        composeRule.onNodeWithTag("chapter_tab_EVENING").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Evening Unwind", ignoreCase = true).assertIsDisplayed()

        composeRule.onNodeWithTag("chapter_tab_DETOX").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Detox & Twist Flow", ignoreCase = true).assertIsDisplayed()

        composeRule.onNodeWithTag("chapter_tab_RESTORE").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Soulful Self-Care", ignoreCase = true).assertIsDisplayed()
    }

    @Test
    fun posesTab_searchesSanskritNameAndOpensPoseDetailWithStepsAndTips() {
        val repository = InMemoryPracticeDataSource()
        composeRule.setContent {
            YogaCoachApp(repository = repository)
        }

        // Navigate to Poses tab.
        composeRule.onNodeWithTag("nav_tab_poses").performClick()

        // Search by Sanskrit term "Svanasana".
        composeRule.onNodeWithTag("pose_search_field").performTextInput("Svanasana")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pose_library_list")
            .performScrollToNode(hasTestTag("library_pose_downward_facing_dog"))
        composeRule.onNodeWithText("Downward-Facing Dog").assertIsDisplayed()
        composeRule.onNodeWithText("Adho Mukha Svanasana").assertIsDisplayed()

        // Open Pose Detail and verify numbered steps and alignment tips.
        composeRule.onNodeWithTag("library_pose_downward_facing_dog").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Downward-Facing Dog").assertIsDisplayed()
        composeRule.onNodeWithText("STEP-BY-STEP").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(
            "Start in Plank Pose or on hands and knees with fingers spread wide.",
        ).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("ALIGNMENT TIPS").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(
            "Prioritize a long spine over flat heels; bend your knees slightly whenever needed.",
        ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun routinePreview_persistsWaitUntilAlignedToggleAndSixSecondBreathPace() {
        val repository = InMemoryPracticeDataSource(
            initialPreferences = PracticePreferences(
                cameraCoachEnabled = true,
                waitUntilAligned = true,
                secondsPerBreath = 5,
            ),
        )
        composeRule.setContent {
            YogaCoachApp(repository = repository)
        }

        // Open featured Morning Routine Preview.
        composeRule.onNodeWithTag("home_routine_card").performClick()
        composeRule.waitForIdle()

        // Toggle "Wait Until Aligned for Timer" off and select 6s breath pace.
        composeRule.onNodeWithTag("pref_wait_aligned_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("pref_pace_6").performScrollTo().performClick()
        composeRule.waitForIdle()

        val saved = runBlocking { repository.preferencesFlow.first() }
        assertFalse(saved.waitUntilAligned)
        assertEquals(6, saved.secondsPerBreath)
    }

    @Test
    fun progressTab_showsEmptyStateWhenNoSessionsLogged() {
        val repository = InMemoryPracticeDataSource(initialSessions = emptyList())
        composeRule.setContent {
            YogaCoachApp(repository = repository)
        }

        composeRule.onNodeWithTag("nav_tab_progress").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Ready for your first practice").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Start Morning Practice").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun progressTab_rendersStreakAndSessionHistoryWhenPopulated() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 17)
        val todayEpoch = today.atTime(8, 30).atZone(zone).toInstant().toEpochMilli()
        val yesterdayEpoch = today.minusDays(1).atTime(19, 15).atZone(zone).toInstant().toEpochMilli()

        val repository = InMemoryPracticeDataSource(
            initialSessions = listOf(
                PracticeSessionRecord(
                    id = 1L,
                    routineId = "morning_sun_salutation_a",
                    routineTitle = "Sun Salutation A",
                    chapter = Chapter.MORNING,
                    completedAtEpochMs = todayEpoch,
                    durationSeconds = 600,
                    averageAlignmentPercent = 91,
                    usedCameraCoach = true,
                ),
                PracticeSessionRecord(
                    id = 2L,
                    routineId = "evening_unwind",
                    routineTitle = "Evening Unwind",
                    chapter = Chapter.EVENING,
                    completedAtEpochMs = yesterdayEpoch,
                    durationSeconds = 1080,
                    averageAlignmentPercent = null,
                    usedCameraCoach = false,
                ),
            ),
            zoneIdProvider = { zone },
            todayProvider = { today },
        )

        composeRule.setContent {
            YogaCoachApp(repository = repository)
        }

        composeRule.onNodeWithTag("nav_tab_progress").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("2 days streak").assertIsDisplayed()

        composeRule.onNodeWithTag("progress_history_list")
            .performScrollToNode(hasTestTag("history_session_1"))
        composeRule.onNodeWithText("Sun Salutation A").assertIsDisplayed()
        composeRule.onNodeWithText("91% aligned").assertIsDisplayed()

        composeRule.onNodeWithTag("progress_history_list")
            .performScrollToNode(hasTestTag("history_session_2"))
        composeRule.onNodeWithText("Evening Unwind").assertIsDisplayed()
        composeRule.onNodeWithText("Audio Only").assertIsDisplayed()
    }
}
