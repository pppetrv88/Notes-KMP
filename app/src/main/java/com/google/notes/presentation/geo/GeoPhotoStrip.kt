package com.google.notes.presentation.geo

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.notes.domain.model.GeoPhotos
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.presentation.viewer.rememberAttachmentThumbnail

@Composable
internal fun GeoPhotoStrip(
    photoIds: List<String>,
    attachments: AttachmentStore,
    onOpen: (Int) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    tileSize: Dp = 48.dp,
    onRemove: ((String) -> Unit)? = null
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        photoIds.forEachIndexed { index, id ->
            PhotoTile(
                attachmentId = id,
                attachments = attachments,
                tileSize = tileSize,
                onClick = { onOpen(index) },
                onRemove = onRemove?.let { remove -> { remove(id) } }
            )
        }

        if (photoIds.size < GeoPhotos.MAX) {
            AddPhotoTile(tileSize = tileSize, onClick = onAdd)
        }
    }
}

@Composable
private fun PhotoTile(
    attachmentId: String,
    attachments: AttachmentStore,
    tileSize: Dp,
    onClick: () -> Unit,
    onRemove: (() -> Unit)?
) {
    val scheme = MaterialTheme.colorScheme
    val thumb: Bitmap? = rememberAttachmentThumbnail(attachmentId, attachments, 160)
    val shape = RoundedCornerShape(14.dp)

    Box(modifier = Modifier.size(tileSize)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(scheme.surfaceVariant)
                .border(1.dp, scheme.outlineVariant, shape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb.asImageBitmap(),
                    contentDescription = "Фото геоточки",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            }
        }

        if (onRemove != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(scheme.scrim.copy(alpha = 0.65f))
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Убрать фото",
                    modifier = Modifier.size(11.dp),
                    tint = Color.White
                )
            }
        }
    }
}

@Composable
private fun AddPhotoTile(tileSize: Dp, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme

    Box(
        modifier = Modifier
            .size(tileSize)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.45f))
            .dashedOutline(scheme.outlineVariant, 14.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Default.AddPhotoAlternate,
            contentDescription = "Добавить фото",
            modifier = Modifier.size(20.dp),
            tint = scheme.onSurfaceVariant
        )
    }
}

private fun Modifier.dashedOutline(color: Color, radius: Dp): Modifier = drawBehind {
    val stroke = 1.5.dp.toPx()
    val inset = stroke / 2f

    drawRoundRect(
        color = color,
        topLeft = Offset(inset, inset),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(radius.toPx()),
        style = Stroke(
            width = stroke,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f), 0f)
        )
    )
}