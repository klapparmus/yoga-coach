package com.yogacoach.ui.practice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yogacoach.audio.VoiceCoachController
import com.yogacoach.catalog.PoseSilhouette
import com.yogacoach.model.BodySide
import com.yogacoach.model.PoseFrame
import com.yogacoach.model.PracticeSessionRecord
import com.yogacoach.session.PracticeSessionUiState
import com.yogacoach.session.SessionPhase
import com.yogacoach.storage.PracticeDataSource
import com.yogacoach.ui.theme.AlignedEmerald
import com.yogacoach.ui.theme.ChapterPalette
import com.yogacoach.ui.theme.HudDarkGlass
import com.yogacoach.ui.theme.MisalignedCoral
import com.yogacoach.ui.theme.SilhouetteNavy
import com.yogacoach.ui.theme.TextPrimary
import com.yogacoach.ui.theme.TextSecondary
import com.yogacoach.ui.theme.WarningAmber
import com.yogacoach.ui.theme.YogaCoachTheme
import com.yogacoach.ui.theme.YogaTheme
import com.yogacoach.vision.CameraPosePreview

/**
 * Full-screen live Yoga Coach practice experience supporting:
 * - On-device CameraX + MediaPipe live posture diff coaching with frosted glass HUD.
 * - Privacy-first camera permission rationale with 1-tap Audio-Only fallback.
 * - Calm chapter-tinted Audio + Silhouette fallback mode with full breath pacing.
 */
@Composable
fun PracticeScreen(
    routineId: String?,
    singlePoseId: String?,
    overrideCameraCoach: Boolean? = null,
    repository: PracticeDataSource,
    onClose: () -> Unit,
    onSessionComplete: (PracticeSessionRecord) -> Unit,
    modifier: Modifier = Modifier,
    simulatedPoseEnabled: Boolean = false,
) {
    val context = LocalContext.current
    val currentOnSessionComplete by rememberUpdatedState(onSessionComplete)

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }

    val viewModelKey = remember(routineId, singlePoseId, overrideCameraCoach, simulatedPoseEnabled) {
        "practice_${routineId.orEmpty()}_${singlePoseId.orEmpty()}_${overrideCameraCoach}_$simulatedPoseEnabled"
    }
    val viewModel: PracticeViewModel = viewModel(
        key = viewModelKey,
        factory = PracticeViewModel.Factory(
            routineId = routineId,
            singlePoseId = singlePoseId,
            overrideCameraCoach = overrideCameraCoach,
            repository = repository,
            simulatedPoseEnabled = simulatedPoseEnabled,
            initialHasCameraPermission = hasCameraPermission,
            deferTickerUntilFirstFrame = true,
        ),
    )

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val preferencesLoaded by viewModel.preferencesLoaded.collectAsStateWithLifecycle()
    val awaitingCameraPermission by viewModel.awaitingCameraPermission.collectAsStateWithLifecycle()
    val useFrontCamera by viewModel.useFrontCamera.collectAsStateWithLifecycle()
    val cameraError by viewModel.cameraError.collectAsStateWithLifecycle()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        permissionRequested = true
        viewModel.onCameraPermissionStateChanged(granted)
    }

    LaunchedEffect(viewModel) {
        withFrameNanos { }
        viewModel.onFirstFrameRendered()
    }

    LaunchedEffect(hasCameraPermission) {
        viewModel.onCameraPermissionStateChanged(hasCameraPermission)
    }

    val voiceCoach = remember(context) {
        VoiceCoachController(
            context = context,
            onAudioInterruption = { viewModel.pauseForInterruption() },
        )
    }

    DisposableEffect(voiceCoach) {
        onDispose {
            voiceCoach.release()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        voiceCoach.stop()
        if (preferencesLoaded && !awaitingCameraPermission) {
            viewModel.pauseForInterruption()
        }
    }

    // Request camera permission ONLY after saved preferences load and ONLY when camera coach is enabled
    LaunchedEffect(preferencesLoaded, state.cameraCoachEnabled, hasCameraPermission, simulatedPoseEnabled) {
        if (preferencesLoaded &&
            state.cameraCoachEnabled &&
            !hasCameraPermission &&
            !permissionRequested &&
            !simulatedPoseEnabled
        ) {
            permissionRequested = true
            runCatching {
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    // Speak coaching cues only after preferences load and while not blocked on camera permission
    val audioActive = preferencesLoaded && !awaitingCameraPermission
    LaunchedEffect(audioActive, state.lastSpeechEventId, state.voiceEnabled) {
        if (!audioActive || !state.voiceEnabled) {
            voiceCoach.stop()
        } else if (state.lastSpeechEventId > 0L) {
            val cue = state.activeSpokenCue
            if (!cue.isNullOrBlank()) {
                voiceCoach.speak(cue, flush = true)
            }
        }
    }

    // Subtle confirmation chime on alignment entry
    LaunchedEffect(audioActive, state.playAlignedChimeEventId, state.voiceEnabled) {
        if (audioActive && state.voiceEnabled && state.playAlignedChimeEventId > 0L) {
            voiceCoach.playAlignedChime()
        }
    }

    // Emit completion callback exactly once when PracticeSessionEngine completes
    var completionDispatched by remember(viewModelKey) { mutableStateOf(false) }
    LaunchedEffect(state.completedRecord) {
        val completed = state.completedRecord
        if (completed != null && !completionDispatched) {
            completionDispatched = true
            currentOnSessionComplete(completed)
        }
    }

    YogaCoachTheme(chapter = state.chapter) {
        val palette = YogaTheme.palette
        Box(modifier = modifier.fillMaxSize()) {
            when {
                !preferencesLoaded -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(palette.canvas)
                            .testTag("practice_loading"),
                    )
                }

                !state.cameraCoachEnabled -> {
                    AudioFallbackPracticeContent(
                        state = state,
                        palette = palette,
                        onPrevious = viewModel::previousStep,
                        onTogglePause = viewModel::togglePause,
                        onNext = viewModel::nextStep,
                        onToggleVoice = viewModel::toggleVoice,
                        onEnableCameraCoach = {
                            permissionRequested = false
                            viewModel.setCameraCoachEnabled(true)
                        },
                        onClose = {
                            voiceCoach.stop()
                            onClose()
                        },
                    )
                }

                !hasCameraPermission && !simulatedPoseEnabled -> {
                    CameraPermissionRationaleContent(
                        state = state,
                        palette = palette,
                        onAllowCamera = {
                            runCatching {
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        onContinueAudioOnly = {
                            viewModel.setCameraCoachEnabled(false)
                        },
                        onClose = {
                            voiceCoach.stop()
                            onClose()
                        },
                    )
                }

                else -> {
                    CameraCoachPracticeContent(
                        state = state,
                        palette = palette,
                        useFrontCamera = useFrontCamera,
                        cameraError = cameraError,
                        simulatedPoseEnabled = simulatedPoseEnabled,
                        onPoseFrame = viewModel::onPoseFrame,
                        onCameraError = viewModel::onCameraError,
                        onFlipCamera = viewModel::toggleCameraLens,
                        onToggleVoice = viewModel::toggleVoice,
                        onPrevious = viewModel::previousStep,
                        onTogglePause = viewModel::togglePause,
                        onToggleDiffOverlay = viewModel::toggleDiffOverlay,
                        onNext = viewModel::nextStep,
                        onOverrideStartTimer = viewModel::overrideStartTimer,
                        onSwitchToAudioOnly = { viewModel.setCameraCoachEnabled(false) },
                        onClose = {
                            voiceCoach.stop()
                            onClose()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraCoachPracticeContent(
    state: PracticeSessionUiState,
    palette: ChapterPalette,
    useFrontCamera: Boolean,
    cameraError: String?,
    simulatedPoseEnabled: Boolean,
    onPoseFrame: (PoseFrame) -> Unit,
    onCameraError: (String) -> Unit,
    onFlipCamera: () -> Unit,
    onToggleVoice: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePause: () -> Unit,
    onToggleDiffOverlay: () -> Unit,
    onNext: () -> Unit,
    onOverrideStartTimer: () -> Unit,
    onSwitchToAudioOnly: () -> Unit,
    onClose: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E1622)),
    ) {
        if (!simulatedPoseEnabled) {
            CameraPosePreview(
                useFrontCamera = useFrontCamera,
                onPoseFrame = onPoseFrame,
                onCameraError = onCameraError,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF172335), Color(0xFF0D1520)),
                        ),
                    ),
            )
        }

        val showFramingGuide = state.phase == SessionPhase.FRAMING_CHECK ||
            state.latestEvaluation?.framingOk == false

        PoseDiffOverlayCanvas(
            evaluation = state.latestEvaluation,
            showDiffOverlay = state.showDiffOverlay,
            showFramingGuide = showFramingGuide,
            modifier = Modifier
                .fillMaxSize()
                .testTag("practice_diff_canvas"),
        )

        // Top HUD + Ideal Target PiP
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CameraHudHeader(
                state = state,
                palette = palette,
                onFlipCamera = onFlipCamera,
                onToggleVoice = onToggleVoice,
                onClose = onClose,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                val eval = state.latestEvaluation
                val statusBannerText = when {
                    !cameraError.isNullOrBlank() -> cameraError
                    eval?.lowVisibilityFallback == true -> {
                        "Floor pose detected — timer pacing smoothly"
                    }
                    eval?.framingHint != null -> eval.framingHint
                    state.phase == SessionPhase.FRAMING_CHECK -> {
                        "Step back so your full mat is visible"
                    }
                    else -> null
                }

                if (statusBannerText != null) {
                    StatusWarningBanner(
                        message = statusBannerText,
                        showAudioSwitch = !cameraError.isNullOrBlank(),
                        onSwitchToAudioOnly = onSwitchToAudioOnly,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }

                IdealTargetPipCard(
                    state = state,
                    palette = palette,
                )
            }
        }

        // Bottom Frosted Coaching Card
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
            Surface(
                color = HudDarkGlass,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Spoken cue waveform banner
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("practice_voice_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (state.isAligned) Icons.Rounded.CheckCircle else Icons.Rounded.GraphicEq,
                            contentDescription = if (state.isAligned) "Aligned" else "Voice guidance",
                            tint = if (state.isAligned) AlignedEmerald else Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = state.activeSpokenCue ?: state.transitionCue,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Breath countdown pill & progress bar
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = breathStatusLabel(state),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (state.phase == SessionPhase.HOLDING) {
                                    AlignedEmerald
                                } else {
                                    Color.White.copy(alpha = 0.92f)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (state.phase == SessionPhase.HOLDING) {
                                Text(
                                    text = "${state.remainingHoldSeconds}s",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White.copy(alpha = 0.85f),
                                )
                            }
                        }

                        LinearProgressIndicator(
                            progress = { state.breathProgressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = if (state.isAligned || !state.waitUntilAligned) {
                                AlignedEmerald
                            } else {
                                palette.accent
                            },
                            trackColor = Color.White.copy(alpha = 0.18f),
                            strokeCap = StrokeCap.Round,
                        )
                    }

                    if (state.canManualOverrideTimer) {
                        OutlinedButton(
                            onClick = onOverrideStartTimer,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("practice_btn_override_timer"),
                        ) {
                            Text(
                                text = "Start Timer Anyway",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }

                    // 4 Accessible >=48dp mat controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onPrevious,
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = Color.White.copy(alpha = 0.14f),
                                contentColor = Color.White,
                            ),
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("practice_btn_previous"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = "Previous pose",
                            )
                        }

                        Button(
                            onClick = onTogglePause,
                            shape = RoundedCornerShape(24.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = palette.onAccent,
                            ),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                            modifier = Modifier
                                .heightIn(min = 50.dp)
                                .testTag("practice_btn_pause"),
                        ) {
                            Icon(
                                imageVector = if (state.phase == SessionPhase.PAUSED) {
                                    Icons.Rounded.PlayArrow
                                } else {
                                    Icons.Rounded.Pause
                                },
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (state.phase == SessionPhase.PAUSED) "Resume" else "Pause",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }

                        IconButton(
                            onClick = onToggleDiffOverlay,
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = if (state.showDiffOverlay) {
                                    AlignedEmerald.copy(alpha = 0.25f)
                                } else {
                                    Color.White.copy(alpha = 0.14f)
                                },
                                contentColor = if (state.showDiffOverlay) AlignedEmerald else Color.White,
                            ),
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("practice_btn_diff_toggle"),
                        ) {
                            Icon(
                                imageVector = if (state.showDiffOverlay) {
                                    Icons.Rounded.Visibility
                                } else {
                                    Icons.Rounded.VisibilityOff
                                },
                                contentDescription = if (state.showDiffOverlay) {
                                    "Hide posture overlay"
                                } else {
                                    "Show posture overlay"
                                },
                            )
                        }

                        IconButton(
                            onClick = onNext,
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = Color.White.copy(alpha = 0.14f),
                                contentColor = Color.White,
                            ),
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("practice_btn_skip"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Skip to next pose",
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraHudHeader(
    state: PracticeSessionUiState,
    palette: ChapterPalette,
    onFlipCamera: () -> Unit,
    onToggleVoice: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        color = HudDarkGlass,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("practice_hud_header"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    color = palette.accent,
                    shape = RoundedCornerShape(50),
                ) {
                    Text(
                        text = state.chapter.displayName.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.onAccent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }

                Text(
                    text = "STEP ${state.currentStepIndex + 1} OF ${state.totalSteps}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.90f),
                )

                if (state.totalRounds > 1) {
                    Text(
                        text = "• ROUND ${state.currentRound}/${state.totalRounds}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                IconButton(
                    onClick = onFlipCamera,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cameraswitch,
                        contentDescription = "Flip camera lens",
                        tint = Color.White,
                    )
                }

                IconButton(
                    onClick = onToggleVoice,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = if (state.voiceEnabled) {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        },
                        contentDescription = if (state.voiceEnabled) "Mute voice coach" else "Unmute voice coach",
                        tint = Color.White,
                    )
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "End practice session",
                        tint = Color.White,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = state.currentPose.englishName,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (state.currentSide != BodySide.NONE) {
                            Surface(
                                color = Color.White.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Text(
                                    text = sideBadgeLabel(state.currentSide),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = state.currentPose.sanskritName,
                        style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                AlignmentCircularBadge(
                    score = state.alignmentScore,
                    isAligned = state.isAligned,
                    isFraming = state.phase == SessionPhase.FRAMING_CHECK ||
                        state.latestEvaluation?.framingOk == false,
                    modifier = Modifier.testTag("practice_alignment_badge"),
                )
            }
        }
    }
}

@Composable
private fun AlignmentCircularBadge(
    score: Int,
    isAligned: Boolean,
    isFraming: Boolean,
    modifier: Modifier = Modifier,
) {
    val ringColor = when {
        isFraming -> WarningAmber
        isAligned || score >= 80 -> AlignedEmerald
        score >= 55 -> WarningAmber
        else -> MisalignedCoral
    }
    val statusText = when {
        isFraming -> "Framing"
        isAligned || score >= 80 -> "Aligned"
        else -> "Adjust"
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(46.dp),
        ) {
            CircularProgressIndicator(
                progress = { (score.coerceIn(0, 100) / 100f) },
                modifier = Modifier.fillMaxSize(),
                color = ringColor,
                trackColor = Color.White.copy(alpha = 0.20f),
                strokeWidth = 4.dp,
                strokeCap = StrokeCap.Round,
            )
            Text(
                text = "$score%",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
            )
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = ringColor,
        )
    }
}

@Composable
private fun IdealTargetPipCard(
    state: PracticeSessionUiState,
    palette: ChapterPalette,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = palette.card,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, palette.outline),
        shadowElevation = 4.dp,
        modifier = modifier.width(104.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Ideal Target",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary,
                maxLines = 1,
            )
            PoseSilhouette(
                pose = state.currentPose,
                tint = SilhouetteNavy,
                mirrorHorizontal = state.currentSide == BodySide.LEFT,
                modifier = Modifier.size(84.dp),
            )
        }
    }
}

@Composable
private fun StatusWarningBanner(
    message: String,
    showAudioSwitch: Boolean,
    onSwitchToAudioOnly: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = HudDarkGlass,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.85f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = "Coaching notice",
                    tint = WarningAmber,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showAudioSwitch) {
                TextButton(
                    onClick = onSwitchToAudioOnly,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "Switch to Audio Only",
                        style = MaterialTheme.typography.labelMedium,
                        color = WarningAmber,
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraPermissionRationaleContent(
    state: PracticeSessionUiState,
    palette: ChapterPalette,
    onAllowCamera: () -> Unit,
    onContinueAudioOnly: () -> Unit,
    onClose: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp),
    ) {
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Close practice",
                tint = TextPrimary,
            )
        }

        Surface(
            color = palette.card,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, palette.outline),
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .testTag("practice_permission_card"),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(116.dp)
                        .clip(CircleShape)
                        .background(palette.tab.copy(alpha = 0.65f)),
                ) {
                    PoseSilhouette(
                        pose = state.currentPose,
                        tint = SilhouetteNavy,
                        modifier = Modifier.size(92.dp),
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "On-Device Posture Coaching",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                }

                Text(
                    text = "Posture coaching runs 100% on your device. No video is ever recorded or uploaded.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = onAllowCamera,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Allow Camera",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                OutlinedButton(
                    onClick = onContinueAudioOnly,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, palette.accent),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("practice_btn_audio_only"),
                ) {
                    Text(
                        text = "Continue with Audio Only",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioFallbackPracticeContent(
    state: PracticeSessionUiState,
    palette: ChapterPalette,
    onPrevious: () -> Unit,
    onTogglePause: () -> Unit,
    onNext: () -> Unit,
    onToggleVoice: () -> Unit,
    onEnableCameraCoach: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("practice_audio_fallback"),
    ) {
        // Editorial top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("practice_hud_header"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        color = palette.accent,
                        shape = RoundedCornerShape(50),
                    ) {
                        Text(
                            text = state.chapter.displayName.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.onAccent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Text(
                        text = "STEP ${state.currentStepIndex + 1} OF ${state.totalSteps}",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                    )
                    if (state.totalRounds > 1) {
                        Text(
                            text = "• ROUND ${state.currentRound}/${state.totalRounds}",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                    }
                }
                Text(
                    text = state.routineTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            IconButton(
                onClick = onToggleVoice,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = if (state.voiceEnabled) {
                        Icons.AutoMirrored.Rounded.VolumeUp
                    } else {
                        Icons.AutoMirrored.Rounded.VolumeOff
                    },
                    contentDescription = if (state.voiceEnabled) "Mute voice guide" else "Unmute voice guide",
                    tint = TextPrimary,
                )
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close practice",
                    tint = TextPrimary,
                )
            }
        }

        // Scrollable editorial pose silhouette & guidance
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = palette.card,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, palette.outline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = state.currentPose.englishName,
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary,
                            textAlign = TextAlign.Center,
                        )
                        if (state.currentSide != BodySide.NONE) {
                            Surface(
                                color = palette.tab,
                                shape = RoundedCornerShape(50),
                            ) {
                                Text(
                                    text = sideBadgeLabel(state.currentSide),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    Text(
                        text = state.currentPose.sanskritName,
                        style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                    )

                    PoseSilhouette(
                        pose = state.currentPose,
                        tint = SilhouetteNavy,
                        mirrorHorizontal = state.currentSide == BodySide.LEFT,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp),
                    )
                }
            }

            // Numbered pose steps & alignment tip
            Surface(
                color = palette.card,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, palette.outline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Guided Steps",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                    for (step in state.currentPose.steps) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(palette.tab),
                            ) {
                                Text(
                                    text = "${step.stepNumber}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary,
                                )
                            }
                            Text(
                                text = step.instruction,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    val tip = state.currentPose.alignmentTips.firstOrNull()
                    if (!tip.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.tab.copy(alpha = 0.55f))
                                .border(1.dp, palette.outline, RoundedCornerShape(12.dp))
                                .padding(12.dp),
                        ) {
                            Text(
                                text = "Alignment tip: $tip",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onEnableCameraCoach,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, palette.accent),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Videocam,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Enable Camera Coach",
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
        }

        // Bottom mat timer, pinned spoken cue banner & controls
        Surface(
            color = palette.card,
            border = BorderStroke(1.dp, palette.outline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("practice_voice_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = "Spoken cue",
                        tint = palette.accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = state.activeSpokenCue ?: state.transitionCue,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = breathStatusLabel(state),
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                    )
                    Text(
                        text = "${state.remainingHoldSeconds}s",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextSecondary,
                    )
                }

                LinearProgressIndicator(
                    progress = { state.breathProgressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = palette.accent,
                    trackColor = palette.tab,
                    strokeCap = StrokeCap.Round,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onPrevious,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = palette.tab,
                            contentColor = TextPrimary,
                        ),
                        modifier = Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("practice_btn_previous"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous pose",
                        )
                    }

                    Button(
                        onClick = onTogglePause,
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.onAccent,
                        ),
                        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
                        modifier = Modifier
                            .heightIn(min = 50.dp)
                            .testTag("practice_btn_pause"),
                    ) {
                        Icon(
                            imageVector = if (state.phase == SessionPhase.PAUSED) {
                                Icons.Rounded.PlayArrow
                            } else {
                                Icons.Rounded.Pause
                            },
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (state.phase == SessionPhase.PAUSED) "Resume" else "Pause",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }

                    IconButton(
                        onClick = onNext,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = palette.tab,
                            contentColor = TextPrimary,
                        ),
                        modifier = Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("practice_btn_skip"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Skip to next pose",
                        )
                    }
                }
            }
        }
    }
}

private fun breathStatusLabel(state: PracticeSessionUiState): String {
    val breaths = state.remainingBreaths.coerceAtLeast(0)
    val unit = if (breaths == 1) "breath" else "breaths"
    return when (state.phase) {
        SessionPhase.FRAMING_CHECK -> "Framing check • Step into view"
        SessionPhase.ALIGNING -> "Hold $breaths $unit • Waiting for alignment"
        SessionPhase.HOLDING -> "$breaths $unit remaining"
        SessionPhase.SIDE_TRANSITION -> "Switch sides — now ${sideBadgeLabel(state.currentSide)}"
        SessionPhase.PAUSED -> "Paused • $breaths $unit left"
        SessionPhase.COMPLETED -> "Practice complete"
    }
}

private fun sideBadgeLabel(side: BodySide): String = when (side) {
    BodySide.RIGHT -> "Right Side"
    BodySide.LEFT -> "Left Side"
    BodySide.NONE -> ""
}
