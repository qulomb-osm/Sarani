package com.example.export

import android.content.Context
import android.net.Uri
import com.example.camera.CameraHeadingMath
import com.example.data.local.ProjectEntity
import com.example.data.local.TrackPointEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class ExportResult(
    val exportedPhotos: Int,
    val totalPoints: Int,
    val totalBytesWritten: Long,
    val gpxFileName: String = "track.gpx"
)

class JosmZipExporter(private val context: Context?) {

    suspend fun exportProjectToZip(
        project: ProjectEntity,
        points: List<TrackPointEntity>,
        destinationUri: Uri,
        onProgress: (Float) -> Unit = {}
    ): ExportResult = withContext(Dispatchers.IO) {
        val ctx = context ?: throw IllegalStateException("Context required for SAF export.")
        val sortedPoints = points.sortedBy { it.sequenceNumber }
        if (sortedPoints.isEmpty()) {
            throw IllegalStateException("Project has no track points to export.")
        }

        val tempDir = File(ctx.cacheDir, "josm_export_${System.currentTimeMillis()}").apply {
            mkdirs()
        }

        try {
            val stagedZip = File(tempDir, "staged_josm_bundle.zip")
            val exportedPhotos = buildVerifiedZipFile(
                project = project,
                sortedPoints = sortedPoints,
                tempDir = tempDir,
                outputZipFile = stagedZip,
                onProgress = { stageProgress ->
                    // Reserve final 10% for copying verified ZIP to SAF destination
                    onProgress(stageProgress * 0.9f)
                }
            )

            // Verify track.gpx is genuinely present and non-empty inside the archive before writing to SAF
            verifyZipContainsGpx(stagedZip)

            val archiveSize = stagedZip.length()
            writeFileToSafUri(stagedZip, destinationUri)
            onProgress(1.0f)

            ExportResult(
                exportedPhotos = exportedPhotos,
                totalPoints = sortedPoints.size,
                totalBytesWritten = archiveSize,
                gpxFileName = GPX_ENTRY_NAME
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    /**
     * Builds a complete, standard ZIP archive on local storage containing `track.gpx`
     * at the archive root alongside all EXIF-geotagged `IMG_XXXX.jpg` files.
     */
    internal fun buildVerifiedZipFile(
        project: ProjectEntity,
        sortedPoints: List<TrackPointEntity>,
        tempDir: File,
        outputZipFile: File,
        embedExif: Boolean = true,
        onProgress: (Float) -> Unit = {}
    ): Int {
        var exportedPhotos = 0
        val nowMillis = System.currentTimeMillis()
        val totalSteps = (sortedPoints.size + 1).coerceAtLeast(1)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZipFile))).use { zipOut ->
            // 1. Always write track.gpx first at the root of the ZIP archive
            val gpxContent = buildJosmGpx(project, sortedPoints)
            val gpxBytes = gpxContent.toByteArray(Charsets.UTF_8)
            val gpxEntry = ZipEntry(GPX_ENTRY_NAME).apply {
                time = nowMillis
            }
            zipOut.putNextEntry(gpxEntry)
            zipOut.write(gpxBytes)
            zipOut.closeEntry()
            onProgress(1f / totalSteps)

            // 2. Write each EXIF-geotagged JPEG alongside track.gpx at the archive root
            sortedPoints.forEachIndexed { index, point ->
                val sourceFile = File(point.imageFilePath)
                if (sourceFile.exists() && sourceFile.length() > 0L) {
                    val photoFilename = formatPhotoFilename(point.sequenceNumber)
                    val stagedPhoto = File(tempDir, photoFilename)
                    sourceFile.copyTo(stagedPhoto, overwrite = true)

                    if (embedExif) {
                        val prevPt = sortedPoints.getOrNull(index - 1)
                        val nextPt = sortedPoints.getOrNull(index + 1)
                        val resolvedDirection = CameraHeadingMath.resolvePointCameraHeading(
                            point = point,
                            previousPoint = prevPt,
                            nextPoint = nextPt
                        ) ?: safeFiniteFloat(point.bearing, 0f)

                        ExifMetadataWriter.writeGeoExif(
                            file = stagedPhoto,
                            data = ExifMetadataWriter.GeoExifData(
                                latitude = safeFinite(point.latitude, 0.0),
                                longitude = safeFinite(point.longitude, 0.0),
                                altitude = safeFinite(point.altitude, 0.0),
                                bearingDegrees = resolvedDirection,
                                timestampMillis = point.timestamp,
                                description = point.noteText
                            )
                        )
                    }

                    val photoEntry = ZipEntry(photoFilename).apply {
                        time = point.timestamp
                    }
                    zipOut.putNextEntry(photoEntry)
                    FileInputStream(stagedPhoto).use { fis ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = fis.read(buffer)
                            if (read <= 0) break
                            zipOut.write(buffer, 0, read)
                        }
                    }
                    zipOut.closeEntry()
                    stagedPhoto.delete()
                    exportedPhotos++
                }
                onProgress((index + 2).toFloat() / totalSteps)
            }

            zipOut.flush()
        }

        return exportedPhotos
    }

    internal fun verifyZipContainsGpx(zipFile: File) {
        if (!zipFile.exists() || zipFile.length() <= 0L) {
            throw IllegalStateException("Generated ZIP archive is empty.")
        }
        ZipFile(zipFile).use { zf ->
            val gpxEntry = zf.getEntry(GPX_ENTRY_NAME)
                ?: throw IllegalStateException("Archive integrity check failed: $GPX_ENTRY_NAME is missing.")
            val gpxContent = zf.getInputStream(gpxEntry).use { it.readBytes() }
            if (gpxContent.isEmpty()) {
                throw IllegalStateException("Archive integrity check failed: $GPX_ENTRY_NAME is empty.")
            }
        }
    }

    private fun writeFileToSafUri(sourceFile: File, destinationUri: Uri) {
        val ctx = requireNotNull(context) { "Context required for SAF export." }
        // Prefer "wt" (write + truncate) so overwriting existing archives never leaves corrupt trailing bytes
        val outputStream = try {
            ctx.contentResolver.openOutputStream(destinationUri, "wt")
        } catch (_: Exception) {
            ctx.contentResolver.openOutputStream(destinationUri)
        } ?: throw IllegalStateException("Unable to open destination file for writing.")

        outputStream.use { rawOut ->
            FileInputStream(sourceFile).use { fis ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val read = fis.read(buffer)
                    if (read <= 0) break
                    rawOut.write(buffer, 0, read)
                }
            }
            rawOut.flush()
            if (rawOut is FileOutputStream) {
                try {
                    rawOut.fd.sync()
                } catch (_: Exception) {
                }
            }
        }
    }

    internal fun buildJosmGpx(project: ProjectEntity, points: List<TrackPointEntity>): String {
        val isoFormatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        val minLat = points.minOf { safeFinite(it.latitude, 0.0) }
        val maxLat = points.maxOf { safeFinite(it.latitude, 0.0) }
        val minLon = points.minOf { safeFinite(it.longitude, 0.0) }
        val maxLon = points.maxOf { safeFinite(it.longitude, 0.0) }

        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine(
                """<gpx version="1.1" creator="StreetMapper Offline JOSM Exporter" """ +
                    """xmlns="http://www.topografix.com/GPX/1/1" """ +
                    """xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" """ +
                    """xsi:schemaLocation="http://www.topografix.com/GPX/1/1 http://www.topografix.com/GPX/1/1/gpx.xsd">"""
            )
            appendLine("  <metadata>")
            appendLine("    <name>${xmlEscape(project.name)}</name>")
            appendLine("    <time>${isoFormatter.format(Date(project.createdAt))}</time>")
            appendLine(
                String.format(
                    Locale.US,
                    """    <bounds minlat="%.7f" minlon="%.7f" maxlat="%.7f" maxlon="%.7f"/>""",
                    minLat,
                    minLon,
                    maxLat,
                    maxLon
                )
            )
            appendLine("  </metadata>")

            points.forEachIndexed { index, point ->
                val lat = safeFinite(point.latitude, 0.0)
                val lon = safeFinite(point.longitude, 0.0)
                val ele = safeFinite(point.altitude, 0.0)
                val latStr = String.format(Locale.US, "%.7f", lat)
                val lonStr = String.format(Locale.US, "%.7f", lon)
                val eleStr = String.format(Locale.US, "%.2f", ele)
                val isoTime = isoFormatter.format(Date(point.timestamp))
                val photoName = formatPhotoFilename(point.sequenceNumber)
                val safeNote = xmlEscape(point.noteText.trim())
                val resolvedHeading = CameraHeadingMath.resolvePointCameraHeading(
                    point = point,
                    previousPoint = points.getOrNull(index - 1),
                    nextPoint = points.getOrNull(index + 1)
                )

                appendLine("""  <wpt lat="$latStr" lon="$lonStr">""")
                appendLine("    <ele>$eleStr</ele>")
                appendLine("    <time>$isoTime</time>")
                appendLine("    <name>Point ${point.sequenceNumber}</name>")
                if (safeNote.isNotEmpty()) {
                    appendLine("    <cmt>$safeNote</cmt>")
                    appendLine("    <desc>$safeNote</desc>")
                } else {
                    appendLine("    <cmt>Captured roadside point #${point.sequenceNumber}</cmt>")
                    appendLine("    <desc>Captured roadside point #${point.sequenceNumber}</desc>")
                }
                appendLine("""    <link href="$photoName">""")
                appendLine("      <text>$photoName</text>")
                appendLine("      <type>image/jpeg</type>")
                appendLine("    </link>")
                if (resolvedHeading != null) {
                    appendLine("    <extensions>")
                    appendLine(
                        String.format(
                            Locale.US,
                            "      <camera_direction>%.1f</camera_direction>",
                            resolvedHeading
                        )
                    )
                    appendLine("    </extensions>")
                }
                appendLine("  </wpt>")
            }

            appendLine("  <trk>")
            appendLine("    <name>${xmlEscape(project.name)}</name>")
            appendLine("    <trkseg>")
            for (point in points) {
                val lat = safeFinite(point.latitude, 0.0)
                val lon = safeFinite(point.longitude, 0.0)
                val ele = safeFinite(point.altitude, 0.0)
                val latStr = String.format(Locale.US, "%.7f", lat)
                val lonStr = String.format(Locale.US, "%.7f", lon)
                val eleStr = String.format(Locale.US, "%.2f", ele)
                val isoTime = isoFormatter.format(Date(point.timestamp))

                appendLine("""      <trkpt lat="$latStr" lon="$lonStr">""")
                appendLine("        <ele>$eleStr</ele>")
                appendLine("        <time>$isoTime</time>")
                appendLine("      </trkpt>")
            }
            appendLine("    </trkseg>")
            appendLine("  </trk>")
            appendLine("</gpx>")
        }
    }

    private fun safeFinite(value: Double, fallback: Double): Double =
        if (value.isFinite()) value else fallback

    private fun safeFiniteFloat(value: Float, fallback: Float): Float =
        if (value.isFinite()) value else fallback

    companion object {
        const val GPX_ENTRY_NAME = "track.gpx"

        fun formatPhotoFilename(sequenceNumber: Int): String =
            String.format(Locale.US, "IMG_%04d.jpg", sequenceNumber)

        fun sanitizeArchiveName(projectName: String): String {
            val cleaned = projectName
                .trim()
                .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
                .trim('_')
                .ifEmpty { "streetmapper_project" }
            return "${cleaned}_josm.zip"
        }

        private fun xmlEscape(input: String): String = buildString(input.length) {
            for (ch in input) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> append(ch)
                }
            }
        }
    }
}
