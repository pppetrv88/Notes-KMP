package com.google.notes.di

import android.content.Context
import com.google.notes.data.repository.InMemoryNodesRepository
import com.google.notes.domain.repository.NodesRepository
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
import com.google.notes.domain.usecase.SaveNoteContent
import com.google.notes.domain.usecase.SearchNodes
import com.google.notes.presentation.browser.BrowserPresenter
import com.google.notes.presentation.editor.EditorPresenter
import com.google.notes.utils.MapStorage
import kotlinx.coroutines.CoroutineScope

object AppContainer {

    private var initialized = false

    val repository: NodesRepository = InMemoryNodesRepository()

    val observeChildren = ObserveChildren(repository)
    val observeAllNodes = ObserveAllNodes(repository)
    val observeNode = ObserveNode(repository)
    val searchNodes = SearchNodes(repository)
    val createFolder = CreateFolder(repository)
    val createNote = CreateNote(repository)
    val renameNode = RenameNode(repository)
    val saveNoteContent = SaveNoteContent(repository)
    val deleteNode = DeleteNode(repository)
    val restoreNodes = RestoreNodes(repository)
    val reorderNodes = ReorderNodes(repository)
    val moveNode = MoveNode(repository)

    fun init(context: Context) {
        if (!initialized) {
            MapStorage.init(context)
            try {
                org.maplibre.android.MapLibre.getInstance(context)
            } catch (e: Exception) {
                // Игнорируем, если уже инициализирован
            }
            initialized = true
        }
    }

    fun browserPresenter(parentId: Long, scope: CoroutineScope) = BrowserPresenter(
        parentId = parentId,
        observeChildren = observeChildren,
        observeNode = observeNode,
        observeAllNodes = observeAllNodes,
        searchNodes = searchNodes,
        createFolder = createFolder,
        createNote = createNote,
        renameNode = renameNode,
        deleteNode = deleteNode,
        restoreNodes = restoreNodes,
        reorderNodes = reorderNodes,
        moveNode = moveNode,
        scope = scope
    )

    fun editorPresenter(nodeId: Long, scope: CoroutineScope) = EditorPresenter(
        nodeId = nodeId,
        observeNode = observeNode,
        saveNoteContent = saveNoteContent,
        deleteNode = deleteNode,
        scope = scope
    )
}