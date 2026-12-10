package com.google.notes.utils

import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.google.notes.domain.model.NodeType
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Шаринг узла через системный диалог.
 * Заметка и геоточка без фото уходят текстом, файл и фото геоточки — через FileProvider.
 */
suspend fun shareNode(
    context: Context,
    nodes: NodesRepository,
    attachments: AttachmentStore,
    nodeId: Long
) {
    val node = withContext(Dispatchers.IO) { nodes.getNode(nodeId) } ?: return

    when (node.type) {
        NodeType.NOTE -> launchChooser(context, textIntent(node.title, noteText(node)))
        NodeType.GEO_POINT -> shareGeoPoint(context, attachments, node)
        NodeType.FILE -> shareAttachment(context, attachments, node)
        NodeType.FOLDER -> Unit
    }
}

private suspend fun shareGeoPoint(
    context: Context,
    attachments: AttachmentStore,
    node: NoteNode
) {
    val text = geoText(node)
    val photoId = node.attachmentId

    if (photoId == null) {
        launchChooser(context, textIntent(node.title, text))
        return
    }

    val file = copyToCache(context, attachments, photoId, node.title, node.mimeType ?: "image/jpeg")
    if (file == null) {
        launchChooser(context, textIntent(node.title, text))
        return
    }

    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    val intent = Intent(Intent.ACTION_SEND).apply {
        type = node.mimeType ?: "image/jpeg"
        putExtra(Intent.EXTRA_SUBJECT, node.title)
        putExtra(Intent.EXTRA_TEXT, text)
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    launchChooser(context, intent)
}

private suspend fun shareAttachment(
    context: Context,
    attachments: AttachmentStore,
    node: NoteNode
) {
    val attachmentId = node.attachmentId ?: return

    val file = copyToCache(context, attachments, attachmentId, node.title, node.mimeType)
    if (file == null) {
        FileLogger.w("Share", "Не удалось подготовить вложение ${node.id}")
        return
    }

    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    val intent = Intent(Intent.ACTION_SEND).apply {
        type = node.mimeType ?: "*/*"
        putExtra(Intent.EXTRA_SUBJECT, node.title)
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    launchChooser(context, intent)
}

private suspend fun copyToCache(
    context: Context,
    attachments: AttachmentStore,
    attachmentId: String,
    title: String,
    mimeType: String?
): File? = withContext(Dispatchers.IO) {
    runCatching {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }

        val dayAgo = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        dir.listFiles()?.forEach { old ->
            if (old.lastModified() < dayAgo) old.delete()
        }

        val base = title.replace(Regex("[^A-Za-zА-Яа-яЁё0-9._-]"), "_")
            .trim('_')
            .take(60)
            .ifBlank { "file" }

        val extension = mimeType
            ?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            ?.takeIf { it.isNotBlank() }

        val name = if (extension != null && !base.endsWith(".$extension", ignoreCase = true)) {
            "$base.$extension"
        } else {
            base
        }

        val target = File(dir, "${System.currentTimeMillis()}_$name")

        attachments.open(attachmentId).use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }

        target
    }.onFailure {
        FileLogger.e("Share", "Копирование вложения не удалось", it)
    }.getOrNull()
}

private fun textIntent(subject: String, text: String): Intent =
    Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }

private suspend fun launchChooser(context: Context, intent: Intent) {
    withContext(Dispatchers.Main) {
        runCatching {
            context.startActivity(
                Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            FileLogger.e("Share", "Не удалось открыть диалог шаринга", it)
        }
    }
}

private fun noteText(node: NoteNode): String = buildString {
    appendLine(node.title)
    if (node.content.isNotBlank()) {
        appendLine()
        append(node.content)
    }
}

private fun geoText(node: NoteNode): String = buildString {
    appendLine(node.title)

    val lat = node.latitude
    val lon = node.longitude
    if (lat != null && lon != null) {
        appendLine()
        appendLine("%.6f, %.6f".format(Locale.US, lat, lon))
        appendLine("https://maps.google.com/?q=%.6f,%.6f".format(Locale.US, lat, lon))
    }

    if (node.content.isNotBlank()) {
        appendLine()
        append(node.content)
    }
}