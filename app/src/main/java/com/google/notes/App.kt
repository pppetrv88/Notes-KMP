package com.google.notes

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.google.notes.di.AppContainer
import com.google.notes.presentation.browser.BrowserScreen
import com.google.notes.presentation.editor.EditorScreen

sealed interface Route {

    data class Browser(val folderId: Long) : Route

    data class Editor(val noteId: Long) : Route
}

@Composable
fun App() {
    val backStack = remember {
        mutableStateListOf<Route>(Route.Browser(0L))
    }

    val current = backStack.last()

    BackHandler(enabled = backStack.size > 1) {
        backStack.removeLast()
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
                onBack = if (backStack.size > 1) {
                    { backStack.removeLast() }
                } else {
                    null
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
}