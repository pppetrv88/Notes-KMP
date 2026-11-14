package com.google.notes.domain.usecase

import com.google.notes.domain.model.NodeType
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.model.NoteTitlePolicy
import com.google.notes.domain.model.SearchEngine
import com.google.notes.domain.model.SearchHit
import com.google.notes.domain.repository.NodesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ObserveChildren(
    private val repository: NodesRepository
) {
    operator fun invoke(parentId: Long): Flow<List<NoteNode>> {
        return repository.observeChildren(parentId)
    }
}

class ObserveAllNodes(
    private val repository: NodesRepository
) {
    operator fun invoke(): Flow<List<NoteNode>> {
        return repository.observeAll()
    }
}

class ObserveNode(
    private val repository: NodesRepository
) {
    operator fun invoke(nodeId: Long): Flow<NoteNode?> {
        return repository.observeNode(nodeId)
    }
}

class SearchNodes(
    private val repository: NodesRepository
) {
    operator fun invoke(query: String): Flow<List<SearchHit>> {
        return repository.observeAll().map { nodes ->
            SearchEngine.search(nodes, query)
        }
    }
}

class CreateFolder(
    private val repository: NodesRepository
) {
    suspend operator fun invoke(parentId: Long, title: String): Long {
        val safeTitle = title.trim().ifEmpty { "Новая папка" }
        return repository.createFolder(parentId, safeTitle)
    }
}

class CreateNote(
    private val repository: NodesRepository
) {
    suspend operator fun invoke(parentId: Long): Long {
        return repository.createNote(parentId, NoteTitlePolicy.FALLBACK_TITLE)
    }
}

class RenameNode(
    private val repository: NodesRepository
) {
    suspend operator fun invoke(nodeId: Long, title: String) {
        val safeTitle = title.trim()
        if (safeTitle.isEmpty()) return
        repository.updateTitle(nodeId, safeTitle)
    }
}

class SaveNoteContent(
    private val repository: NodesRepository
) {
    suspend operator fun invoke(nodeId: Long, content: String) {
        repository.updateNote(
            id = nodeId,
            title = NoteTitlePolicy.fromContent(content),
            content = content
        )
    }
}

class DeleteNode(
    private val repository: NodesRepository
) {
    suspend operator fun invoke(nodeId: Long) {
        repository.delete(nodeId)
    }
}

class RestoreNodes(
    private val repository: NodesRepository
) {
    suspend operator fun invoke(nodes: Collection<NoteNode>) {
        if (nodes.isEmpty()) return
        repository.restore(nodes)
    }
}

class ReorderNodes(
    private val repository: NodesRepository
) {
    suspend operator fun invoke(parentId: Long, orderedIds: List<Long>) {
        if (orderedIds.isEmpty()) return
        repository.reorder(parentId, orderedIds)
    }
}

sealed interface MoveNodeResult {

    data object Success : MoveNodeResult

    data object InvalidTarget : MoveNodeResult

    data object NotFound : MoveNodeResult
}

class MoveNode(
    private val repository: NodesRepository
) {
    suspend operator fun invoke(nodeId: Long, targetParentId: Long): MoveNodeResult {
        if (nodeId == targetParentId) return MoveNodeResult.InvalidTarget

        val node = repository.getNode(nodeId) ?: return MoveNodeResult.NotFound

        if (node.parentId == targetParentId) return MoveNodeResult.Success

        if (targetParentId != NoteNode.ROOT_ID) {
            val target = repository.getNode(targetParentId) ?: return MoveNodeResult.NotFound

            if (target.type != NodeType.FOLDER) return MoveNodeResult.InvalidTarget

            var cursor = targetParentId
            val visited = mutableSetOf<Long>()

            while (cursor != NoteNode.ROOT_ID) {
                if (cursor == nodeId) return MoveNodeResult.InvalidTarget
                if (!visited.add(cursor)) return MoveNodeResult.InvalidTarget

                cursor = repository.getNode(cursor)?.parentId
                    ?: return MoveNodeResult.NotFound
            }
        }

        repository.move(nodeId, targetParentId)

        return MoveNodeResult.Success
    }
}