package com.google.notes.domain.usecase

import android.net.Uri
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import com.google.notes.domain.repository.PickerEntry
import com.google.notes.domain.repository.PickerSource

data class ImportProgress(
    val done: Int,
    val currentName: String
)

data class ImportResult(
    val imported: Int,
    val failed: Int,
    val importedUris: List<Uri>
)

class ImportEntries(
    private val repository: NodesRepository,
    private val attachments: AttachmentStore
) {

    suspend operator fun invoke(
        entries: List<PickerEntry>,
        source: PickerSource,
        targetParentId: Long,
        onProgress: (ImportProgress) -> Unit
    ): ImportResult {
        var imported = 0
        var failed = 0
        val importedUris = mutableListOf<Uri>()

        suspend fun importInto(entry: PickerEntry, parentId: Long) {
            if (entry.isDirectory) {
                val folderId = repository.createFolder(parentId, entry.name)

                source.children(entry).forEach { child ->
                    importInto(child, folderId)
                }

                return
            }

            onProgress(ImportProgress(imported + failed, entry.name))

            try {
                val attachmentId = source.open(entry).use { input ->
                    attachments.put(input)
                }

                repository.createFile(
                    parentId = parentId,
                    title = entry.name,
                    mimeType = entry.mimeType,
                    sizeBytes = entry.sizeBytes,
                    attachmentId = attachmentId
                )

                imported++
                entry.uri?.let { importedUris.add(it) }
            } catch (e: Exception) {
                failed++
            }
        }

        entries.forEach { entry ->
            importInto(entry, targetParentId)
        }

        onProgress(ImportProgress(imported + failed, ""))

        return ImportResult(
            imported = imported,
            failed = failed,
            importedUris = importedUris
        )
    }
}