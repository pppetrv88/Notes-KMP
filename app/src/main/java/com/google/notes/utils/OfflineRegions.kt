package com.google.notes.utils

data class OfflineRegionModel(
    val id: String,
    val title: String,
    val mapUrl: String,
    val graphUrl: String,
    val mapSize: Long,
    val graphSize: Long,
    val bounds: List<Pair<Double, Double>>
)

object OfflineRegions {

    private val regions = listOf(
        OfflineRegionModel(
            id = "moscow",
            title = "Москва и область",
            mapUrl = "https://example.com/maps/moscow.mbtiles",
            graphUrl = "https://example.com/graphs/moscow-gh.zip",
            mapSize = 500_000_000L,
            graphSize = 200_000_000L,
            bounds = listOf(
                Pair(55.5, 37.3),
                Pair(56.0, 38.0)
            )
        ),
        OfflineRegionModel(
            id = "spb",
            title = "Санкт-Петербург",
            mapUrl = "https://example.com/maps/spb.mbtiles",
            graphUrl = "https://example.com/graphs/spb-gh.zip",
            mapSize = 300_000_000L,
            graphSize = 150_000_000L,
            bounds = listOf(
                Pair(59.8, 30.1),
                Pair(60.1, 30.5)
            )
        )
    )

    fun getAllRegions(): List<OfflineRegionModel> = regions

    fun getRegionById(id: String): OfflineRegionModel? =
        regions.find { it.id == id }

    fun findRegionForPoint(lat: Double, lon: Double): OfflineRegionModel? {
        return regions.firstOrNull { region ->
            val minLat = region.bounds.minOf { it.first }
            val maxLat = region.bounds.maxOf { it.first }
            val minLon = region.bounds.minOf { it.second }
            val maxLon = region.bounds.maxOf { it.second }

            lat in minLat..maxLat && lon in minLon..maxLon
        }
    }
}