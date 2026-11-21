package com.google.notes.data.container

import java.io.File
import java.io.RandomAccessFile

/**
 * Опознавание контейнера по сигнатуре и структуре заголовка,
 * без опоры на имя файла или расширение.
 *
 * Заголовок: "NVC1" | version(int) | salt(16) | indexOffset(long)
 * По смещению indexOffset лежит long длины зашифрованного индекса.
 */
object ContainerProbe {

    private const val MAGIC = "NVC1"
    private const val VERSION = 1
    private const val HEADER_SIZE = 32L
    private const val SALT_SIZE = 16

    data class Header(
        val version: Int,
        val indexOffset: Long,
        val indexLength: Long,
        val fileSize: Long
    )

    fun read(file: File): Header? = runCatching {
        if (!file.isFile || !file.canRead()) return null

        val size = file.length()
        if (size < HEADER_SIZE + 8) return null

        RandomAccessFile(file, "r").use { raf ->
            val magic = ByteArray(4)
            raf.readFully(magic)
            if (String(magic, Charsets.US_ASCII) != MAGIC) return null

            val version = raf.readInt()
            if (version != VERSION) return null

            raf.seek(8L + SALT_SIZE)
            val indexOffset = raf.readLong()
            if (indexOffset < HEADER_SIZE || indexOffset + 8 > size) return null

            raf.seek(indexOffset)
            val indexLength = raf.readLong()
            if (indexLength <= 0 || indexOffset + 8 + indexLength > size) return null

            Header(version, indexOffset, indexLength, size)
        }
    }.getOrNull()

    fun isContainer(file: File): Boolean = read(file) != null
}