package com.google.notes.presentation.viewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.google.notes.domain.repository.AttachmentStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val thumbCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

@Composable
fun rememberAttachmentThumbnail(
    attachmentId: String?,
    attachments: AttachmentStore,
    sizeDp: Int = 128
): Bitmap? {
    val density = LocalDensity.current
    val px = with(density) { sizeDp.dp.roundToPx() }.coerceAtLeast(64)
    val cacheKey = attachmentId?.let { "$it@$px" }

    var bitmap by remember(cacheKey) { mutableStateOf(cacheKey?.let { thumbCache.get(it) }) }

    LaunchedEffect(cacheKey) {
        if (attachmentId == null || cacheKey == null) return@LaunchedEffect
        thumbCache.get(cacheKey)?.let { bitmap = it; return@LaunchedEffect }

        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                attachments.open(attachmentId).use { BitmapFactory.decodeStream(it, null, bounds) }

                var sample = 1
                while (bounds.outWidth / sample > px * 2 || bounds.outHeight / sample > px * 2) sample *= 2

                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                attachments.open(attachmentId).use { BitmapFactory.decodeStream(it, null, opts) }
            }.getOrNull()
        }

        if (loaded != null) {
            thumbCache.put(cacheKey, loaded)
            bitmap = loaded
        }
    }

    return bitmap
}