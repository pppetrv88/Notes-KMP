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
import com.google.notes.domain.repository.AttachmentStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val fullImageCache = object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

internal suspend fun decodeAttachment(
    attachments: AttachmentStore,
    attachmentId: String,
    maxPx: Int
): Bitmap? = withContext(Dispatchers.IO) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        attachments.open(attachmentId).use { BitmapFactory.decodeStream(it, null, bounds) }
    }

    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

    var sample = 1
    while (bounds.outWidth / sample > maxPx || bounds.outHeight / sample > maxPx) sample *= 2

    repeat(3) {
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val decoded = runCatching {
            attachments.open(attachmentId).use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull()

        if (decoded != null) return@withContext decoded
        sample *= 2
    }

    null
}

@Composable
fun rememberAttachmentImage(
    attachmentId: String?,
    attachments: AttachmentStore,
    maxPx: Int = 2560
): Bitmap? {
    val cacheKey = attachmentId?.let { "$it@$maxPx" }
    var bitmap by remember(cacheKey) { mutableStateOf(cacheKey?.let { fullImageCache.get(it) }) }

    LaunchedEffect(cacheKey) {
        if (attachmentId == null || cacheKey == null) return@LaunchedEffect
        fullImageCache.get(cacheKey)?.let { bitmap = it; return@LaunchedEffect }

        val loaded = decodeAttachment(attachments, attachmentId, maxPx)
        if (loaded != null) {
            fullImageCache.put(cacheKey, loaded)
            bitmap = loaded
        }
    }

    return bitmap
}