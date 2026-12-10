package com.google.notes.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.notes.domain.model.NodeType
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.AttachmentStore
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Формирует Intent.ACTION_SEND для разных типов узлов:
 * - NOTE — текст
 * - FILE — файл через FileProvider
 * - GEO_POINT — координаты и описание
 */
suspend fun shareNode(
    context: Context,
    attachments: AttachmentStore,
    node: NoteNode
) = withContext(Dispatchers.IO) {
    when (node.type) {
        NodeType.NOTE -> shareNote(context, node)
        NodeType.FILE -> shareFile(context, attachments, node)
        NodeType.GEO_POINT -> shareGeoPoint(context, attachments, node)
        NodeType.FOLDER -> Unit
    }
}

private fun shareNote(context: Context, node: NoteNode) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, node.title)
        putExtra(Intent.EXTRA_TEXT, buildString {
            appendLine(node.title)
            appendLine()
            append(node.content)
        })
    }
    launchChooser(context, intent, "Поделиться заметкой")
}

private suspend fun shareFile(
    context: Context,
    attachments: AttachmentStore,
    node: NoteNode
) = withContext(Dispatchers.IO) {
    val attachmentId = node.attachmentId ?: return@withContext

    runCatching {
        val cacheDir = File(context.cacheDir, "shared")
        cacheDir.mkdirs()

        val safeName = node.title.replace(Regex("[^A-Za-zА-Яа-я0-9._-]"), "_")
            .take(80)
            .ifBlank { "file" }
        val outFile = File(cacheDir, "${attachmentId.take(8)}_$safeName")

        attachments.open(attachmentId).use { input ->
            outFile.outputStream().use { output -> input.copyTo(output) }
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = node.mimeType ?: "application/octet-stream"
            putExtra(Intent.EXTRA_SUBJECT, node.title)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        launchChooser(context, intent, "Поделиться файлом")
    }.onFailure {
        FileLogger.e("Share", "Не удалось подготовить файл", it)
    }
}

private suspend fun shareGeoPoint(
    context: Context,
    attachments: AttachmentStore,
    node: NoteNode
) = withContext(Dispatchers.IO) {
    val lat = node.latitude
    val lon = node.longitude

    runCatching {
        // Если есть фото — делимся фото + текст с координатами
        val photoId = node.attachmentId
        if (photoId != null) {
            val cacheDir = File(context.cacheDir, "shared")
            cacheDir.mkdirs()
            val outFile = File(cacheDir, "geopoint_${photoId.take(8)}.jpg")

            attachments.open(photoId).use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            }

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_SUBJECT, node.title)
                putExtra(Intent.EXTRA_TEXT, buildGeoText(node, lat, lon))
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            launchChooser(context, intent, "Поделиться геоточкой")
        } else {
            // Без фото — только текст + координаты
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, node.title)
                putExtra(Intent.EXTRA_TEXT, buildGeoText(node, lat, lon))
            }

            launchChooser(context, intent, "Поделиться геоточкой")
        }
    }.onFailure {
        FileLogger.e("Share", "Не удалось подготовить геоточку", it)
    }
}

private fun buildGeoText(
    node: NoteNode,
    lat: Double?,
    lon: Double?
): String = buildString {
    appendLine(node.title)
    if (lat != null && lon != null) {
        appendLine()
        append("📍 ")
        appendLine("%.6f, %.6f".format(Locale.US, lat, lon))
        appendLine("https://maps.google.com/?q=%.6f,%.6f".format(Locale.US, lat, lon))
    }
    if (node.content.isNotBlank()) {
        appendLine()
        appendLine(node.content)
    }
}

private fun launchChooser(context: Context, intent: Intent, title: String) {
    val chooser = Intent.createChooser(intent, title).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(chooser)
}