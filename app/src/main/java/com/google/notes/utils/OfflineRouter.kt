package com.google.notes.utils

import android.content.Context
import com.graphhopper.GHRequest
import com.graphhopper.GraphHopper
import com.graphhopper.ResponsePath
import com.graphhopper.config.Profile
import java.io.File
import java.util.Locale

object OfflineRouter {

    private const val TAG = "OfflineRouter"

    data class OfflineRoute(
        val points: List<Pair<Double, Double>>,
        val distanceMeters: Double,
        val durationSeconds: Double,
        val alternatives: Int,
        val flexible: Boolean
    )

    sealed interface Outcome {
        data class Ok(val route: OfflineRoute) : Outcome
        data class Failed(val reason: String) : Outcome
    }

    private var graphHopper: GraphHopper? = null
    private var currentRegionId: String? = null

    fun getGraphDir(context: Context, regionId: String): File = MapStorage.getGraphDir(regionId)

    fun isGraphDownloaded(context: Context, regionId: String): Boolean = MapStorage.hasGraph(regionId)

    fun loadedRegionId(): String? = currentRegionId

    fun loadGraph(context: Context, regionId: String): String? {
        if (graphHopper != null && currentRegionId == regionId) return null

        unloadGraph()

        val external = MapStorage.getGraphDir(regionId)
        val externalFiles = external.walkTopDown().filter { it.isFile }.toList()

        if (!external.exists() || externalFiles.isEmpty()) {
            FileLogger.e(TAG, "graph dir empty: ${external.absolutePath}")
            return "Папка графа пуста"
        }

        val dir = mirrorToInternal(context, regionId, external, externalFiles)
            ?: return "Не удалось подготовить граф"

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
            FileLogger.w(TAG, "load() threw: ${it.message}")
        }.getOrNull() == true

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
        }

        if (!loaded) {
            runCatching { hopper.close() }
            return "Не удалось открыть граф"
        }

        graphHopper = hopper
        currentRegionId = regionId

        val available = runCatching { hopper.profiles.map { it.name } }.getOrDefault(emptyList())
        FileLogger.i(TAG, "✅ graph loaded: $regionId, profiles=$available")

        return null
    }

    fun unloadGraph() {
        runCatching { graphHopper?.close() }
        graphHopper = null
        currentRegionId = null
    }

    /**
     * Строит маршрут, перебирая альтернативы и выбирая самый короткий по дистанции.
     * Цепочка попыток: альтернативы на CH → альтернативы в гибком режиме → обычный гибкий режим.
     */
    fun route(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        vehicle: String
    ): Outcome {
        val hopper = graphHopper ?: return Outcome.Failed("Граф не загружен")
        val profile = pickProfile(hopper, vehicle)
        val errors = mutableListOf<String>()

        val attempts = listOf(
            Attempt(alternatives = true, flexible = false),
            Attempt(alternatives = true, flexible = true),
            Attempt(alternatives = false, flexible = true)
        )

        attempts.forEach { attempt ->
            val paths = requestPaths(hopper, profile, fromLat, fromLon, toLat, toLon, attempt, errors)

            if (!paths.isNullOrEmpty()) {
                val shortest = paths.minByOrNull { it.distance } ?: return@forEach
                val points = ArrayList<Pair<Double, Double>>(shortest.points.size())

                for (i in 0 until shortest.points.size()) {
                    points.add(Pair(shortest.points[i].lat, shortest.points[i].lon))
                }

                if (points.size < 2) return@forEach

                val duration = if (shortest.time > 0) {
                    shortest.time / 1000.0
                } else {
                    shortest.distance / if (profile == "car") 13.9 else 1.39
                }

                FileLogger.i(
                    TAG,
                    "✅ route[$profile] alt=${paths.size} flex=${attempt.flexible}: " +
                            "${points.size} pts, ${shortest.distance.toInt()} m, ${(duration / 60).toInt()} min"
                )

                return Outcome.Ok(
                    OfflineRoute(
                        points = points,
                        distanceMeters = shortest.distance,
                        durationSeconds = duration,
                        alternatives = paths.size,
                        flexible = attempt.flexible
                    )
                )
            }
        }

        val reason = errors.firstOrNull() ?: "Маршрут не найден"
        FileLogger.w(TAG, "❌ route[$profile] failed: $reason")
        return Outcome.Failed(reason)
    }

    private data class Attempt(val alternatives: Boolean, val flexible: Boolean)

    private fun requestPaths(
        hopper: GraphHopper,
        profile: String,
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        attempt: Attempt,
        errors: MutableList<String>
    ): List<ResponsePath>? = runCatching {
        val request = GHRequest(fromLat, fromLon, toLat, toLon)
            .setProfile(profile)
            .setLocale(Locale.US)

        if (attempt.alternatives) {
            request.setAlgorithm("alternative_route")
            request.hints.putObject("alternative_route.max_paths", 4)
            request.hints.putObject("alternative_route.max_weight_factor", 3.0)
            request.hints.putObject("alternative_route.max_share_factor", 0.85)
        }

        if (attempt.flexible) {
            request.hints.putObject("ch.disable", true)
            request.hints.putObject("max_visited_nodes", 400_000)
        }

        val response = hopper.route(request)

        if (response.hasErrors()) {
            val message = response.errors.joinToString("; ") { it.message ?: it.javaClass.simpleName }
            errors.add(message)
            FileLogger.w(TAG, "attempt alt=${attempt.alternatives} flex=${attempt.flexible}: $message")
            return null
        }

        val all = runCatching { response.all }.getOrNull().orEmpty()
        if (all.isNotEmpty()) all else listOf(response.best)
    }.onFailure {
        errors.add(it.message ?: it.javaClass.simpleName)
        FileLogger.w(TAG, "attempt threw: ${it.message}")
    }.getOrNull()

    fun getRoute(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        vehicle: String
    ): List<Pair<Double, Double>>? =
        (route(fromLat, fromLon, toLat, toLon, vehicle) as? Outcome.Ok)?.route?.points

    fun getRouteDistance(
        fromLat: Double,
        fromLon: Double,
        toLat: Double,
        toLon: Double,
        vehicle: String
    ): Double? =
        (route(fromLat, fromLon, toLat, toLon, vehicle) as? Outcome.Ok)?.route?.distanceMeters

    private fun pickProfile(hopper: GraphHopper, vehicle: String): String {
        val available = runCatching { hopper.profiles.map { it.name } }.getOrDefault(emptyList())

        return when {
            vehicle in available -> vehicle
            "foot" in available && vehicle == "foot" -> "foot"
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
            return@runCatching target
        }

        FileLogger.i(TAG, "mirroring graph to internal storage…")

        target.deleteRecursively()
        target.mkdirs()

        sourceFiles.forEach { file ->
            val out = File(target, file.relativeTo(source).path)
            out.parentFile?.mkdirs()
            file.copyTo(out, overwrite = true)
        }

        signatureFile.parentFile?.mkdirs()
        signatureFile.writeText(signature)

        FileLogger.i(TAG, "✅ mirrored ${sourceFiles.size} files")
        target
    }.onFailure {
        FileLogger.e(TAG, "mirror failed", it)
    }.getOrNull()
}