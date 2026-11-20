package com.google.notes.domain.model

enum class NodeType {
    FOLDER,
    NOTE,
    FILE,
    GEO_POINT
}

data class NoteNode(
    val id: Long,
    val parentId: Long,
    val type: NodeType,
    val title: String,
    val content: String,
    val sortOrder: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val mimeType: String? = null,
    val sizeBytes: Long = 0L,
    val attachmentId: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val photoIds: List<String> = emptyList()
) {
    companion object {
        const val ROOT_ID = 0L
    }
}