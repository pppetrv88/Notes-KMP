package com.google.notes.utils

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import java.io.File
import org.json.JSONObject

data class MbtilesMetadata(
    val minZoom: Int,
    val maxZoom: Int,
    val format: String,
    val vectorLayers: List<String>
)

data class DownloadedRegionInfo(
    val regionId: String,
    val name: String,
    val sizeBytes: Long
)

object OfflineMapManager {
    private const val TAG = "OfflineMapManager"
    private const val SERVER_PORT = 8085

    private var currentServer: MbtilesTileServer? = null
    private var currentRegionId: String? = null

    fun isRegionDownloaded(context: Context, regionId: String): Boolean =
        MapStorage.hasMap(regionId)

    fun getMbtilesFile(context: Context, regionId: String): File =
        MapStorage.getMapFile(regionId)

    fun readMetadata(context: Context, regionId: String): MbtilesMetadata? {
        val file = MapStorage.getMapFile(regionId)
        if (!file.exists()) return null

        return runCatching {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                val meta = mutableMapOf<String, String>()

                db.rawQuery("SELECT name, value FROM metadata", null).use { c ->
                    while (c.moveToNext()) {
                        meta[c.getString(0)] = c.getString(1) ?: ""
                    }
                }

                val format = meta["format"] ?: "pbf"
                val minZoom = meta["minzoom"]?.toIntOrNull() ?: 0
                val maxZoom = meta["maxzoom"]?.toIntOrNull() ?: 14

                val layers = mutableListOf<String>()
                val jsonText = meta["json"]

                if (!jsonText.isNullOrBlank()) {
                    runCatching {
                        val arr = JSONObject(jsonText).optJSONArray("vector_layers")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                layers.add(arr.getJSONObject(i).getString("id"))
                            }
                        }
                    }
                }

                FileLogger.i(
                    TAG,
                    "metadata $regionId: format=$format zoom=$minZoom..$maxZoom layers=${layers.joinToString(",")}"
                )

                MbtilesMetadata(minZoom, maxZoom, format, layers)
            }
        }.onFailure {
            FileLogger.e(TAG, "readMetadata failed for $regionId", it)
        }.getOrNull()
    }

    fun getDownloadedRegions(context: Context): List<DownloadedRegionInfo> {
        val baseDir = MapStorage.getBaseDir()

        return baseDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("cache_m_") && it.length() > 1024 }
            ?.mapNotNull { file ->
                val encoded = file.name.removePrefix("cache_m_").substringBeforeLast('.')
                val regionId = decode(encoded) ?: return@mapNotNull null

                DownloadedRegionInfo(
                    regionId = regionId,
                    name = RegionsProvider.loadRegions(context).find { it.id == regionId }?.title ?: regionId,
                    sizeBytes = file.length()
                )
            }
            ?.sortedByDescending { it.sizeBytes }
            ?: emptyList()
    }

    fun deleteRegion(context: Context, regionId: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        runCatching {
            stopServer(regionId)
            MapStorage.deleteMap(regionId)
        }.onSuccess { onComplete() }
            .onFailure { onError(it.message ?: "Ошибка удаления") }
    }

    fun startServer(context: Context, regionId: String): String? {
        if (currentServer != null && currentRegionId == regionId) {
            return "http://localhost:$SERVER_PORT/{z}/{x}/{y}.pbf"
        }

        stopCurrentServer()

        val file = MapStorage.getMapFile(regionId)
        if (!file.exists()) {
            FileLogger.w(TAG, "mbtiles not found for $regionId")
            return null
        }

        return runCatching {
            val server = MbtilesTileServer(context, file, SERVER_PORT)
            if (!server.openDatabase()) {
                server.shutdown()
                return null
            }

            server.start(NanoHTTPD_TIMEOUT, false)
            currentServer = server
            currentRegionId = regionId

            FileLogger.i(TAG, "✅ server started on port $SERVER_PORT for $regionId")
            "http://localhost:$SERVER_PORT/{z}/{x}/{y}.pbf"
        }.onFailure {
            FileLogger.e(TAG, "❌ server start failed", it)
        }.getOrNull()
    }

    fun stopServer(regionId: String) {
        if (currentRegionId == regionId) stopCurrentServer()
    }

    private fun stopCurrentServer() {
        runCatching { currentServer?.shutdown() }
        currentServer = null
        currentRegionId = null
    }

    fun getTileSource(context: Context, regionId: String): String {
        return startServer(context, regionId) ?: ""
    }

    fun isGraphDownloaded(context: Context, regionId: String): Boolean = MapStorage.hasGraph(regionId)

    fun getGraphSize(context: Context, regionId: String): Long = MapStorage.getGraphSize(regionId)

    fun deleteGraph(context: Context, regionId: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        runCatching {
            OfflineRouter.unloadGraph()
            MapStorage.deleteGraph(regionId)
        }.onSuccess { onComplete() }
            .onFailure { onError(it.message ?: "Ошибка удаления графа") }
    }

    private fun decode(s: String): String? = runCatching {
        String(Base64.decode(s, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
    }.getOrNull()

    private const val NanoHTTPD_TIMEOUT = 30_000
}