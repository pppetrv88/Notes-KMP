package com.google.notes.data.picker

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.os.Build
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

    override suspend fun roots(): List<PickerEntry> = withContext(Dispatchers.IO) {
        val items = ArrayList<PickerEntry>()

        items += queryCollection(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, video = false)
        items += queryCollection(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, video = true)

        items
            .distinctBy { it.key }
            .sortedByDescending { it.modifiedAt }
    }

    override suspend fun children(entry: PickerEntry): List<PickerEntry> = emptyList()

    override suspend fun open(entry: PickerEntry): InputStream {
        return resolver.openInputStream(Uri.parse(entry.key))
            ?: error("Не удалось открыть ${entry.name}")
    }

    private fun queryCollection(uri: Uri, video: Boolean): List<PickerEntry> {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DATE_ADDED
        )

        val selection = if (Build.VERSION.SDK_INT >= 29) {
            "${MediaStore.MediaColumns.IS_PENDING} = 0"
        } else {
            null
        }

        val result = mutableListOf<PickerEntry>()

        runCatching {
            resolver.query(
                uri,
                projection,
                selection,
                null,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val modifiedIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                val addedIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val contentUri = ContentUris.withAppendedId(uri, cursor.getLong(idIndex))
                    val contentUriString = contentUri.toString()
                    val modified = cursor.getLong(modifiedIndex)
                    val added = cursor.getLong(addedIndex)
                    val timestamp = (if (modified > 0) modified else added) * 1000L

                    result.add(
                        PickerEntry(
                            key = contentUriString,
                            name = cursor.getString(nameIndex) ?: "Файл",
                            isDirectory = false,
                            mimeType = cursor.getString(mimeIndex)
                                ?: if (video) "video/mp4" else "image/jpeg",
                            sizeBytes = cursor.getLong(sizeIndex),
                            modifiedAt = timestamp,
                            previewKey = contentUriString,
                            uri = contentUri
                        )
                    )
                }
            }
        }

        return result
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
                val fileUri = Uri.fromFile(file)

                PickerEntry(
                    key = file.absolutePath,
                    name = file.name,
                    isDirectory = file.isDirectory,
                    mimeType = mime,
                    sizeBytes = if (file.isFile) file.length() else 0L,
                    modifiedAt = file.lastModified(),
                    previewKey = if (mime?.startsWith("image/") == true) file.absolutePath else null,
                    childCount = if (file.isDirectory) file.list()?.size ?: 0 else 0,
                    uri = if (!file.isDirectory) fileUri else null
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