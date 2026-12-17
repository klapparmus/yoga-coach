package com.yogacoach.ui.progress

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yogacoach.catalog.PoseSilhouetteById
import com.yogacoach.model.PracticeSessionRecord
import com.yogacoach.storage.PracticeStats
import com.yogacoach.ui.theme.AlignedEmerald
import com.yogacoach.ui.theme.SilhouetteNavy
import com.yogacoach.ui.theme.TextPrimary
import com.yogacoach.ui.theme.TextSecondary
import com.yogacoach.ui.theme.YogaTheme
import com.yogacoach.ui.theme.palette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val AlignedBadgeTextColor = Color(0xFF166534)

@Composable
fun ProgressScreen(
    stats: PracticeStats,
    sessions: List<PracticeSessionRecord>,
    onStartMorningPractice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YogaTheme.palette

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                text = "PROGRESS",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                ),
                color = SilhouetteNavy,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Stored privately on your device",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }

        if (sessions.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                EmptyProgressState(
                    onStartMorningPractice = onStartMorningPractice,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("progress_history_list"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "streak_hero") {
                    StreakHeroCard(stats = stats)
                }

                item(key = "history_header") {
                    Text(
                        text = "SESSION HISTORY",
                        style = MaterialTheme.typography.labelLarge.copy(
                            letterSpacing = 1.4.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = SilhouetteNavy,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }

                items(
                    items = sessions,
                    key = { record -> "${record.id}_${record.completedAtEpochMs}" },
                ) { record ->
                    SessionHistoryCard(record = record)
                }
            }
        }
    }
}

@Composable
private fun EmptyProgressState(
    onStartMorningPractice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YogaTheme.palette

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.outline),
        modifier = modifier.testTag("progress_empty_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PoseSilhouetteById(
                poseId = "mountain",
                tint = SilhouetteNavy,
                modifier = Modifier.size(110.dp),
                contentDescription = null,
            )

            Text(
                text = "Ready for your first practice",
                style = MaterialTheme.typography.headlineSmall,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )

            Text(
                text = "Complete a guided flow to start your daily streak and track alignment history right on your device.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = onStartMorningPractice,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("progress_start_morning"),
            ) {
                Text(
                    text = "Start Morning Practice",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun StreakHeroCard(stats: PracticeStats) {
    val palette = YogaTheme.palette
    val streakTitle = if (stats.currentStreakDays == 1) {
        "1 day streak"
    } else {
        "${stats.currentStreakDays} days streak"
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.outline),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("progress_streak_hero"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.tab,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.LocalFireDepartment,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
                Column {
                    Text(
                        text = streakTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = if (stats.currentStreakDays > 0) {
                            "Steady consistency builds lasting ease."
                        } else {
                            "Step onto the mat today to start a new streak."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatTile(
                    value = stats.totalSessions.toString(),
                    label = if (stats.totalSessions == 1) "Session" else "Sessions",
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    value = "${stats.totalMinutes} min",
                    label = "Total Time",
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    value = stats.averageAlignmentPercent?.let { "$it%" } ?: "Audio",
                    label = if (stats.averageAlignmentPercent != null) "Avg Aligned" else "Mode",
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun StatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val palette = YogaTheme.palette

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.canvas.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, palette.outline.copy(alpha = 0.7f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = SilhouetteNavy,
                maxLines = 1,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SessionHistoryCard(record: PracticeSessionRecord) {
    val chapterPalette = record.chapter.palette()
    val themePalette = YogaTheme.palette
    val formattedDate = remember(record.completedAtEpochMs) {
        formatSessionTimestamp(record.completedAtEpochMs)
    }
    val formattedDuration = remember(record.durationSeconds) {
        formatPracticeDuration(record.durationSeconds)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = themePalette.card,
        border = BorderStroke(1.dp, themePalette.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("history_session_${record.id}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = chapterPalette.tab,
                ) {
                    Text(
                        text = record.chapter.displayName.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                        ),
                        color = chapterPalette.accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }

                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }

            Text(
                text = record.routineTitle,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Schedule,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = formattedDuration,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }

                val alignmentPercent = record.averageAlignmentPercent
                if (record.usedCameraCoach && alignmentPercent != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = AlignedEmerald.copy(alpha = 0.16f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = AlignedBadgeTextColor,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "$alignmentPercent% aligned",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = AlignedBadgeTextColor,
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = themePalette.tab.copy(alpha = 0.7f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Headphones,
                                contentDescription = null,
                                tint = SilhouetteNavy,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Audio Only",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = SilhouetteNavy,
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun formatPracticeDuration(durationSeconds: Int): String {
    val safeSeconds = durationSeconds.coerceAtLeast(0)
    val minutes = safeSeconds / 60
    val remainderSeconds = safeSeconds % 60
    return when {
        minutes == 0 -> "${remainderSeconds}s"
        remainderSeconds == 0 -> "$minutes min"
        else -> "${minutes}m ${remainderSeconds}s"
    }
}

private fun formatSessionTimestamp(epochMs: Long): String {
    val formatter = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.getDefault())
    return Instant.ofEpochMilli(epochMs)
        .atZone(ZoneId.systemDefault())
        .format(formatter)
}
