package com.google.notes.utils

import android.content.Context
import com.graphhopper.GHRequest
import com.graphhopper.GraphHopper
import com.graphhopper.config.Profile
import java.io.File
import java.util.Locale

object OfflineRouter {
    private const val TAG = "OfflineRouter"

    private var graphHopper: GraphHopper? = null
    private var currentRegionId: String? = null

    fun getGraphDir(context: Context, regionId: String): File = MapStorage.getGraphDir(regionId)

    fun isGraphDownloaded(context: Context, regionId: String): Boolean = MapStorage.hasGraph(regionId)

    fun loadedRegionId(): String? = currentRegionId

    fun loadGraph(context: Context, regionId: String): String? {
        if (graphHopper != null && currentRegionId == regionId) {
            FileLogger.d(TAG, "graph already loaded: $regionId")
            return null
        }

        unloadGraph()

        val graphDir = MapStorage.getGraphDir(regionId)
        val files = graphDir.listFiles()

        if (!graphDir.exists() || files.isNullOrEmpty()) {
            FileLogger.e(TAG, "graph dir empty: ${graphDir.absolutePath}")
            return "Папка графа пуста"
        }

        FileLogger.i(TAG, "loading graph $regionId, files=${files.size}")

        val profiles = listOf(
            Profile("car").setVehicle("car").setWeighting("fastest").setTurnCosts(true),
            Profile("foot").setVehicle("foot").setWeighting("shortest").setTurnCosts(false)
        )

        val hopper = GraphHopper()

        val error = runCatching {
            hopper.setGraphHopperLocation(graphDir.absolutePath)
            hopper.setProfiles(profiles)
            hopper.importOrLoad()
        }.exceptionOrNull()

        if (error != null) {
            FileLogger.e(TAG, "❌ graph load failed: ${error.message}", error)
            runCatching { hopper.close() }

            val message = error.message.orEmpty()
            if (message.contains("Profiles do not match", true) ||
                message.contains("Cannot find", true)
            ) {
                graphDir.deleteRecursively()
                return "Граф несовместим — удалён. Скачайте заново."
            }

            return "Ошибка графа: ${error.message}"
        }

        graphHopper = hopper
        currentRegionId = regionId

        val available = runCatching { hopper.profiles.map { it.name } }.getOrDefault(emptyList())
        FileLogger.i(TAG, "✅ graph loaded: $regionId, profiles=$available")

        return null
    }

    fun unloadGraph() {
        runCatching { graphHopper?.close() }
            .onFailure { FileLogger.e(TAG, "close failed", it) }

        graphHopper = null
        currentRegionId = null
    }

    fun getRoute(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        vehicle: String
    ): List<Pair<Double, Double>>? {
        val hopper = graphHopper ?: return null
        val profile = pickProfile(hopper, vehicle)

        return runCatching {
            val request = GHRequest(fromLat, fromLon, toLat, toLon)
                .setProfile(profile)
                .setLocale(Locale.US)

            val response = hopper.route(request)

            if (response.hasErrors()) {
                FileLogger.w(TAG, "route errors: ${response.errors.map { it.message }}")
                return null
            }

            val path = response.best
            val points = ArrayList<Pair<Double, Double>>(path.points.size())

            for (i in 0 until path.points.size()) {
                points.add(Pair(path.points[i].lat, path.points[i].lon))
            }

            FileLogger.i(TAG, "✅ route[$profile]: ${points.size} pts, ${path.distance.toInt()} m")
            points
        }.onFailure {
            FileLogger.e(TAG, "route failed", it)
        }.getOrNull()
    }

    fun getRouteDistance(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        vehicle: String
    ): Double? {
        val hopper = graphHopper ?: return null
        val profile = pickProfile(hopper, vehicle)

        return runCatching {
            val request = GHRequest(fromLat, fromLon, toLat, toLon)
                .setProfile(profile)
                .setLocale(Locale.US)

            val response = hopper.route(request)
            if (response.hasErrors()) null else response.best.distance
        }.getOrNull()
    }

    private fun pickProfile(hopper: GraphHopper, vehicle: String): String {
        val available = runCatching { hopper.profiles.map { it.name } }.getOrDefault(emptyList())
        return when {
            vehicle in available -> vehicle
            "car" in available -> "car"
            available.isNotEmpty() -> available.first()
            else -> "car"
        }
    }
}