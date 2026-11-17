package com.google.notes.utils

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class MbtilesTileServer(
    private val context: Context,
    private val mbtilesFile: File,
    port: Int
) : NanoHTTPD(port) {

    private var database: SQLiteDatabase? = null
    private val hits = AtomicInteger(0)
    private val misses = AtomicInteger(0)

    fun openDatabase(): Boolean {
        return try {
            database = SQLiteDatabase.openDatabase(
                mbtilesFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            )

            val count = database?.rawQuery("SELECT COUNT(*) FROM tiles", null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else 0L
            } ?: 0L

            FileLogger.i("MbtilesServer", "✅ opened ${mbtilesFile.name}, tiles=$count")
            count > 0
        } catch (e: Exception) {
            FileLogger.e("MbtilesServer", "❌ open failed: ${mbtilesFile.absolutePath}", e)
            false
        }
    }

    override fun serve(session: IHTTPSession): Response {
        val parts = session.uri.trim('/').split("/")

        if (parts.size < 3) {
            FileLogger.w("MbtilesServer", "bad uri: ${session.uri}")
            return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "bad uri")
        }

        val z = parts[parts.size - 3].toIntOrNull()
        val x = parts[parts.size - 2].toIntOrNull()
        val y = parts[parts.size - 1].substringBefore('.').toIntOrNull()

        if (z == null || x == null || y == null) {
            FileLogger.w("MbtilesServer", "bad coords: ${session.uri}")
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "bad coords")
        }

        // MBTiles хранит тайлы в схеме TMS — Y инвертирован относительно XYZ
        val tmsY = (1 shl z) - 1 - y

        return try {
            val db = database ?: return newFixedLengthResponse(
                Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "db closed"
            )

            val tile = db.rawQuery(
                "SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=?",
                arrayOf(z.toString(), x.toString(), tmsY.toString())
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getBlob(0) else null
            }

            if (tile == null || tile.isEmpty()) {
                val total = misses.incrementAndGet()
                if (total <= 30 || total % 100 == 0) {
                    FileLogger.w("MbtilesServer", "MISS z=$z x=$x y=$y (tmsY=$tmsY), total misses=$total")
                }
                return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "no tile")
            }

            val total = hits.incrementAndGet()
            if (total <= 20 || total % 100 == 0) {
                FileLogger.d("MbtilesServer", "HIT z=$z x=$x y=$y size=${tile.size}, total hits=$total")
            }

            val response = newFixedLengthResponse(
                Response.Status.OK,
                "application/x-protobuf",
                ByteArrayInputStream(tile),
                tile.size.toLong()
            )

            // Определяем gzip по magic bytes, а не вслепую
            val gzipped = tile.size > 2 &&
                (tile[0].toInt() and 0xFF) == 0x1F &&
                (tile[1].toInt() and 0xFF) == 0x8B

            if (gzipped) {
                response.addHeader("Content-Encoding", "gzip")
            }

            response.addHeader("Access-Control-Allow-Origin", "*")
            response.addHeader("Cache-Control", "max-age=86400")
            response
        } catch (e: Exception) {
            FileLogger.e("MbtilesServer", "serve error z=$z x=$x y=$y", e)
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "error")
        }
    }

    fun shutdown() {
        FileLogger.i("MbtilesServer", "shutdown: hits=${hits.get()}, misses=${misses.get()}")

        runCatching { database?.close() }
        database = null

        runCatching { stop() }
    }
}