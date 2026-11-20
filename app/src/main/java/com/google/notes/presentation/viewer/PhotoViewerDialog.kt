package com.google.notes.presentation.viewer

import android.content.Context
import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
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

private class PhotoTransform {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    var container by mutableStateOf(IntSize.Zero)
    var image by mutableStateOf(IntSize.Zero)

    fun clamp(candidate: Offset, targetScale: Float): Offset {
        if (container.width == 0 || container.height == 0) return Offset.Zero
        if (image.width == 0 || image.height == 0) return Offset.Zero

        val fit = min(
            container.width.toFloat() / image.width,
            container.height.toFloat() / image.height
        )
        val shownW = image.width * fit * targetScale
        val shownH = image.height * fit * targetScale

        val maxX = ((shownW - container.width) / 2f).coerceAtLeast(0f)
        val maxY = ((shownH - container.height) / 2f).coerceAtLeast(0f)

        return Offset(candidate.x.coerceIn(-maxX, maxX), candidate.y.coerceIn(-maxY, maxY))
    }
}

@Composable
fun PhotoViewerDialog(
    photos: List<String>,
    startIndex: Int,
    title: String,
    attachments: AttachmentStore,
    onDismiss: () -> Unit,
    onAdd: (() -> Unit)? = null,
    onRemove: ((String) -> Unit)? = null
) {
    if (photos.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme

    val pagerState = rememberPagerState(
        initialPage = startIndex.coerceIn(0, photos.lastIndex)
    ) { photos.size }

    val transforms = remember(photos) { List(photos.size) { PhotoTransform() } }
    val zoomedPages = remember(photos) { mutableStateMapOf<Int, Boolean>() }
    val currentZoomed = zoomedPages[pagerState.currentPage] == true

    var exporting by remember { mutableStateOf(false) }

    val current = transforms[pagerState.currentPage.coerceIn(0, transforms.lastIndex)]
    val currentId = photos[pagerState.currentPage.coerceIn(0, photos.lastIndex)]

    fun zoomTo(target: Float, anchor: Offset? = null) {
        val transform = current
        val startScale = transform.scale
        val startOffset = transform.offset
        val center = Offset(transform.container.width / 2f, transform.container.height / 2f)
        val pivot = (anchor ?: center) - center

        scope.launch {
            animate(
                initialValue = startScale,
                targetValue = target.coerceIn(MIN_SCALE, MAX_SCALE),
                animationSpec = tween(220)
            ) { value, _ ->
                val factor = value / startScale
                transform.scale = value
                transform.offset = transform.clamp(
                    pivot * (1f - factor) + startOffset * factor,
                    value
                )
            }
        }
    }

    fun goTo(page: Int) {
        val target = page.coerceIn(0, photos.lastIndex)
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
                .background(Color(0xF50B0D10))
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !currentZoomed,
                pageSpacing = 16.dp,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                ZoomablePhotoPage(
                    attachmentId = photos[page],
                    attachments = attachments,
                    transform = transforms[page],
                    onZoomRequest = { target, anchor -> zoomTo(target, anchor) },
                    onZoomedChange = { zoomed -> zoomedPages[page] = zoomed }
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(110.dp)
                    .background(Brush.verticalGradient(listOf(Color(0xE60B0D10), Color.Transparent)))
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
                        text = "${pagerState.currentPage + 1} / ${photos.size} · ${(current.scale * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.primary
                    )
                }

                RoundAction(
                    icon = Icons.Default.Close,
                    label = "Закрыть",
                    onClick = onDismiss
                )
            }

            if (photos.size > 1) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 8.dp)
                ) {
                    RoundAction(
                        icon = Icons.Default.ChevronLeft,
                        label = "Предыдущее фото",
                        enabled = pagerState.currentPage > 0,
                        size = 46,
                        onClick = { goTo(pagerState.currentPage - 1) }
                    )
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp)
                ) {
                    RoundAction(
                        icon = Icons.Default.ChevronRight,
                        label = "Следующее фото",
                        enabled = pagerState.currentPage < photos.lastIndex,
                        size = 46,
                        onClick = { goTo(pagerState.currentPage + 1) }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(210.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF00B0D10))))
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (photos.size > 1) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        itemsIndexed(photos) { index, id ->
                            val thumb = rememberAttachmentThumbnail(id, attachments, 128)
                            val selected = index == pagerState.currentPage

                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(
                                        width = if (selected) 2.dp else 0.dp,
                                        color = if (selected) scheme.primary else Color.Transparent,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { goTo(index) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb.asImageBitmap(),
                                        contentDescription = "Фото ${index + 1}",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White.copy(alpha = 0.5f)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                }

                if (!currentZoomed) {
                    Text(
                        text = if (photos.size > 1) {
                            "Свайп — следующее фото · двойное касание — зум"
                        } else {
                            "Двойное касание — приблизить · два пальца — зум и перенос"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f)
                    )
                    Spacer(Modifier.height(10.dp))
                }

                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color.White.copy(alpha = 0.10f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        RoundAction(
                            icon = Icons.Default.Remove,
                            label = "Отдалить",
                            enabled = current.scale > MIN_SCALE + 0.01f,
                            onClick = { zoomTo(current.scale / 1.6f) }
                        )

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = scheme.primary.copy(alpha = 0.22f)
                        ) {
                            Text(
                                text = "${(current.scale * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }

                        RoundAction(
                            icon = Icons.Default.Add,
                            label = "Приблизить",
                            enabled = current.scale < MAX_SCALE - 0.01f,
                            onClick = { zoomTo(current.scale * 1.6f) }
                        )

                        RoundAction(
                            icon = Icons.Default.CenterFocusStrong,
                            label = "Сбросить",
                            enabled = current.scale > MIN_SCALE + 0.01f || current.offset != Offset.Zero,
                            onClick = { zoomTo(MIN_SCALE) }
                        )

                        RoundAction(
                            icon = Icons.Default.Download,
                            label = if (exporting) "Сохранение…" else "Сохранить",
                            enabled = !exporting,
                            onClick = {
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
                        )

                        if (onAdd != null) {
                            RoundAction(
                                icon = Icons.Default.AddPhotoAlternate,
                                label = "Добавить фото",
                                onClick = onAdd
                            )
                        }

                        if (onRemove != null) {
                            RoundAction(
                                icon = Icons.Default.Delete,
                                label = "Убрать фото",
                                tint = scheme.error,
                                onClick = { onRemove(currentId) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomablePhotoPage(
    attachmentId: String,
    attachments: AttachmentStore,
    transform: PhotoTransform,
    onZoomRequest: (Float, Offset?) -> Unit,
    onZoomedChange: (Boolean) -> Unit
) {
    val bitmap = rememberAttachmentImage(attachmentId, attachments, 2560)

    LaunchedEffect(bitmap) {
        transform.image = if (bitmap != null) IntSize(bitmap.width, bitmap.height) else IntSize.Zero
    }

    LaunchedEffect(transform.scale) {
        onZoomedChange(transform.scale > 1.05f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { transform.container = it }
            .pointerInput(attachmentId) {
                detectTapGestures(
                    onDoubleTap = { position ->
                        onZoomRequest(if (transform.scale > 1.05f) MIN_SCALE else 3f, position)
                    }
                )
            }
            .pointerInput(attachmentId) {
                detectTransformGestures { centroid, pan, gestureZoom, _ ->
                    val newScale = (transform.scale * gestureZoom).coerceIn(MIN_SCALE, MAX_SCALE)
                    val factor = newScale / transform.scale
                    val center = Offset(
                        transform.container.width / 2f,
                        transform.container.height / 2f
                    )
                    val pivot = centroid - center

                    transform.scale = newScale
                    transform.offset = transform.clamp(
                        pivot * (1f - factor) + transform.offset * factor + pan,
                        newScale
                    )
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
                        scaleX = transform.scale
                        scaleY = transform.scale
                        translationX = transform.offset.x
                        translationY = transform.offset.y
                    }
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Расшифровка фото…",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f)
                )
            }
        }
    }
}

@Composable
private fun RoundAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    size: Int = 42,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (enabled) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.04f),
        modifier = Modifier.size(size.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) tint else tint.copy(alpha = 0.28f),
                modifier = Modifier.size((size * 0.48f).dp)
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