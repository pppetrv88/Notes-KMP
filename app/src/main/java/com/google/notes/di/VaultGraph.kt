package com.google.notes.di

import android.content.Context
import android.os.Environment
import com.google.notes.data.container.ContainerCapabilities
import com.google.notes.data.picker.FilePickerSource
import com.google.notes.data.picker.MediaPickerSource
import com.google.notes.data.vault.VaultBundle
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import com.google.notes.domain.repository.PickerSource
import com.google.notes.domain.usecase.CreateFolder
import com.google.notes.domain.usecase.CreateNote
import com.google.notes.domain.usecase.DeleteNode
import com.google.notes.domain.usecase.ImportEntries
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
import com.google.notes.presentation.picker.PickerPresenter
import com.google.notes.utils.AppPreferences
import kotlinx.coroutines.CoroutineScope

class VaultGraph(
    context: Context,
    bundle: VaultBundle
) {

    val nodes: NodesRepository = bundle.repository
    val attachments: AttachmentStore = bundle.attachments
    val appPreferences: AppPreferences = AppPreferences(context)

    val capabilities: ContainerCapabilities = bundle.capabilities
    val isMainStorage: Boolean = bundle.isMain
    val storageLabel: String = bundle.label

    private val observeChildren = ObserveChildren(nodes)
    private val observeAllNodes = ObserveAllNodes(nodes)
    private val observeNode = ObserveNode(nodes)
    private val searchNodes = SearchNodes(nodes)
    private val createFolder = CreateFolder(nodes)
    private val createNote = CreateNote(nodes)
    private val renameNode = RenameNode(nodes)
    private val saveNoteContent = SaveNoteContent(nodes)
    private val deleteNode = DeleteNode(nodes)
    private val restoreNodes = RestoreNodes(nodes)
    private val reorderNodes = ReorderNodes(nodes)
    private val moveNode = MoveNode(nodes)
    private val importEntries = ImportEntries(nodes, attachments)

    private val appContext = context.applicationContext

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

    fun pickerPresenter(
        targetParentId: Long,
        scope: CoroutineScope
    ): PickerPresenter {
        val media: PickerSource = MediaPickerSource(appContext.contentResolver)
        val files: PickerSource = FilePickerSource(Environment.getExternalStorageDirectory())

        return PickerPresenter(
            context = appContext,
            appPreferences = appPreferences,
            mediaSource = media,
            fileSource = files,
            importEntries = importEntries,
            targetParentId = targetParentId,
            scope = scope
        )
    }
}