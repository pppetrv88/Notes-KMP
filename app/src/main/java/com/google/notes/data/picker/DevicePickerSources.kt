package com.google.notes.data.picker

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.google.notes.domain.repository.PickerEntry
import com.google.notes.domain.repository.PickerSource
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaPickerSource(
    private val resolver: ContentResolver
) : PickerSource {

    private val collection = MediaStore.Files.getContentUri("external")

    private val projection = arrayOf(
        MediaStore.Files.FileColumns._ID,
        MediaStore.Files.FileColumns.DISPLAY_NAME,
        MediaStore.Files.FileColumns.BUCKET_ID,
        MediaStore.Files.FileColumns.BUCKET_DISPLAY_NAME,
        MediaStore.Files.FileColumns.MIME_TYPE,
        MediaStore.Files.FileColumns.SIZE,
        MediaStore.Files.FileColumns.DATE_MODIFIED,
        MediaStore.Files.FileColumns.MEDIA_TYPE
    )

    override suspend fun roots(): List<PickerEntry> = withContext(Dispatchers.IO) {
        val buckets = LinkedHashMap<String, Bucket>()

        query(selection = null, args = null).use { cursor ->
            if (cursor == null) return@withContext emptyList()

            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val bucketIdIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.BUCKET_ID)
            val bucketNameIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.BUCKET_DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val mediaTypeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)

            while (cursor.moveToNext()) {
                val bucketId = cursor.getString(bucketIdIndex) ?: continue
                val bucketName = cursor.getString(bucketNameIndex) ?: "Без альбома"

                val bucket = buckets.getOrPut(bucketId) {
                    Bucket(
                        id = bucketId,
                        name = bucketName,
                        coverUri = mediaUri(cursor.getLong(idIndex), cursor.getInt(mediaTypeIndex))
                    )
                }

                bucket.count++
                bucket.size += cursor.getLong(sizeIndex)
            }
        }

        buckets.values
            .map { bucket ->
                PickerEntry(
                    key = "bucket:${bucket.id}",
                    name = bucket.name,
                    isDirectory = true,
                    sizeBytes = bucket.size,
                    previewKey = bucket.coverUri,
                    childCount = bucket.count
                )
            }
            .sortedBy { it.name.lowercase() }
    }

    override suspend fun children(entry: PickerEntry): List<PickerEntry> = withContext(Dispatchers.IO) {
        if (!entry.isDirectory) return@withContext emptyList()

        val bucketId = entry.key.removePrefix("bucket:")
        val result = mutableListOf<PickerEntry>()

        query(
            selection = "${MediaStore.Files.FileColumns.BUCKET_ID} = ?",
            args = arrayOf(bucketId)
        ).use { cursor ->
            if (cursor == null) return@withContext emptyList()

            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
            val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val dateIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
            val mediaTypeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)

            while (cursor.moveToNext()) {
                val uri = mediaUri(cursor.getLong(idIndex), cursor.getInt(mediaTypeIndex))

                result.add(
                    PickerEntry(
                        key = uri,
                        name = cursor.getString(nameIndex) ?: "Файл",
                        isDirectory = false,
                        mimeType = cursor.getString(mimeIndex),
                        sizeBytes = cursor.getLong(sizeIndex),
                        modifiedAt = cursor.getLong(dateIndex) * 1000L,
                        previewKey = uri
                    )
                )
            }
        }

        result
    }

    override suspend fun open(entry: PickerEntry): InputStream {
        return resolver.openInputStream(Uri.parse(entry.key))
            ?: error("Не удалось открыть ${entry.name}")
    }

    private fun query(selection: String?, args: Array<String>?) = resolver.query(
        collection,
        projection,
        selection?.let {
            "(${MediaStore.Files.FileColumns.MEDIA_TYPE} = ? OR ${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?) AND ($it)"
        } ?: "(${MediaStore.Files.FileColumns.MEDIA_TYPE} = ? OR ${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?)",
        (arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
        ) + (args ?: emptyArray())),
        "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
    )

    private fun mediaUri(id: Long, mediaType: Int): String {
        val base = if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        return ContentUris.withAppendedId(base, id).toString()
    }

    private class Bucket(
        val id: String,
        val name: String,
        val coverUri: String,
        var count: Int = 0,
        var size: Long = 0L
    )
}

class FilePickerSource(
    private val root: File
) : PickerSource {

    override suspend fun roots(): List<PickerEntry> = withContext(Dispatchers.IO) {
        list(root)
    }

    override suspend fun children(entry: PickerEntry): List<PickerEntry> = withContext(Dispatchers.IO) {
        if (!entry.isDirectory) return@withContext emptyList()
        list(File(entry.key))
    }

    override suspend fun open(entry: PickerEntry): InputStream {
        return FileInputStream(File(entry.key))
    }

    private fun list(dir: File): List<PickerEntry> {
        val files = dir.listFiles() ?: return emptyList()

        return files
            .filter { !it.name.startsWith(".") && it.canRead() }
            .map { file ->
                val mime = if (file.isDirectory) null else mimeOf(file.name)

                PickerEntry(
                    key = file.absolutePath,
                    name = file.name,
                    isDirectory = file.isDirectory,
                    mimeType = mime,
                    sizeBytes = if (file.isFile) file.length() else 0L,
                    modifiedAt = file.lastModified(),
                    previewKey = if (mime?.startsWith("image/") == true) file.absolutePath else null,
                    childCount = if (file.isDirectory) file.list()?.size ?: 0 else 0
                )
            }
            .sortedWith(
                compareByDescending<PickerEntry> { it.isDirectory }
                    .thenBy { it.name.lowercase() }
            )
    }

    private fun mimeOf(name: String): String? {
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension.isEmpty()) return null

        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
    }
}