package com.google.notes.data.vault

import com.google.notes.data.repository.InMemoryNodesRepository
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.NodesRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

internal class EncryptedVaultRepository(
    private val delegate: InMemoryNodesRepository,
    private val crypto: VaultCrypto,
    private val file: File
) : NodesRepository {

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
        description: String
    ): Long {
        val id = delegate.createGeoPoint(parentId, title, latitude, longitude, description)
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

    override suspend fun setAttachment(
        id: Long,
        attachmentId: String?,
        mimeType: String?,
        sizeBytes: Long
    ) {
        delegate.setAttachment(id, attachmentId, mimeType, sizeBytes)
        persist()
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
        val json = VaultJson.encode(delegate.snapshot())
        val payload = crypto.encrypt(json.toByteArray(Charsets.UTF_8))
        writeTextAtomic(file, payload.toJson().toString())
    }
}