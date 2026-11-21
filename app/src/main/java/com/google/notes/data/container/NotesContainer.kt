package com.google.notes.data.container

import com.google.notes.utils.FileLogger
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Переносимый контейнер. Один файл: заголовок 32 байта, далее блобы,
 * в конце — зашифрованный индекс; смещение индекса лежит в заголовке.
 *
 * Заголовок: "NVC1" | version(int) | salt(16) | indexOffset(long)
 */
class NotesContainer(private val file: File) {

    data class Entry(
        val id: String,
        val name: String,
        val mime: String,
        val offset: Long,
        val length: Long
    )

    private val mutex = Mutex()
    private val lock = Any()

    private var index = mutableListOf<Entry>()
    private var key: SecretKey? = null
    private var iterations: Int = ContainerCrypto.DEFAULT_ITERATIONS
    private var loadedModified: Long = 0L

    companion object {
        private const val MAGIC = "NVC1"
        private const val VERSION = 1
        private const val HEADER_SIZE = 32L
        private const val META_PREFIX = "__meta_"
        private const val BUF = 64 * 1024
    }

    fun path(): String = file.absolutePath

    fun exists(): Boolean = file.exists() && file.length() >= HEADER_SIZE

    fun isLocked(): Boolean = key == null

    fun lock() = synchronized(lock) {
        key = null
        FileLogger.i("Container", "Заблокирован: ${file.name}")
    }

    fun create(pin: String) = synchronized(lock) {
        file.parentFile?.mkdirs()
        val salt = ContainerCrypto.randomSalt()
        iterations = ContainerCrypto.DEFAULT_ITERATIONS
        key = ContainerCrypto.deriveKey(pin, salt, iterations)

        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(0)
            raf.writeBytes(MAGIC)
            raf.writeInt(VERSION)
            raf.write(salt)
            raf.writeLong(HEADER_SIZE)
        }

        index = mutableListOf()
        appendIndex()
        loadedModified = file.lastModified()

        FileLogger.i("Container", "Создан ${file.name}")
    }

    /** Открывает контейнер; неверный PIN приводит к исключению при расшифровке индекса. */
    fun open(pin: String) = synchronized(lock) {
        val modified = file.lastModified()
        if (key != null && index.isNotEmpty() && modified == loadedModified) return@synchronized

        RandomAccessFile(file, "r").use { raf ->
            val magic = ByteArray(4)
            raf.readFully(magic)
            require(String(magic) == MAGIC) { "Файл не является контейнером Notes" }

            val version = raf.readInt()
            require(version == VERSION) { "Неподдерживаемая версия контейнера: $version" }

            val salt = ByteArray(ContainerCrypto.SALT_SIZE)
            raf.readFully(salt)

            val indexOffset = raf.readLong()
            val candidate = ContainerCrypto.deriveKey(pin, salt, iterations)

            raf.seek(indexOffset)
            val len = raf.readLong()
            val sealed = ByteArray(len.toInt())
            raf.readFully(sealed)

            val plain = ContainerCrypto.decryptBytes(sealed, candidate)
            index = parseIndex(String(plain, Charsets.UTF_8)).toMutableList()
            key = candidate
            loadedModified = modified
        }

        FileLogger.i("Container", "Открыт ${file.name}, записей: ${index.size}")
    }

    fun entries(): List<Entry> = synchronized(lock) {
        index.filter { !it.id.startsWith(META_PREFIX) }
    }

    fun find(id: String): Entry? = synchronized(lock) { index.firstOrNull { it.id == id } }

    suspend fun putBlob(
        id: String,
        name: String,
        mime: String,
        input: InputStream
    ): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            synchronized(lock) {
                val secret = requireKey()
                val offset: Long
                val length: Long

                RandomAccessFile(file, "rw").use { raf ->
                    raf.seek(raf.length())
                    offset = raf.filePointer
                    ContainerCrypto.encryptStream(input, RafOutputStream(raf), secret)
                    length = raf.filePointer - offset
                }

                index.removeAll { it.id == id }
                index.add(Entry(id, name, mime, offset, length))
                appendIndex()
            }
        }
    }

    suspend fun openBlob(id: String): InputStream = withContext(Dispatchers.IO) {
        val entry = find(id) ?: error("Вложение не найдено: $id")
        val secret = requireKey()

        val raf = RandomAccessFile(file, "r")
        try {
            raf.seek(entry.offset)
            ChunkDecryptInputStream(BoundedInputStream(RafInputStream(raf), entry.length), secret)
        } catch (e: Exception) {
            runCatching { raf.close() }
            throw e
        }
    }

    suspend fun removeBlob(id: String): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            synchronized(lock) {
                index.removeAll { it.id == id }
                appendIndex()
            }
        }
    }

    suspend fun putMeta(name: String, bytes: ByteArray): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            synchronized(lock) {
                val secret = requireKey()
                val id = META_PREFIX + name
                val offset: Long
                val length: Long

                RandomAccessFile(file, "rw").use { raf ->
                    raf.seek(raf.length())
                    offset = raf.filePointer
                    ContainerCrypto.encryptStream(bytes.inputStream(), RafOutputStream(raf), secret)
                    length = raf.filePointer - offset
                }

                index.removeAll { it.id == id }
                index.add(Entry(id, name, "text/plain", offset, length))
                appendIndex()
            }
        }
    }

    suspend fun getMeta(name: String): ByteArray? = withContext(Dispatchers.IO) {
        val entry = find(META_PREFIX + name) ?: return@withContext null
        val secret = requireKey()

        runCatching {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(entry.offset)
                val out = java.io.ByteArrayOutputStream()
                ChunkDecryptInputStream(
                    BoundedInputStream(RafInputStream(raf), entry.length),
                    secret
                ).use { it.copyTo(out, BUF) }
                out.toByteArray()
            }
        }.onFailure {
            FileLogger.e("Container", "Не удалось прочитать мету $name", it)
        }.getOrNull()
    }

    /** Перезаписывает контейнер без удалённых блобов. */
    suspend fun compact(): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            synchronized(lock) {
                val secret = requireKey()
                val salt = readSalt()
                val tmp = File(file.absolutePath + ".compact")
                val rebuilt = mutableListOf<Entry>()

                RandomAccessFile(tmp, "rw").use { out ->
                    out.writeBytes(MAGIC)
                    out.writeInt(VERSION)
                    out.write(salt)
                    out.writeLong(HEADER_SIZE)

                    val buffer = ByteArray(BUF)

                    RandomAccessFile(file, "r").use { src ->
                        index.forEach { entry ->
                            src.seek(entry.offset)
                            val start = out.filePointer
                            var remaining = entry.length

                            while (remaining > 0) {
                                val n = src.read(buffer, 0, minOf(BUF.toLong(), remaining).toInt())
                                if (n <= 0) break
                                out.write(buffer, 0, n)
                                remaining -= n
                            }

                            rebuilt.add(entry.copy(offset = start, length = out.filePointer - start))
                        }
                    }

                    index = rebuilt
                    val sealed = ContainerCrypto.encryptBytes(renderIndex(index).toByteArray(), secret)
                    val indexOffset = out.filePointer
                    out.writeLong(sealed.size.toLong())
                    out.write(sealed)
                    out.seek(24)
                    out.writeLong(indexOffset)
                    out.fd.sync()
                }

                val backup = File(file.absolutePath + ".bak")
                backup.delete()
                if (!file.renameTo(backup)) error("Не удалось отложить исходный контейнер")
                if (!tmp.renameTo(file)) {
                    backup.renameTo(file)
                    error("Не удалось заменить контейнер")
                }
                backup.delete()

                loadedModified = file.lastModified()
                FileLogger.i("Container", "Уплотнён ${file.name}, записей: ${index.size}")
            }
        }
    }

    private fun requireKey(): SecretKey =
        key ?: error("Контейнер заблокирован")

    private fun readSalt(): ByteArray {
        val salt = ByteArray(ContainerCrypto.SALT_SIZE)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(8)
            raf.readFully(salt)
        }
        return salt
    }

    private fun appendIndex() {
        val secret = requireKey()
        val sealed = ContainerCrypto.encryptBytes(renderIndex(index).toByteArray(), secret)

        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(raf.length())
            val offset = raf.filePointer
            raf.writeLong(sealed.size.toLong())
            raf.write(sealed)
            raf.seek(24)
            raf.writeLong(offset)
            raf.fd.sync()
        }

        loadedModified = file.lastModified()
    }

    private fun renderIndex(entries: List<Entry>): String =
        entries.joinToString("\n") {
            "${it.id}|||${it.name}|||${it.mime}|||${it.offset}|||${it.length}"
        }

    private fun parseIndex(text: String): List<Entry> =
        text.split("\n").filter { it.isNotBlank() }.mapNotNull { line ->
            val parts = line.split("|||")
            if (parts.size < 5) return@mapNotNull null
            Entry(
                id = parts[0],
                name = parts[1],
                mime = parts[2],
                offset = parts[3].toLongOrNull() ?: return@mapNotNull null,
                length = parts[4].toLongOrNull() ?: return@mapNotNull null
            )
        }
}

private class RafInputStream(private val raf: RandomAccessFile) : InputStream() {
    override fun read(): Int = raf.read()
    override fun read(b: ByteArray, off: Int, len: Int): Int = raf.read(b, off, len)
    override fun close() { runCatching { raf.close() } }
}

private class RafOutputStream(private val raf: RandomAccessFile) : OutputStream() {
    override fun write(b: Int) { raf.write(b) }
    override fun write(b: ByteArray, off: Int, len: Int) { raf.write(b, off, len) }
}

private class BoundedInputStream(
    private val src: InputStream,
    private var remaining: Long
) : InputStream() {

    override fun read(): Int {
        if (remaining <= 0) return -1
        val b = src.read()
        if (b >= 0) remaining--
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (remaining <= 0) return -1
        val n = src.read(b, off, minOf(len.toLong(), remaining).toInt())
        if (n > 0) remaining -= n
        return n
    }

    override fun close() { runCatching { src.close() } }
}