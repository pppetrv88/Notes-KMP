package com.google.notes.presentation.browser

import com.google.notes.domain.model.NodeType
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.model.SearchHit
import com.google.notes.domain.usecase.CreateFolder
import com.google.notes.domain.usecase.CreateNote
import com.google.notes.domain.usecase.DeleteNode
import com.google.notes.domain.usecase.MoveNode
import com.google.notes.domain.usecase.ObserveAllNodes
import com.google.notes.domain.usecase.ObserveChildren
import com.google.notes.domain.usecase.ObserveNode
import com.google.notes.domain.usecase.RenameNode
import com.google.notes.domain.usecase.ReorderNodes
import com.google.notes.domain.usecase.RestoreNodes
import com.google.notes.domain.usecase.SearchNodes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface BrowserEvent {
    data class OpenNote(val noteId: Long) : BrowserEvent
    data class Message(val text: String) : BrowserEvent
    data class Deleted(val title: String, val removed: List<NoteNode>) : BrowserEvent
}

data class MoveTarget(val id: Long, val label: String)

data class BrowserUiState(
    val folderId: Long,
    val title: String = "Блокнот",
    val nodes: List<NoteNode> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val searchActive: Boolean = false,
    val query: String = "",
    val isSearching: Boolean = false,
    val searchResults: List<SearchHit> = emptyList(),
    val reorderMode: Boolean = false,
    val movingNode: NoteNode? = null,
    val moveTargets: List<MoveTarget> = emptyList(),
    val renamingNode: NoteNode? = null,
    val deletingNode: NoteNode? = null,
    val deletingChildrenCount: Int = 0
)

class BrowserPresenter(
    private val parentId: Long,
    private val observeChildren: ObserveChildren,
    private val observeNode: ObserveNode,
    private val observeAllNodes: ObserveAllNodes,
    private val searchNodes: SearchNodes,
    private val createFolder: CreateFolder,
    private val createNote: CreateNote,
    private val renameNode: RenameNode,
    private val deleteNode: DeleteNode,
    private val restoreNodes: RestoreNodes,
    private val reorderNodes: ReorderNodes,
    private val moveNode: MoveNode,
    private val scope: CoroutineScope
) {

    private val _state = MutableStateFlow(BrowserUiState(folderId = parentId))
    val state: StateFlow<BrowserUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<BrowserEvent>()
    val events: SharedFlow<BrowserEvent> = _events.asSharedFlow()

    private var searchJob: Job? = null

    init {
        scope.launch {
            observeChildren(parentId).collect { children ->
                _state.update { it.copy(nodes = children, isLoading = false, error = null) }
            }
        }

        scope.launch {
            observeNode(parentId).collect { node ->
                _state.update { it.copy(title = node?.title ?: "Блокнот") }
            }
        }
    }

    fun openSearch() {
        _state.update { it.copy(searchActive = true) }
    }

    fun closeSearch() {
        searchJob?.cancel()
        _state.update {
            it.copy(searchActive = false, query = "", isSearching = false, searchResults = emptyList())
        }
    }

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
        searchJob?.cancel()

        if (query.isBlank()) {
            _state.update { it.copy(isSearching = false, searchResults = emptyList()) }
            return
        }

        searchJob = scope.launch {
            _state.update { it.copy(isSearching = true) }
            searchNodes(query).collect { hits ->
                _state.update { it.copy(searchResults = hits, isSearching = false) }
            }
        }
    }

    fun toggleReorderMode() {
        _state.update { it.copy(reorderMode = !it.reorderMode) }
    }

    fun onCreateFolder(title: String) {
        scope.launch {
            createFolder(parentId, title)
        }
    }

    fun onCreateNote() {
        scope.launch {
            val id = createNote(parentId)
            renameNode(id, "Новая заметка")
            _events.emit(BrowserEvent.OpenNote(id))
        }
    }

    fun commitOrder(orderedIds: List<Long>) {
        scope.launch {
            reorderNodes(parentId, orderedIds)
        }
    }

    fun moveUp(nodeId: Long) = shift(nodeId, -1)

    fun moveDown(nodeId: Long) = shift(nodeId, 1)

    private fun shift(nodeId: Long, delta: Int) {
        scope.launch {
            val ids = _state.value.nodes.map { it.id }.toMutableList()
            val index = ids.indexOf(nodeId)
            val target = index + delta
            if (index < 0 || target !in ids.indices) return@launch
            ids[index] = ids[target]
            ids[target] = nodeId
            reorderNodes(parentId, ids)
        }
    }

    fun startMove(nodeId: Long) {
        scope.launch {
            val node = _state.value.nodes.firstOrNull { it.id == nodeId } ?: return@launch
            val all = observeAllNodes().first()
            val forbidden = subtreeIds(nodeId, all).toSet()

            val targets = buildList {
                add(MoveTarget(NoteNode.ROOT_ID, "Корень"))
                all.filter { it.type == NodeType.FOLDER && it.id !in forbidden }
                    .sortedBy { it.title }
                    .forEach { add(MoveTarget(it.id, it.title)) }
            }

            _state.update { it.copy(movingNode = node, moveTargets = targets) }
        }
    }

    fun confirmMove(targetId: Long) {
        val node = _state.value.movingNode ?: return
        scope.launch {
            moveNode(node.id, targetId)
            _state.update { it.copy(movingNode = null, moveTargets = emptyList()) }
            _events.emit(BrowserEvent.Message("Перемещено: ${node.title}"))
        }
    }

    fun cancelMove() {
        _state.update { it.copy(movingNode = null, moveTargets = emptyList()) }
    }

    fun moveToFolder(nodeId: Long, folderId: Long) {
        scope.launch {
            moveNode(nodeId, folderId)
        }
    }

    fun canDropInto(folderId: Long): Boolean {
        val moving = _state.value.movingNode ?: return false
        return folderId != moving.id
    }

    fun canDropInto(sourceNodeId: Long, targetFolderId: Long): Boolean {
        return sourceNodeId != targetFolderId
    }

    fun startRename(nodeId: Long) {
        val node = _state.value.nodes.firstOrNull { it.id == nodeId } ?: return
        _state.update { it.copy(renamingNode = node) }
    }

    fun confirmRename(newTitle: String) {
        val node = _state.value.renamingNode ?: return
        scope.launch {
            renameNode(node.id, newTitle)
            _state.update { it.copy(renamingNode = null) }
        }
    }

    fun cancelRename() {
        _state.update { it.copy(renamingNode = null) }
    }

    fun requestDelete(nodeId: Long) {
        scope.launch {
            val node = _state.value.nodes.firstOrNull { it.id == nodeId } ?: return@launch
            val all = observeAllNodes().first()
            val children = if (node.type == NodeType.FOLDER) subtreeIds(nodeId, all).size - 1 else 0
            _state.update { it.copy(deletingNode = node, deletingChildrenCount = children) }
        }
    }

    fun confirmDelete() {
        val node = _state.value.deletingNode ?: return
        scope.launch {
            val all = observeAllNodes().first()
            val removed = if (node.type == NodeType.FOLDER) {
                val ids = subtreeIds(node.id, all)
                all.filter { it.id in ids } + node
            } else {
                listOf(node)
            }

            deleteNode(node.id)
            _state.update { it.copy(deletingNode = null, deletingChildrenCount = 0) }
            _events.emit(BrowserEvent.Deleted(node.title, removed))
        }
    }

    fun cancelDelete() {
        _state.update { it.copy(deletingNode = null, deletingChildrenCount = 0) }
    }

    fun restore(removed: List<NoteNode>) {
        scope.launch {
            restoreNodes(removed)
            _events.emit(BrowserEvent.Message("Восстановлено"))
        }
    }

    private fun subtreeIds(rootId: Long, all: List<NoteNode>): List<Long> {
        val result = mutableListOf(rootId)
        val queue = ArrayDeque<Long>()
        queue.add(rootId)

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            all.filter { it.parentId == current }.forEach {
                result.add(it.id)
                if (it.type == NodeType.FOLDER) queue.add(it.id)
            }
        }

        return result
    }
}