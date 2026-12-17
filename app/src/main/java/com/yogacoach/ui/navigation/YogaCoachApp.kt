package com.yogacoach.ui.navigation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.yogacoach.catalog.YogaCatalog
import com.yogacoach.model.Chapter
import com.yogacoach.model.PracticePreferences
import com.yogacoach.model.PracticeSessionRecord
import com.yogacoach.storage.PracticeDataSource
import com.yogacoach.storage.PracticeStats
import com.yogacoach.ui.home.HomeScreen
import com.yogacoach.ui.poses.PoseDetailScreen
import com.yogacoach.ui.poses.PoseLibraryScreen
import com.yogacoach.ui.practice.PracticeScreen
import com.yogacoach.ui.progress.ProgressScreen
import com.yogacoach.ui.progress.SessionSummaryScreen
import com.yogacoach.ui.routine.RoutinePreviewScreen
import com.yogacoach.ui.theme.SilhouetteNavy
import com.yogacoach.ui.theme.TextSecondary
import com.yogacoach.ui.theme.YogaCoachTheme
import com.yogacoach.ui.theme.YogaTheme
import kotlinx.coroutines.launch

object YogaRoutes {
    const val HOME = "home"
    const val POSES = "poses"
    const val PROGRESS = "progress"
    const val ROUTINE = "routine/{routineId}"
    const val POSE = "pose/{poseId}"
    const val PRACTICE = "practice?routineId={routineId}&poseId={poseId}&cameraOverride={cameraOverride}"
    const val SUMMARY = "summary"

    fun routine(routineId: String): String = "routine/$routineId"

    fun pose(poseId: String): String = "pose/$poseId"

    fun practice(
        routineId: String? = null,
        poseId: String? = null,
        cameraOverride: Boolean? = null,
    ): String {
        val params = buildList {
            if (routineId != null) add("routineId=$routineId")
            if (poseId != null) add("poseId=$poseId")
            if (cameraOverride != null) add("cameraOverride=$cameraOverride")
        }
        return if (params.isEmpty()) "practice" else "practice?${params.joinToString("&")}"
    }
}

private data class BottomNavTab(
    val label: String,
    val route: String,
    val icon: ImageVector,
    val testTag: String,
)

private val bottomNavTabs = listOf(
    BottomNavTab(
        label = "Practice",
        route = YogaRoutes.HOME,
        icon = Icons.Filled.SelfImprovement,
        testTag = "nav_tab_practice",
    ),
    BottomNavTab(
        label = "Poses",
        route = YogaRoutes.POSES,
        icon = Icons.AutoMirrored.Filled.MenuBook,
        testTag = "nav_tab_poses",
    ),
    BottomNavTab(
        label = "Progress",
        route = YogaRoutes.PROGRESS,
        icon = Icons.Filled.BarChart,
        testTag = "nav_tab_progress",
    ),
)

@Composable
fun YogaCoachApp(
    repository: PracticeDataSource,
    initialChapter: Chapter = Chapter.MORNING,
    simulatedPoseEnabled: Boolean = false,
) {
    val navController = rememberNavController()
    val coroutineScope = rememberCoroutineScope()

    var activeChapter by rememberSaveable { mutableStateOf(initialChapter) }
    var lastCompletedRecord by remember { mutableStateOf<PracticeSessionRecord?>(null) }

    val sessions by repository.sessionsFlow.collectAsState(initial = emptyList())
    val stats by repository.statsFlow.collectAsState(
        initial = PracticeStats(
            currentStreakDays = 0,
            totalSessions = 0,
            totalMinutes = 0,
            averageAlignmentPercent = null,
            cameraSessionsCount = 0,
        ),
    )
    val preferences by repository.preferencesFlow.collectAsState(initial = PracticePreferences())

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute == null ||
        (!currentRoute.startsWith("practice") && currentRoute != YogaRoutes.SUMMARY)

    YogaCoachTheme(chapter = activeChapter) {
        val palette = YogaTheme.palette

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = palette.canvas,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar(
                        containerColor = palette.card,
                        tonalElevation = 2.dp,
                    ) {
                        bottomNavTabs.forEach { tab ->
                            val isSelected = when (tab.route) {
                                YogaRoutes.HOME -> currentRoute == YogaRoutes.HOME ||
                                    currentRoute?.startsWith("routine/") == true
                                YogaRoutes.POSES -> currentRoute == YogaRoutes.POSES ||
                                    currentRoute?.startsWith("pose/") == true
                                YogaRoutes.PROGRESS -> currentRoute == YogaRoutes.PROGRESS
                                else -> false
                            }
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = {
                                    if (currentRoute != tab.route) {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                inclusive = false
                                            }
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = palette.onAccent,
                                    selectedTextColor = palette.accent,
                                    indicatorColor = palette.accent,
                                    unselectedIconColor = SilhouetteNavy,
                                    unselectedTextColor = TextSecondary,
                                ),
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = YogaRoutes.HOME,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                composable(route = YogaRoutes.HOME) {
                    HomeScreen(
                        activeChapter = activeChapter,
                        onSelectChapter = { activeChapter = it },
                        stats = stats,
                        preferences = preferences,
                        onUpdateCameraCoach = { enabled ->
                            coroutineScope.launch { repository.setCameraCoachEnabled(enabled) }
                        },
                        onUpdateWaitUntilAligned = { enabled ->
                            coroutineScope.launch { repository.setWaitUntilAligned(enabled) }
                        },
                        onUpdateSecondsPerBreath = { seconds ->
                            coroutineScope.launch { repository.setSecondsPerBreath(seconds) }
                        },
                        onUpdateVoiceEnabled = { enabled ->
                            coroutineScope.launch { repository.setVoiceEnabled(enabled) }
                        },
                        onOpenRoutinePreview = { routineId ->
                            navController.navigate(YogaRoutes.routine(routineId))
                        },
                        onStartRoutine = { routineId, cameraOverride ->
                            navController.navigate(
                                YogaRoutes.practice(
                                    routineId = routineId,
                                    cameraOverride = cameraOverride,
                                ),
                            )
                        },
                        onOpenPoseDetail = { poseId ->
                            navController.navigate(YogaRoutes.pose(poseId))
                        },
                        onViewAllPoses = {
                            navController.navigate(YogaRoutes.POSES) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    inclusive = false
                                }
                                launchSingleTop = true
                            }
                        },
                        onOpenProgress = {
                            navController.navigate(YogaRoutes.PROGRESS) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    inclusive = false
                                }
                                launchSingleTop = true
                            }
                        },
                    )
                }

                composable(route = YogaRoutes.POSES) {
                    PoseLibraryScreen(
                        onOpenPoseDetail = { poseId ->
                            navController.navigate(YogaRoutes.pose(poseId))
                        },
                    )
                }

                composable(route = YogaRoutes.PROGRESS) {
                    ProgressScreen(
                        stats = stats,
                        sessions = sessions,
                        onStartMorningPractice = {
                            activeChapter = Chapter.MORNING
                            val morningRoutine = YogaCatalog.routineForChapter(Chapter.MORNING)
                            navController.navigate(
                                YogaRoutes.practice(routineId = morningRoutine.id),
                            )
                        },
                    )
                }

                composable(
                    route = YogaRoutes.ROUTINE,
                    arguments = listOf(
                        navArgument("routineId") { type = NavType.StringType },
                    ),
                ) { entry ->
                    val routineId = entry.arguments?.getString("routineId").orEmpty()
                    RoutinePreviewScreen(
                        routineId = routineId,
                        preferences = preferences,
                        onUpdateCameraCoach = { enabled ->
                            coroutineScope.launch { repository.setCameraCoachEnabled(enabled) }
                        },
                        onUpdateWaitUntilAligned = { enabled ->
                            coroutineScope.launch { repository.setWaitUntilAligned(enabled) }
                        },
                        onUpdateSecondsPerBreath = { seconds ->
                            coroutineScope.launch { repository.setSecondsPerBreath(seconds) }
                        },
                        onBack = { navController.popBackStack() },
                        onStartRoutine = { id ->
                            navController.navigate(
                                YogaRoutes.practice(
                                    routineId = id,
                                    cameraOverride = null,
                                ),
                            )
                        },
                        onOpenPoseDetail = { poseId ->
                            navController.navigate(YogaRoutes.pose(poseId))
                        },
                    )
                }

                composable(
                    route = YogaRoutes.POSE,
                    arguments = listOf(
                        navArgument("poseId") { type = NavType.StringType },
                    ),
                ) { entry ->
                    val poseId = entry.arguments?.getString("poseId").orEmpty()
                    PoseDetailScreen(
                        poseId = poseId,
                        onBack = { navController.popBackStack() },
                        onPracticePose = { id, cameraOverride ->
                            navController.navigate(
                                YogaRoutes.practice(
                                    poseId = id,
                                    cameraOverride = cameraOverride,
                                ),
                            )
                        },
                    )
                }

                composable(
                    route = YogaRoutes.PRACTICE,
                    arguments = listOf(
                        navArgument("routineId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        },
                        navArgument("poseId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        },
                        navArgument("cameraOverride") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        },
                    ),
                ) { entry ->
                    val routineId = entry.arguments?.getString("routineId")
                    val poseId = entry.arguments?.getString("poseId")
                    val cameraOverride = when (entry.arguments?.getString("cameraOverride")) {
                        "true" -> true
                        "false" -> false
                        else -> null
                    }
                    PracticeScreen(
                        routineId = routineId,
                        singlePoseId = poseId,
                        overrideCameraCoach = cameraOverride,
                        repository = repository,
                        onClose = { navController.popBackStack() },
                        onSessionComplete = { record ->
                            lastCompletedRecord = record
                            activeChapter = record.chapter
                            navController.navigate(YogaRoutes.SUMMARY) {
                                popUpTo(YogaRoutes.HOME) { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                        simulatedPoseEnabled = simulatedPoseEnabled,
                    )
                }

                composable(route = YogaRoutes.SUMMARY) {
                    val record = lastCompletedRecord ?: sessions.firstOrNull()
                    if (record != null) {
                        SessionSummaryScreen(
                            record = record,
                            stats = stats,
                            onBackToHome = {
                                navController.navigate(YogaRoutes.HOME) {
                                    popUpTo(YogaRoutes.HOME) { inclusive = false }
                                    launchSingleTop = true
                                }
                            },
                            onViewProgress = {
                                navController.navigate(YogaRoutes.PROGRESS) {
                                    popUpTo(YogaRoutes.HOME) { inclusive = false }
                                    launchSingleTop = true
                                }
                            },
                        )
                    } else {
                        HomeScreen(
                            activeChapter = activeChapter,
                            onSelectChapter = { activeChapter = it },
                            stats = stats,
                            preferences = preferences,
                            onUpdateCameraCoach = { enabled ->
                                coroutineScope.launch { repository.setCameraCoachEnabled(enabled) }
                            },
                            onUpdateWaitUntilAligned = { enabled ->
                                coroutineScope.launch { repository.setWaitUntilAligned(enabled) }
                            },
                            onUpdateSecondsPerBreath = { seconds ->
                                coroutineScope.launch { repository.setSecondsPerBreath(seconds) }
                            },
                            onUpdateVoiceEnabled = { enabled ->
                                coroutineScope.launch { repository.setVoiceEnabled(enabled) }
                            },
                            onOpenRoutinePreview = { routineId ->
                                navController.navigate(YogaRoutes.routine(routineId))
                            },
                            onStartRoutine = { routineId, cameraOverride ->
                                navController.navigate(
                                    YogaRoutes.practice(
                                        routineId = routineId,
                                        cameraOverride = cameraOverride,
                                    ),
                                )
                            },
                            onOpenPoseDetail = { poseId ->
                                navController.navigate(YogaRoutes.pose(poseId))
                            },
                            onViewAllPoses = {
                                navController.navigate(YogaRoutes.POSES) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        inclusive = false
                                    }
                                    launchSingleTop = true
                                }
                            },
                            onOpenProgress = {
                                navController.navigate(YogaRoutes.PROGRESS) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        inclusive = false
                                    }
                                    launchSingleTop = true
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
