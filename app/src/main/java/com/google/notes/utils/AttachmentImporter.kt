// В отдельном файле utils/AttachmentImporter.kt
package com.google.notes.utils

import android.content.Context
import android.net.Uri
import com.google.notes.domain.repository.AttachmentStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AttachmentImporter {

    suspend fun import(
        context: Context,
        attachments: AttachmentStore,
        uri: Uri,
        fileName: String,
        mimeType: String,
        appPreferences: AppPreferences
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            // Сохраняем в хранилище
            val attachmentId = attachments.save(uri, fileName, mimeType)

            // Применяем действие с оригиналом
            val action = appPreferences.originalFileAction
            when (action) {
                OriginalFileAction.DELETE -> {
                    val deleted = SecureDelete.delete(context, uri)
                    FileLogger.i("AttachmentImporter", "Original deleted: $deleted, uri=$uri")
                }
                OriginalFileAction.SHRED -> {
                    val shredded = SecureDelete.shred(context, uri)
                    FileLogger.i("AttachmentImporter", "Original shredded: $shredded, uri=$uri")
                }
                OriginalFileAction.KEEP -> {
                    FileLogger.d("AttachmentImporter", "Original kept: uri=$uri")
                }
            }

            Result.success(attachmentId)
        } catch (e: Exception) {
            FileLogger.e("AttachmentImporter", "Import failed for $uri", e)
            Result.failure(e)
        }
    }
}