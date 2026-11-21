package com.google.notes.data.vault

import android.content.Context
import android.net.Uri
import com.google.notes.domain.repository.AttachmentStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class EncryptedAttachmentStore(
    private val dir: File,
    private val crypto: VaultCrypto
) : AttachmentStore {

    override suspend fun put(input: InputStream): String = withContext(Dispatchers.IO) {
        dir.mkdirs()

        val id = UUID.randomUUID().toString()
        val target = File(dir, "$id.bin")
        val tmp = File(dir, "$id.part")
        val iv = crypto.newIv()

        try {
            FileOutputStream(tmp).use { raw ->
                raw.write(iv)

                CipherOutputStream(raw, crypto.cipher(Cipher.ENCRYPT_MODE, iv)).use { encrypted ->
                    input.copyTo(encrypted, DEFAULT_BUFFER_SIZE)
                }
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

    override suspend fun store(input: InputStream): String = put(input)

    override suspend fun store(uri: Uri, context: Context): String = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Не удалось открыть $uri")
        input.use { put(it) }
    }

    override suspend fun open(id: String): InputStream = withContext(Dispatchers.IO) {
        val file = File(dir, "$id.bin")
        val raw = FileInputStream(file)

        try {
            val iv = ByteArray(12)
            var read = 0

            while (read < iv.size) {
                val count = raw.read(iv, read, iv.size - read)
                if (count <= 0) error("Повреждённое вложение")
                read += count
            }

            CipherInputStream(raw, crypto.cipher(Cipher.DECRYPT_MODE, iv))
        } catch (e: Exception) {
            raw.close()
            throw e
        }
    }

    override suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        File(dir, "$id.bin").delete()
        Unit
    }
}