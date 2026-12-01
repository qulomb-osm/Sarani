package com.example

import com.example.camera.CameraHeadingMath
import com.example.data.local.ProjectEntity
import com.example.data.local.TrackPointEntity
import com.example.export.JosmZipExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

class CameraHeadingTest {

    @Test
    fun rearCameraAzimuthFromRotationMatrix_cardinalDirectionsAndVerticalGuard() {
        // Rear camera optical axis is device (0, 0, -1), so:
        // camEast = -r[2], camNorth = -r[5]
        // Facing North: camEast = 0, camNorth = 1 => r[2] = 0, r[5] = -1
        val northMatrix = floatArrayOf(
            1f, 0f, 0f,
            0f, 0f, -1f,
            0f, 1f, 0f
        )
        assertEquals(0f, CameraHeadingMath.rearCameraAzimuthFromRotationMatrix(northMatrix)!!, 0.01f)

        // Facing East: camEast = 1, camNorth = 0 => r[2] = -1, r[5] = 0
        val eastMatrix = floatArrayOf(
            0f, 0f, -1f,
            -1f, 0f, 0f,
            0f, 1f, 0f
        )
        assertEquals(90f, CameraHeadingMath.rearCameraAzimuthFromRotationMatrix(eastMatrix)!!, 0.01f)

        // Facing South: camEast = 0, camNorth = -1 => r[2] = 0, r[5] = 1
        val southMatrix = floatArrayOf(
            -1f, 0f, 0f,
            0f, 0f, 1f,
            0f, 1f, 0f
        )
        assertEquals(180f, CameraHeadingMath.rearCameraAzimuthFromRotationMatrix(southMatrix)!!, 0.01f)

        // Facing West: camEast = -1, camNorth = 0 => r[2] = 1, r[5] = 0
        val westMatrix = floatArrayOf(
            0f, 0f, 1f,
            1f, 0f, 0f,
            0f, 1f, 0f
        )
        assertEquals(270f, CameraHeadingMath.rearCameraAzimuthFromRotationMatrix(westMatrix)!!, 0.01f)

        // Phone flat on table (rear camera straight down): r[2] = 0, r[5] = 0 -> horizontalLen = 0 < 0.25f -> null
        val flatMatrix = floatArrayOf(
            1f, 0f, 0f,
            0f, 1f, 0f,
            0f, 0f, 1f
        )
        assertNull(CameraHeadingMath.rearCameraAzimuthFromRotationMatrix(flatMatrix))
    }

    @Test
    fun applyDeclination_andCircularSmoothing_handleNorthWrapAround() {
        assertEquals(355f, CameraHeadingMath.applyDeclination(5f, -10f), 0.01f)
        assertEquals(4f, CameraHeadingMath.applyDeclination(356f, 8f), 0.01f)

        // Crossing 359° -> 1° with alpha=0.5 should land right around 0° (not 180°)
        val smoothed = CameraHeadingMath.smoothAzimuthDegrees(
            currentDeg = 359f,
            sampleDeg = 1f,
            alpha = 0.5f
        )
        val distFromZero = minOf(smoothed, 360f - smoothed)
        assertTrue("Expected heading near 0°, got $smoothed", distFromZero < 0.5f)
    }

    @Test
    fun resolvePointCameraHeading_prefersCompassThenGpsBearingThenSegmentFallback() {
        val basePoint = TrackPointEntity(
            id = 1L,
            projectId = 1L,
            sequenceNumber = 1,
            latitude = 47.3769,
            longitude = 8.5417,
            altitude = 400.0,
            speed = 5.0f,
            bearing = 90.0f,
            cameraAzimuth = 215.5f,
            timestamp = 1_700_000_001_000L,
            imageFilePath = "/tmp/p1.jpg",
            noteText = ""
        )

        // 1. Compass azimuth wins over GPS travel bearing (e.g. sideways camera mount)
        assertEquals(215.5f, CameraHeadingMath.resolvePointCameraHeading(basePoint)!!, 0.01f)

        // 2. Falls back to GPS bearing when cameraAzimuth is null
        val noCompassPoint = basePoint.copy(cameraAzimuth = null, bearing = 132.0f)
        assertEquals(132.0f, CameraHeadingMath.resolvePointCameraHeading(noCompassPoint)!!, 0.01f)

        // 3. Falls back to great-circle bearing toward nextPoint when legacy point has bearing == 0f
        val legacyPoint = basePoint.copy(cameraAzimuth = null, bearing = 0f, latitude = 0.0, longitude = 0.0)
        val eastNextPoint = basePoint.copy(
            id = 2L,
            sequenceNumber = 2,
            cameraAzimuth = null,
            bearing = 0f,
            latitude = 0.0,
            longitude = 0.01
        )
        val segmentHeading = CameraHeadingMath.resolvePointCameraHeading(
            point = legacyPoint,
            previousPoint = null,
            nextPoint = eastNextPoint
        )
        assertNotNull(segmentHeading)
        assertEquals(90.0f, segmentHeading!!, 0.5f)

        // 4. Last point in track falls back to bearing from previousPoint
        val lastHeading = CameraHeadingMath.resolvePointCameraHeading(
            point = eastNextPoint,
            previousPoint = legacyPoint,
            nextPoint = null
        )
        assertNotNull(lastHeading)
        assertEquals(90.0f, lastHeading!!, 0.5f)
    }

    @Test
    fun formatCardinalAndBadge_coverAllQuadrants() {
        assertEquals("N", CameraHeadingMath.formatCardinal(0f))
        assertEquals("N", CameraHeadingMath.formatCardinal(359.4f))
        assertEquals("NE", CameraHeadingMath.formatCardinal(45f))
        assertEquals("E", CameraHeadingMath.formatCardinal(90f))
        assertEquals("SE", CameraHeadingMath.formatCardinal(142f))
        assertEquals("S", CameraHeadingMath.formatCardinal(180f))
        assertEquals("SW", CameraHeadingMath.formatCardinal(225f))
        assertEquals("W", CameraHeadingMath.formatCardinal(270f))
        assertEquals("NW", CameraHeadingMath.formatCardinal(315f))

        assertEquals("142° SE", CameraHeadingMath.formatHeadingBadge(142.2f))
        assertEquals("0° N", CameraHeadingMath.formatHeadingBadge(359.9f))
    }

    @Test
    fun buildJosmGpx_includesCameraDirectionExtensionAndValidXml() {
        val exporter = JosmZipExporter(context = null)
        val project = ProjectEntity(
            id = 1L,
            name = "Camera Heading Survey",
            createdAt = 1_700_000_000_000L,
            pointCount = 2,
            totalDistanceMeters = 12.0
        )
        val points = listOf(
            TrackPointEntity(
                id = 1L,
                projectId = 1L,
                sequenceNumber = 1,
                latitude = 47.3769,
                longitude = 8.5417,
                altitude = 408.5,
                speed = 5.0f,
                bearing = 90.0f,
                cameraAzimuth = 215.4f,
                timestamp = 1_700_000_001_000L,
                imageFilePath = "/tmp/p1.jpg",
                noteText = "Sideways building facade"
            ),
            TrackPointEntity(
                id = 2L,
                projectId = 1L,
                sequenceNumber = 2,
                latitude = 47.3770,
                longitude = 8.5419,
                altitude = 409.0,
                speed = 5.5f,
                bearing = 128.0f,
                cameraAzimuth = null,
                timestamp = 1_700_000_004_000L,
                imageFilePath = "/tmp/p2.jpg",
                noteText = ""
            )
        )

        val gpx = exporter.buildJosmGpx(project, points)
        assertTrue(gpx.contains("<extensions>"))
        assertTrue(gpx.contains("<camera_direction>215.4</camera_direction>"))
        assertTrue(gpx.contains("<camera_direction>128.0</camera_direction>"))

        // Verify <extensions> appears after </link> inside <wpt> and XML parses cleanly
        val linkCloseIdx = gpx.indexOf("</link>")
        val extOpenIdx = gpx.indexOf("<extensions>")
        assertTrue("Expected <extensions> after </link> for GPX 1.1 schema order", extOpenIdx > linkCloseIdx)

        val doc = DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(ByteArrayInputStream(gpx.toByteArray(Charsets.UTF_8)))
        assertEquals("gpx", doc.documentElement.localName)
        assertEquals(2, doc.getElementsByTagName("camera_direction").length)
    }
}
