package com.google.notes.utils

import android.content.Context
import android.os.Environment
import java.io.File

object MapStorage {

    private var baseDir: File? = null

    fun init(context: Context) {
        if (baseDir == null) {
            // 1. Пытаемся использовать корень внешнего хранилища (SD-карта / внутренняя память)
            val externalDir = Environment.getExternalStorageDirectory()
            val targetDir = File(externalDir, "OfflineMaps")
            
            // 2. Проверяем, можем ли мы создавать там папки (требует разрешения MANAGE_EXTERNAL_STORAGE на Android 11+)
            if (targetDir.exists() || targetDir.mkdirs()) {
                baseDir = targetDir
                FileLogger.i("MapStorage", "✅ Using external storage: ${baseDir?.absolutePath}")
            } else {
                // 3. Фоллбэк: если нет прав или внешнее хранилище недоступно, используем внутреннюю память приложения
                baseDir = File(context.filesDir, "maps")
                baseDir?.mkdirs()
                FileLogger.w("MapStorage", "⚠️ External storage not writable, using internal fallback: ${baseDir?.absolutePath}")
            }
        }
    }

    fun getBaseDir(): File {
        return baseDir ?: throw IllegalStateException("MapStorage not initialized. Call init(context) first.")
    }

    fun getMapFile(regionId: String): File {
        return File(getBaseDir(), "cache_m_${encode(regionId)}.mbtiles") // .mbtiles понятнее, чем .bin
    }

    fun getGraphDir(regionId: String): File {
        return File(getBaseDir(), "graph_$regionId").apply { mkdirs() }
    }

    fun hasMap(regionId: String): Boolean {
        val file = getMapFile(regionId)
        return file.exists() && file.length() > 1024
    }

    fun hasGraph(regionId: String): Boolean {
        val dir = getGraphDir(regionId)
        // Граф считается загруженным, если директория существует и в ней есть файлы
        return dir.exists() && dir.listFiles()?.isNotEmpty() == true
    }

    fun deleteMap(regionId: String) {
        getMapFile(regionId).delete()
    }

    fun deleteGraph(regionId: String) {
        getGraphDir(regionId).deleteRecursively()
    }

    fun getGraphSize(regionId: String): Long {
        val dir = getGraphDir(regionId)
        return if (dir.exists()) {
            dir.walkTopDown().filter { it.isFile }.map { it.length() }.sum()
        } else {
            0L
        }
    }

    private fun encode(s: String): String =
        android.util.Base64.encodeToString(
            s.toByteArray(Charsets.UTF_8),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
        )
}