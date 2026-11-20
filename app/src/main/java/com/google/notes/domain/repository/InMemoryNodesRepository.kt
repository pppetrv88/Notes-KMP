package com.google.notes.data.repository

import com.google.notes.domain.model.NodeHierarchy
import com.google.notes.domain.model.NodeType
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.NodesRepository
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class InMemoryNodesRepository(
    private val seedData: Boolean = true
) : NodesRepository {

    private val nodes = MutableStateFlow<Map<Long, NoteNode>>(emptyMap())
    private val idCounter = AtomicLong(0L)

    init {
        if (seedData) seed()
    }

    fun snapshot(): List<NoteNode> = nodes.value.values.toList()

    private fun seed() {
        val now = System.currentTimeMillis()
        val folderId = nextId()
        val noteId = nextId()

        nodes.value = mapOf(
            folderId to NoteNode(
                id = folderId,
                parentId = NoteNode.ROOT_ID,
                type = NodeType.FOLDER,
                title = "Работа",
                content = "",
                sortOrder = SORT_STEP,
                createdAt = now,
                updatedAt = now
            ),
            noteId to NoteNode(
                id = noteId,
                parentId = NoteNode.ROOT_ID,
                type = NodeType.NOTE,
                title = "Первая заметка",
                content = "Это стартовая заметка.",
                sortOrder = SORT_STEP * 2,
                createdAt = now,
                updatedAt = now
            )
        )
    }

    private fun nextId(): Long = idCounter.incrementAndGet()

    override fun observeChildren(parentId: Long): Flow<List<NoteNode>> = nodes.map { current ->
        current.values
            .filter { it.parentId == parentId }
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))
    }

    override fun observeAll(): Flow<List<NoteNode>> = nodes.map { it.values.toList() }

    override fun observeNode(id: Long): Flow<NoteNode?> = nodes.map { it[id] }

    override suspend fun getNode(id: Long): NoteNode? = nodes.value[id]

    override suspend fun createFolder(parentId: Long, title: String): Long =
        createNode(parentId, NodeType.FOLDER, title, "")

    override suspend fun createNote(parentId: Long, title: String): Long =
        createNode(parentId, NodeType.NOTE, title, "")

    override suspend fun createFile(
        parentId: Long,
        title: String,
        mimeType: String?,
        sizeBytes: Long,
        attachmentId: String
    ): Long = createNode(
        parentId = parentId,
        type = NodeType.FILE,
        title = title,
        content = "",
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        attachmentId = attachmentId
    )

    override suspend fun createGeoPoint(
        parentId: Long,
        title: String,
        latitude: Double,
        longitude: Double,
        description: String,
        attachmentId: String?
    ): Long = createNode(
        parentId = parentId,
        type = NodeType.GEO_POINT,
        title = title,
        content = description,
        attachmentId = attachmentId,
        latitude = latitude,
        longitude = longitude,
        photoIds = listOfNotNull(attachmentId)
    )

    override suspend fun updateTitle(id: Long, title: String) {
        val now = System.currentTimeMillis()
        nodes.update { current ->
            val node = current[id] ?: return@update current
            current + (id to node.copy(title = title, updatedAt = now))
        }
    }

    override suspend fun updateNote(id: Long, title: String, content: String) {
        val now = System.currentTimeMillis()
        nodes.update { current ->
            val node = current[id] ?: return@update current
            current + (id to node.copy(title = title, content = content, updatedAt = now))
        }
    }

    override suspend fun updateGeoPoint(
        id: Long,
        title: String,
        latitude: Double,
        longitude: Double,
        description: String
    ) {
        val now = System.currentTimeMillis()
        nodes.update { current ->
            val node = current[id] ?: return@update current
            current + (
                id to node.copy(
                    title = title,
                    content = description,
                    latitude = latitude,
                    longitude = longitude,
                    updatedAt = now
                )
            )
        }
    }

    override suspend fun setAttachment(
        id: Long,
        attachmentId: String?,
        mimeType: String?,
        sizeBytes: Long
    ) {
        val now = System.currentTimeMillis()
        nodes.update { current ->
            val node = current[id] ?: return@update current
            current + (
                id to node.copy(
                    attachmentId = attachmentId,
                    mimeType = mimeType ?: node.mimeType,
                    sizeBytes = sizeBytes,
                    photoIds = listOfNotNull(attachmentId),
                    updatedAt = now
                )
            )
        }
    }

    override suspend fun addGeoPhoto(id: Long, attachmentId: String) {
        val now = System.currentTimeMillis()
        nodes.update { current ->
            val node = current[id] ?: return@update current
            if (attachmentId in node.photoIds) return@update current

            val photos = node.photoIds + attachmentId
            current + (
                id to node.copy(
                    photoIds = photos,
                    attachmentId = photos.first(),
                    updatedAt = now
                )
            )
        }
    }

    override suspend fun removeGeoPhoto(id: Long, attachmentId: String) {
        val now = System.currentTimeMillis()
        nodes.update { current ->
            val node = current[id] ?: return@update current

            val photos = node.photoIds.filterNot { it == attachmentId }
            current + (
                id to node.copy(
                    photoIds = photos,
                    attachmentId = photos.firstOrNull(),
                    updatedAt = now
                )
            )
        }
    }

    override suspend fun move(id: Long, newParentId: Long) {
        val now = System.currentTimeMillis()
        nodes.update { current ->
            val node = current[id] ?: return@update current

            val maxSort = current.values
                .filter { it.parentId == newParentId && it.id != id }
                .maxOfOrNull { it.sortOrder } ?: 0L

            current + (
                id to node.copy(
                    parentId = newParentId,
                    sortOrder = maxSort + SORT_STEP,
                    updatedAt = now
                )
            )
        }
    }

    override suspend fun delete(id: Long) {
        nodes.update { current ->
            val ids = NodeHierarchy.subtreeIds(current.values, id)
            current.filterKeys { it !in ids }
        }
    }

    override suspend fun restore(nodes: Collection<NoteNode>) {
        if (nodes.isEmpty()) return

        val maxId = nodes.maxOfOrNull { it.id } ?: 0L
        idCounter.accumulateAndGet(maxId) { current, incoming -> max(current, incoming) }

        this.nodes.update { current -> current + nodes.associateBy { it.id } }
    }

    override suspend fun reorder(parentId: Long, orderedIds: List<Long>) {
        nodes.update { current ->
            var updated = current

            orderedIds.forEachIndexed { index, nodeId ->
                val node = updated[nodeId]
                if (node != null && node.parentId == parentId) {
                    updated = updated + (nodeId to node.copy(sortOrder = (index + 1) * SORT_STEP))
                }
            }

            updated
        }
    }

    private fun createNode(
        parentId: Long,
        type: NodeType,
        title: String,
        content: String,
        mimeType: String? = null,
        sizeBytes: Long = 0L,
        attachmentId: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
        photoIds: List<String> = emptyList()
    ): Long {
        val id = nextId()
        val now = System.currentTimeMillis()

        nodes.update { current ->
            val maxSort = current.values
                .filter { it.parentId == parentId }
                .maxOfOrNull { it.sortOrder } ?: 0L

            current + (
                id to NoteNode(
                    id = id,
                    parentId = parentId,
                    type = type,
                    title = title,
                    content = content,
                    sortOrder = maxSort + SORT_STEP,
                    createdAt = now,
                    updatedAt = now,
                    mimeType = mimeType,
                    sizeBytes = sizeBytes,
                    attachmentId = attachmentId,
                    latitude = latitude,
                    longitude = longitude,
                    photoIds = photoIds
                )
            )
        }

        return id
    }

    private companion object {
        const val SORT_STEP = 1024L
    }
}