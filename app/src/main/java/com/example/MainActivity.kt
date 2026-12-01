package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.capture.LiveCaptureScreen
import com.example.ui.hub.ProjectHubScreen
import com.example.ui.review.SplitReviewScreen
import com.example.ui.theme.StreetMapperTheme
import com.example.viewmodel.StreetMapperViewModel

object AppRoutes {
    const val ROUTE_PROJECT_HUB = "project_hub"
    const val ROUTE_LIVE_CAPTURE = "live_capture/{projectId}"
    const val ROUTE_SPLIT_REVIEW = "split_review/{projectId}"

    fun liveCapture(projectId: Long): String = "live_capture/$projectId"
    fun splitReview(projectId: Long): String = "split_review/$projectId"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        val app = application as StreetMapperApplication

        setContent {
            StreetMapperTheme {
                val viewModel: StreetMapperViewModel = viewModel(
                    factory = StreetMapperViewModel.Factory(
                        repository = app.repository,
                        josmExporter = app.josmExporter
                    )
                )
                StreetMapperAppNavHost(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun StreetMapperAppNavHost(viewModel: StreetMapperViewModel) {
    val navController = rememberNavController()

    val projects by viewModel.projectSummaries.collectAsStateWithLifecycle()
    val settings by viewModel.captureSettings.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val reviewProject by viewModel.reviewProject.collectAsStateWithLifecycle()
    val reviewPoints by viewModel.reviewPoints.collectAsStateWithLifecycle()
    val selectedPointId by viewModel.selectedPointId.collectAsStateWithLifecycle()
    val exportState by viewModel.exportUiState.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    var savedExportProjectId by rememberSaveable { mutableStateOf<Long?>(null) }

    // SAF ZIP creator launcher for JOSM-ready bundle export
    val createZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val projectIdToExport = savedExportProjectId
        savedExportProjectId = null
        if (uri != null) {
            viewModel.executeExportToUri(uri, projectIdOverride = projectIdToExport)
        }
    }

    // SAF file picker for offline Mapsforge .map vector basemap
    val openMapFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importMapFile(uri)
        }
    }

    NavHost(
        navController = navController,
        startDestination = AppRoutes.ROUTE_PROJECT_HUB
    ) {
        composable(route = AppRoutes.ROUTE_PROJECT_HUB) {
            ProjectHubScreen(
                projects = projects,
                settings = settings,
                telemetry = telemetry,
                exportState = exportState,
                statusBanner = statusBanner,
                onConsumeStatusBanner = viewModel::consumeStatusBanner,
                onCreateProjectAndStart = { name ->
                    viewModel.createProject(name) { projectId ->
                        navController.navigate(AppRoutes.liveCapture(projectId))
                    }
                },
                onOpenReview = { projectId ->
                    viewModel.openProjectForReview(projectId)
                    navController.navigate(AppRoutes.splitReview(projectId))
                },
                onResumeCapture = { projectId ->
                    navController.navigate(AppRoutes.liveCapture(projectId))
                },
                onRequestExportZip = { projectId ->
                    savedExportProjectId = projectId
                    val suggestedFilename = viewModel.prepareProjectExport(projectId)
                    createZipLauncher.launch(suggestedFilename)
                },
                onDeleteProject = viewModel::deleteProject,
                onUpdateInterval = viewModel::updateTriggerDistance,
                onUpdateJpegQuality = viewModel::updateJpegQuality,
                onUpdateResolution = viewModel::updateResolutionPreset,
                onUpdateAntiBlur = viewModel::updateAntiBlurEnabled,
                onPickMapFile = {
                    openMapFileLauncher.launch(arrayOf("*/*"))
                },
                onClearMapFile = viewModel::clearMapFile,
                onDismissExportState = viewModel::dismissExportState
            )
        }

        composable(
            route = AppRoutes.ROUTE_LIVE_CAPTURE,
            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getLong("projectId") ?: -1L
            LiveCaptureScreen(
                projectId = projectId,
                telemetry = telemetry,
                onNavigateBack = { navController.popBackStack() },
                onStopAndReview = { finishedProjectId, capturedCount ->
                    if (capturedCount > 0) {
                        viewModel.openProjectForReview(finishedProjectId)
                        navController.navigate(AppRoutes.splitReview(finishedProjectId)) {
                            popUpTo(AppRoutes.ROUTE_PROJECT_HUB)
                        }
                    } else {
                        navController.popBackStack(AppRoutes.ROUTE_PROJECT_HUB, inclusive = false)
                    }
                }
            )
        }

        composable(
            route = AppRoutes.ROUTE_SPLIT_REVIEW,
            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getLong("projectId") ?: -1L
            LaunchedEffect(projectId) {
                if (projectId > 0L) {
                    viewModel.openProjectForReview(projectId)
                }
            }

            SplitReviewScreen(
                project = reviewProject,
                points = reviewPoints,
                selectedPointId = selectedPointId,
                mapFilePath = settings.mapFileLocalPath,
                exportState = exportState,
                statusBanner = statusBanner,
                onConsumeStatusBanner = viewModel::consumeStatusBanner,
                onSelectPoint = viewModel::selectPoint,
                onStepPoint = viewModel::selectAdjacentPoint,
                onSavePointNote = viewModel::savePointNote,
                onPickMapFile = {
                    openMapFileLauncher.launch(arrayOf("*/*"))
                },
                onExportJosmZip = {
                    if (projectId > 0L) {
                        savedExportProjectId = projectId
                        val suggestedFilename = viewModel.prepareProjectExport(projectId)
                        createZipLauncher.launch(suggestedFilename)
                    }
                },
                onDismissExportState = viewModel::dismissExportState,
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
