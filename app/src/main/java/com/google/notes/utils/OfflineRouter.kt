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

        val external = MapStorage.getGraphDir(regionId)
        val externalFiles = external.walkTopDown().filter { it.isFile }.toList()

        if (!external.exists() || externalFiles.isEmpty()) {
            FileLogger.e(TAG, "graph dir empty: ${external.absolutePath}")
            return "Папка графа пуста"
        }

        FileLogger.i(TAG, "graph source: ${external.absolutePath}, files=${externalFiles.map { it.name }}")

        // GraphHopper использует mmap, который не работает на FUSE (/sdcard).
        // Поэтому открываем граф из внутреннего зеркала.
        val dir = mirrorToInternal(context, regionId, external, externalFiles)
            ?: return "Не удалось подготовить граф во внутренней памяти"

        FileLogger.i(TAG, "graph load dir: ${dir.absolutePath}")

        val profiles = listOf(
            Profile("car").setVehicle("car").setWeighting("fastest").setTurnCosts(true),
            Profile("foot").setVehicle("foot").setWeighting("shortest").setTurnCosts(false)
        )

        var hopper = GraphHopper()
        var loaded = runCatching {
            hopper.setGraphHopperLocation(dir.absolutePath)
            hopper.setProfiles(profiles)
            hopper.load()
        }.onFailure {
            FileLogger.w(TAG, "load() threw: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull() == true

        FileLogger.i(TAG, "load() result = $loaded")

        if (!loaded) {
            runCatching { hopper.close() }

            hopper = GraphHopper()
            loaded = runCatching {
                hopper.setGraphHopperLocation(dir.absolutePath)
                hopper.setProfiles(profiles)
                hopper.importOrLoad()
                true
            }.onFailure {
                FileLogger.e(TAG, "importOrLoad() threw", it)
            }.getOrDefault(false)

            FileLogger.i(TAG, "importOrLoad() result = $loaded")
        }

        if (!loaded) {
            runCatching { hopper.close() }
            return "Не удалось открыть граф (см. лог OfflineRouter)"
        }

        // сохраняем именно тот экземпляр, который успешно открылся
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
        val hopper = graphHopper
        if (hopper == null) {
            FileLogger.w(TAG, "getRoute: graph not loaded")
            return null
        }

        val profile = pickProfile(hopper, vehicle)
        FileLogger.d(TAG, "route request [$profile]: $fromLat,$fromLon → $toLat,$toLon")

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

    private fun mirrorToInternal(
        context: Context,
        regionId: String,
        source: File,
        sourceFiles: List<File>
    ): File? = runCatching {
        val target = File(context.filesDir, "gh/$regionId")
        val signatureFile = File(context.filesDir, "gh/$regionId.sig")
        val signature = sourceFiles.sumOf { it.length() + it.lastModified() }.toString()

        if (target.exists() && signatureFile.exists() && signatureFile.readText() == signature) {
            FileLogger.d(TAG, "mirror up to date: ${target.absolutePath}")
            return@runCatching target
        }

        FileLogger.i(TAG, "mirroring graph to internal storage…")

        target.deleteRecursively()
        target.mkdirs()

        sourceFiles.forEach { file ->
            val relative = file.relativeTo(source).path
            val out = File(target, relative)
            out.parentFile?.mkdirs()
            file.copyTo(out, overwrite = true)
        }

        signatureFile.parentFile?.mkdirs()
        signatureFile.writeText(signature)

        FileLogger.i(TAG, "✅ mirrored ${sourceFiles.size} files, ${sourceFiles.sumOf { it.length() }} bytes")
        target
    }.onFailure {
        FileLogger.e(TAG, "mirror failed", it)
    }.getOrNull()
}