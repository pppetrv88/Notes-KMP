package com.google.notes.data.notebook

import com.google.notes.domain.repository.AttachmentStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Вложения обычного блокнота: файлы на диске без шифрования. */
internal class PlainAttachmentStore(
    private val dir: File
) : AttachmentStore {

    override suspend fun put(input: InputStream): String = withContext(Dispatchers.IO) {
        dir.mkdirs()

        val id = UUID.randomUUID().toString()
        val target = File(dir, "$id.bin")
        val tmp = File(dir, "$id.part")

        try {
            FileOutputStream(tmp).use { out ->
                input.copyTo(out, DEFAULT_BUFFER_SIZE)
            }

            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }

            id
        } catch (e: Exception) {
            tmp.delete()
            target.delete()
            throw e
        }
    }

    override suspend fun open(id: String): InputStream = withContext(Dispatchers.IO) {
        FileInputStream(File(dir, "$id.bin"))
    }

    override suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        File(dir, "$id.bin").delete()
        Unit
    }
}