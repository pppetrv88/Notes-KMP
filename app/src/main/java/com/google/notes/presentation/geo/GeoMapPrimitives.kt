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
            return GeoStyle(
                Style.Builder().fromJson(MapStyleUtils.buildOfflineStyle(url, meta)),
                true,
                region.id
            )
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

internal fun createUserArrowBitmap(color: Int, sizePx: Int = 150): Bitmap {
    val size = sizePx.coerceAtLeast(48)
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
        moveTo(size * 0.5f, size * -0.04f)
        lineTo(size * 0.88f, size * 0.96f)
        lineTo(size * 0.5f, size * 0.72f)
        lineTo(size * 0.12f, size * 0.96f)
        close()
    }
    val fillPath = Path().apply {
        moveTo(size * 0.5f, size * 0.04f)
        lineTo(size * 0.80f, size * 0.90f)
        lineTo(size * 0.5f, size * 0.66f)
        lineTo(size * 0.20f, size * 0.90f)
        close()
    }

    canvas.drawPath(outlinePath, outlinePaint)
    canvas.drawPath(fillPath, fillPaint)
    return bitmap
}

internal fun createTargetPinBitmap(sizePx: Int = 190): Bitmap {
    val size = sizePx.coerceAtLeast(64)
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

    val cx = size * 0.5f
    val cy = size * 0.33f
    val radius = size * 0.25f

    canvas.drawCircle(cx, cy, radius + size * 0.05f, outlinePaint)

    val tail = Path().apply {
        moveTo(cx - size * 0.22f, cy + size * 0.14f)
        lineTo(cx, size * 0.97f)
        lineTo(cx + size * 0.22f, cy + size * 0.14f)
        close()
    }
    canvas.drawPath(tail, outlinePaint)
    canvas.drawCircle(cx, cy, radius, fillPaint)

    val innerTail = Path().apply {
        moveTo(cx - size * 0.17f, cy + size * 0.16f)
        lineTo(cx, size * 0.93f)
        lineTo(cx + size * 0.17f, cy + size * 0.16f)
        close()
    }
    canvas.drawPath(innerTail, fillPaint)

    val dotPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    canvas.drawCircle(cx, cy, size * 0.10f, dotPaint)

    return bitmap
}