package com.google.notes.di

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.google.notes.data.notebook.NotebookStorage
import com.google.notes.data.share.ShareInbox
import com.google.notes.data.share.ShareIntentReader
import com.google.notes.domain.model.NoteNode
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
import com.google.notes.utils.FileLogger
import com.google.notes.utils.MapStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object AppContainer {

    private var appContext: Context? = null
    private var initialized = false

    private val shareScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val handledIntents = mutableSetOf<Int>()

    fun init(context: Context) {
        if (initialized) return

        val app = context.applicationContext
        appContext = app

        MapStorage.init(app)
        runCatching { org.maplibre.android.MapLibre.getInstance(app) }

        (app as? Application)?.let { registerShareCapture(it) }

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

    private fun registerShareCapture(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                handleShareIntent(activity.intent)
            }

            override fun onActivityResumed(activity: Activity) {
                handleShareIntent(activity.intent)
            }

            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return

        val key = System.identityHashCode(intent)
        synchronized(handledIntents) {
            if (!handledIntents.add(key)) return
            if (handledIntents.size > 64) handledIntents.clear()
        }

        val shared = ShareIntentReader.read(intent) ?: return

        shareScope.launch {
            val created = runCatching {
                val id = repository.createNote(NoteNode.ROOT_ID, shared.title)
                repository.updateNote(id, shared.title, shared.text)
                id
            }

            created
                .onSuccess { id ->
                    ShareInbox.noteCreated(id)
                    FileLogger.i("Share", "Создана заметка из внешнего текста: $id")
                    withContext(Dispatchers.Main) {
                        appContext?.let {
                            Toast.makeText(it, "Заметка «${shared.title}» создана", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                .onFailure {
                    FileLogger.e("Share", "Не удалось создать заметку из внешнего текста", it)
                }
        }
    }
}