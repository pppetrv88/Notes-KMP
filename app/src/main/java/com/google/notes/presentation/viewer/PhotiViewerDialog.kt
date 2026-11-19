package com.google.notes.presentation.viewer

import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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

@Composable
fun PhotoViewerDialog(
    attachmentId: String,
    title: String,
    attachments: AttachmentStore,
    onDismiss: () -> Unit,
    onReplace: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme

    val bitmap = rememberAttachmentImage(attachmentId, attachments, 2560)

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var container by remember { mutableStateOf(IntSize.Zero) }
    var exporting by remember { mutableStateOf(false) }

    fun clampOffset(candidate: Offset, targetScale: Float): Offset {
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

    fun zoomTo(target: Float, anchor: Offset? = null) {
        val startScale = scale
        val startOffset = offset
        val center = Offset(container.width / 2f, container.height / 2f)
        val pivot = (anchor ?: center) - center

        scope.launch {
            animate(
                initialValue = startScale,
                targetValue = target.coerceIn(MIN_SCALE, MAX_SCALE),
                animationSpec = tween(220)
            ) { value, _ ->
                val factor = value / startScale
                scale = value
                offset = clampOffset(
                    pivot * (1f - factor) + startOffset * factor,
                    value
                )
            }
        }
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
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { container = it }
                    .pointerInput(bitmap) {
                        detectTapGestures(
                            onDoubleTap = { position ->
                                zoomTo(if (scale > 1.05f) MIN_SCALE else 3f, position)
                            }
                        )
                    }
                    .pointerInput(bitmap, container) {
                        detectTransformGestures { centroid, pan, gestureZoom, _ ->
                            val newScale = (scale * gestureZoom).coerceIn(MIN_SCALE, MAX_SCALE)
                            val factor = newScale / scale
                            val center = Offset(container.width / 2f, container.height / 2f)
                            val pivot = centroid - center

                            scale = newScale
                            offset = clampOffset(
                                pivot * (1f - factor) + offset * factor + pan,
                                newScale
                            )
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                when {
                    bitmap != null -> {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = title,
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
                    }

                    else -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.dp,
                                color = scheme.primary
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

            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(96.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xCC0B0D10), Color.Transparent)
                        )
                    )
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
                        text = if (bitmap != null) {
                            "${bitmap.width} × ${bitmap.height} · ${(scale * 100).toInt()}%"
                        } else "загрузка",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.primary
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.12f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .pointerInput(Unit) {
                                detectTapGestures(onTap = { onDismiss() })
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Закрыть",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(150.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xE60B0D10))
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (scale <= 1.05f) {
                    Text(
                        "Двойное касание — приблизить · два пальца — зум и перенос",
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
                        ViewerAction(
                            icon = Icons.Default.Remove,
                            label = "Отдалить",
                            enabled = scale > MIN_SCALE + 0.01f
                        ) { zoomTo(scale / 1.6f) }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = scheme.primary.copy(alpha = 0.22f)
                        ) {
                            Text(
                                text = "${(scale * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }

                        ViewerAction(
                            icon = Icons.Default.Add,
                            label = "Приблизить",
                            enabled = scale < MAX_SCALE - 0.01f
                        ) { zoomTo(scale * 1.6f) }

                        ViewerAction(
                            icon = Icons.Default.CenterFocusStrong,
                            label = "Сбросить",
                            enabled = scale > MIN_SCALE + 0.01f || offset != Offset.Zero
                        ) { zoomTo(MIN_SCALE) }

                        ViewerAction(
                            icon = Icons.Default.Download,
                            label = if (exporting) "Сохранение…" else "Сохранить",
                            enabled = bitmap != null && !exporting
                        ) {
                            exporting = true
                            scope.launch {
                                val result = exportAttachment(context, attachments, attachmentId, title)
                                exporting = false
                                Toast.makeText(
                                    context,
                                    result.getOrElse { "Не удалось сохранить: ${it.message}" },
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }

                        if (onReplace != null) {
                            ViewerAction(Icons.Default.Edit, "Заменить") { onReplace() }
                        }

                        if (onRemove != null) {
                            ViewerAction(
                                icon = Icons.Default.Delete,
                                label = "Убрать",
                                tint = scheme.error
                            ) { onRemove() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (enabled) Color.White.copy(alpha = 0.08f) else Color.Transparent,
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
                tint = if (enabled) tint else tint.copy(alpha = 0.28f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private suspend fun exportAttachment(
    context: android.content.Context,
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