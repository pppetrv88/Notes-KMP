package com.google.notes.presentation.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.google.notes.domain.model.NodeType
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.model.SearchHit
import com.google.notes.domain.model.TextSegment
import com.google.notes.presentation.components.ExpandableFab
import com.google.notes.presentation.components.ExpandableFabItem
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val FolderArmDelayMillis = 550L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    presenter: BrowserPresenter,
    onOpenFolder: (Long) -> Unit,
    onOpenNote: (Long) -> Unit,
    onShare: (Long) -> Unit = {},
    onBack: (() -> Unit)? = null,
    onOpenVault: (() -> Unit)? = null,
    extraFabItems: List<ExpandableFabItem> = emptyList(),
    snackbarHostState: SnackbarHostState? = null,
    allowNotes: Boolean = true
) {
    val state by presenter.state.collectAsState()
    val listState = rememberLazyListState()
    val searchListState = rememberLazyListState()
    val hostState = snackbarHostState ?: remember { SnackbarHostState() }
    val searchFocusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var showFolderDialog by remember { mutableStateOf(false) }
    var containerTop by remember { mutableFloatStateOf(0f) }
    var listTop by remember { mutableFloatStateOf(0f) }

    val dragState = rememberNodeDragDropState(
        listState = listState,
        onCommitOrder = presenter::commitOrder,
        onMoveIntoFolder = presenter::moveToFolder,
        canDropInto = presenter::canDropInto
    )

    val fabItems = remember(presenter, extraFabItems, allowNotes) {
        createMenuItems(
            allowNotes = allowNotes,
            onCreateFolder = { showFolderDialog = true },
            onCreateNote = presenter::onCreateNote
        ) + extraFabItems
    }

    LaunchedEffect(presenter) {
        presenter.events.collect { event ->
            when (event) {
                is BrowserEvent.OpenNote -> onOpenNote(event.noteId)

                is BrowserEvent.Message -> scope.launch {
                    hostState.showSnackbar(event.text)
                }

                is BrowserEvent.Deleted -> scope.launch {
                    val result = hostState.showSnackbar(
                        message = "Удалено: ${event.title}",
                        actionLabel = "Отменить",
                        duration = SnackbarDuration.Long
                    )

                    if (result == SnackbarResult.ActionPerformed) {
                        presenter.restore(event.removed)
                    }
                }
            }
        }
    }

    LaunchedEffect(state.searchActive) {
        if (state.searchActive) {
            delay(120L)
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(state.nodes) {
        dragState.syncPending(state.nodes)
    }

    LaunchedEffect(dragState.hoverFolderId, dragState.draggingNodeId) {
        val candidate = dragState.hoverFolderId

        if (candidate == null) {
            dragState.disarm()
            return@LaunchedEffect
        }

        delay(FolderArmDelayMillis)
        dragState.arm(candidate)
    }

    LaunchedEffect(dragState.draggingNodeId) {
        if (dragState.draggingNodeId == null) return@LaunchedEffect

        while (isActive) {
            val scrolled = dragState.autoScroll()
            delay(if (scrolled) 12L else 40L)
        }
    }

    val displayNodes = dragState.nodesFor(state.nodes)
    val scheme = MaterialTheme.colorScheme

    val headerColor by animateColorAsState(
        targetValue = if (state.reorderMode) scheme.primaryContainer else scheme.surface,
        animationSpec = tween(220),
        label = "headerColor"
    )
    val backgroundTop by animateColorAsState(
        targetValue = if (state.reorderMode) {
            scheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            scheme.background
        },
        animationSpec = tween(320),
        label = "backgroundTop"
    )

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(hostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = headerColor,
                    scrolledContainerColor = headerColor,
                    titleContentColor = if (state.reorderMode) {
                        scheme.onPrimaryContainer
                    } else {
                        scheme.onSurface
                    }
                ),
                title = {
                    if (state.searchActive) {
                        SearchField(
                            query = state.query,
                            onQueryChange = presenter::onQueryChange,
                            focusRequester = searchFocusRequester,
                            placeholder = if (allowNotes) {
                                "Поиск по заметкам и папкам"
                            } else {
                                "Поиск по файлам и папкам"
                            }
                        )
                    } else {
                        Column {
                            Text(
                                text = if (state.reorderMode) "Порядок элементов" else state.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (state.reorderMode) {
                                    "Перетащите за ручку"
                                } else {
                                    itemsLabel(state.nodes.size)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.reorderMode) {
                                    scheme.onPrimaryContainer.copy(alpha = 0.8f)
                                } else {
                                    scheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (state.searchActive) {
                        IconButton(onClick = presenter::closeSearch) {
                            Icon(
                                imageVector = Icons.Default.ArrowBack,
                                contentDescription = "Закрыть поиск"
                            )
                        }
                    } else if (onBack != null && !state.reorderMode) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.Default.ArrowBack,
                                contentDescription = "Назад"
                            )
                        }
                    }
                },
                actions = {
                    when {
                        state.searchActive -> {
                            if (state.query.isNotEmpty()) {
                                IconButton(onClick = { presenter.onQueryChange("") }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Очистить"
                                    )
                                }
                            }
                        }

                        state.reorderMode -> {
                            TextButton(onClick = presenter::toggleReorderMode) {
                                Text("Готово")
                            }
                        }

                        else -> {
                            IconButton(onClick = presenter::openSearch) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = "Поиск"
                                )
                            }
                            IconButton(
                                onClick = presenter::toggleReorderMode,
                                enabled = state.nodes.size > 1
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SwapVert,
                                    contentDescription = "Изменить порядок"
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(listOf(backgroundTop, scheme.background))
                )
                .padding(padding)
                .onGloballyPositioned { containerTop = it.boundsInWindow().top }
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = state.reorderMode && !state.searchActive,
                    enter = fadeIn(tween(180)) + expandVertically(tween(220)),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(180))
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.secondaryContainer,
                        contentColor = scheme.onSecondaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Тяните за ≡. Удержите над папкой — элемент вложится внутрь.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { listTop = it.boundsInWindow().top }
                ) {
                    if (state.searchActive) {
                        SearchResults(
                            query = state.query,
                            isSearching = state.isSearching,
                            hits = state.searchResults,
                            listState = searchListState,
                            onOpenFolder = onOpenFolder,
                            onOpenNote = onOpenNote,
                            allowNotes = allowNotes
                        )
                    } else {
                        when {
                            state.isLoading -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.align(Alignment.Center),
                                    color = scheme.primary
                                )
                            }

                            state.error != null -> {
                                Text(
                                    text = state.error ?: "Неизвестная ошибка",
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .padding(24.dp),
                                    color = scheme.error,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }

                            displayNodes.isEmpty() -> {
                                EmptyState(
                                    reorderMode = state.reorderMode,
                                    allowNotes = allowNotes,
                                    modifier = Modifier.align(Alignment.Center)
                                )
                            }

                            else -> {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize(),
                                    userScrollEnabled = !dragState.isDragging,
                                    contentPadding = PaddingValues(top = 4.dp, bottom = 120.dp)
                                ) {
                                    items(
                                        items = displayNodes,
                                        key = { it.id }
                                    ) { node ->
                                        val index = displayNodes.indexOfFirst { it.id == node.id }

                                        NodeCard(
                                            node = node,
                                            currentNodes = displayNodes,
                                            dragState = dragState,
                                            reorderMode = state.reorderMode,
                                            isDragged = dragState.draggingNodeId == node.id,
                                            isArmedTarget = dragState.armedFolderId == node.id,
                                            isHoverTarget = dragState.hoverFolderId == node.id,
                                            canMoveUp = index > 0,
                                            canMoveDown = index < displayNodes.lastIndex,
                                            onClick = {
                                                if (node.type == NodeType.FOLDER) {
                                                    onOpenFolder(node.id)
                                                } else {
                                                    onOpenNote(node.id)
                                                }
                                            },
                                            onMoveUp = { presenter.moveUp(node.id) },
                                            onMoveDown = { presenter.moveDown(node.id) },
                                            onMoveTo = { presenter.startMove(node.id) },
                                            onRename = { presenter.startRename(node.id) },
                                            onShare = { onShare(node.id) },
                                            onDelete = { presenter.requestDelete(node.id) },
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val ghostNode = dragState.draggingNode

            if (ghostNode != null) {
                val listOffset = listTop - containerTop
                val viewportHeight = listState.layoutInfo.viewportSize.height.toFloat()
                val ghostHeightPx = with(density) { 84.dp.toPx() }
                val horizontalLimit = with(density) { 14.dp.toPx() }
                val topLimit = with(density) { 6.dp.toPx() }

                val ghostTop = (listOffset + dragState.pointerY - dragState.grabOffsetY)
                    .coerceIn(
                        listOffset - topLimit,
                        listOffset + (viewportHeight - ghostHeightPx).coerceAtLeast(0f)
                    )
                val ghostLeft = (dragState.dragDeltaX * 0.08f)
                    .coerceIn(-horizontalLimit, horizontalLimit)
                val tilt = (dragState.dragDeltaX / 45f).coerceIn(-2.5f, 2.5f)

                DragGhostCard(
                    node = ghostNode,
                    armed = dragState.armedFolderId != null,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth()
                        .offset { IntOffset(ghostLeft.roundToInt(), ghostTop.roundToInt()) }
                        .graphicsLayer {
                            rotationZ = tilt
                            scaleX = 1.03f
                            scaleY = 1.03f
                        }
                )
            }

            if (!state.reorderMode && !state.searchActive) {
                ExpandableFab(
                    items = fabItems,
                    modifier = Modifier.fillMaxSize(),
                    onLongPress = onOpenVault
                )
            }
        }
    }

    if (showFolderDialog) {
        CreateFolderDialog(
            onDismiss = { showFolderDialog = false },
            onConfirm = { title ->
                presenter.onCreateFolder(title)
                showFolderDialog = false
            }
        )
    }

    state.movingNode?.let { node ->
        MoveNodeDialog(
            nodeTitle = node.title,
            targets = state.moveTargets,
            onSelect = presenter::confirmMove,
            onDismiss = presenter::cancelMove
        )
    }

    state.renamingNode?.let { node ->
        RenameFolderDialog(
            currentTitle = node.title,
            onDismiss = presenter::cancelRename,
            onConfirm = presenter::confirmRename
        )
    }

    state.deletingNode?.let { node ->
        DeleteConfirmDialog(
            node = node,
            childrenCount = state.deletingChildrenCount,
            onDismiss = presenter::cancelDelete,
            onConfirm = presenter::confirmDelete
        )
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current

    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focusRequester),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        decorationBox = { innerTextField ->
            Box {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                innerTextField()
            }
        }
    )
}

@Composable
private fun SearchResults(
    query: String,
    isSearching: Boolean,
    hits: List<SearchHit>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onOpenFolder: (Long) -> Unit,
    onOpenNote: (Long) -> Unit,
    allowNotes: Boolean,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme

    when {
        query.isBlank() -> {
            Box(modifier = modifier.fillMaxSize()) {
                SearchPlaceholder(
                    icon = Icons.Default.Search,
                    title = "Что ищем?",
                    subtitle = if (allowNotes) {
                        "Поиск по именам папок, заголовкам и тексту заметок"
                    } else {
                        "Поиск по именам папок и файлов"
                    },
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        hits.isEmpty() && isSearching -> {
            Box(modifier = modifier.fillMaxSize()) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = scheme.primary
                )
            }
        }

        hits.isEmpty() -> {
            Box(modifier = modifier.fillMaxSize()) {
                SearchPlaceholder(
                    icon = Icons.Default.Description,
                    title = "Ничего не найдено",
                    subtitle = "Попробуйте другой запрос",
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        else -> {
            LazyColumn(
                state = listState,
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp)
            ) {
                item {
                    Text(
                        text = "Найдено: ${itemsLabel(hits.size)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }

                items(
                    items = hits,
                    key = { it.node.id }
                ) { hit ->
                    SearchResultCard(
                        hit = hit,
                        onClick = {
                            if (hit.node.type == NodeType.FOLDER) {
                                onOpenFolder(hit.node.id)
                            } else {
                                onOpenNote(hit.node.id)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchResultCard(
    hit: SearchHit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = scheme.surface,
        shadowElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(scheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = nodeIcon(hit.node),
                    contentDescription = null,
                    tint = scheme.onSecondaryContainer
                )
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = highlighted(
                        segments = hit.titleSegments,
                        matchColor = scheme.onSecondaryContainer,
                        matchBackground = scheme.secondaryContainer
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(3.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = scheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = hit.path.joinToString(" / ").ifEmpty { "Блокнот" },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (hit.snippetSegments.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = highlighted(
                            segments = hit.snippetSegments,
                            matchColor = scheme.onSecondaryContainer,
                            matchBackground = scheme.secondaryContainer
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchPlaceholder(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme

    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(scheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = scheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(18.dp))

        Text(text = title, style = MaterialTheme.typography.titleMedium)

        Spacer(Modifier.height(6.dp))

        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
    }
}

private fun highlighted(
    segments: List<TextSegment>,
    matchColor: Color,
    matchBackground: Color
): AnnotatedString = buildAnnotatedString {
    segments.forEach { segment ->
        if (segment.highlighted) {
            withStyle(
                SpanStyle(
                    background = matchBackground,
                    color = matchColor,
                    fontWeight = FontWeight.SemiBold
                )
            ) {
                append(segment.text)
            }
        } else {
            append(segment.text)
        }
    }
}

private fun nodeIcon(node: NoteNode): ImageVector = when {
    node.type == NodeType.FOLDER -> Icons.Default.Folder
    node.type == NodeType.GEO_POINT -> Icons.Default.Place
    node.type == NodeType.FILE && node.mimeType?.startsWith("image/") == true -> Icons.Default.Image
    node.type == NodeType.FILE && node.mimeType?.startsWith("video/") == true -> Icons.Default.Videocam
    else -> Icons.Default.Description
}

private fun nodeKindLabel(node: NoteNode): String = when (node.type) {
    NodeType.FOLDER -> "Папка"
    NodeType.NOTE -> "Заметка"
    NodeType.FILE -> node.mimeType ?: "Файл"
    NodeType.GEO_POINT -> {
        val lat = node.latitude
        val lon = node.longitude
        if (lat != null && lon != null) {
            "%.4f, %.4f".format(Locale.US, lat, lon)
        } else {
            "Геоточка"
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NodeCard(
    node: NoteNode,
    currentNodes: List<NoteNode>,
    dragState: NodeDragDropState,
    reorderMode: Boolean,
    isDragged: Boolean,
    isArmedTarget: Boolean,
    isHoverTarget: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveTo: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val latestNode by rememberUpdatedState(node)
    val latestNodes by rememberUpdatedState(currentNodes)

    var menuExpanded by remember { mutableStateOf(false) }
    var rowTop by remember { mutableFloatStateOf(0f) }
    var handleOrigin by remember { mutableStateOf(Offset.Zero) }
    var lastPointer by remember { mutableStateOf(Offset.Zero) }

    val containerColor by animateColorAsState(
        targetValue = when {
            isArmedTarget -> scheme.primaryContainer
            isHoverTarget -> scheme.secondaryContainer
            isDragged -> scheme.surfaceVariant
            else -> scheme.surface
        },
        animationSpec = tween(180),
        label = "cardColor"
    )

    val dragModifier = if (reorderMode) {
        Modifier.pointerInput(node.id, dragState) {
            detectDragGestures(
                onDragStart = { offset ->
                    lastPointer = handleOrigin + offset
                    dragState.start(
                        node = latestNode,
                        currentNodes = latestNodes,
                        grabOffsetY = (handleOrigin.y - rowTop) + offset.y
                    )
                },
                onDrag = { change, _ ->
                    val current = handleOrigin + change.position
                    val delta = current - lastPointer
                    lastPointer = current
                    change.consume()
                    dragState.onDrag(delta)
                },
                onDragEnd = { dragState.finish() },
                onDragCancel = { dragState.cancel() }
            )
        }
    } else {
        Modifier
    }

    val isFolder = node.type == NodeType.FOLDER

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { rowTop = it.boundsInWindow().top }
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .then(
                if (isDragged) {
                    Modifier.dashedOutline(scheme.outline, 20.dp)
                } else {
                    Modifier
                }
            )
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = !reorderMode && !dragState.isDragging, onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        contentColor = if (isArmedTarget) scheme.onPrimaryContainer else scheme.onSurface,
        shadowElevation = if (reorderMode) 1.dp else 0.dp,
        border = if (isArmedTarget) {
            BorderStroke(2.dp, scheme.primary)
        } else if (isHoverTarget) {
            BorderStroke(1.dp, scheme.secondary)
        } else {
            null
        }
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .alpha(if (isDragged) 0.35f else 1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        when {
                            isArmedTarget -> scheme.primary
                            reorderMode -> scheme.surfaceVariant
                            isFolder -> scheme.primaryContainer
                            else -> scheme.secondaryContainer
                        }
                    )
                    .onGloballyPositioned { handleOrigin = it.boundsInWindow().topLeft }
                    .then(dragModifier),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when {
                        reorderMode -> Icons.Default.DragHandle
                        isArmedTarget -> Icons.Default.FolderOpen
                        else -> nodeIcon(node)
                    },
                    contentDescription = if (reorderMode) "Перетащить" else null,
                    tint = when {
                        isArmedTarget -> scheme.onPrimary
                        reorderMode -> scheme.onSurfaceVariant
                        isFolder -> scheme.onPrimaryContainer
                        else -> scheme.onSecondaryContainer
                    }
                )
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (isArmedTarget) {
                        "Отпустите — переместится внутрь"
                    } else {
                        nodeKindLabel(node)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isArmedTarget) {
                        scheme.onPrimaryContainer
                    } else {
                        scheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (reorderMode) {
                IconButton(onClick = onMoveUp, enabled = canMoveUp && !isDragged) {
                    Icon(
                        imageVector = Icons.Default.ArrowUpward,
                        contentDescription = "Выше"
                    )
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown && !isDragged) {
                    Icon(
                        imageVector = Icons.Default.ArrowDownward,
                        contentDescription = "Ниже"
                    )
                }
            } else {
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Действия"
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        if (!isFolder) {
                            DropdownMenuItem(
                                text = { Text("Поделиться") },
                                leadingIcon = {
                                    Icon(Icons.Default.Share, contentDescription = null)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onShare()
                                }
                            )
                        }

                        if (isFolder) {
                            DropdownMenuItem(
                                text = { Text("Переименовать") },
                                leadingIcon = {
                                    Icon(Icons.Default.Edit, contentDescription = null)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onRename()
                                }
                            )
                        }

                        DropdownMenuItem(
                            text = { Text("Переместить…") },
                            leadingIcon = {
                                Icon(Icons.Default.Folder, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onMoveTo()
                            }
                        )

                        DropdownMenuItem(
                            text = { Text("Удалить") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = null,
                                    tint = scheme.error
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DragGhostCard(
    node: NoteNode,
    armed: Boolean,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = if (armed) scheme.primaryContainer else scheme.surface,
        contentColor = if (armed) scheme.onPrimaryContainer else scheme.onSurface,
        shadowElevation = 14.dp,
        tonalElevation = 3.dp,
        border = BorderStroke(
            width = 1.5.dp,
            color = if (armed) scheme.primary else scheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (armed) scheme.primary else scheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (armed) Icons.Default.FolderOpen else nodeIcon(node),
                    contentDescription = null,
                    tint = if (armed) scheme.onPrimary else scheme.onSecondaryContainer
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (armed) "Отпустите — вложить в папку" else "Перемещение…",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (armed) {
                        scheme.onPrimaryContainer
                    } else {
                        scheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
private fun EmptyState(
    reorderMode: Boolean,
    allowNotes: Boolean,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme

    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(scheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Description,
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = scheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(18.dp))

        Text(
            text = if (reorderMode) "Нечего сортировать" else "Здесь пока пусто",
            style = MaterialTheme.typography.titleMedium
        )

        Spacer(Modifier.height(6.dp))

        Text(
            text = when {
                reorderMode -> "Добавьте элементы, чтобы менять их порядок"
                allowNotes -> "Нажмите + и создайте папку или заметку"
                else -> "Нажмите + и создайте папку или добавьте файлы"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
    }
}

private fun Modifier.dashedOutline(color: Color, radius: Dp): Modifier = drawBehind {
    val strokeWidth = 2.dp.toPx()
    val inset = strokeWidth / 2f

    drawRoundRect(
        color = color,
        topLeft = Offset(inset, inset),
        size = Size(size.width - strokeWidth, size.height - strokeWidth),
        cornerRadius = CornerRadius(radius.toPx()),
        style = Stroke(
            width = strokeWidth,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 11f), 0f)
        )
    )
}

private fun itemsLabel(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10

    val word = when {
        mod100 in 11..14 -> "элементов"
        mod10 == 1 -> "элемент"
        mod10 in 2..4 -> "элемента"
        else -> "элементов"
    }

    return "$count $word"
}

private fun createMenuItems(
    allowNotes: Boolean,
    onCreateFolder: () -> Unit,
    onCreateNote: () -> Unit
): List<ExpandableFabItem> = buildList {
    add(
        ExpandableFabItem(
            label = "Папка",
            icon = Icons.Default.Folder,
            onClick = onCreateFolder
        )
    )

    if (allowNotes) {
        add(
            ExpandableFabItem(
                label = "Текстовый файл",
                icon = Icons.Default.Description,
                onClick = onCreateNote
            )
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoveNodeDialog(
    nodeTitle: String,
    targets: List<MoveTarget>,
    onSelect: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Переместить") },
        text = {
            Column {
                Text(
                    text = nodeTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(12.dp))

                if (targets.isEmpty()) {
                    Text(
                        text = "Нет доступных папок",
                        color = scheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(
                            items = targets,
                            key = { it.id }
                        ) { target ->
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = target.label,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingContent = {
                                    Icon(
                                        imageVector = if (target.id == NoteNode.ROOT_ID) {
                                            Icons.Default.Home
                                        } else {
                                            Icons.Default.Folder
                                        },
                                        contentDescription = null,
                                        tint = scheme.primary
                                    )
                                },
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSelect(target.id) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun CreateFolderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Новая папка") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Имя папки") },
                shape = RoundedCornerShape(14.dp),
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) { Text("Создать") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun RenameFolderDialog(
    currentTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(currentTitle) { mutableStateOf(currentTitle) }
    val isValid = text.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Переименовать папку") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Имя папки") },
                shape = RoundedCornerShape(14.dp),
                singleLine = true,
                isError = !isValid
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text) },
                enabled = isValid
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun DeleteConfirmDialog(
    node: NoteNode,
    childrenCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val isFolder = node.type == NodeType.FOLDER

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        icon = {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = null,
                tint = scheme.error
            )
        },
        title = { Text(if (isFolder) "Удалить папку?" else "Удалить элемент?") },
        text = {
            Column {
                Text(
                    text = "«${node.title}»",
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (isFolder && childrenCount > 0) {
                        "Вместе с ней удалится ещё ${itemsLabel(childrenCount)}. Действие можно отменить сразу после удаления."
                    } else {
                        "Действие можно отменить сразу после удаления."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Удалить", color = scheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}