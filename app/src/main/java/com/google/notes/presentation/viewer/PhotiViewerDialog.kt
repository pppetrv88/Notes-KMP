package com.google.notes.presentation.viewer

import android.content.Context
import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.notes.domain.repository.AttachmentStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MIN_SCALE = 1f
private const val MAX_SCALE = 8f

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoViewerDialog(
    photoIds: List<String>,
    title: String,
    attachments: AttachmentStore,
    onDismiss: () -> Unit,
    startIndex: Int = 0,
    onRemove: ((String) -> Unit)? = null,
    onAdd: (() -> Unit)? = null
) {
    if (photoIds.isEmpty()) {
        onDismiss()
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme

    val pagerState = rememberPagerState(
        initialPage = startIndex.coerceIn(0, photoIds.lastIndex),
        pageCount = { photoIds.size }
    )

    var zoomed by remember { mutableStateOf(false) }
    var resetSignal by remember { mutableIntStateOf(0) }
    var exporting by remember { mutableStateOf(false) }

    val currentId = photoIds[pagerState.currentPage.coerceIn(0, photoIds.lastIndex)]

    fun goTo(page: Int) {
        val target = page.coerceIn(0, photoIds.lastIndex)
        if (target == pagerState.currentPage) return
        zoomed = false
        resetSignal++
        scope.launch { pagerState.animateScrollToPage(target) }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF20B0D10))
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !zoomed,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                ZoomablePhotoPage(
                    attachmentId = photoIds[page],
                    attachments = attachments,
                    resetSignal = resetSignal,
                    onZoomChanged = { isZoomed ->
                        if (page == pagerState.currentPage) zoomed = isZoomed
                    }
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(96.dp)
                    .background(Brush.verticalGradient(listOf(Color(0xCC0B0D10), Color.Transparent)))
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${pagerState.currentPage + 1} / ${photoIds.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.primary
                    )
                }

                if (photoIds.size > 1) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(end = 10.dp)
                    ) {
                        photoIds.indices.forEach { index ->
                            Box(
                                modifier = Modifier
                                    .size(if (index == pagerState.currentPage) 8.dp else 6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (index == pagerState.currentPage) scheme.primary
                                        else Color.White.copy(alpha = 0.35f)
                                    )
                            )
                        }
                    }
                }

                CircleAction(Icons.Default.Close, "Закрыть") { onDismiss() }
            }

            if (photoIds.size > 1) {
                NavArrow(
                    icon = Icons.Default.ChevronLeft,
                    label = "Предыдущее фото",
                    enabled = pagerState.currentPage > 0,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 10.dp)
                ) { goTo(pagerState.currentPage - 1) }

                NavArrow(
                    icon = Icons.Default.ChevronRight,
                    label = "Следующее фото",
                    enabled = pagerState.currentPage < photoIds.lastIndex,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 10.dp)
                ) { goTo(pagerState.currentPage + 1) }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(140.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE60B0D10))))
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color.White.copy(alpha = 0.10f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CircleAction(Icons.Default.CenterFocusStrong, "Сбросить зум") {
                            resetSignal++
                            zoomed = false
                        }

                        CircleAction(
                            icon = Icons.Default.Download,
                            label = if (exporting) "Сохранение" else "Сохранить",
                            enabled = !exporting
                        ) {
                            exporting = true
                            scope.launch {
                                val result = exportAttachment(context, attachments, currentId, title)
                                exporting = false
                                Toast.makeText(
                                    context,
                                    result.getOrElse { "Не удалось сохранить: ${it.message}" },
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }

                        if (onAdd != null) {
                            CircleAction(Icons.Default.AddPhotoAlternate, "Добавить фото") { onAdd() }
                        }

                        if (onRemove != null) {
                            CircleAction(
                                icon = Icons.Default.Delete,
                                label = "Убрать фото",
                                tint = scheme.error
                            ) {
                                zoomed = false
                                onRemove(currentId)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NavArrow(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.size(44.dp),
        shape = CircleShape,
        color = Color.White.copy(alpha = if (enabled) 0.14f else 0.05f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .pointerInput(enabled) {
                    if (enabled) detectTapGestures(onTap = { onClick() })
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(26.dp),
                tint = if (enabled) Color.White else Color.White.copy(alpha = 0.3f)
            )
        }
    }
}

@Composable
private fun ZoomablePhotoPage(
    attachmentId: String,
    attachments: AttachmentStore,
    resetSignal: Int,
    onZoomChanged: (Boolean) -> Unit
) {
    val bitmap = rememberAttachmentImage(attachmentId, attachments, 2560)

    var scale by remember(attachmentId) { mutableFloatStateOf(1f) }
    var offset by remember(attachmentId) { mutableStateOf(Offset.Zero) }
    var container by remember(attachmentId) { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()

    fun clamp(candidate: Offset, targetScale: Float): Offset {
        val bmp = bitmap ?: return Offset.Zero
        if (container.width == 0 || container.height == 0) return Offset.Zero

        val fit = min(
            container.width.toFloat() / bmp.width,
            container.height.toFloat() / bmp.height
        )
        val shownW = bmp.width * fit * targetScale
        val shownH = bmp.height * fit * targetScale

        val maxX = ((shownW - container.width) / 2f).coerceAtLeast(0f)
        val maxY = ((shownH - container.height) / 2f).coerceAtLeast(0f)

        return Offset(candidate.x.coerceIn(-maxX, maxX), candidate.y.coerceIn(-maxY, maxY))
    }

    LaunchedEffect(resetSignal) {
        if (resetSignal > 0) {
            scale = 1f
            offset = Offset.Zero
            onZoomChanged(false)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { container = it }
            .pointerInput(bitmap) {
                detectTapGestures(onDoubleTap = { position ->
                    val startScale = scale
                    val startOffset = offset
                    val target = if (startScale > 1.05f) MIN_SCALE else 3f
                    val center = Offset(container.width / 2f, container.height / 2f)
                    val pivot = position - center

                    scope.launch {
                        animate(startScale, target, animationSpec = tween(220)) { value, _ ->
                            val factor = value / startScale
                            scale = value
                            offset = clamp(pivot * (1f - factor) + startOffset * factor, value)
                            onZoomChanged(value > 1.01f)
                        }
                    }
                })
            }
            .pointerInput(bitmap, container) {
                detectTransformGestures { centroid, pan, gestureZoom, _ ->
                    val newScale = (scale * gestureZoom).coerceIn(MIN_SCALE, MAX_SCALE)
                    val factor = newScale / scale
                    val center = Offset(container.width / 2f, container.height / 2f)
                    val pivot = centroid - center

                    scale = newScale
                    offset = clamp(pivot * (1f - factor) + offset * factor + pan, newScale)
                    onZoomChanged(newScale > 1.01f)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Фото геоточки",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        } else {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun CircleAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (enabled) Color.White.copy(alpha = 0.10f) else Color.Transparent,
        modifier = Modifier.size(42.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .pointerInput(enabled) {
                    if (enabled) detectTapGestures(onTap = { onClick() })
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) tint else tint.copy(alpha = 0.3f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private suspend fun exportAttachment(
    context: Context,
    attachments: AttachmentStore,
    attachmentId: String,
    baseName: String
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists()) dir.mkdirs()

        val safeName = baseName.replace(Regex("[^A-Za-zА-Яа-я0-9._-]"), "_").take(40).ifBlank { "photo" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val target = File(dir, "Notes_${safeName}_$stamp.jpg")

        attachments.open(attachmentId).use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }

        "Сохранено: ${target.name}"
    }
}