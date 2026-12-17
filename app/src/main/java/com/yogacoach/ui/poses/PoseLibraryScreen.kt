package com.yogacoach.ui.poses

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yogacoach.catalog.PoseSilhouette
import com.yogacoach.catalog.YogaCatalog
import com.yogacoach.model.Chapter
import com.yogacoach.model.YogaPose
import com.yogacoach.ui.theme.SilhouetteNavy
import com.yogacoach.ui.theme.TextPrimary
import com.yogacoach.ui.theme.TextSecondary
import com.yogacoach.ui.theme.YogaTheme
import com.yogacoach.ui.theme.palette

@Composable
fun PoseLibraryScreen(
    initialChapterFilter: Chapter? = null,
    onOpenPoseDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YogaTheme.palette
    var query by rememberSaveable { mutableStateOf("") }
    var selectedChapter by rememberSaveable { mutableStateOf(initialChapterFilter) }

    val poses = remember(query, selectedChapter) {
        YogaCatalog.searchPoses(query = query, chapterFilter = selectedChapter)
    }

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
                text = "POSE LIBRARY",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                ),
                color = SilhouetteNavy,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${poses.size} of ${YogaCatalog.allPoses.size} guided poses",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = {
                    Text(
                        text = "Search English or Sanskrit name",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = SilhouetteNavy,
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = { query = "" },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("pose_search_clear"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Clear search",
                                tint = TextSecondary,
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White,
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.outline,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pose_search_field"),
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedChapter == null,
                    onClick = { selectedChapter = null },
                    label = {
                        Text(
                            text = "All",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SilhouetteNavy,
                        selectedLabelColor = Color.White,
                        containerColor = palette.card,
                        labelColor = TextPrimary,
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("filter_chip_ALL"),
                )

                for (chapter in Chapter.entries) {
                    val chipPalette = chapter.palette()
                    val isSelected = selectedChapter == chapter
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedChapter = if (isSelected) null else chapter
                        },
                        label = {
                            Text(
                                text = chapter.displayName,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = chipPalette.accent,
                            selectedLabelColor = chipPalette.onAccent,
                            containerColor = chipPalette.tab,
                            labelColor = TextPrimary,
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("filter_chip_${chapter.name}"),
                    )
                }
            }
        }

        if (poses.isEmpty()) {
            BoxEmptySearchCard(
                query = query,
                onClear = {
                    query = ""
                    selectedChapter = null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("pose_library_list"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(
                    items = poses,
                    key = { it.id },
                ) { pose ->
                    LibraryPoseCard(
                        pose = pose,
                        onClick = { onOpenPoseDetail(pose.id) },
                        modifier = Modifier.testTag("library_pose_${pose.id}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxEmptySearchCard(
    query: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YogaTheme.palette

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.outline),
        modifier = modifier.testTag("pose_search_empty"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (query.isNotBlank()) "No poses match \"$query\"" else "No poses found",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
            )
            Text(
                text = "Search by English or Sanskrit name, or clear filters to browse all 35 poses.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onClear,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent,
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("pose_clear_search_button"),
            ) {
                Text(
                    text = "Clear search",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun LibraryPoseCard(
    pose: YogaPose,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val posePalette = pose.chapter.palette()
    val themePalette = YogaTheme.palette

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = themePalette.card,
        border = BorderStroke(1.dp, themePalette.outline),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = posePalette.tab,
                ) {
                    Text(
                        text = pose.chapter.displayName.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                        ),
                        color = posePalette.accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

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
                    color = posePalette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            PoseSilhouette(
                pose = pose,
                tint = SilhouetteNavy,
                modifier = Modifier.size(68.dp),
                contentDescription = null,
            )
        }
    }
}
