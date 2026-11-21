package com.google.notes.data.notebook

import android.content.Context
import com.google.notes.data.repository.InMemoryNodesRepository
import com.google.notes.data.vault.VaultJson
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import com.google.notes.utils.FileLogger
import java.io.File

/**
 * Хранилище обычного блокнота: filesDir/notebook/nodes.json + filesDir/notebook/blob.
 * Загрузка синхронная, выполняется один раз при старте приложения.
 */
class NotebookStorage(context: Context) {

    private val dir = File(context.filesDir, "notebook")
    private val blobDir = File(dir, "blob")
    private val nodesFile = File(dir, "nodes.json")

    val repository: NodesRepository
    val attachments: AttachmentStore

    init {
        dir.mkdirs()
        blobDir.mkdirs()

        val delegate = InMemoryNodesRepository()
        val loaded = loadNodes()
        delegate.restoreBlocking(loaded)

        FileLogger.i("Notebook", "Загружено узлов: ${loaded.size}, файл: ${nodesFile.absolutePath}")

        repository = PlainNodesRepository(delegate, nodesFile)
        attachments = PlainAttachmentStore(blobDir)
    }

    private fun loadNodes(): List<NoteNode> {
        if (!nodesFile.exists()) return emptyList()

        return runCatching {
            val text = nodesFile.readText()
            if (text.isBlank()) emptyList() else VaultJson.decode(text)
        }.getOrElse { e ->
            FileLogger.e("Notebook", "Файл блокнота повреждён, сохраняю резервную копию", e)
            runCatching {
                nodesFile.copyTo(File(dir, "nodes.bad.json"), overwrite = true)
            }
            emptyList()
        }
    }
}