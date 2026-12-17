package com.yogacoach.catalog

import androidx.compose.ui.graphics.Color
import com.yogacoach.model.Chapter
import com.yogacoach.model.JointAngleRule
import com.yogacoach.model.LandmarkType
import com.yogacoach.model.Point2D
import com.yogacoach.ui.theme.AlignedEmerald
import com.yogacoach.ui.theme.ChapterPalettes
import com.yogacoach.ui.theme.HudDarkGlass
import com.yogacoach.ui.theme.MisalignedCoral
import com.yogacoach.ui.theme.SilhouetteNavy
import com.yogacoach.ui.theme.TextPrimary
import com.yogacoach.ui.theme.TextSecondary
import com.yogacoach.ui.theme.WarningAmber
import com.yogacoach.ui.theme.palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.acos
import kotlin.math.hypot

class YogaCatalogTest {

    @Test
    fun allFiveChaptersHaveSignatureRoutinesWithExpectedMetadata() {
        assertEquals(5, YogaCatalog.allRoutines.size)

        for (chapter in Chapter.entries) {
            val routine = YogaCatalog.routineForChapter(chapter)
            assertEquals(chapter, routine.chapter)
            assertEquals(routine, YogaCatalog.routineById(routine.id))
            assertTrue("Routine ${routine.id} must have non-blank title", routine.title.isNotBlank())
            assertTrue("Routine ${routine.id} must have non-blank subtitle", routine.subtitle.isNotBlank())
            assertTrue("Routine ${routine.id} must have positive minutes", routine.estimatedMinutes > 0)
            assertTrue("Routine ${routine.id} must have positive rounds", routine.rounds > 0)
            routine.steps.forEachIndexed { index, step ->
                assertEquals(
                    "Routine ${routine.id} step numbers must be sequential",
                    index + 1,
                    step.stepNumber,
                )
                assertTrue("Step breaths must be positive", step.breaths > 0)
                assertTrue("Step transition cue must be non-blank", step.transitionCue.isNotBlank())
            }
        }

        val morning = YogaCatalog.routineById("morning_sun_salutation_a")!!
        assertEquals("Sun Salutation A", morning.title)
        assertEquals(12, morning.steps.size)
        assertEquals(5, morning.rounds)
        assertEquals(10, morning.estimatedMinutes)

        val afternoon = YogaCatalog.routineById("afternoon_midday_pick_me_up")!!
        assertEquals("Midday Pick-Me-Up", afternoon.title)
        assertEquals(8, afternoon.steps.size)
        assertEquals(1, afternoon.rounds)
        assertEquals(12, afternoon.estimatedMinutes)

        val evening = YogaCatalog.routineById("evening_unwind")!!
        assertEquals("Evening Unwind", evening.title)
        assertEquals(10, evening.steps.size)
        assertEquals(1, evening.rounds)
        assertEquals(18, evening.estimatedMinutes)

        val detox = YogaCatalog.routineById("detox_twist_flow")!!
        assertEquals("Detox & Twist Flow", detox.title)
        assertEquals(8, detox.steps.size)
        assertEquals(1, detox.rounds)
        assertEquals(14, detox.estimatedMinutes)

        val restore = YogaCatalog.routineById("restore_soulful_self_care")!!
        assertEquals("Soulful Self-Care", restore.title)
        assertEquals(10, restore.steps.size)
        assertEquals(1, restore.rounds)
        assertEquals(15, restore.estimatedMinutes)
    }

    @Test
    fun catalogContainsAtLeast28UniquePosesAcrossAllChaptersAndAccurateFloorFlags() {
        val poses = YogaCatalog.allPoses
        assertTrue("Expected at least 28 poses, found ${poses.size}", poses.size >= 28)

        val uniqueIds = poses.map { it.id }.toSet()
        assertEquals("All pose IDs must be unique", poses.size, uniqueIds.size)

        for (chapter in Chapter.entries) {
            val chapterPoses = YogaCatalog.posesForChapter(chapter)
            assertTrue(
                "Chapter $chapter should have at least 5 poses, found ${chapterPoses.size}",
                chapterPoses.size >= 5,
            )
            assertTrue(chapterPoses.all { it.chapter == chapter })
        }

        val expectedFloorLowVisIds = setOf(
            "corpse",
            "prone_corpse",
            "bridge",
            "reclined_butterfly",
            "eye_of_the_needle",
            "happy_baby",
            "childs_pose",
            "cobra",
            "locust",
            "bow",
            "pigeon",
        )
        val actualFloorLowVisIds = poses.filter { it.floorLowVisibility }.map { it.id }.toSet()
        assertEquals(expectedFloorLowVisIds, actualFloorLowVisIds)
    }

    @Test
    fun everyRoutineStepAndPoseInstructionReferencesValidCatalogPoses() {
        for (routine in YogaCatalog.allRoutines) {
            for (step in routine.steps) {
                assertNotNull(
                    "Routine ${routine.id} step ${step.stepNumber} references unknown poseId '${step.poseId}'",
                    YogaCatalog.poseById(step.poseId),
                )
            }
        }

        for (pose in YogaCatalog.allPoses) {
            assertTrue("Pose ${pose.id} englishName blank", pose.englishName.isNotBlank())
            assertTrue("Pose ${pose.id} sanskritName blank", pose.sanskritName.isNotBlank())
            assertTrue("Pose ${pose.id} defaultBreaths must be positive", pose.defaultBreaths > 0)
            assertTrue("Pose ${pose.id} holdDurationLabel blank", pose.holdDurationLabel.isNotBlank())
            assertTrue(
                "Pose ${pose.id} should have 2..3 numbered steps",
                pose.steps.size in 2..3,
            )
            pose.steps.forEachIndexed { index, instruction ->
                assertEquals(index + 1, instruction.stepNumber)
                assertTrue(instruction.instruction.isNotBlank())
                assertNotNull(
                    "Pose ${pose.id} step ${instruction.stepNumber} silhouettePoseKey '${instruction.silhouettePoseKey}' not in catalog",
                    YogaCatalog.poseById(instruction.silhouettePoseKey),
                )
            }
            assertTrue(
                "Pose ${pose.id} should have 2..3 alignment tips",
                pose.alignmentTips.size in 2..3,
            )
            assertTrue(pose.alignmentTips.all { it.isNotBlank() })
        }
    }

    @Test
    fun everyPoseHasValidNormalizedCanonicalSkeletonAndSilhouetteBounds() {
        val requiredLandmarks = LandmarkType.entries.toSet()

        for (pose in YogaCatalog.allPoses) {
            val sk = pose.canonicalSkeleton
            assertTrue(
                "Pose ${pose.id} missing landmarks: ${requiredLandmarks - sk.keys}",
                sk.keys.containsAll(requiredLandmarks),
            )

            for ((lm, pt) in sk) {
                assertFalse("Pose ${pose.id} landmark $lm has NaN x", pt.x.isNaN())
                assertFalse("Pose ${pose.id} landmark $lm has NaN y", pt.y.isNaN())
                assertTrue("Pose ${pose.id} landmark $lm has infinite coord", pt.x.isFinite() && pt.y.isFinite())
            }

            val lHip = sk.getValue(LandmarkType.LEFT_HIP)
            val rHip = sk.getValue(LandmarkType.RIGHT_HIP)
            val lSh = sk.getValue(LandmarkType.LEFT_SHOULDER)
            val rSh = sk.getValue(LandmarkType.RIGHT_SHOULDER)

            val hipMidX = (lHip.x + rHip.x) * 0.5f
            val hipMidY = (lHip.y + rHip.y) * 0.5f
            assertEquals("Pose ${pose.id} hipMidX must be ~0", 0f, hipMidX, 0.005f)
            assertEquals("Pose ${pose.id} hipMidY must be ~0", 0f, hipMidY, 0.005f)

            val shMidX = (lSh.x + rSh.x) * 0.5f
            val shMidY = (lSh.y + rSh.y) * 0.5f
            val torsoLen = hypot((shMidX - hipMidX).toDouble(), (shMidY - hipMidY).toDouble()).toFloat()
            assertEquals("Pose ${pose.id} torso length must be ~1.0", 1.0f, torsoLen, 0.005f)

            val bounds = computeSilhouetteBounds(sk, mirrorHorizontal = false)
            assertNotNull("Pose ${pose.id} silhouette bounds null", bounds)
            assertTrue(bounds!!.width > 0.2f && bounds.height > 0.2f)

            val mirrored = computeSilhouetteBounds(sk, mirrorHorizontal = true)
            assertNotNull(mirrored)
            assertEquals(bounds.width, mirrored!!.width, 0.001f)
            assertEquals(bounds.height, mirrored.height, 0.001f)
        }
    }

    @Test
    fun everyPoseHasValidAngleRulesSatisfiedByItsCanonicalSkeleton() {
        for (pose in YogaCatalog.allPoses) {
            val rules = pose.angleRules
            assertTrue(
                "Pose ${pose.id} must have 2..4 angle rules, found ${rules.size}",
                rules.size in 2..4,
            )
            assertEquals(
                "Pose ${pose.id} has duplicate rule IDs",
                rules.size,
                rules.map { it.id }.toSet().size,
            )

            for (rule in rules) {
                val sk = pose.canonicalSkeleton
                assertTrue("Rule ${rule.id} missing jointA", rule.jointA in sk)
                assertTrue("Rule ${rule.id} missing vertex", rule.vertex in sk)
                assertTrue("Rule ${rule.id} missing jointB", rule.jointB in sk)
                assertTrue("Rule ${rule.id} missing arrowJoint", rule.arrowJoint in sk)
                assertTrue("Rule ${rule.id} missing segmentStart", rule.segmentStart in sk)
                assertTrue("Rule ${rule.id} missing segmentEnd", rule.segmentEnd in sk)

                assertTrue(
                    "Rule ${rule.id} invalid degree bounds [${rule.minDegrees}, ${rule.maxDegrees}]",
                    rule.minDegrees in 0f..180f &&
                        rule.maxDegrees in 0f..180f &&
                        rule.minDegrees < rule.maxDegrees,
                )
                assertTrue("Rule ${rule.id} priority must be in 1..3", rule.priority in 1..3)
                assertTrue("Rule ${rule.id} tooSmallCue blank", rule.tooSmallCue.isNotBlank())
                assertTrue("Rule ${rule.id} tooLargeCue blank", rule.tooLargeCue.isNotBlank())
                assertTrue("Rule ${rule.id} tooSmallLabel blank", rule.tooSmallLabel.isNotBlank())
                assertTrue("Rule ${rule.id} tooLargeLabel blank", rule.tooLargeLabel.isNotBlank())
                assertTrue(
                    "Rule ${rule.id} tooSmallLabel '${rule.tooSmallLabel}' should be concise (<= 2 words)",
                    rule.tooSmallLabel.trim().split(Regex("\\s+")).size <= 2,
                )
                assertTrue(
                    "Rule ${rule.id} tooLargeLabel '${rule.tooLargeLabel}' should be concise (<= 2 words)",
                    rule.tooLargeLabel.trim().split(Regex("\\s+")).size <= 2,
                )

                val canonicalAngle = computeRuleAngleDegrees(sk, rule)
                assertTrue(
                    "Pose ${pose.id} rule ${rule.id}: canonical angle $canonicalAngle not in [${rule.minDegrees}, ${rule.maxDegrees}]",
                    canonicalAngle in rule.minDegrees..rule.maxDegrees,
                )
            }
        }
    }

    @Test
    fun searchPosesMatchesEnglishAndSanskritCaseInsensitivelyAndRespectsChapterFilter() {
        val byEnglish = YogaCatalog.searchPoses("mOuNtAiN")
        assertTrue(byEnglish.any { it.id == "mountain" })

        val bySanskrit = YogaCatalog.searchPoses("TADASANA")
        assertEquals(listOf("mountain"), bySanskrit.map { it.id })

        val byWarriorSanskrit = YogaCatalog.searchPoses("virabhadrasana")
        assertEquals(listOf("warrior_2"), byWarriorSanskrit.map { it.id })

        val eveningOnly = YogaCatalog.searchPoses("", chapterFilter = Chapter.EVENING)
        assertTrue(eveningOnly.isNotEmpty())
        assertTrue(eveningOnly.all { it.chapter == Chapter.EVENING })

        val filteredOut = YogaCatalog.searchPoses("tadasana", chapterFilter = Chapter.RESTORE)
        assertTrue(filteredOut.isEmpty())

        val blankAll = YogaCatalog.searchPoses("   ")
        assertEquals(YogaCatalog.allPoses.size, blankAll.size)
    }

    @Test
    fun catalogCopyContainsZeroCopyrightedBookReferences() {
        val forbiddenTerms = listOf(
            "the book",
            "yoga 365",
            "susanna",
            "harwood",
            "rubin",
            "chronicle books",
        )

        val allStrings = buildList {
            for (pose in YogaCatalog.allPoses) {
                add(pose.id)
                add(pose.englishName)
                add(pose.sanskritName)
                add(pose.holdDurationLabel)
                pose.steps.forEach { add(it.instruction) }
                addAll(pose.alignmentTips)
                pose.angleRules.forEach {
                    add(it.id)
                    add(it.tooSmallCue)
                    add(it.tooLargeCue)
                    add(it.tooSmallLabel)
                    add(it.tooLargeLabel)
                }
            }
            for (routine in YogaCatalog.allRoutines) {
                add(routine.id)
                add(routine.title)
                add(routine.subtitle)
                routine.steps.forEach { add(it.transitionCue) }
            }
        }

        for (text in allStrings) {
            val lower = text.lowercase()
            for (term in forbiddenTerms) {
                assertFalse("Forbidden reference '$term' found in '$text'", lower.contains(term))
            }
        }
    }

    @Test
    fun chapterPalettesMatchApprovedEditorialColorTokens() {
        assertEquals(5, ChapterPalettes.all.size)
        for (chapter in Chapter.entries) {
            assertEquals(chapter, chapter.palette().chapter)
        }

        assertEquals(Color(0xFFF4EFE4), Chapter.MORNING.palette().canvas)
        assertEquals(Color(0xFFC94A38), Chapter.MORNING.palette().accent)
        assertEquals(Color(0xFFEBF0E6), Chapter.AFTERNOON.palette().canvas)
        assertEquals(Color(0xFF3D6B35), Chapter.AFTERNOON.palette().accent)
        assertEquals(Color(0xFFDCE4EA), Chapter.EVENING.palette().canvas)
        assertEquals(Color(0xFF2B3E6B), Chapter.EVENING.palette().accent)
        assertEquals(Color(0xFFF3E2D8), Chapter.DETOX.palette().canvas)
        assertEquals(Color(0xFFC13D2E), Chapter.DETOX.palette().accent)
        assertEquals(Color(0xFFEDE1EA), Chapter.RESTORE.palette().canvas)
        assertEquals(Color(0xFF7A2E5C), Chapter.RESTORE.palette().accent)

        assertEquals(Color(0xFF1E325C), SilhouetteNavy)
        assertEquals(Color(0xFF22C55E), AlignedEmerald)
        assertEquals(Color(0xFFEF4444), MisalignedCoral)
        assertEquals(Color(0xFF1C2434), TextPrimary)
        assertEquals(Color(0xFF4B5563), TextSecondary)
        assertEquals(Color(0xCC141E2B), HudDarkGlass)
        assertEquals(Color(0xFFF59E0B), WarningAmber)
    }

    private fun computeRuleAngleDegrees(
        skeleton: Map<LandmarkType, Point2D>,
        rule: JointAngleRule,
    ): Float {
        val a = skeleton.getValue(rule.jointA)
        val v = skeleton.getValue(rule.vertex)
        if (rule.verticalReference) {
            val ux = (a.x - v.x).toDouble()
            val uy = (a.y - v.y).toDouble()
            val len = hypot(ux, uy).coerceAtLeast(1e-6)
            val cosTheta = ((-uy) / len).coerceIn(-1.0, 1.0)
            return Math.toDegrees(acos(cosTheta)).toFloat()
        }
        val b = skeleton.getValue(rule.jointB)
        val ux = (a.x - v.x).toDouble()
        val uy = (a.y - v.y).toDouble()
        val wx = (b.x - v.x).toDouble()
        val wy = (b.y - v.y).toDouble()
        val denom = (hypot(ux, uy) * hypot(wx, wy)).coerceAtLeast(1e-6)
        val cosTheta = ((ux * wx + uy * wy) / denom).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cosTheta)).toFloat()
    }
}
