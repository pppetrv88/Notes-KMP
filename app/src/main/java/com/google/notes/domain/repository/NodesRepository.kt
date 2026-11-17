package com.google.notes.domain.repository

import com.google.notes.domain.model.NoteNode
import kotlinx.coroutines.flow.Flow

interface NodesRepository {

    fun observeChildren(parentId: Long): Flow<List<NoteNode>>

    fun observeAll(): Flow<List<NoteNode>>

    fun observeNode(id: Long): Flow<NoteNode?>

    suspend fun getNode(id: Long): NoteNode?

    suspend fun createFolder(parentId: Long, title: String): Long

    suspend fun createNote(parentId: Long, title: String): Long

    suspend fun createFile(
        parentId: Long,
        title: String,
        mimeType: String?,
        sizeBytes: Long,
        attachmentId: String
    ): Long

    suspend fun createGeoPoint(
        parentId: Long,
        title: String,
        latitude: Double,
        longitude: Double,
        description: String
    ): Long

    suspend fun updateTitle(id: Long, title: String)

    suspend fun updateNote(id: Long, title: String, content: String)

    suspend fun updateGeoPoint(
        id: Long,
        title: String,
        latitude: Double,
        longitude: Double,
        description: String
    )

    suspend fun createGeoPoint(
        parentId: Long,
        title: String,
        latitude: Double,
        longitude: Double,
        description: String,
        attachmentId: String? = null
    ): Long

    suspend fun setAttachment(
        id: Long,
        attachmentId: String?,
        mimeType: String?,
        sizeBytes: Long
    )

    suspend fun move(id: Long, newParentId: Long)

    suspend fun delete(id: Long)

    suspend fun restore(nodes: Collection<NoteNode>)

    suspend fun reorder(parentId: Long, orderedIds: List<Long>)
}