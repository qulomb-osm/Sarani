package com.example.export

import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

object ExifMetadataWriter {

    data class GeoExifData(
        val latitude: Double,
        val longitude: Double,
        val altitude: Double,
        val bearingDegrees: Float,
        val timestampMillis: Long,
        val description: String
    )

    fun writeGeoExif(file: File, data: GeoExifData): Boolean {
        if (!file.exists()) return false
        return try {
            val exif = ExifInterface(file.absolutePath)
            applyTags(exif, data)
            exif.saveAttributes()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun updateDescriptionOnly(file: File, noteText: String): Boolean {
        if (!file.exists()) return false
        return try {
            val exif = ExifInterface(file.absolutePath)
            if (noteText.isBlank()) {
                exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, null)
            } else {
                exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, noteText.trim())
            }
            exif.saveAttributes()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun applyTags(exif: ExifInterface, data: GeoExifData) {
        val latRef = if (data.latitude >= 0.0) "N" else "S"
        val lonRef = if (data.longitude >= 0.0) "E" else "W"

        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, decimalToDmsRational(data.latitude))
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, latRef)
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, decimalToDmsRational(data.longitude))
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, lonRef)

        val altRef = if (data.altitude >= 0.0) "0" else "1"
        val altScaled = (abs(data.altitude) * 100.0).roundToLong()
        exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE, "$altScaled/100")
        exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF, altRef)

        val normalizedBearing = ((data.bearingDegrees % 360f) + 360f) % 360f
        val bearingScaled = (normalizedBearing * 100f).roundToLong()
        exif.setAttribute(ExifInterface.TAG_GPS_IMG_DIRECTION, "$bearingScaled/100")
        exif.setAttribute(ExifInterface.TAG_GPS_IMG_DIRECTION_REF, "T")

        val date = Date(data.timestampMillis)
        val localDateFormat = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
        val formattedLocal = localDateFormat.format(date)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, formattedLocal)
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, formattedLocal)
        exif.setAttribute(ExifInterface.TAG_DATETIME, formattedLocal)

        val utcDateFormat = SimpleDateFormat("yyyy:MM:dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val utcTimeFormat = SimpleDateFormat("HH/1,mm/1,ss/1", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        exif.setAttribute(ExifInterface.TAG_GPS_DATESTAMP, utcDateFormat.format(date))
        exif.setAttribute(ExifInterface.TAG_GPS_TIMESTAMP, utcTimeFormat.format(date))

        if (data.description.isNotBlank()) {
            exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, data.description.trim())
        } else {
            exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, null)
        }
    }

    internal fun decimalToDmsRational(coordinate: Double): String {
        val absolute = abs(coordinate)
        val degrees = floor(absolute).toLong()
        val minutesFull = (absolute - degrees) * 60.0
        val minutes = floor(minutesFull).toLong()
        val secondsScaled = ((minutesFull - minutes) * 60.0 * 10000.0).roundToLong()
        return "$degrees/1,$minutes/1,$secondsScaled/10000"
    }
}
