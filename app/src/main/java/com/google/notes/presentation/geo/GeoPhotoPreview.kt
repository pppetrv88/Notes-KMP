package com.google.notes.presentation.geo

import android.content.Context
import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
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
import kotlinx.coroutines.delay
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

    val stripState = rememberLazyListState()
    var exporting by remember { mutableStateOf(false) }
    var hintVisible by remember { mutableStateOf(true) }
    var deleteArmed by remember { mutableStateOf(false) }

    val safePage = pagerState.currentPage.coerceIn(0, photos.lastIndex)
    val current = transforms[safePage]
    val currentId = photos[safePage]
    val hasStrip = photos.size > 1

    LaunchedEffect(Unit) {
        delay(2600)
        hintVisible = false
    }

    LaunchedEffect(safePage) {
        deleteArmed = false
        if (hasStrip) {
            runCatching { stripState.animateScrollToItem((safePage - 2).coerceAtLeast(0)) }
        }
    }

    LaunchedEffect(deleteArmed) {
        if (deleteArmed) {
            delay(4000)
            deleteArmed = false
        }
    }

    LaunchedEffect(currentZoomed) {
        if (currentZoomed) deleteArmed = false
    }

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
                animationSpec = tween(200)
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
                .background(Color(0xF70A0C0F))
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !currentZoomed,
                pageSpacing = 12.dp,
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
                    .height(88.dp)
                    .background(Brush.verticalGradient(listOf(Color(0xD90A0C0F), Color.Transparent)))
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 6.dp),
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
                        text = if (hasStrip) {
                            "${safePage + 1} / ${photos.size} · ${(current.scale * 100).toInt()}%"
                        } else {
                            "${(current.scale * 100).toInt()}%"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.primary
                    )
                }

                AnimatedVisibility(
                    visible = currentZoomed,
                    enter = fadeIn(tween(140)),
                    exit = fadeOut(tween(140))
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = scheme.primary.copy(alpha = 0.24f),
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { zoomTo(PREVIEW_MIN_SCALE) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.CenterFocusStrong,
                                contentDescription = "Сбросить масштаб",
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Сброс",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = !currentZoomed,
                    enter = fadeIn(tween(140)),
                    exit = fadeOut(tween(140))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PreviewAction(
                            icon = Icons.Default.Download,
                            label = if (exporting) "Сохранение…" else "Сохранить в Downloads",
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

                        Box(
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .width(1.dp)
                                .height(22.dp)
                                .background(Color.White.copy(alpha = 0.16f))
                        )
                    }
                }

                PreviewAction(
                    icon = Icons.Default.Close,
                    label = "Закрыть",
                    size = 40,
                    surfaceAlpha = 0.16f,
                    onClick = onDismiss
                )
            }

            AnimatedVisibility(
                visible = hasStrip && !currentZoomed,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(120)),
                modifier = Modifier.align(Alignment.CenterStart)
            ) {
                Box(modifier = Modifier.padding(start = 6.dp)) {
                    PreviewAction(
                        icon = Icons.Default.ChevronLeft,
                        label = "Предыдущее фото",
                        enabled = safePage > 0,
                        size = 36,
                        onClick = { goTo(safePage - 1) }
                    )
                }
            }

            AnimatedVisibility(
                visible = hasStrip && !currentZoomed,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(120)),
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                Box(modifier = Modifier.padding(end = 6.dp)) {
                    PreviewAction(
                        icon = Icons.Default.ChevronRight,
                        label = "Следующее фото",
                        enabled = safePage < photos.lastIndex,
                        size = 36,
                        onClick = { goTo(safePage + 1) }
                    )
                }
            }

            AnimatedVisibility(
                visible = !currentZoomed,
                enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it },
                exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it },
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0xE60A0C0F)))
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(top = 22.dp, bottom = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (onRemove != null) {
                                DeleteControl(
                                    armed = deleteArmed,
                                    onArm = { deleteArmed = true },
                                    onCancel = { deleteArmed = false },
                                    onConfirm = {
                                        deleteArmed = false
                                        onRemove(currentId)
                                    }
                                )
                            }

                            Spacer(Modifier.weight(1f))

                            if (hintVisible) {
                                Text(
                                    text = if (hasStrip) "свайп — листать · двойное касание — зум"
                                    else "двойное касание — зум",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.45f),
                                    modifier = Modifier.padding(start = 12.dp)
                                )
                            }
                        }

                        if (hasStrip) {
                            Spacer(Modifier.height(14.dp))

                            LazyRow(
                                state = stripState,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                itemsIndexed(photos) { index, id ->
                                    val thumb = rememberAttachmentThumbnail(id, attachments, 112)
                                    val selected = index == safePage

                                    Box(
                                        modifier = Modifier
                                            .size(if (selected) 42.dp else 36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color.White.copy(alpha = 0.07f))
                                            .border(
                                                width = if (selected) 2.dp else 0.dp,
                                                color = if (selected) scheme.primary else Color.Transparent,
                                                shape = RoundedCornerShape(10.dp)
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
                                                modifier = Modifier.size(12.dp),
                                                strokeWidth = 1.5.dp,
                                                color = Color.White.copy(alpha = 0.45f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeleteControl(
    armed: Boolean,
    onArm: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (armed) scheme.errorContainer.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.07f),
        modifier = Modifier.animateContentSize(animationSpec = tween(180))
    ) {
        if (!armed) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onArm)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Убрать фото",
                    tint = scheme.error.copy(alpha = 0.85f),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Убрать фото",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.72f)
                )
            }
        } else {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Убрать фото?",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onErrorContainer
                )

                Spacer(Modifier.width(14.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.error,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onConfirm)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            tint = scheme.onError,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Да",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onError
                        )
                    }
                }

                Spacer(Modifier.width(10.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White.copy(alpha = 0.14f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onCancel)
                ) {
                    Text(
                        "Отмена",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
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
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Расшифровка фото…",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.65f)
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
    size: Int = 36,
    surfaceAlpha: Float = 0.10f,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (enabled) Color.White.copy(alpha = surfaceAlpha) else Color.White.copy(alpha = 0.03f),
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
                tint = if (enabled) tint.copy(alpha = 0.92f) else tint.copy(alpha = 0.25f),
                modifier = Modifier.size((size * 0.5f).dp)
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