package com.google.notes.presentation.browser

import com.google.notes.domain.model.NodeHierarchy
import com.google.notes.domain.model.NodeType
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.model.SearchHit
import com.google.notes.domain.usecase.CreateFolder
import com.google.notes.domain.usecase.CreateNote
import com.google.notes.domain.usecase.DeleteNode
import com.google.notes.domain.usecase.MoveNode
import com.google.notes.domain.usecase.MoveNodeResult
import com.google.notes.domain.usecase.ObserveAllNodes
import com.google.notes.domain.usecase.ObserveChildren
import com.google.notes.domain.usecase.ObserveNode
import com.google.notes.domain.usecase.RenameNode
import com.google.notes.domain.usecase.ReorderNodes
import com.google.notes.domain.usecase.RestoreNodes
import com.google.notes.domain.usecase.SearchNodes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MoveTarget(
    val id: Long,
    val label: String
)

data class BrowserUiState(
    val title: String = "Блокнот",
    val nodes: List<NoteNode> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val reorderMode: Boolean = false,
    val movingNode: NoteNode? = null,
    val moveTargets: List<MoveTarget> = emptyList(),
    val searchActive: Boolean = false,
    val query: String = "",
    val isSearching: Boolean = false,
    val searchResults: List<SearchHit> = emptyList(),
    val renamingNode: NoteNode? = null,
    val deletingNode: NoteNode? = null,
    val deletingChildrenCount: Int = 0
)

sealed interface BrowserEvent {

    data class OpenNote(val noteId: Long) : BrowserEvent

    data class Message(val text: String) : BrowserEvent

    data class Deleted(
        val title: String,
        val removed: List<NoteNode>
    ) : BrowserEvent
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class BrowserPresenter(
    private val parentId: Long,
    observeChildren: ObserveChildren,
    observeNode: ObserveNode,
    observeAllNodes: ObserveAllNodes,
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

    private val _state = MutableStateFlow(BrowserUiState())
    val state: StateFlow<BrowserUiState> = _state.asStateFlow()

    private val _events = Channel<BrowserEvent>(Channel.BUFFERED)
    val events: Flow<BrowserEvent> = _events.receiveAsFlow()

    private val queryFlow = MutableStateFlow("")

    private var allNodes: List<NoteNode> = emptyList()

    init {
        scope.launch {
            observeAllNodes().collect { nodes ->
                allNodes = nodes

                _state.update { current ->
                    val moving = current.movingNode

                    if (moving == null) {
                        current
                    } else {
                        current.copy(moveTargets = buildMoveTargets(moving))
                    }
                }
            }
        }

        val titleFlow = if (parentId == NoteNode.ROOT_ID) {
            flowOf("Блокнот")
        } else {
            observeNode(parentId).map { node ->
                node?.title ?: "Папка"
            }
        }

        scope.launch {
            combine(
                observeChildren(parentId),
                titleFlow
            ) { nodes, title ->
                BrowserUiState(
                    title = title,
                    nodes = nodes,
                    isLoading = false,
                    error = null
                )
            }
                .catch { throwable ->
                    _state.update {
                        it.copy(
                            isLoading = false,
                            error = throwable.message
                        )
                    }
                }
                .collect { newState ->
                    _state.update {
                        it.copy(
                            title = newState.title,
                            nodes = newState.nodes,
                            isLoading = false,
                            error = null
                        )
                    }
                }
        }

        scope.launch {
            queryFlow
                .debounce(160L)
                .flatMapLatest { query ->
                    if (query.isBlank()) {
                        flowOf(emptyList())
                    } else {
                        searchNodes(query)
                    }
                }
                .collect { hits ->
                    _state.update {
                        it.copy(
                            searchResults = hits,
                            isSearching = false
                        )
                    }
                }
        }
    }

    fun onCreateFolder(title: String) {
        scope.launch {
            createFolder(parentId, title)
        }
    }

    fun onCreateNote() {
        scope.launch {
            val noteId = createNote(parentId)
            _events.send(BrowserEvent.OpenNote(noteId))
        }
    }

    fun openSearch() {
        _state.update {
            it.copy(
                searchActive = true,
                reorderMode = false,
                movingNode = null,
                moveTargets = emptyList()
            )
        }
    }

    fun closeSearch() {
        queryFlow.value = ""

        _state.update {
            it.copy(
                searchActive = false,
                query = "",
                isSearching = false,
                searchResults = emptyList()
            )
        }
    }

    fun onQueryChange(value: String) {
        _state.update {
            it.copy(
                query = value,
                isSearching = value.isNotBlank()
            )
        }
        queryFlow.value = value
    }

    fun startRename(nodeId: Long) {
        val node = _state.value.nodes.firstOrNull { it.id == nodeId } ?: return

        _state.update { it.copy(renamingNode = node) }
    }

    fun cancelRename() {
        _state.update { it.copy(renamingNode = null) }
    }

    fun confirmRename(title: String) {
        val node = _state.value.renamingNode ?: return

        cancelRename()

        scope.launch {
            renameNode(node.id, title)
        }
    }

    fun requestDelete(nodeId: Long) {
        val node = _state.value.nodes.firstOrNull { it.id == nodeId } ?: return
        val childrenCount = (NodeHierarchy.subtreeIds(allNodes, node.id).size - 1)
            .coerceAtLeast(0)

        _state.update {
            it.copy(
                deletingNode = node,
                deletingChildrenCount = childrenCount
            )
        }
    }

    fun cancelDelete() {
        _state.update {
            it.copy(
                deletingNode = null,
                deletingChildrenCount = 0
            )
        }
    }

    fun confirmDelete() {
        val node = _state.value.deletingNode ?: return
        val ids = NodeHierarchy.subtreeIds(allNodes, node.id)
        val snapshot = allNodes.filter { it.id in ids }

        cancelDelete()

        scope.launch {
            deleteNode(node.id)
            _events.send(BrowserEvent.Deleted(node.title, snapshot))
        }
    }

    fun restore(nodes: List<NoteNode>) {
        if (nodes.isEmpty()) return

        val ids = nodes.map { it.id }.toSet()
        val rootTitle = nodes.firstOrNull { it.parentId !in ids }?.title

        scope.launch {
            restoreNodes(nodes)
            _events.send(
                BrowserEvent.Message(
                    if (rootTitle != null) "Восстановлено: $rootTitle" else "Восстановлено"
                )
            )
        }
    }

    fun toggleReorderMode() {
        _state.update {
            it.copy(
                reorderMode = !it.reorderMode,
                movingNode = null,
                moveTargets = emptyList()
            )
        }
    }

    fun moveUp(nodeId: Long) {
        shift(nodeId, -1)
    }

    fun moveDown(nodeId: Long) {
        shift(nodeId, +1)
    }

    fun commitOrder(orderedIds: List<Long>) {
        if (orderedIds.isEmpty()) return

        scope.launch {
            reorderNodes(parentId, orderedIds)
        }
    }

    fun moveToFolder(nodeId: Long, targetParentId: Long) {
        scope.launch {
            performMove(nodeId, targetParentId)
        }
    }

    fun canDropInto(draggedId: Long, folderId: Long): Boolean {
        if (draggedId == folderId) return false

        val dragged = allNodes.firstOrNull { it.id == draggedId } ?: return false
        val folder = allNodes.firstOrNull { it.id == folderId } ?: return false

        if (folder.type != NodeType.FOLDER) return false
        if (dragged.parentId == folderId) return false

        return folderId !in NodeHierarchy.subtreeIds(allNodes, draggedId)
    }

    fun startMove(nodeId: Long) {
        val node = _state.value.nodes.firstOrNull { it.id == nodeId } ?: return

        _state.update {
            it.copy(
                movingNode = node,
                moveTargets = buildMoveTargets(node)
            )
        }
    }

    fun cancelMove() {
        _state.update {
            it.copy(
                movingNode = null,
                moveTargets = emptyList()
            )
        }
    }

    fun confirmMove(targetParentId: Long) {
        val node = _state.value.movingNode ?: return

        cancelMove()
        moveToFolder(node.id, targetParentId)
    }

    private suspend fun performMove(nodeId: Long, targetParentId: Long) {
        val text = when (moveNode(nodeId, targetParentId)) {
            MoveNodeResult.Success -> "Перемещено: ${targetLabel(targetParentId)}"
            MoveNodeResult.InvalidTarget -> "Нельзя переместить в эту папку"
            MoveNodeResult.NotFound -> "Элемент не найден"
        }

        _events.send(BrowserEvent.Message(text))
    }

    private fun shift(nodeId: Long, delta: Int) {
        val nodes = _state.value.nodes
        val from = nodes.indexOfFirst { it.id == nodeId }
        if (from == -1) return

        val to = from + delta
        if (to !in nodes.indices) return

        val reordered = nodes.toMutableList()
        reordered.add(to, reordered.removeAt(from))

        commitOrder(reordered.map { it.id })
    }

    private fun buildMoveTargets(node: NoteNode): List<MoveTarget> {
        val excluded = NodeHierarchy.subtreeIds(allNodes, node.id) + node.parentId
        val targets = mutableListOf<MoveTarget>()

        if (node.parentId != NoteNode.ROOT_ID) {
            targets.add(MoveTarget(NoteNode.ROOT_ID, "Блокнот (корень)"))
        }

        allNodes
            .filter { it.type == NodeType.FOLDER && it.id !in excluded }
            .map { folder -> MoveTarget(folder.id, pathLabel(folder.id)) }
            .sortedBy { it.label.lowercase() }
            .forEach { targets.add(it) }

        return targets
    }

    private fun pathLabel(nodeId: Long): String {
        return NodeHierarchy.pathTitles(allNodes, nodeId).joinToString(" / ")
    }

    private fun targetLabel(targetParentId: Long): String {
        return if (targetParentId == NoteNode.ROOT_ID) {
            "Блокнот"
        } else {
            pathLabel(targetParentId)
        }
    }
}