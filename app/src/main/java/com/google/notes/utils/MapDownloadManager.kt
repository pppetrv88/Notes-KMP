package com.google.notes.utils

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

object MapDownloadManager {
    enum class Status { IDLE, DOWNLOADING, PAUSED, COMPLETED, ERROR }
    enum class Phase { MAPS, GRAPH }

    data class State(
        val status: Status = Status.IDLE,
        val phase: Phase? = null,
        val progress: Float = 0f,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val error: String? = null
    )

    private val jobs = ConcurrentHashMap<String, Job>()
    private val states = ConcurrentHashMap<String, MutableStateFlow<State>>()

    fun getState(regionId: String): StateFlow<State> =
        states.getOrPut(regionId) { MutableStateFlow(State()) }

    fun isActive(regionId: String): Boolean =
        states[regionId]?.value?.status == Status.DOWNLOADING

    private fun updateState(regionId: String, newState: State) {
        val state = states[regionId] ?: return
        FileLogger.d("MapDL_State", "Updating $regionId: status=${newState.status}, phase=${newState.phase}, progress=${newState.progress}")
        state.value = newState
    }

    fun start(context: Context, regionId: String, forceAll: Boolean = false) {
        FileLogger.i("MapDL", "▶️ start() called for region=$regionId, forceAll=$forceAll")
        
        cancelDownload(regionId)
        val state = states.getOrPut(regionId) { MutableStateFlow(State()) }
        if (state.value.status == Status.ERROR) updateState(regionId, State())

        val appCtx = context.applicationContext
        val job = CoroutineScope(Dispatchers.IO).launch {
            try {
                val needMaps = forceAll || !MapStorage.hasMap(regionId)
                val needGraph = forceAll || !MapStorage.hasGraph(regionId)

                FileLogger.i("MapDL", "needMaps=$needMaps, needGraph=$needGraph")

                if (needMaps) {
                    if (forceAll) MapStorage.deleteMap(regionId)
                    updateState(regionId, State(status = Status.DOWNLOADING, phase = Phase.MAPS, error = null))
                    downloadMap(appCtx, regionId, Constants.getMbtilesUrl(regionId)) { progress, downloaded, total ->
                        updateState(regionId, getState(regionId).value.copy(progress = progress, downloadedBytes = downloaded, totalBytes = total))
                    }
                }
                
                if (needGraph) {
                    if (forceAll) MapStorage.deleteGraph(regionId)
                    updateState(regionId, State(status = Status.DOWNLOADING, phase = Phase.GRAPH, progress = 0f))
                    downloadGraph(appCtx, regionId, Constants.getGraphUrl(regionId)) { progress, downloaded, total ->
                        updateState(regionId, getState(regionId).value.copy(progress = progress, downloadedBytes = downloaded, totalBytes = total))
                    }
                }
                
                updateState(regionId, State(status = Status.COMPLETED, phase = null, progress = 1f))
                FileLogger.i("MapDL", "✅ Download completed for $regionId")
            } catch (e: CancellationException) {
                updateState(regionId, getState(regionId).value.copy(status = Status.PAUSED))
                FileLogger.w("MapDL", "Download paused for $regionId")
                throw e
            } catch (e: Exception) {
                FileLogger.e("MapDL", "❌ Download failed for $regionId: ${e.message}", e)
                updateState(regionId, getState(regionId).value.copy(status = Status.ERROR, error = e.message ?: "Неизвестная ошибка"))
            }
        }
        jobs[regionId] = job
    }

    fun pause(regionId: String) = cancelDownload(regionId)

    fun resetState(regionId: String) {
        updateState(regionId, State())
    }

    private fun cancelDownload(regionId: String) {
        jobs.remove(regionId)?.cancel()
    }

    private suspend fun downloadMap(
        context: Context, regionId: String, url: String, onProgress: (Float, Long, Long) -> Unit
    ) {
        FileLogger.d("MapDL", "📥 Downloading MAP: $url")
        
        val targetFile = MapStorage.getMapFile(regionId)
        targetFile.parentFile?.mkdirs()
        val tmpFile = File(targetFile.parentFile, "tmp_dl_${regionId}.bin")
        val existingBytes = if (tmpFile.exists()) tmpFile.length() else 0L

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 30_000; instanceFollowRedirects = true
            if (existingBytes > 0) setRequestProperty("Range", "bytes=$existingBytes-")
        }

        val code = connection.responseCode
        FileLogger.d("MapDL", "MAP HTTP code: $code")
        
        val totalSize: Long
        when (code) {
            200 -> { totalSize = connection.contentLengthLong; tmpFile.delete() }
            206 -> {
                totalSize = connection.getHeaderField("Content-Range")?.substringAfterLast("/")?.toLongOrNull()
                    ?: (existingBytes + connection.contentLengthLong)
            }
            416 -> { 
                FileLogger.w("MapDL", "HTTP 416, restarting")
                tmpFile.delete(); connection.disconnect()
                return downloadMap(context, regionId, url, onProgress) 
            }
            else -> { connection.disconnect(); throw Exception("Карта недоступна (HTTP $code)") }
        }

        try {
            connection.inputStream.use { input ->
                FileOutputStream(tmpFile, true).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = existingBytes
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        coroutineContext.ensureActive()
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalSize > 0) onProgress(downloaded.toFloat() / totalSize.toFloat(), downloaded, totalSize)
                    }
                }
            }
        } finally { connection.disconnect() }

        if (tmpFile.length() < 1024) { tmpFile.delete(); throw Exception("Файл карты слишком мал") }
        if (targetFile.exists()) targetFile.delete()
        if (!tmpFile.renameTo(targetFile)) { tmpFile.copyTo(targetFile, overwrite = true); tmpFile.delete() }
        FileLogger.i("MapDL", "✅ Map saved: ${targetFile.length()} bytes")
    }

    private suspend fun downloadGraph(
        context: Context, regionId: String, url: String, onProgress: (Float, Long, Long) -> Unit
    ) {
        FileLogger.d("MapDL", "📥 Downloading GRAPH ZIP: $url")
        val zipTmp = File(context.cacheDir, "tmp_${regionId}_graph.zip")
        val existingBytes = if (zipTmp.exists()) zipTmp.length() else 0L

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 30_000; instanceFollowRedirects = true
            if (existingBytes > 0) setRequestProperty("Range", "bytes=$existingBytes-")
        }

        val code = connection.responseCode
        FileLogger.d("MapDL", "GRAPH HTTP code: $code")
        
        val totalSize: Long
        when (code) {
            200 -> { totalSize = connection.contentLengthLong; zipTmp.delete() }
            206 -> {
                totalSize = connection.getHeaderField("Content-Range")?.substringAfterLast("/")?.toLongOrNull()
                    ?: (existingBytes + connection.contentLengthLong)
            }
            416 -> { 
                FileLogger.w("MapDL", "HTTP 416, restarting graph")
                zipTmp.delete(); connection.disconnect()
                return downloadGraph(context, regionId, url, onProgress) 
            }
            else -> { connection.disconnect(); throw Exception("Граф недоступен (HTTP $code)") }
        }

        try {
            connection.inputStream.use { input ->
                FileOutputStream(zipTmp, true).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = existingBytes
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        coroutineContext.ensureActive()
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalSize > 0) onProgress(downloaded.toFloat() / totalSize.toFloat(), downloaded, totalSize)
                    }
                }
            }
        } finally { connection.disconnect() }

        if (zipTmp.length() < 1024) { zipTmp.delete(); throw Exception("ZIP графа слишком мал") }
        FileLogger.i("MapDL", "✅ Graph ZIP downloaded: ${zipTmp.length()} bytes")

        val readyDir = File(context.cacheDir, "ready_${regionId}_graph")
        if (readyDir.exists()) readyDir.deleteRecursively()
        readyDir.mkdirs()

        var fileCount = 0
        try {
            ZipInputStream(zipTmp.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    coroutineContext.ensureActive()
                    val outFile = File(readyDir, entry.name)
                    if (entry.isDirectory) outFile.mkdirs()
                    else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                        fileCount++
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            FileLogger.i("MapDL", "Extracted $fileCount files to readyDir")

            val finalDir = MapStorage.getGraphDir(regionId)
            val leftoverTmp = File(finalDir.parentFile, "tmp_final_${regionId}")
            if (leftoverTmp.exists()) leftoverTmp.deleteRecursively()

            val topLevel = readyDir.listFiles()?.filter { it.isDirectory }
            val sourceDir = if (topLevel != null && topLevel.size == 1 && (readyDir.listFiles()?.size ?: 0) == 1) {
                FileLogger.d("MapDL", "Detected single root folder in ZIP")
                topLevel[0]
            } else { readyDir }

            sourceDir.copyRecursively(leftoverTmp, overwrite = true)

            val files = leftoverTmp.walkTopDown().filter { it.isFile }.toList()
            FileLogger.i("MapDL", "Final structure has ${files.size} files")
            
            if (files.isEmpty()) { leftoverTmp.deleteRecursively(); throw Exception("Граф распакован, но папка пуста") }

            if (finalDir.exists()) finalDir.deleteRecursively()
            if (!leftoverTmp.renameTo(finalDir)) {
                FileLogger.w("MapDL", "Rename failed, using copy fallback")
                leftoverTmp.copyRecursively(finalDir, overwrite = true)
                leftoverTmp.deleteRecursively()
            }
            FileLogger.i("MapDL", "✅ Graph installed to ${finalDir.absolutePath}")
        } finally {
            zipTmp.delete()
            readyDir.deleteRecursively()
        }
    }
}