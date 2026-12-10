package com.google.notes.presentation

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.google.notes.di.AppContainer
import com.google.notes.domain.model.NodeType
import com.google.notes.presentation.browser.BrowserScreen
import com.google.notes.presentation.components.ExpandableFabItem
import com.google.notes.presentation.editor.EditorScreen
import com.google.notes.presentation.vault.VaultActivity
import com.google.notes.utils.shareNode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AppNavigation {
    private val _currentRoute = MutableStateFlow<AppRoute>(AppRoute.Browser(0))
    val currentRoute: StateFlow<AppRoute> = _currentRoute.asStateFlow()

    fun navigate(route: AppRoute) {
        _currentRoute.value = route
    }
}

sealed interface AppRoute {
    data class Browser(val folderId: Long) : AppRoute
    data class Editor(val nodeId: Long) : AppRoute
}

@Composable
fun App() {
    val context = LocalContext.current
    val route by AppNavigation.currentRoute.collectAsState()

    var showVaultSheet by remember { mutableStateOf(false) }

    when (route) {
        is AppRoute.Browser -> {
            val folderId = (route as AppRoute.Browser).folderId
            val presenter = remember(folderId) {
                AppContainer.browserPresenter(folderId)
            }

            val extraFabItems = remember {
                listOf(
                    ExpandableFabItem(
                        label = "Новая заметка",
                        onClick = {
                            presenter.createNote("Новая заметка")
                        }
                    ),
                    ExpandableFabItem(
                        label = "Новая папка",
                        onClick = {
                            presenter.createFolder("Новая папка")
                        }
                    )
                )
            }

            BrowserScreen(
                presenter = presenter,
                onOpenFolder = { id ->
                    AppNavigation.navigate(AppRoute.Browser(id))
                },
                onOpenNote = { id ->
                    AppNavigation.navigate(AppRoute.Editor(id))
                },
                onShare = { nodeId ->
                    val node = AppContainer.nodes.getNode(nodeId)
                    if (node != null) {
                        shareNode(context, node)
                    }
                },
                extraFabItems = extraFabItems,
                onOpenVault = {
                    val intent = Intent(context, VaultActivity::class.java)
                    context.startActivity(intent)
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        is AppRoute.Editor -> {
            val nodeId = (route as AppRoute.Editor).nodeId
            val presenter = remember(nodeId) {
                AppContainer.editorPresenter(nodeId)
            }

            EditorScreen(
                presenter = presenter,
                onBack = {
                    AppNavigation.navigate(AppRoute.Browser(presenter.parentId))
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}