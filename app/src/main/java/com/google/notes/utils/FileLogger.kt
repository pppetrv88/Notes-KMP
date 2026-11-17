package com.google.notes.utils

import android.os.Environment
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FileLogger {
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())

    private fun getLogFile(): File {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "map_log.txt")
    }

    private fun writeToFile(tag: String, level: String, message: String) {
        runCatching {
            val file = getLogFile()
            val stamp = dateFormat.format(Date())
            file.appendText("[$stamp] [$level] [$tag] $message\n")
        }
    }

    fun d(tag: String, message: String) {
        Log.d(tag, message)
        writeToFile(tag, "D", message)
    }

    fun i(tag: String, message: String) {
        Log.i(tag, message)
        writeToFile(tag, "I", message)
    }

    fun w(tag: String, message: String) {
        Log.w(tag, message)
        writeToFile(tag, "W", message)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) {
            Log.e(tag, message, throwable)
        } else {
            Log.e(tag, message)
        }
        writeToFile(tag, "E", message)
        throwable?.let {
            writeToFile(tag, "E", "${it.javaClass.simpleName}: ${it.message}")
            it.stackTrace.take(5).forEach { frame ->
                writeToFile(tag, "E", "    at $frame")
            }
        }
    }
}