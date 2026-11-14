package com.google.notes.domain.model

enum class NodeType {
    FOLDER,
    NOTE
}

data class NoteNode(
    val id: Long,
    val parentId: Long,
    val type: NodeType,
    val title: String,
    val content: String,
    val sortOrder: Long,
    val createdAt: Long,
    val updatedAt: Long
) {
    companion object {
        const val ROOT_ID = 0L
    }
}