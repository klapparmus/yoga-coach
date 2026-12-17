package com.yogacoach.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yogacoach.catalog.PoseSilhouette
import com.yogacoach.catalog.PoseSilhouetteById
import com.yogacoach.catalog.YogaCatalog
import com.yogacoach.model.Chapter
import com.yogacoach.model.PracticePreferences
import com.yogacoach.model.YogaPose
import com.yogacoach.model.YogaRoutine
import com.yogacoach.storage.PracticeStats
import com.yogacoach.ui.theme.SilhouetteNavy
import com.yogacoach.ui.theme.TextPrimary
import com.yogacoach.ui.theme.TextSecondary
import com.yogacoach.ui.theme.YogaTheme
import com.yogacoach.ui.theme.palette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    activeChapter: Chapter,
    onSelectChapter: (Chapter) -> Unit,
    stats: PracticeStats,
    preferences: PracticePreferences,
    onUpdateCameraCoach: (Boolean) -> Unit,
    onUpdateWaitUntilAligned: (Boolean) -> Unit,
    onUpdateSecondsPerBreath: (Int) -> Unit,
    onUpdateVoiceEnabled: (Boolean) -> Unit,
    onOpenRoutinePreview: (String) -> Unit,
    onStartRoutine: (routineId: String, cameraOverride: Boolean) -> Unit,
    onOpenPoseDetail: (String) -> Unit,
    onViewAllPoses: () -> Unit,
    onOpenProgress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YogaTheme.palette
    val routine = remember(activeChapter) { YogaCatalog.routineForChapter(activeChapter) }
    val chapterPoses = remember(activeChapter) { YogaCatalog.posesForChapter(activeChapter) }
    var showPreferencesSheet by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding(),
    ) {
        HomeTopHeader(
            streakDays = stats.currentStreakDays,
            onOpenProgress = onOpenProgress,
            onOpenSettings = { showPreferencesSheet = true },
        )

        ChapterTabRow(
            activeChapter = activeChapter,
            onSelectChapter = onSelectChapter,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "hero_divider") {
                ChapterAccentDivider(
                    label = "${activeChapter.displayName.uppercase()} • ${activeChapter.tagline.uppercase()}",
                )
            }

            item(key = "hero_routine_${routine.id}") {
                FeaturedRoutineHeroCard(
                    routine = routine,
                    onOpenPreview = { onOpenRoutinePreview(routine.id) },
                    onStartCamera = { onStartRoutine(routine.id, true) },
                    onStartAudio = { onStartRoutine(routine.id, false) },
                )
            }

            item(key = "pose_library_header") {
                Column(modifier = Modifier.padding(top = 6.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(palette.accent),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "POSE LIBRARY",
                            style = MaterialTheme.typography.labelLarge.copy(
                                letterSpacing = 1.4.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = SilhouetteNavy,
                        )
                        TextButton(
                            onClick = onViewAllPoses,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("home_view_all_poses"),
                        ) {
                            Text(
                                text = "View All",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.accent,
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.Filled.ChevronRight,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            itemsIndexed(
                items = chapterPoses,
                key = { _, pose -> pose.id },
            ) { index, pose ->
                EditorialPoseCard(
                    number = index + 1,
                    pose = pose,
                    onClick = { onOpenPoseDetail(pose.id) },
                    modifier = Modifier.testTag("home_pose_${pose.id}"),
                )
            }
        }
    }

    if (showPreferencesSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showPreferencesSheet = false },
            sheetState = sheetState,
            containerColor = Color.White,
        ) {
            PreferencesBottomSheetContent(
                preferences = preferences,
                onUpdateCameraCoach = onUpdateCameraCoach,
                onUpdateWaitUntilAligned = onUpdateWaitUntilAligned,
                onUpdateSecondsPerBreath = onUpdateSecondsPerBreath,
                onUpdateVoiceEnabled = onUpdateVoiceEnabled,
                onDismiss = { showPreferencesSheet = false },
            )
        }
    }
}

@Composable
private fun HomeTopHeader(
    streakDays: Int,
    onOpenProgress: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = YogaTheme.palette
    val streakLabel = if (streakDays > 0) "$streakDays-day streak" else "Begin streak"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "YOGA COACH",
            style = MaterialTheme.typography.titleLarge.copy(
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.6.sp,
                fontSize = 21.sp,
            ),
            color = SilhouetteNavy,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Surface(
                onClick = onOpenProgress,
                shape = RoundedCornerShape(999.dp),
                color = palette.card,
                border = BorderStroke(1.dp, palette.outline),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("home_streak_pill"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.LocalFireDepartment,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = streakLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                        maxLines = 1,
                    )
                }
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("home_settings_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = "Practice preferences",
                    tint = SilhouetteNavy,
                )
            }
        }
    }
}

@Composable
private fun ChapterTabRow(
    activeChapter: Chapter,
    onSelectChapter: (Chapter) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (chapter in Chapter.entries) {
            val isSelected = chapter == activeChapter
            val tabPalette = chapter.palette()
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = tabPalette.tab,
                border = if (isSelected) {
                    BorderStroke(1.5.dp, tabPalette.accent)
                } else {
                    BorderStroke(1.dp, tabPalette.outline.copy(alpha = 0.7f))
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .semantics { selected = isSelected }
                    .clickable(role = Role.Tab) { onSelectChapter(chapter) }
                    .testTag("chapter_tab_${chapter.name}"),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = chapter.displayName.uppercase(),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            letterSpacing = 0.6.sp,
                        ),
                        color = if (isSelected) TextPrimary else TextPrimary.copy(alpha = 0.85f),
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Box(
                        modifier = Modifier
                            .width(28.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (isSelected) tabPalette.accent else Color.Transparent),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChapterAccentDivider(
    label: String,
    modifier: Modifier = Modifier,
) {
    val palette = YogaTheme.palette
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(palette.accent),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 1.1.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = palette.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FeaturedRoutineHeroCard(
    routine: YogaRoutine,
    onOpenPreview: () -> Unit,
    onStartCamera: () -> Unit,
    onStartAudio: () -> Unit,
) {
    val palette = YogaTheme.palette
    val previewPoseIds = remember(routine) { selectPreviewPoseIds(routine) }
    val metadataLine = remember(routine) {
        if (routine.rounds > 1) {
            "${routine.steps.size} Steps • ${routine.rounds} Rounds • ${routine.estimatedMinutes} min"
        } else {
            "${routine.steps.size} Steps • ${routine.estimatedMinutes} min"
        }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.outline),
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenPreview)
                    .padding(bottom = 14.dp)
                    .testTag("home_routine_card"),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = routine.title.uppercase(),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp,
                            ),
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = routine.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = "Preview routine steps",
                        tint = palette.accent,
                        modifier = Modifier
                            .padding(start = 8.dp, top = 2.dp)
                            .size(24.dp),
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = metadataLine,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                )

                Spacer(modifier = Modifier.height(14.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.canvas.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, palette.outline.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        previewPoseIds.forEachIndexed { index, poseId ->
                            PoseSilhouetteById(
                                poseId = poseId,
                                tint = SilhouetteNavy,
                                modifier = Modifier.size(54.dp),
                                contentDescription = null,
                            )
                            if (index < previewPoseIds.lastIndex) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = palette.outline,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = onStartCamera,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("home_start_camera"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Videocam,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Start with Camera Coach",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedButton(
                onClick = onStartAudio,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, SilhouetteNavy),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = SilhouetteNavy),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("home_start_audio"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Headphones,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Audio Only",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun EditorialPoseCard(
    number: Int,
    pose: YogaPose,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YogaTheme.palette

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.outline),
        modifier = modifier.fillMaxWidth(),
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
                    text = number.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.onAccent,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pose.englishName,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = pose.sanskritName,
                    style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (pose.isBilateral) {
                        "${pose.holdDurationLabel} • Both sides"
                    } else {
                        pose.holdDurationLabel
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            PoseSilhouette(
                pose = pose,
                tint = SilhouetteNavy,
                modifier = Modifier.size(64.dp),
                contentDescription = null,
            )
        }
    }
}

@Composable
private fun PreferencesBottomSheetContent(
    preferences: PracticePreferences,
    onUpdateCameraCoach: (Boolean) -> Unit,
    onUpdateWaitUntilAligned: (Boolean) -> Unit,
    onUpdateSecondsPerBreath: (Int) -> Unit,
    onUpdateVoiceEnabled: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = YogaTheme.palette

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Practice Preferences",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
        )
        Text(
            text = "All pose tracking runs 100% on-device with zero network access.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )

        PreferenceToggleRow(
            title = "Camera Pose Diff Coach",
            subtitle = "Real-time alignment feedback",
            checked = preferences.cameraCoachEnabled,
            onCheckedChange = onUpdateCameraCoach,
            switchTag = "sheet_camera_switch",
        )
        HorizontalDivider(color = palette.outline.copy(alpha = 0.5f))

        PreferenceToggleRow(
            title = "Wait Until Aligned for Timer",
            subtitle = "Pauses when out of pose",
            checked = preferences.waitUntilAligned,
            onCheckedChange = onUpdateWaitUntilAligned,
            switchTag = "sheet_wait_aligned_switch",
        )
        HorizontalDivider(color = palette.outline.copy(alpha = 0.5f))

        PreferenceToggleRow(
            title = "Voice Coaching",
            subtitle = "Calm spoken posture & transition cues",
            checked = preferences.voiceEnabled,
            onCheckedChange = onUpdateVoiceEnabled,
            switchTag = "sheet_voice_switch",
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
                            width = 1.dp,
                            color = if (isSelected) palette.accent else palette.outline,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .semantics { selected = isSelected }
                            .testTag("sheet_pace_$seconds"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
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

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = onDismiss,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.accent,
                contentColor = palette.onAccent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp),
        ) {
            Text(
                text = "Done",
                style = MaterialTheme.typography.labelLarge,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun PreferenceToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTag: String,
) {
    val palette = YogaTheme.palette

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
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
            modifier = Modifier.testTag(switchTag),
        )
    }
}

private fun selectPreviewPoseIds(routine: YogaRoutine): List<String> {
    val steps = routine.steps
    if (steps.size <= 4) {
        return steps.map { it.poseId }
    }
    val distinct = steps.map { it.poseId }.distinct()
    if (distinct.size <= 4) {
        return distinct
    }
    val indices = listOf(
        0,
        distinct.size / 3,
        (distinct.size * 2) / 3,
        distinct.lastIndex,
    ).distinct()
    return indices.map { distinct[it] }
}
