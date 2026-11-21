package com.google.notes.data.container

import com.google.notes.data.repository.InMemoryNodesRepository
import com.google.notes.data.vault.VaultJson
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import com.google.notes.utils.FileLogger
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Синхронные обёртки над метаданными — нужны при создании/подключении контейнера. */
internal fun NotesContainer.putMetaBlocking(name: String, bytes: ByteArray) =
    runBlocking(Dispatchers.IO) { putMeta(name, bytes) }

internal fun NotesContainer.getMetaBlocking(name: String): ByteArray? =
    runBlocking(Dispatchers.IO) { getMeta(name) }

/** Дерево узлов контейнера: один зашифрованный метаблоб, перезапись после каждой мутации. */
class ContainerNodesRepository(
    private val container: NotesContainer,
    private val delegate: InMemoryNodesRepository,
    private val capabilities: ContainerCapabilities
) : NodesRepository {

    override fun observeChildren(parentId: Long): Flow<List<NoteNode>> = delegate.observeChildren(parentId)
    override fun observeAll(): Flow<List<NoteNode>> = delegate.observeAll()
    override fun observeNode(id: Long): Flow<NoteNode?> = delegate.observeNode(id)
    override suspend fun getNode(id: Long): NoteNode? = delegate.getNode(id)

    override suspend fun createFolder(parentId: Long, title: String): Long =
        delegate.createFolder(parentId, title).also { persist() }

    override suspend fun createNote(parentId: Long, title: String): Long {
        check(capabilities.allowNotes) { "Заметки отключены для этого контейнера" }
        return delegate.createNote(parentId, title).also { persist() }
    }

    override suspend fun createFile(
        parentId: Long,
        title: String,
        mimeType: String?,
        sizeBytes: Long,
        attachmentId: String
    ): Long = delegate.createFile(parentId, title, mimeType, sizeBytes, attachmentId).also { persist() }

    override suspend fun createGeoPoint(
        parentId: Long,
        title: String,
        latitude: Double,
        longitude: Double,
        description: String,
        attachmentId: String?
    ): Long {
        check(capabilities.allowGeo) { "Геоточки отключены для этого контейнера" }
        return delegate.createGeoPoint(
            parentId, title, latitude, longitude, description, attachmentId
        ).also { persist() }
    }

    override suspend fun updateTitle(id: Long, title: String) {
        delegate.updateTitle(id, title); persist()
    }

    override suspend fun updateNote(id: Long, title: String, content: String) {
        delegate.updateNote(id, title, content); persist()
    }

    override suspend fun updateGeoPoint(
        id: Long,
        title: String,
        latitude: Double,
        longitude: Double,
        description: String
    ) {
        delegate.updateGeoPoint(id, title, latitude, longitude, description); persist()
    }

    override suspend fun setAttachment(
        id: Long,
        attachmentId: String?,
        mimeType: String?,
        sizeBytes: Long
    ) {
        delegate.setAttachment(id, attachmentId, mimeType, sizeBytes); persist()
    }

    override suspend fun addGeoPhoto(id: Long, attachmentId: String) {
        delegate.addGeoPhoto(id, attachmentId); persist()
    }

    override suspend fun removeGeoPhoto(id: Long, attachmentId: String) {
        delegate.removeGeoPhoto(id, attachmentId); persist()
    }

    override suspend fun move(id: Long, newParentId: Long) {
        delegate.move(id, newParentId); persist()
    }

    override suspend fun delete(id: Long) {
        delegate.delete(id); persist()
    }

    override suspend fun restore(nodes: Collection<NoteNode>) {
        delegate.restore(nodes); persist()
    }

    override suspend fun reorder(parentId: Long, orderedIds: List<Long>) {
        delegate.reorder(parentId, orderedIds); persist()
    }

    private suspend fun persist() = withContext(Dispatchers.IO) {
        runCatching {
            container.putMeta(NODES_META, VaultJson.encode(delegate.snapshot()).toByteArray())
        }.onFailure {
            FileLogger.e("Container", "Не удалось сохранить дерево узлов", it)
        }
    }

    companion object {
        const val NODES_META = "nodes"

        suspend fun load(
            container: NotesContainer,
            capabilities: ContainerCapabilities
        ): ContainerNodesRepository {
            val delegate = InMemoryNodesRepository()
            val bytes = container.getMeta(NODES_META)
            if (bytes != null) {
                runCatching { delegate.restoreBlocking(VaultJson.decode(String(bytes))) }
                    .onFailure { FileLogger.e("Container", "Дерево узлов повреждено", it) }
            }
            return ContainerNodesRepository(container, delegate, capabilities)
        }
    }
}

/** Вложения контейнера: каждый файл — отдельный зашифрованный блоб. */
class ContainerAttachmentStore(
    private val container: NotesContainer
) : AttachmentStore {

    override suspend fun put(input: InputStream): String {
        val id = UUID.randomUUID().toString()
        container.putBlob(id, id, "application/octet-stream", input)
        return id
    }

    override suspend fun open(id: String): InputStream = container.openBlob(id)

    override suspend fun delete(id: String) {
        container.removeBlob(id)
    }
}