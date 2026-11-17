package com.google.notes.data.routing

import com.google.notes.utils.FileLogger
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

object OnlineRouter {

    data class Route(
        val points: List<Pair<Double, Double>>,
        val distanceMeters: Double,
        val durationSeconds: Double
    )

    suspend fun route(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        vehicle: String
    ): Route? = withContext(Dispatchers.IO) {
        val primary = if (vehicle == "car") "driving" else "foot"

        request(primary, fromLat, fromLon, toLat, toLon)
            ?: request("driving", fromLat, fromLon, toLat, toLon)
    }

    private fun request(
        profile: String,
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double
    ): Route? {
        val url = "https://router.project-osrm.org/route/v1/$profile/" +
                "$fromLon,$fromLat;$toLon,$toLat?overview=full&geometries=geojson"

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NotesVault/1.0")
        }

        return try {
            val code = connection.responseCode
            if (code != 200) {
                FileLogger.w("OnlineRouter", "HTTP $code for profile=$profile")
                return null
            }

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)

            if (root.optString("code") != "Ok") {
                FileLogger.w("OnlineRouter", "OSRM code=${root.optString("code")} profile=$profile")
                return null
            }

            val routes = root.optJSONArray("routes") ?: return null
            if (routes.length() == 0) return null

            val route = routes.getJSONObject(0)
            val coords = route.getJSONObject("geometry").getJSONArray("coordinates")

            val points = ArrayList<Pair<Double, Double>>(coords.length())
            for (i in 0 until coords.length()) {
                val pair = coords.getJSONArray(i)
                points.add(Pair(pair.getDouble(1), pair.getDouble(0)))
            }

            if (points.isEmpty()) return null

            FileLogger.i("OnlineRouter", "✅ $profile: ${points.size} pts, ${route.optDouble("distance").toInt()} m")

            Route(
                points = points,
                distanceMeters = route.optDouble("distance", 0.0),
                durationSeconds = route.optDouble("duration", 0.0)
            )
        } catch (e: Exception) {
            FileLogger.e("OnlineRouter", "request failed profile=$profile: ${e.message}")
            null
        } finally {
            connection.disconnect()
        }
    }
}
