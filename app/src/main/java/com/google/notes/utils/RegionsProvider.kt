package com.google.notes.utils

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URL

data class OfflineRegion(
    val id: String,
    val name: String,
    val title: String,
    val displayName: String,
    val latNorth: Double,
    val lonEast: Double,
    val latSouth: Double,
    val lonWest: Double,
    val minZoom: Int,
    val maxZoom: Int,
    val approximateSizeMb: Int
)

object RegionsProvider {
    private const val REGIONS_FILENAME = "regions.json"
    private const val baseUrl = "https://raw.githubusercontent.com/${Constants.githubUserName}/map-tiles/main"
    private const val REGIONS_URL = "$baseUrl/$REGIONS_FILENAME"

    fun loadRegions(context: Context): List<OfflineRegion> {
        return try {
            val cachedFile = File(MapStorage.getBaseDir(), REGIONS_FILENAME)
            if (cachedFile.exists()) {
                parseRegionsJson(cachedFile.readText())
            } else {
                val jsonText = context.assets.open(REGIONS_FILENAME).bufferedReader().use { it.readText() }
                parseRegionsJson(jsonText)
            }
        } catch (e: Exception) {
            FileLogger.e("RegionsProvider", "Failed to load regions", e)
            emptyList()
        }
    }

    suspend fun refreshRegionsFromServer(context: Context): Result<List<OfflineRegion>> {
        return withContext(Dispatchers.IO) {
            try {
                val regionsText = URL(REGIONS_URL).readText()
                val regionsFile = File(MapStorage.getBaseDir(), REGIONS_FILENAME)
                regionsFile.writeText(regionsText)
                FileLogger.i("RegionsProvider", "Regions refreshed from server")
                Result.success(parseRegionsJson(regionsText))
            } catch (e: Exception) {
                FileLogger.e("RegionsProvider", "Failed to refresh regions, using fallback", e)
                Result.success(loadRegions(context))
            }
        }
    }

    private fun parseRegionsJson(jsonText: String): List<OfflineRegion> {
        val jsonObj = JSONObject(jsonText)
        val regionsArray = jsonObj.getJSONArray("regions")

        return (0 until regionsArray.length()).map { i ->
            val regionObj = regionsArray.getJSONObject(i)
            val name = regionObj.getString("name")
            val title = regionObj.getString("title")
            val bbox = regionObj.getString("bbox").split(",").map { it.trim().toDouble() }
            val maxzoom = if (regionObj.has("maxzoom")) regionObj.getInt("maxzoom") else 15

            OfflineRegion(
                id = name,
                name = name,
                title = title,
                displayName = title,
                latNorth = bbox[3],
                lonEast = bbox[2],
                latSouth = bbox[1],
                lonWest = bbox[0],
                minZoom = 0,
                maxZoom = maxzoom,
                approximateSizeMb = 0
            )
        }
    }

    fun findRegionForPoint(regions: List<OfflineRegion>, lat: Double, lon: Double): OfflineRegion? {
        return regions.firstOrNull { r ->
            lat in r.latSouth..r.latNorth && lon in r.lonWest..r.lonEast
        }
    }
}