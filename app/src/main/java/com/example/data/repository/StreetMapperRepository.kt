package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.ProjectEntity
import com.example.data.local.ProjectSummary
import com.example.data.local.StreetMapperDao
import com.example.data.local.TrackPointEntity
import com.example.data.preferences.CaptureSettings
import com.example.data.preferences.CaptureSettingsStore
import com.example.data.preferences.ResolutionPreset
import com.example.export.ExifMetadataWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class StreetMapperRepository(
    private val context: Context,
    private val dao: StreetMapperDao,
    private val settingsStore: CaptureSettingsStore
) {
    val projectSummaries: Flow<List<ProjectSummary>> = dao.observeProjectSummaries()
    val captureSettings: Flow<CaptureSettings> = settingsStore.settingsFlow

    fun observeProject(projectId: Long): Flow<ProjectEntity?> = dao.observeProject(projectId)

    fun observeTrackPoints(projectId: Long): Flow<List<TrackPointEntity>> =
        dao.observeTrackPoints(projectId)

    suspend fun getProjectById(projectId: Long): ProjectEntity? = dao.getProjectById(projectId)

    suspend fun getTrackPointsOnce(projectId: Long): List<TrackPointEntity> =
        dao.getTrackPointsOnce(projectId)

    suspend fun getLastTrackPoint(projectId: Long): TrackPointEntity? =
        dao.getLastTrackPoint(projectId)

    suspend fun getNextSequenceNumber(projectId: Long): Int =
        dao.getMaxSequenceNumber(projectId) + 1

    suspend fun createProject(
        name: String,
        intervalMeters: Float,
        jpegQuality: Int
    ): Long {
        val id = dao.insertProject(
            ProjectEntity(
                name = name.trim().ifEmpty { "Roadside Survey" },
                createdAt = System.currentTimeMillis(),
                pointCount = 0,
                totalDistanceMeters = 0.0,
                captureIntervalMeters = intervalMeters,
                jpegQuality = jpegQuality
            )
        )
        projectMediaDir(id).mkdirs()
        return id
    }

    suspend fun renameProject(projectId: Long, newName: String) {
        val cleaned = newName.trim()
        if (cleaned.isNotEmpty()) {
            dao.renameProject(projectId, cleaned)
        }
    }

    suspend fun recordCapturedPoint(
        point: TrackPointEntity,
        addedDistanceMeters: Double
    ): Long {
        val insertedId = dao.insertTrackPoint(point)
        val project = dao.getProjectById(point.projectId)
        if (project != null) {
            dao.updateProjectMetrics(
                projectId = project.id,
                pointCount = project.pointCount + 1,
                totalDistanceMeters = project.totalDistanceMeters + addedDistanceMeters.coerceAtLeast(0.0)
            )
        }
        return insertedId
    }

    suspend fun updatePointNote(pointId: Long, noteText: String) {
        val trimmed = noteText.trim()
        dao.updateTrackPointNote(pointId, trimmed)
        withContext(Dispatchers.IO) {
            val point = dao.getTrackPointById(pointId)
            if (point != null && point.imageFilePath.isNotBlank()) {
                ExifMetadataWriter.updateDescriptionOnly(File(point.imageFilePath), trimmed)
            }
        }
    }

    suspend fun deleteProject(projectId: Long) {
        dao.deleteProjectById(projectId)
        withContext(Dispatchers.IO) {
            projectMediaDir(projectId).deleteRecursively()
        }
    }

    fun allocatePhotoFile(projectId: Long, sequenceNumber: Int): File {
        val dir = projectMediaDir(projectId).apply { mkdirs() }
        val fileName = String.format(java.util.Locale.US, "IMG_%04d.jpg", sequenceNumber)
        return File(dir, fileName)
    }

    private fun projectMediaDir(projectId: Long): File =
        File(context.filesDir, "projects/project_$projectId")

    suspend fun updateTriggerDistance(meters: Float) = settingsStore.updateTriggerDistance(meters)

    suspend fun updateJpegQuality(quality: Int) = settingsStore.updateJpegQuality(quality)

    suspend fun updateResolutionPreset(preset: ResolutionPreset) =
        settingsStore.updateResolutionPreset(preset)

    suspend fun updateAntiBlurEnabled(enabled: Boolean) =
        settingsStore.updateAntiBlurEnabled(enabled)

    suspend fun importMapFileFromUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = resolveDisplayName(uri) ?: "offline_map.map"
            val targetDir = File(context.filesDir, "maps").apply { mkdirs() }
            val tempFile = File(targetDir, "staging_${System.currentTimeMillis()}.map")

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                    output.flush()
                }
            } ?: throw IllegalStateException("Could not read selected .map file.")

            // Validate Mapsforge binary header before activating
            val headerBytes = ByteArray(20)
            val bytesRead = tempFile.inputStream().use { it.read(headerBytes) }
            val header = if (bytesRead > 0) String(headerBytes, 0, bytesRead, Charsets.US_ASCII) else ""
            if (!header.startsWith("mapsforge binary OSM")) {
                tempFile.delete()
                throw IllegalArgumentException("Selected file is not a valid Mapsforge .map file.")
            }

            // Replace older map copies and commit uniquely named .map file
            targetDir.listFiles()?.forEach { existing ->
                if (existing != tempFile) existing.delete()
            }
            val finalFile = File(targetDir, "offline_map_${System.currentTimeMillis()}.map")
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            settingsStore.updateMapFile(
                localPath = finalFile.absolutePath,
                displayName = displayName
            )
            displayName
        }
    }

    suspend fun clearMapFile() = withContext(Dispatchers.IO) {
        File(context.filesDir, "maps").listFiles()?.forEach { it.delete() }
        settingsStore.updateMapFile(null, null)
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIdx >= 0 && cursor.moveToFirst()) cursor.getString(nameIdx) else null
        }
    }
}
