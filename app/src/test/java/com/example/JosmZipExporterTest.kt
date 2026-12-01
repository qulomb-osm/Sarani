package com.example

import com.example.data.local.ProjectEntity
import com.example.data.local.TrackPointEntity
import com.example.export.JosmZipExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

class JosmZipExporterTest {

    @Test
    fun exportZip_containsValidTrackGpxAndGeotaggedPhotos() {
        val exporter = JosmZipExporter(context = null)
        val tempDir = Files.createTempDirectory("unit_test_josm_").toFile()

        try {
            val samplePhoto = File(tempDir, "source_1.jpg").apply {
                writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
            }

            val project = ProjectEntity(
                id = 1L,
                name = "Main Street & Oak Ave",
                createdAt = 1_700_000_000_000L,
                pointCount = 2,
                totalDistanceMeters = 15.0
            )
            val points = listOf(
                TrackPointEntity(
                    id = 10L,
                    projectId = 1L,
                    sequenceNumber = 1,
                    latitude = 47.3769,
                    longitude = 8.5417,
                    altitude = 408.5,
                    speed = 6.2f,
                    bearing = 125.0f,
                    timestamp = 1_700_000_001_000L,
                    imageFilePath = samplePhoto.absolutePath,
                    noteText = "maxspeed=50; highway=crossing"
                ),
                TrackPointEntity(
                    id = 11L,
                    projectId = 1L,
                    sequenceNumber = 2,
                    latitude = 47.3770,
                    longitude = 8.5419,
                    altitude = 409.0,
                    speed = 6.5f,
                    bearing = 126.0f,
                    timestamp = 1_700_000_004_000L,
                    imageFilePath = samplePhoto.absolutePath,
                    noteText = ""
                )
            )

            val outputZip = File(tempDir, "main_street_josm.zip")
            val exportedPhotos = exporter.buildVerifiedZipFile(
                project = project,
                sortedPoints = points,
                tempDir = tempDir,
                outputZipFile = outputZip,
                embedExif = false
            )

            exporter.verifyZipContainsGpx(outputZip)
            assertEquals(2, exportedPhotos)

            ZipFile(outputZip).use { zf ->
                val gpxEntry = zf.getEntry("track.gpx")
                assertNotNull("track.gpx must exist at root of zip", gpxEntry)
                assertNotNull("IMG_0001.jpg must exist at root of zip", zf.getEntry("IMG_0001.jpg"))
                assertNotNull("IMG_0002.jpg must exist at root of zip", zf.getEntry("IMG_0002.jpg"))

                val gpxBytes = zf.getInputStream(gpxEntry).use { it.readBytes() }
                val gpxText = String(gpxBytes, Charsets.UTF_8)
                assertTrue(gpxText.contains("<name>Point 1</name>"))
                assertTrue(gpxText.contains("maxspeed=50; highway=crossing"))
                assertTrue(gpxText.contains("""<link href="IMG_0001.jpg">"""))
                assertTrue(gpxText.contains("<bounds "))
                assertTrue(gpxText.contains("<trkseg>"))

                // Confirm strict XML well-formedness
                val doc = DocumentBuilderFactory.newInstance()
                    .apply { isNamespaceAware = true }
                    .newDocumentBuilder()
                    .parse(ByteArrayInputStream(gpxBytes))
                assertEquals("gpx", doc.documentElement.localName)
                assertEquals(2, doc.getElementsByTagName("wpt").length)
                assertEquals(2, doc.getElementsByTagName("trkpt").length)
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
