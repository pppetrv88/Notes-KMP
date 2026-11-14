package com.google.notes.data.picker

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.google.notes.domain.repository.GroupedPickerSource
import com.google.notes.domain.repository.PickerEntry
import com.google.notes.domain.repository.PickerSource
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaPickerSource(
    private val resolver: ContentResolver
) : GroupedPickerSource {

    override suspend fun roots(): List<PickerEntry> = withContext(Dispatchers.IO) {
        loadMedia(bucketId = null)
    }

    override suspend fun groups(): List<PickerEntry> = withContext(Dispatchers.IO) {
        loadAlbums()
    }

    override suspend fun children(entry: PickerEntry): List<PickerEntry> = withContext(Dispatchers.IO) {
        if (!entry.isDirectory) return@withContext emptyList()
        loadMedia(bucketId = entry.key.removePrefix(BUCKET_PREFIX))
    }

    override suspend fun open(entry: PickerEntry): InputStream {
        return resolver.openInputStream(Uri.parse(entry.key))
            ?: error("Не удалось открыть ${entry.name}")
    }

    private fun loadMedia(bucketId: String?): List<PickerEntry> {
        val items = ArrayList<PickerEntry>()

        items += queryCollection(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, bucketId)
        items += queryCollection(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, bucketId)

        return items
            .distinctBy { it.key }
            .sortedByDescending { it.modifiedAt }
    }

    private fun loadAlbums(): List<PickerEntry> {
        val buckets = LinkedHashMap<String, Bucket>()

        collectAlbums(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, buckets)
        collectAlbums(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, buckets)

        return buckets.values
            .map { bucket ->
                PickerEntry(
                    key = BUCKET_PREFIX + bucket.id,
                    name = bucket.name,
                    isDirectory = true,
                    sizeBytes = bucket.size,
                    previewKey = bucket.coverUri,
                    childCount = bucket.count
                )
            }
            .sortedBy { it.name.lowercase() }
    }

    private fun collectAlbums(uri: Uri, video: Boolean, buckets: LinkedHashMap<String, Bucket>) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.Images.ImageColumns.BUCKET_ID,
            MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE
        )

        runCatching {
            resolver.query(uri, projection, pendingSelection(), null, sortClause())?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val bucketIdIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.ImageColumns.BUCKET_ID)
                val bucketNameIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)

                while (cursor.moveToNext()) {
                    val bucketId = cursor.getString(bucketIdIndex) ?: continue
                    val bucketName = cursor.getString(bucketNameIndex) ?: "Без альбома"

                    val bucket = buckets.getOrPut(bucketId) {
                        Bucket(
                            id = bucketId,
                            name = bucketName,
                            coverUri = ContentUris.withAppendedId(uri, cursor.getLong(idIndex)).toString()
                        )
                    }

                    bucket.count++
                    bucket.size += cursor.getLong(sizeIndex)
                }
            }
        }
    }

    private fun queryCollection(uri: Uri, video: Boolean, bucketId: String?): List<PickerEntry> {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DATE_ADDED
        )

        val selection = StringBuilder()
        val args = mutableListOf<String>()

        if (bucketId != null) {
            selection.append("${MediaStore.Images.ImageColumns.BUCKET_ID} = ?")
            args += bucketId
        }

        if (Build.VERSION.SDK_INT >= 29) {
            if (selection.isNotEmpty()) selection.append(" AND ")
            selection.append("${MediaStore.MediaColumns.IS_PENDING} = 0")
        }

        val result = mutableListOf<PickerEntry>()

        runCatching {
            resolver.query(
                uri,
                projection,
                selection.toString().ifEmpty { null },
                args.toTypedArray().ifEmpty { null },
                sortClause()
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val modifiedIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                val addedIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val contentUri = ContentUris.withAppendedId(uri, cursor.getLong(idIndex)).toString()
                    val modified = cursor.getLong(modifiedIndex)
                    val added = cursor.getLong(addedIndex)
                    val timestamp = (if (modified > 0) modified else added) * 1000L

                    result.add(
                        PickerEntry(
                            key = contentUri,
                            name = cursor.getString(nameIndex) ?: "Файл",
                            isDirectory = false,
                            mimeType = cursor.getString(mimeIndex)
                                ?: if (video) "video/mp4" else "image/jpeg",
                            sizeBytes = cursor.getLong(sizeIndex),
                            modifiedAt = timestamp,
                            previewKey = contentUri
                        )
                    )
                }
            }
        }

        return result
    }

    private fun pendingSelection(): String? {
        return if (Build.VERSION.SDK_INT >= 29) {
            "${MediaStore.MediaColumns.IS_PENDING} = 0"
        } else {
            null
        }
    }

    private fun sortClause(): String = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

    private class Bucket(
        val id: String,
        val name: String,
        val coverUri: String,
        var count: Int = 0,
        var size: Long = 0L
    )

    private companion object {
        const val BUCKET_PREFIX = "bucket:"
    }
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