package com.google.notes.di

import android.content.Context
import com.google.notes.data.notebook.NotebookStorage
import com.google.notes.domain.repository.AttachmentStore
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

    private var appContext: Context? = null
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return

        val app = context.applicationContext
        appContext = app

        MapStorage.init(app)
        runCatching { org.maplibre.android.MapLibre.getInstance(app) }

        initialized = true
    }

    private val storage: NotebookStorage by lazy {
        val ctx = appContext
            ?: error("AppContainer.init(context) должен быть вызван до обращения к хранилищу")
        NotebookStorage(ctx)
    }

    val repository: NodesRepository by lazy { storage.repository }
    val attachments: AttachmentStore by lazy { storage.attachments }

    val observeChildren by lazy { ObserveChildren(repository) }
    val observeAllNodes by lazy { ObserveAllNodes(repository) }
    val observeNode by lazy { ObserveNode(repository) }
    val searchNodes by lazy { SearchNodes(repository) }
    val createFolder by lazy { CreateFolder(repository) }
    val createNote by lazy { CreateNote(repository) }
    val renameNode by lazy { RenameNode(repository) }
    val saveNoteContent by lazy { SaveNoteContent(repository) }
    val deleteNode by lazy { DeleteNode(repository) }
    val restoreNodes by lazy { RestoreNodes(repository) }
    val reorderNodes by lazy { ReorderNodes(repository) }
    val moveNode by lazy { MoveNode(repository) }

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