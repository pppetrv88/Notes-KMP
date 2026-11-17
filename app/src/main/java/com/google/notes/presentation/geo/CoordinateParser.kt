package com.google.notes.presentation.geo

import android.content.ClipboardManager
import android.content.Context

object CoordinateParser {

    data class ParsedCoordinates(
        val latitude: Double,
        val longitude: Double
    )

    fun parseFromClipboard(context: Context): ParsedCoordinates? {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = clipboard?.primaryClip?.getItemAt(0)?.text?.toString() ?: return null
        return parse(text)
    }

    fun parse(text: String): ParsedCoordinates? {
        val cleaned = text.trim()

        // Формат: "55.7558, 37.6173" или "55.7558 37.6173"
        parseDecimalDegrees(cleaned)?.let { return it }

        // Формат: "55°45'21"N 37°37'02"E"
        parseDMS(cleaned)?.let { return it }

        // Google Maps URL
        parseGoogleMapsUrl(cleaned)?.let { return it }

        // Yandex Maps URL
        parseYandexMapsUrl(cleaned)?.let { return it }

        return null
    }

    private fun parseDecimalDegrees(text: String): ParsedCoordinates? {
        val pattern = Regex("""(-?\d+\.?\d*)\s*[,;\s]\s*(-?\d+\.?\d*)""")
        val match = pattern.find(text) ?: return null

        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lon = match.groupValues[2].toDoubleOrNull() ?: return null

        return if (lat in -90.0..90.0 && lon in -180.0..180.0) {
            ParsedCoordinates(lat, lon)
        } else {
            null
        }
    }

    private fun parseDMS(text: String): ParsedCoordinates? {
        val pattern = Regex("""(\d+)[°]\s*(\d+)['\u2032]\s*(\d+\.?\d*)["\u2033]\s*([NSns])\s+(\d+)[°]\s*(\d+)['\u2032]\s*(\d+\.?\d*)["\u2033]\s*([EWew])""")
        val match = pattern.find(text) ?: return null

        val latDeg = match.groupValues[1].toDouble()
        val latMin = match.groupValues[2].toDouble()
        val latSec = match.groupValues[3].toDouble()
        val latDir = match.groupValues[4].uppercase()

        val lonDeg = match.groupValues[5].toDouble()
        val lonMin = match.groupValues[6].toDouble()
        val lonSec = match.groupValues[7].toDouble()
        val lonDir = match.groupValues[8].uppercase()

        var lat = latDeg + latMin / 60.0 + latSec / 3600.0
        if (latDir == "S") lat = -lat

        var lon = lonDeg + lonMin / 60.0 + lonSec / 3600.0
        if (lonDir == "W") lon = -lon

        return if (lat in -90.0..90.0 && lon in -180.0..180.0) {
            ParsedCoordinates(lat, lon)
        } else {
            null
        }
    }

    private fun parseGoogleMapsUrl(text: String): ParsedCoordinates? {
        val pattern = Regex("""@(-?\d+\.?\d*),(-?\d+\.?\d*)""")
        val match = pattern.find(text) ?: return null

        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lon = match.groupValues[2].toDoubleOrNull() ?: return null

        return if (lat in -90.0..90.0 && lon in -180.0..180.0) {
            ParsedCoordinates(lat, lon)
        } else {
            null
        }
    }

    private fun parseYandexMapsUrl(text: String): ParsedCoordinates? {
        val pattern = Regex("""ll=(-?\d+\.?\d+)%2C(-?\d+\.?\d+)""")
        val match = pattern.find(text) ?: return null

        val lon = match.groupValues[1].toDoubleOrNull() ?: return null
        val lat = match.groupValues[2].toDoubleOrNull() ?: return null

        return if (lat in -90.0..90.0 && lon in -180.0..180.0) {
            ParsedCoordinates(lat, lon)
        } else {
            null
        }
    }
}