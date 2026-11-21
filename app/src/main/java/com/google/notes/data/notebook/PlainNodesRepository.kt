package com.google.notes.data.notebook

import com.google.notes.data.repository.InMemoryNodesRepository
import com.google.notes.data.vault.VaultJson
import com.google.notes.data.vault.writeTextAtomic
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.NodesRepository
import com.google.notes.utils.FileLogger
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Обычный блокнот: без шифрования, но с записью на диск после каждого изменения.
 */
internal class PlainNodesRepository(
    private val delegate: InMemoryNodesRepository,
    private val file: File
) : NodesRepository {

    private val mutex = Mutex()

    override fun observeChildren(parentId: Long): Flow<List<NoteNode>> = delegate.observeChildren(parentId)

    override fun observeAll(): Flow<List<NoteNode>> = delegate.observeAll()

    override fun observeNode(id: Long): Flow<NoteNode?> = delegate.observeNode(id)

    override suspend fun getNode(id: Long): NoteNode? = delegate.getNode(id)

    override suspend fun createFolder(parentId: Long, title: String): Long {
        val id = delegate.createFolder(parentId, title)
        persist()
        return id
    }

    override suspend fun createNote(parentId: Long, title: String): Long {
        val id = delegate.createNote(parentId, title)
        persist()
        return id
    }

    override suspend fun createFile(
        parentId: Long,
        title: String,
        mimeType: String?,
        sizeBytes: Long,
        attachmentId: String
    ): Long {
        val id = delegate.createFile(parentId, title, mimeType, sizeBytes, attachmentId)
        persist()
        return id
    }

    override suspend fun createGeoPoint(
        parentId: Long,
        title: String,
        latitude: Double,
        longitude: Double,
        description: String,
        attachmentId: String?
    ): Long {
        val id = delegate.createGeoPoint(parentId, title, latitude, longitude, description, attachmentId)
        persist()
        return id
    }

    override suspend fun updateTitle(id: Long, title: String) {
        delegate.updateTitle(id, title)
        persist()
    }

    override suspend fun updateNote(id: Long, title: String, content: String) {
        delegate.updateNote(id, title, content)
        persist()
    }

    override suspend fun updateGeoPoint(
        id: Long,
        title: String,
        latitude: Double,
        longitude: Double,
        description: String
    ) {
        delegate.updateGeoPoint(id, title, latitude, longitude, description)
        persist()
    }

    override suspend fun setAttachment(
        id: Long,
        attachmentId: String?,
        mimeType: String?,
        sizeBytes: Long
    ) {
        delegate.setAttachment(id, attachmentId, mimeType, sizeBytes)
        persist()
    }

    override suspend fun addGeoPhoto(id: Long, attachmentId: String) {
        delegate.addGeoPhoto(id, attachmentId)
        persist()
    }

    override suspend fun removeGeoPhoto(id: Long, attachmentId: String) {
        delegate.removeGeoPhoto(id, attachmentId)
        persist()
    }

    override suspend fun move(id: Long, newParentId: Long) {
        delegate.move(id, newParentId)
        persist()
    }

    override suspend fun delete(id: Long) {
        delegate.delete(id)
        persist()
    }

    override suspend fun restore(nodes: Collection<NoteNode>) {
        delegate.restore(nodes)
        persist()
    }

    override suspend fun reorder(parentId: Long, orderedIds: List<Long>) {
        delegate.reorder(parentId, orderedIds)
        persist()
    }

    private suspend fun persist() = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                writeTextAtomic(file, VaultJson.encode(delegate.snapshot()))
            }.onFailure {
                FileLogger.e("Notebook", "Не удалось сохранить блокнот", it)
            }
        }
    }
}