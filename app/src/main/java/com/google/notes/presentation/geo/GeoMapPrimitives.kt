package com.google.notes.presentation.geo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.location.Location
import com.google.notes.utils.MapStorage
import com.google.notes.utils.MapStyleUtils
import com.google.notes.utils.OfflineMapManager
import com.google.notes.utils.OfflineRegion
import com.google.notes.utils.RegionsProvider
import org.maplibre.android.maps.Style

internal class GeoStyle(
    val builder: Style.Builder,
    val isOffline: Boolean,
    val regionId: String?
)

private const val ONLINE_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

internal fun resolveGeoStyle(
    context: Context,
    regions: List<OfflineRegion>,
    lat: Double?,
    lon: Double?
): GeoStyle {
    val region = if (lat != null && lon != null) {
        RegionsProvider.findRegionForPoint(regions, lat, lon)
    } else {
        regions.firstOrNull { MapStorage.hasMap(it.id) }
    }

    if (region != null && MapStorage.hasMap(region.id)) {
        val url = OfflineMapManager.getTileSource(context, region.id)
        if (url.isNotBlank()) {
            val meta = OfflineMapManager.readMetadata(context, region.id)
            return GeoStyle(Style.Builder().fromJson(MapStyleUtils.buildOfflineStyle(url, meta)), true, region.id)
        }
    }

    return GeoStyle(Style.Builder().fromUri(ONLINE_STYLE_URL), false, null)
}

internal fun distanceBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val results = FloatArray(1)
    Location.distanceBetween(lat1, lon1, lat2, lon2, results)
    return results[0].toDouble()
}

internal fun pointsToLineString(points: List<Pair<Double, Double>>): String {
    val coords = points.joinToString(",") { "[${it.second},${it.first}]" }
    return """{"type":"Feature","geometry":{"type":"LineString","coordinates":[$coords]}}"""
}

internal fun emptyLineString(): String =
    """{"type":"Feature","geometry":{"type":"LineString","coordinates":[]}}"""

internal fun pointGeoJson(lat: Double, lon: Double): String =
    """{"type":"Feature","geometry":{"type":"Point","coordinates":[$lon,$lat]}}"""

internal fun simplifyRoute(
    points: List<Pair<Double, Double>>,
    maxPoints: Int = 800
): List<Pair<Double, Double>> {
    if (points.size <= maxPoints) return points

    val result = ArrayList<Pair<Double, Double>>(maxPoints)
    result.add(points.first())

    val step = (points.size - 2).toDouble() / (maxPoints - 2)
    for (i in 1 until maxPoints - 1) {
        result.add(points[1 + (step * i).toInt()])
    }

    result.add(points.last())
    return result
}

internal fun formatDistance(meters: Float): String {
    val total = Math.round(meters).toLong()
    return if (total < 1000) "$total м" else formatKmMeters(total)
}

internal fun formatRouteInfo(distance: Double?, duration: Double?, mode: String): String {
    val dist = distance ?: return "Маршрут построен"
    val total = Math.round(dist).toLong()
    val distStr = if (total < 1000) "$total м" else formatKmMeters(total)
    val durStr = duration?.let { " • ${it.toInt() / 60} мин" } ?: ""
    val modeStr = when (mode) {
        "offline" -> " (оффлайн)"
        "online" -> " (онлайн)"
        "direct" -> " (по прямой)"
        else -> ""
    }
    return "$distStr$durStr$modeStr"
}

internal fun formatKmMeters(totalM: Long): String {
    val km = totalM / 1000
    val m = totalM % 1000
    return if (m == 0L) "$km км" else "$km км $m м"
}

const val icon_size = 80

internal fun createUserArrowBitmap(color: Int, size: Int = icon_size): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val outlinePaint = Paint().apply {
        this.color = Color.WHITE
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    val fillPaint = Paint().apply {
        this.color = color
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    val outlinePath = Path().apply {
        moveTo(size / 2f, -4f)
        lineTo(size * 0.85f, size * 0.95f)
        lineTo(size / 2f, size * 0.7f)
        lineTo(size * 0.15f, size * 0.95f)
        close()
    }
    val fillPath = Path().apply {
        moveTo(size / 2f, 2f)
        lineTo(size * 0.8f, size * 0.9f)
        lineTo(size / 2f, size * 0.65f)
        lineTo(size * 0.2f, size * 0.9f)
        close()
    }

    canvas.drawPath(outlinePath, outlinePaint)
    canvas.drawPath(fillPath, fillPaint)
    return bitmap
}

internal fun createTargetPinBitmap(size: Int = icon_size): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val outlinePaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    val fillPaint = Paint().apply {
        color = Color.RED
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    canvas.drawCircle(size / 2f, size / 3f, size / 4f + 4f, outlinePaint)
    canvas.drawCircle(size / 2f, size / 3f, size / 4f, fillPaint)

    val path = Path().apply {
        moveTo(size / 2f - size / 5f, size / 3f + size / 6f)
        lineTo(size / 2f, size.toFloat() - 4f)
        lineTo(size / 2f + size / 5f, size / 3f + size / 6f)
        close()
    }
    canvas.drawPath(path, fillPaint)

    val dotPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    canvas.drawCircle(size / 2f, size / 3f, size / 10f, dotPaint)

    return bitmap
}