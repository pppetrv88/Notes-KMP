package com.google.notes.presentation.viewer

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsControllerCompat
import com.google.notes.domain.model.AttachmentKind
import com.google.notes.domain.model.AttachmentKinds
import com.google.notes.domain.model.NodeType
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachmentScreen(
    nodeId: Long,
    nodes: NodesRepository,
    attachments: AttachmentStore,
    onBack: () -> Unit,
    onEdit: ((Long) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var pages by remember { mutableStateOf<List<NoteNode>>(emptyList()) }
    var initialIndex by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var exporting by remember { mutableStateOf(false) }
    var currentZoomed by remember { mutableStateOf(false) }

    val pagerState = rememberPagerState(pageCount = { pages.size })
    val activeNode = pages.getOrNull(pagerState.currentPage)

    DisposableEffect(context) {
        val window = context.findActivity()?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
        val previous = controller?.isAppearanceLightStatusBars

        controller?.isAppearanceLightStatusBars = false

        onDispose {
            controller?.isAppearanceLightStatusBars = previous ?: true
        }
    }

    LaunchedEffect(nodeId) {
        loading = true

        val loaded = withContext(Dispatchers.IO) { nodes.getNode(nodeId) }

        if (loaded == null) {
            pages = emptyList()
            loading = false
            return@LaunchedEffect
        }

        // Включаем и файлы, и заметки в список с перелистыванием
        val siblings = withContext(Dispatchers.IO) {
            nodes.observeChildren(loaded.parentId).first()
        }.filter { it.type == NodeType.FILE || it.type == NodeType.NOTE }

        val list = if (siblings.any { it.id == nodeId }) siblings else listOf(loaded)

        pages = list
        initialIndex = list.indexOfFirst { it.id == nodeId }.coerceAtLeast(0)
        loading = false
    }

    LaunchedEffect(pages, initialIndex) {
        if (pages.isNotEmpty()) {
            pagerState.scrollToPage(initialIndex.coerceIn(0, pages.lastIndex))
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        currentZoomed = false
    }

    fun export(node: NoteNode) {
        val attachmentId = node.attachmentId ?: return

        exporting = true

        scope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= 29) {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, node.title)
                            put(MediaStore.Downloads.MIME_TYPE, node.mimeType ?: "application/octet-stream")
                        }

                        val uri = context.contentResolver.insert(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            values
                        ) ?: error("Не удалось создать файл")

                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            attachments.open(attachmentId).use { input -> input.copyTo(output) }
                        } ?: error("Не удалось открыть поток")

                        "Сохранено в Загрузки"
                    } else {
                        val target = File(context.getExternalFilesDir(null), node.title)

                        target.outputStream().use { output ->
                            attachments.open(attachmentId).use { input -> input.copyTo(output) }
                        }

                        "Сохранено: ${target.absolutePath}"
                    }
                }.getOrElse { "Не удалось экспортировать" }
            }

            exporting = false
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        containerColor = Color.Black,
        contentWindowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                    navigationIconContentColor = Color.White,
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                title = {
                    Column {
                        Text(
                            text = activeNode?.title ?: "Файл",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = activeNode?.let { node ->
                                when (node.type) {
                                    NodeType.NOTE -> "заметка · ${formatSize(node.content.length.toLong())}"
                                    else -> "${node.mimeType ?: "файл"} · ${formatSize(node.sizeBytes)}"
                                }
                            } ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Назад"
                        )
                    }
                },
                actions = {
                    // Кнопка "Редактировать" для заметок
                    if (activeNode?.type == NodeType.NOTE && onEdit != null) {
                        IconButton(onClick = { onEdit(activeNode.id) }) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Редактировать"
                            )
                        }
                    }

                    if (exporting) {
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        }
                    } else {
                        IconButton(
                            onClick = { activeNode?.let { export(it) } },
                            enabled = activeNode?.attachmentId != null
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "Экспорт"
                            )
                        }
                    }
                }
            )
        }
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            when {
                loading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = Color.White
                    )
                }

                pages.isEmpty() -> {
                    Text(
                        text = "Файл не найден",
                        color = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                else -> {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !currentZoomed,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        val pageNode = pages.getOrNull(page) ?: return@HorizontalPager

                        AttachmentPage(
                            node = pageNode,
                            attachments = attachments,
                            cacheDir = context.cacheDir,
                            isActive = page == pagerState.currentPage,
                            onZoomChanged = { zoomed ->
                                if (page == pagerState.currentPage) {
                                    currentZoomed = zoomed
                                }
                            }
                        )
                    }

                    if (pages.size > 1 && pagerState.currentPage > 0) {
                        EdgeArrow(
                            icon = Icons.Default.ArrowBackIosNew,
                            contentDescription = "Предыдущий файл",
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 2.dp),
                            onClick = {
                                currentZoomed = false
                                scope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                }
                            }
                        )
                    }

                    if (pages.size > 1 && pagerState.currentPage < pages.lastIndex) {
                        EdgeArrow(
                            icon = Icons.Default.ArrowForwardIos,
                            contentDescription = "Следующий файл",
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 2.dp),
                            onClick = {
                                currentZoomed = false
                                scope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                }
                            }
                        )
                    }

                    if (pages.size > 1) {
                        Text(
                            text = "${pagerState.currentPage + 1} / ${pages.size}",
                            color = Color.White.copy(alpha = 0.75f),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EdgeArrow(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.28f))
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp),
            tint = Color.White
        )
    }
}

@Composable
private fun AttachmentPage(
    node: NoteNode,
    attachments: AttachmentStore,
    cacheDir: File,
    isActive: Boolean,
    onZoomChanged: (Boolean) -> Unit
) {
    val kind = remember(node.id) { AttachmentKinds.of(node.mimeType, node.title) }

    var preview by remember(node.id) { mutableStateOf<Bitmap?>(null) }
    var text by remember(node.id) { mutableStateOf<TextPreviewData?>(null) }
    var loading by remember(node.id) { mutableStateOf(true) }

    LaunchedEffect(node.id) {
        loading = true
        preview = null
        text = null

        if (kind == AttachmentKind.PDF) {
            loading = false
            return@LaunchedEffect
        }

        // Для заметок контент уже в поле content, не нужно загружать из хранилища
        if (node.type == NodeType.NOTE) {
            text = TextPreviewData(
                content = node.content,
                charsetName = "UTF-8",
                truncated = false
            )
        } else {
            val attachmentId = node.attachmentId

            if (attachmentId != null) {
                when (kind) {
                    AttachmentKind.IMAGE -> preview = decodePreview(attachments, attachmentId)
                    AttachmentKind.TEXT -> text = loadTextPreview(attachments, attachmentId)
                    AttachmentKind.DOCUMENT -> text = loadDocumentPreview(attachments, attachmentId, node.title)
                    else -> Unit
                }
            }
        }

        loading = false

        if (preview == null) {
            onZoomChanged(false)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            kind == AttachmentKind.PDF -> {
                PdfPreview(
                    node = node,
                    attachments = attachments,
                    cacheDir = cacheDir,
                    isActive = isActive,
                    onZoomChanged = onZoomChanged,
                    modifier = Modifier.fillMaxSize()
                )
            }

            loading -> {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White
                )
            }

            preview != null -> {
                ZoomableImage(
                    bitmap = preview!!.asImageBitmap(),
                    isActive = isActive,
                    onZoomChanged = onZoomChanged,
                    contentKey = node.id,
                    modifier = Modifier.fillMaxSize()
                )
            }

            text != null -> {
                TextPreviewView(
                    data = text!!,
                    modifier = Modifier.fillMaxSize()
                )
            }

            else -> {
                UnsupportedPreview(
                    node = node,
                    kind = kind,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
    }
}

@Composable
private fun UnsupportedPreview(
    node: NoteNode,
    kind: AttachmentKind,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = kindIcon(kind),
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = Color.White.copy(alpha = 0.85f)
        )

        Spacer(Modifier.height(16.dp))

        Text(
            text = node.title,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(6.dp))

        Text(
            text = "${node.mimeType ?: "неизвестный тип"} · ${formatSize(node.sizeBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.7f),
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(14.dp))

        Text(
            text = "Предпросмотр этого типа пока не поддерживается. " +
                "Экспортируйте файл, чтобы открыть его в другом приложении.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.5f),
            textAlign = TextAlign.Center
        )
    }
}

private fun kindIcon(kind: AttachmentKind): ImageVector = when (kind) {
    AttachmentKind.IMAGE -> Icons.Default.InsertDriveFile
    AttachmentKind.TEXT -> Icons.Default.Description
    AttachmentKind.VIDEO -> Icons.Default.Videocam
    AttachmentKind.AUDIO -> Icons.Default.MusicNote
    AttachmentKind.PDF -> Icons.Default.PictureAsPdf
    AttachmentKind.DOCUMENT -> Icons.Default.Description
    AttachmentKind.OTHER -> Icons.Default.InsertDriveFile
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ZoomableImage(
    bitmap: ImageBitmap,
    isActive: Boolean,
    onZoomChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    contentKey: Any? = Unit
) {
    var scale by remember(contentKey) { mutableFloatStateOf(1f) }
    var offset by remember(contentKey) { mutableStateOf(Offset.Zero) }
    var containerSize by remember(contentKey) { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(isActive) {
        if (!isActive) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    LaunchedEffect(scale, isActive) {
        onZoomChanged(isActive && scale > 1.01f)
    }

    fun clamped(value: Offset, currentScale: Float): Offset {
        val maxX = (containerSize.width * (currentScale - 1f) / 2f).coerceAtLeast(0f)
        val maxY = (containerSize.height * (currentScale - 1f) / 2f).coerceAtLeast(0f)

        return Offset(
            x = value.x.coerceIn(-maxX, maxX),
            y = value.y.coerceIn(-maxY, maxY)
        )
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                            offset = Offset.Zero
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)

                    do {
                        val event = awaitPointerEvent()

                        if (event.changes.any { it.isConsumed }) break

                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val multiTouch = event.changes.size > 1
                        val hasMovement = panChange != Offset.Zero || zoomChange != 1f
                        val shouldHandle = multiTouch || (scale > 1f && hasMovement)

                        if (shouldHandle) {
                            val newScale = (scale * zoomChange).coerceIn(1f, 6f)

                            scale = newScale
                            offset = if (newScale > 1f) {
                                clamped(offset + panChange, newScale)
                            } else {
                                Offset.Zero
                            }

                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            contentScale = ContentScale.Fit
        )
    }
}

private suspend fun decodePreview(
    attachments: AttachmentStore,
    attachmentId: String
): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }

        attachments.open(attachmentId).use {
            BitmapFactory.decodeStream(it, null, bounds)
        }

        var sample = 1
        while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) {
            sample *= 2
        }

        val options = BitmapFactory.Options().apply { inSampleSize = sample }

        attachments.open(attachmentId).use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }.getOrNull()
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0 Б"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.0f КБ", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f МБ", mb)
    return String.format("%.2f ГБ", mb / 1024.0)
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this

    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }

    return null
}