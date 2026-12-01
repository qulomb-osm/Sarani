package com.example.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.ProjectEntity
import com.example.data.local.ProjectSummary
import com.example.data.local.TrackPointEntity
import com.example.data.preferences.CaptureSettings
import com.example.data.preferences.ResolutionPreset
import com.example.data.repository.StreetMapperRepository
import com.example.export.ExportResult
import com.example.export.JosmZipExporter
import com.example.service.CaptureServiceBridge
import com.example.service.CaptureTelemetryState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ExportUiState {
    data object Idle : ExportUiState
    data class Exporting(val projectName: String, val progress: Float) : ExportUiState
    data class Success(val projectName: String, val result: ExportResult) : ExportUiState
    data class Error(val message: String) : ExportUiState
}

data class OsmTagPreset(
    val label: String,
    val tag: String
)

object OsmTagPresets {
    val defaultPresets: List<OsmTagPreset> = listOf(
        OsmTagPreset("50 km/h", "maxspeed=50"),
        OsmTagPreset("30 km/h", "maxspeed=30"),
        OsmTagPreset("Bus Stop", "highway=bus_stop"),
        OsmTagPreset("Crossing", "highway=crossing"),
        OsmTagPreset("Stop Sign", "highway=stop"),
        OsmTagPreset("Asphalt", "surface=asphalt"),
        OsmTagPreset("Unpaved", "surface=unpaved"),
        OsmTagPreset("Bad Surface", "smoothness=bad"),
        OsmTagPreset("One-Way", "oneway=yes"),
        OsmTagPreset("Parking", "amenity=parking"),
        OsmTagPreset("Shop", "shop=convenience"),
        OsmTagPreset("Lit", "lit=yes"),
        OsmTagPreset("Fixme", "fixme=verify")
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class StreetMapperViewModel(
    private val repository: StreetMapperRepository,
    private val josmExporter: JosmZipExporter
) : ViewModel() {

    val projectSummaries: StateFlow<List<ProjectSummary>> = repository.projectSummaries
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val captureSettings: StateFlow<CaptureSettings> = repository.captureSettings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = CaptureSettings()
        )

    val telemetry: StateFlow<CaptureTelemetryState> = CaptureServiceBridge.telemetry

    private val _reviewProjectId = MutableStateFlow<Long?>(null)

    val reviewProject: StateFlow<ProjectEntity?> = _reviewProjectId
        .flatMapLatest { id ->
            if (id == null) flowOf(null) else repository.observeProject(id)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val reviewPoints: StateFlow<List<TrackPointEntity>> = _reviewProjectId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repository.observeTrackPoints(id)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _selectedPointId = MutableStateFlow<Long?>(null)
    val selectedPointId: StateFlow<Long?> = _selectedPointId.asStateFlow()

    private val _exportUiState = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val exportUiState: StateFlow<ExportUiState> = _exportUiState.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private var pendingExportProjectId: Long? = null

    fun openProjectForReview(projectId: Long) {
        if (_reviewProjectId.value != projectId) {
            _reviewProjectId.value = projectId
            _selectedPointId.value = null
        }
    }

    fun selectPoint(pointId: Long) {
        _selectedPointId.value = pointId
    }

    fun selectAdjacentPoint(delta: Int) {
        val points = reviewPoints.value
        if (points.isEmpty()) return
        val currentIdx = points.indexOfFirst { it.id == _selectedPointId.value }.let {
            if (it == -1) 0 else it
        }
        val nextIdx = (currentIdx + delta).coerceIn(0, points.lastIndex)
        _selectedPointId.value = points[nextIdx].id
    }

    fun createProject(name: String, onCreated: (Long) -> Unit) {
        val settings = captureSettings.value
        viewModelScope.launch {
            val id = repository.createProject(
                name = name,
                intervalMeters = settings.triggerDistanceMeters,
                jpegQuality = settings.jpegQuality
            )
            onCreated(id)
        }
    }

    fun deleteProject(projectId: Long) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
            if (_reviewProjectId.value == projectId) {
                _reviewProjectId.value = null
                _selectedPointId.value = null
            }
            _statusBanner.value = "Project deleted from local storage."
        }
    }

    fun savePointNote(pointId: Long, noteText: String) {
        viewModelScope.launch {
            repository.updatePointNote(pointId, noteText)
            _statusBanner.value = "OSM note saved & embedded in EXIF."
        }
    }

    fun updateTriggerDistance(meters: Float) {
        viewModelScope.launch { repository.updateTriggerDistance(meters) }
    }

    fun updateJpegQuality(quality: Int) {
        viewModelScope.launch { repository.updateJpegQuality(quality) }
    }

    fun updateResolutionPreset(preset: ResolutionPreset) {
        viewModelScope.launch { repository.updateResolutionPreset(preset) }
    }

    fun updateAntiBlurEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.updateAntiBlurEnabled(enabled) }
    }

    fun importMapFile(uri: Uri) {
        viewModelScope.launch {
            repository.importMapFileFromUri(uri)
                .onSuccess { name ->
                    _statusBanner.value = "Loaded offline .map file: $name"
                }
                .onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "Failed to load .map file."
                }
        }
    }

    fun clearMapFile() {
        viewModelScope.launch {
            repository.clearMapFile()
            _statusBanner.value = "Cleared offline .map file."
        }
    }

    fun prepareProjectExport(projectId: Long): String {
        pendingExportProjectId = projectId
        val projectName = projectSummaries.value.firstOrNull { it.id == projectId }?.name
            ?: reviewProject.value?.takeIf { it.id == projectId }?.name
            ?: "streetmapper_survey"
        return JosmZipExporter.sanitizeArchiveName(projectName)
    }

    fun executeExportToUri(destinationUri: Uri, projectIdOverride: Long? = null) {
        val projectId = projectIdOverride?.takeIf { it > 0L }
            ?: pendingExportProjectId?.takeIf { it > 0L }
            ?: _reviewProjectId.value?.takeIf { it > 0L }
        pendingExportProjectId = null

        if (projectId == null) {
            _exportUiState.value = ExportUiState.Error(
                "Export session was interrupted. Please tap Export JOSM ZIP again."
            )
            return
        }

        viewModelScope.launch {
            val project = repository.getProjectById(projectId)
            if (project == null) {
                _exportUiState.value = ExportUiState.Error("Project could not be found.")
                return@launch
            }
            val points = repository.getTrackPointsOnce(projectId)
            if (points.isEmpty()) {
                _exportUiState.value = ExportUiState.Error(
                    "This project has 0 captured points. Capture at least one point before exporting."
                )
                return@launch
            }

            _exportUiState.value = ExportUiState.Exporting(project.name, 0f)
            try {
                val result = josmExporter.exportProjectToZip(
                    project = project,
                    points = points,
                    destinationUri = destinationUri,
                    onProgress = { progress ->
                        _exportUiState.value = ExportUiState.Exporting(project.name, progress)
                    }
                )
                _exportUiState.value = ExportUiState.Success(project.name, result)
            } catch (e: Exception) {
                _exportUiState.value = ExportUiState.Error(
                    e.localizedMessage ?: "Export failed while writing JOSM ZIP archive."
                )
            }
        }
    }

    fun dismissExportState() {
        _exportUiState.value = ExportUiState.Idle
    }

    fun consumeStatusBanner() {
        _statusBanner.value = null
    }

    class Factory(
        private val repository: StreetMapperRepository,
        private val josmExporter: JosmZipExporter
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StreetMapperViewModel(repository, josmExporter) as T
        }
    }
}
