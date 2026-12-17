package com.yogacoach.ui.routine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yogacoach.catalog.PoseSilhouetteById
import com.yogacoach.catalog.YogaCatalog
import com.yogacoach.model.PracticePreferences
import com.yogacoach.model.RoutineStep
import com.yogacoach.model.YogaPose
import com.yogacoach.ui.theme.SilhouetteNavy
import com.yogacoach.ui.theme.TextPrimary
import com.yogacoach.ui.theme.TextSecondary
import com.yogacoach.ui.theme.YogaCoachTheme
import com.yogacoach.ui.theme.YogaTheme

@Composable
fun RoutinePreviewScreen(
    routineId: String,
    preferences: PracticePreferences,
    onUpdateCameraCoach: (Boolean) -> Unit,
    onUpdateWaitUntilAligned: (Boolean) -> Unit,
    onUpdateSecondsPerBreath: (Int) -> Unit,
    onBack: () -> Unit,
    onStartRoutine: (String) -> Unit,
    onOpenPoseDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val routine = remember(routineId) { YogaCatalog.routineById(routineId) }

    if (routine == null) {
        MissingRoutineFallback(onBack = onBack, modifier = modifier)
        return
    }

    YogaCoachTheme(chapter = routine.chapter) {
        val palette = YogaTheme.palette
        val metadataText = remember(routine) {
            if (routine.rounds > 1) {
                "${routine.steps.size} Steps • ${routine.rounds} Rounds • ${routine.estimatedMinutes} min • ${routine.subtitle}"
            } else {
                "${routine.steps.size} Steps • ${routine.estimatedMinutes} min • ${routine.subtitle}"
            }
        }

        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = palette.canvas,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                Surface(
                    color = palette.card,
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, palette.outline),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Button(
                            onClick = { onStartRoutine(routine.id) },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = palette.onAccent,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("routine_start_cta"),
                        ) {
                            Icon(
                                imageVector = if (preferences.cameraCoachEnabled) {
                                    Icons.Filled.Videocam
                                } else {
                                    Icons.Filled.Headphones
                                },
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Start ${routine.title}",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .statusBarsPadding()
                    .testTag("routine_preview_list"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "routine_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("routine_back"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = SilhouetteNavy,
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = palette.tab,
                                border = BorderStroke(1.dp, palette.outline),
                            ) {
                                Text(
                                    text = routine.chapter.displayName.uppercase(),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp,
                                    ),
                                    color = palette.accent,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }

                        Text(
                            text = routine.title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = metadataText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                item(key = "preferences_card") {
                    PracticePreferencesCard(
                        preferences = preferences,
                        onUpdateCameraCoach = onUpdateCameraCoach,
                        onUpdateWaitUntilAligned = onUpdateWaitUntilAligned,
                        onUpdateSecondsPerBreath = onUpdateSecondsPerBreath,
                    )
                }

                item(key = "preview_banner") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                    ) {
                        Text(
                            text = "ROUTINE PREVIEW — ${routine.steps.size} STEPS",
                            style = MaterialTheme.typography.labelLarge.copy(
                                letterSpacing = 1.2.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = palette.onAccent,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }

                items(
                    items = routine.steps,
                    key = { step -> "${step.stepNumber}_${step.poseId}" },
                ) { step ->
                    val pose = remember(step.poseId) { YogaCatalog.poseById(step.poseId) }
                    RoutineStepPreviewCard(
                        step = step,
                        pose = pose,
                        onClick = { onOpenPoseDetail(step.poseId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PracticePreferencesCard(
    preferences: PracticePreferences,
    onUpdateCameraCoach: (Boolean) -> Unit,
    onUpdateWaitUntilAligned: (Boolean) -> Unit,
    onUpdateSecondsPerBreath: (Int) -> Unit,
) {
    val palette = YogaTheme.palette

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        border = BorderStroke(1.dp, palette.outline),
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "PRACTICE PREFERENCES",
                style = MaterialTheme.typography.labelMedium.copy(
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = SilhouetteNavy,
            )

            PreferenceSwitchRow(
                title = "Camera Pose Diff Coach",
                subtitle = "Real-time alignment feedback",
                checked = preferences.cameraCoachEnabled,
                onCheckedChange = onUpdateCameraCoach,
                testTag = "pref_camera_switch",
            )

            HorizontalDivider(color = palette.outline.copy(alpha = 0.5f))

            PreferenceSwitchRow(
                title = "Wait Until Aligned for Timer",
                subtitle = "Pauses when out of pose",
                checked = preferences.waitUntilAligned,
                onCheckedChange = onUpdateWaitUntilAligned,
                testTag = "pref_wait_aligned_switch",
            )

            HorizontalDivider(color = palette.outline.copy(alpha = 0.5f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Breath Pace",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(4, 5, 6).forEach { seconds ->
                        val isSelected = preferences.secondsPerBreath == seconds
                        Surface(
                            onClick = { onUpdateSecondsPerBreath(seconds) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) palette.accent else palette.card,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) palette.accent else palette.outline,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .semantics { selected = isSelected }
                                .testTag("pref_pace_$seconds"),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = palette.onAccent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                }
                                Text(
                                    text = "${seconds}s",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isSelected) palette.onAccent else TextPrimary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    val palette = YogaTheme.palette

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = palette.accent,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun RoutineStepPreviewCard(
    step: RoutineStep,
    pose: YogaPose?,
    onClick: () -> Unit,
) {
    val palette = YogaTheme.palette
    val isBilateral = step.bilateralOverride ?: (pose?.isBilateral == true)
    val durationLabel = buildString {
        if (step.holdSecondsOverride != null) {
            append("${step.holdSecondsOverride} seconds")
        } else {
            val unit = if (step.breaths == 1) "breath" else "breaths"
            append("${step.breaths} $unit")
        }
        if (isBilateral) {
            append(" • Both sides")
        }
        if (step.subRounds > 1) {
            append(" • ${step.subRounds}x")
        }
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(palette.accent),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = step.stepNumber.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.onAccent,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pose?.englishName ?: step.poseId,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = step.transitionCue,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = durationLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                )
            }

            PoseSilhouetteById(
                poseId = step.poseId,
                tint = SilhouetteNavy,
                modifier = Modifier.size(60.dp),
                contentDescription = null,
            )
        }
    }
}

@Composable
private fun MissingRoutineFallback(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YogaTheme.palette
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Routine not found",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = onBack,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(text = "Back to Home")
        }
    }
}
