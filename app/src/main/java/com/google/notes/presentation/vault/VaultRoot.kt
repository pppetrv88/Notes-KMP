package com.google.notes.presentation.vault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.google.notes.di.VaultGraph
import com.google.notes.domain.model.NodeType
import com.google.notes.domain.model.NoteNode
import com.google.notes.presentation.browser.BrowserScreen
import com.google.notes.presentation.components.ExpandableFabItem
import com.google.notes.presentation.editor.EditorScreen
import com.google.notes.presentation.geo.GeoPointPickerScreen
import com.google.notes.presentation.geo.GeoPointScreen
import com.google.notes.presentation.offline.OfflineMapsScreen
import com.google.notes.presentation.picker.PickerScreen
import com.google.notes.presentation.settings.ContainersScreen
import com.google.notes.presentation.settings.SettingsScreen
import com.google.notes.presentation.viewer.AttachmentScreen
import com.google.notes.utils.shareNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface VaultRoute {

    data class Browser(val folderId: Long) : VaultRoute

    data class Editor(val noteId: Long) : VaultRoute

    data class Picker(val targetFolderId: Long) : VaultRoute

    data class Attachment(val nodeId: Long) : VaultRoute

    data class GeoPicker(val targetFolderId: Long) : VaultRoute

    data class GeoPoint(val nodeId: Long) : VaultRoute

    data object Settings : VaultRoute

    data object OfflineMaps : VaultRoute

    data object Containers : VaultRoute
}

@Composable
fun VaultRoot(onExit: () -> Unit) {
    val graph by VaultSession.graph.collectAsState()
    val current = graph

    if (current == null) {
        LaunchedEffect(Unit) { onExit() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        )

        return
    }

    key(current) {
        VaultNavHost(graph = current, onExit = onExit)
    }
}

@Composable
private fun VaultNavHost(
    graph: VaultGraph,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val backStack = remember {
        mutableStateListOf<VaultRoute>(VaultRoute.Browser(NoteNode.ROOT_ID))
    }

    val snackbarHostState = remember { SnackbarHostState() }
    var pendingMessage by remember { mutableStateOf<String?>(null) }

    val current = backStack.last()

    BackHandler(enabled = true) {
        if (backStack.size > 1) backStack.removeLast() else onExit()
    }

    LaunchedEffect(pendingMessage) {
        val message = pendingMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        pendingMessage = null
    }

    when (current) {
        is VaultRoute.Browser -> {
            val presenter = remember(current.folderId) {
                graph.browserPresenter(current.folderId, scope)
            }

            val extraItems = remember(current.folderId, graph.capabilities) {
                buildList {
                    add(
                        ExpandableFabItem(
                            label = "Фото и файлы",
                            icon = Icons.Default.PhotoLibrary,
                            onClick = { backStack.add(VaultRoute.Picker(current.folderId)) }
                        )
                    )

                    if (graph.capabilities.allowGeo) {
                        add(
                            ExpandableFabItem(
                                label = "Геоточка",
                                icon = Icons.Default.Place,
                                onClick = { backStack.add(VaultRoute.GeoPicker(current.folderId)) }
                            )
                        )
                    }

                    add(
                        ExpandableFabItem(
                            label = "Настройки",
                            icon = Icons.Default.Settings,
                            onClick = { backStack.add(VaultRoute.Settings) }
                        )
                    )
                }
            }

            BrowserScreen(
                presenter = presenter,
                onOpenFolder = { backStack.add(VaultRoute.Browser(it)) },
                onOpenNote = { noteId ->
                    scope.launch {
                        val node = withContext(Dispatchers.IO) { graph.nodes.getNode(noteId) }

                        when (node?.type) {
                            NodeType.GEO_POINT -> backStack.add(VaultRoute.GeoPoint(noteId))
                            NodeType.FILE -> backStack.add(VaultRoute.Attachment(noteId))
                            else -> backStack.add(VaultRoute.Editor(noteId))
                        }
                    }
                },
                onShare = { nodeId ->
                    scope.launch {
                        val node = withContext(Dispatchers.IO) { graph.nodes.getNode(nodeId) }
                        if (node != null) {
                            withContext(Dispatchers.IO) {
                                shareNode(context, graph.attachments, node)
                            }
                        }
                    }
                },
                onBack = if (backStack.size > 1) {
                    { backStack.removeLast() }
                } else {
                    null
                },
                extraFabItems = extraItems,
                snackbarHostState = snackbarHostState,
                allowNotes = graph.capabilities.allowNotes
            )
        }

        is VaultRoute.Editor -> {
            val presenter = remember(current.noteId) {
                graph.editorPresenter(current.noteId, scope)
            }

            EditorScreen(
                presenter = presenter,
                onBack = { backStack.removeLast() }
            )
        }

        is VaultRoute.Picker -> {
            val presenter = remember(current.targetFolderId) {
                graph.pickerPresenter(current.targetFolderId, scope)
            }

            PickerScreen(
                presenter = presenter,
                onClose = { backStack.removeLast() },
                onImported = { imported, failed ->
                    pendingMessage = if (failed == 0) {
                        "Добавлено: $imported"
                    } else {
                        "Добавлено: $imported, с ошибками: $failed"
                    }
                    backStack.removeLast()
                }
            )
        }

        is VaultRoute.Attachment -> {
            AttachmentScreen(
                nodeId = current.nodeId,
                nodes = graph.nodes,
                attachments = graph.attachments,
                onBack = { backStack.removeLast() },
                onEdit = { noteId -> backStack.add(VaultRoute.Editor(noteId)) }
            )
        }

        is VaultRoute.GeoPicker -> {
            GeoPointPickerScreen(
                nodes = graph.nodes,
                attachments = graph.attachments,
                onBack = { backStack.removeLast() },
                onOpenOfflineMaps = { backStack.add(VaultRoute.OfflineMaps) },
                onConfirm = { title, lat, lon, description, photoId ->
                    scope.launch {
                        val result = runCatching {
                            withContext(Dispatchers.IO) {
                                graph.nodes.createGeoPoint(
                                    parentId = current.targetFolderId,
                                    title = title,
                                    latitude = lat,
                                    longitude = lon,
                                    description = description,
                                    attachmentId = photoId
                                )
                            }
                        }

                        result
                            .onSuccess {
                                pendingMessage = "Геоточка сохранена"
                                backStack.removeLast()
                            }
                            .onFailure {
                                pendingMessage = it.message ?: "Не удалось сохранить геоточку"
                            }
                    }
                }
            )
        }

        is VaultRoute.GeoPoint -> {
            GeoPointScreen(
                nodeId = current.nodeId,
                nodes = graph.nodes,
                attachments = graph.attachments,
                onBack = { backStack.removeLast() },
                onOpenOfflineMaps = { backStack.add(VaultRoute.OfflineMaps) }
            )
        }

        is VaultRoute.Settings -> {
            SettingsScreen(
                onBack = { backStack.removeLast() },
                onOpenOfflineMaps = { backStack.add(VaultRoute.OfflineMaps) },
                onOpenContainers = if (graph.isMainStorage) {
                    { backStack.add(VaultRoute.Containers) }
                } else null,
                isMainStorage = graph.isMainStorage,
                showOfflineMaps = graph.capabilities.allowGeo
            )
        }

        is VaultRoute.Containers -> {
            ContainersScreen(
                isMainStorage = graph.isMainStorage,
                onBack = { backStack.removeLast() }
            )
        }

        is VaultRoute.OfflineMaps -> {
            OfflineMapsScreen(
                onBack = { backStack.removeLast() }
            )
        }
    }
}