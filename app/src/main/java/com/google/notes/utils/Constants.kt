package com.google.notes.utils

object Constants {
    const val githubUserName = "ppetrv-1575403-dot"
    private const val BASE_DOWNLOAD_URL = "https://github.com/$githubUserName/map-tiles/releases/download/maps"
    
    fun getMbtilesUrl(regionId: String): String {
        return "$BASE_DOWNLOAD_URL/${regionId}.mbtiles"
    }

    fun getGraphUrl(regionId: String): String {
        return "$BASE_DOWNLOAD_URL/${regionId}_graph.zip"
    }
}