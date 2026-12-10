package com.google.notes

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.google.notes.data.share.ShareInbox
import com.google.notes.di.AppContainer
import com.google.notes.di.VaultGraph
import com.google.notes.presentation.browser.BrowserScreen
import com.google.notes.presentation.editor.EditorScreen
import com.google.notes.presentation.vault.VaultActivity
import com.google.notes.presentation.vault.VaultPinSheet
import com.google.notes.presentation.vault.VaultSession
import com.google.notes.utils.shareNode
import kotlinx.coroutines.launch

sealed interface Route {

    data class Browser(val folderId: Long) : Route

    data class Editor(val noteId: Long) : Route
}

@Composable
fun App() {
    val context = LocalContext.current

    val backStack = remember {
        mutableStateListOf<Route>(Route.Browser(0L))
    }

    var showVaultPin by remember { mutableStateOf(false) }

    val sharedNoteId by ShareInbox.lastCreatedNoteId.collectAsState()

    val current = backStack.last()

    BackHandler(enabled = backStack.size > 1) {
        backStack.removeLast()
    }

    LaunchedEffect(sharedNoteId) {
        val noteId = ShareInbox.consume() ?: return@LaunchedEffect

        backStack.clear()
        backStack.add(Route.Browser(0L))
        backStack.add(Route.Editor(noteId))
    }

    when (current) {
        is Route.Browser -> {
            val scope = rememberCoroutineScope()

            val presenter = remember(current.folderId) {
                AppContainer.browserPresenter(
                    parentId = current.folderId,
                    scope = scope
                )
            }

            BrowserScreen(
                presenter = presenter,
                onOpenFolder = { folderId ->
                    backStack.add(Route.Browser(folderId))
                },
                onOpenNote = { noteId ->
                    backStack.add(Route.Editor(noteId))
                },
                onShare = { nodeId ->
                    scope.launch {
                        shareNode(
                            context = context,
                            nodes = AppContainer.repository,
                            attachments = AppContainer.attachments,
                            nodeId = nodeId
                        )
                    }
                },
                onBack = if (backStack.size > 1) {
                    { backStack.removeLast() }
                } else {
                    null
                },
                onOpenVault = {
                    showVaultPin = true
                }
            )
        }

        is Route.Editor -> {
            val scope = rememberCoroutineScope()

            val presenter = remember(current.noteId) {
                AppContainer.editorPresenter(
                    nodeId = current.noteId,
                    scope = scope
                )
            }

            EditorScreen(
                presenter = presenter,
                onBack = {
                    backStack.removeLast()
                }
            )
        }
    }

    if (showVaultPin) {
        VaultPinSheet(
            onDismiss = { showVaultPin = false },
            onUnlocked = { repository ->
                VaultSession.unlock(VaultGraph(context, repository))
                showVaultPin = false

                context.startActivity(
                    Intent(context, VaultActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        )
    }
}