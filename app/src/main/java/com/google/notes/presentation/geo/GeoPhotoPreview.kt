package com.google.notes.presentation.geo

import android.content.Context
import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.presentation.viewer.rememberAttachmentImage
import com.google.notes.presentation.viewer.rememberAttachmentThumbnail
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PREVIEW_MIN_SCALE = 1f
private const val PREVIEW_MAX_SCALE = 8f

private class PreviewTransform {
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

/** Удобная перегрузка для одного фото. */
@Composable
fun GeoPhotoPreview(
    attachmentId: String,
    title: String,
    attachments: AttachmentStore,
    onDismiss: () -> Unit,
    onAdd: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null
) {
    GeoPhotoPreview(
        photos = listOf(attachmentId),
        startIndex = 0,
        title = title,
        attachments = attachments,
        onDismiss = onDismiss,
        onAdd = onAdd,
        onRemove = if (onRemove != null) { { onRemove() } } else null
    )
}

@Composable
fun GeoPhotoPreview(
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

    val transforms = remember(photos) { List(photos.size) { PreviewTransform() } }
    val zoomedPages = remember(photos) { mutableStateMapOf<Int, Boolean>() }
    val currentZoomed = zoomedPages[pagerState.currentPage] == true

    var exporting by remember { mutableStateOf(false) }

    val safePage = pagerState.currentPage.coerceIn(0, photos.lastIndex)
    val current = transforms[safePage]
    val currentId = photos[safePage]

    fun zoomTo(targetScale: Float, anchor: Offset? = null) {
        val transform = current
        val startScale = transform.scale
        val startOffset = transform.offset
        val center = Offset(transform.container.width / 2f, transform.container.height / 2f)
        val pivot = (anchor ?: center) - center

        scope.launch {
            animate(
                initialValue = startScale,
                targetValue = targetScale.coerceIn(PREVIEW_MIN_SCALE, PREVIEW_MAX_SCALE),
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
                PreviewPage(
                    attachmentId = photos[page],
                    attachments = attachments,
                    transform = transforms[page],
                    onZoomRequest = { targetScale, anchor -> zoomTo(targetScale, anchor) },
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
                        text = "${safePage + 1} / ${photos.size} · ${(current.scale * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.primary
                    )
                }

                PreviewAction(
                    icon = Icons.Default.Close,
                    label = "Закрыть",
                    onClick = onDismiss
                )
            }

            if (photos.size > 1 && !currentZoomed) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 8.dp)
                ) {
                    PreviewAction(
                        icon = Icons.Default.ChevronLeft,
                        label = "Предыдущее фото",
                        enabled = safePage > 0,
                        size = 46,
                        onClick = { goTo(safePage - 1) }
                    )
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp)
                ) {
                    PreviewAction(
                        icon = Icons.Default.ChevronRight,
                        label = "Следующее фото",
                        enabled = safePage < photos.lastIndex,
                        size = 46,
                        onClick = { goTo(safePage + 1) }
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
                            val selected = index == safePage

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
                        PreviewAction(
                            icon = Icons.Default.Remove,
                            label = "Отдалить",
                            enabled = current.scale > PREVIEW_MIN_SCALE + 0.01f,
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

                        PreviewAction(
                            icon = Icons.Default.Add,
                            label = "Приблизить",
                            enabled = current.scale < PREVIEW_MAX_SCALE - 0.01f,
                            onClick = { zoomTo(current.scale * 1.6f) }
                        )

                        PreviewAction(
                            icon = Icons.Default.CenterFocusStrong,
                            label = "Сбросить",
                            enabled = current.scale > PREVIEW_MIN_SCALE + 0.01f || current.offset != Offset.Zero,
                            onClick = { zoomTo(PREVIEW_MIN_SCALE) }
                        )

                        PreviewAction(
                            icon = Icons.Default.Download,
                            label = if (exporting) "Сохранение…" else "Сохранить",
                            enabled = !exporting,
                            onClick = {
                                exporting = true
                                scope.launch {
                                    val result = exportPreviewPhoto(context, attachments, currentId, title)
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
                            PreviewAction(
                                icon = Icons.Default.AddPhotoAlternate,
                                label = "Добавить фото",
                                onClick = onAdd
                            )
                        }

                        if (onRemove != null) {
                            PreviewAction(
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
private fun PreviewPage(
    attachmentId: String,
    attachments: AttachmentStore,
    transform: PreviewTransform,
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
                        onZoomRequest(
                            if (transform.scale > 1.05f) PREVIEW_MIN_SCALE else 3f,
                            position
                        )
                    }
                )
            }
            .pointerInput(attachmentId) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed == 0) break

                        val zoomed = transform.scale > 1.01f

                        // Один палец при 100% — жест отдаём пейджеру (свайп между фото).
                        // Два пальца или увеличенное фото — обрабатываем сами.
                        if (pressed >= 2 || zoomed) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)

                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                val newScale = (transform.scale * zoomChange)
                                    .coerceIn(PREVIEW_MIN_SCALE, PREVIEW_MAX_SCALE)
                                val factor = newScale / transform.scale
                                val center = Offset(
                                    transform.container.width / 2f,
                                    transform.container.height / 2f
                                )
                                val pivot = centroid - center

                                transform.scale = newScale
                                transform.offset = transform.clamp(
                                    pivot * (1f - factor) + transform.offset * factor + panChange,
                                    newScale
                                )

                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            }
                        }
                    }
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
private fun PreviewAction(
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

private suspend fun exportPreviewPhoto(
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