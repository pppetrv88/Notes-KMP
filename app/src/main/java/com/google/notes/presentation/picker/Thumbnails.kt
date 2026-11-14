package com.google.notes.presentation.picker

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

@Composable
fun rememberThumbnail(key: String?, sizeDp: Int = 128): Bitmap? {
    val resolver = LocalContext.current.contentResolver
    val density = LocalDensity.current
    val px = with(density) { sizeDp.dp.roundToPx() }.coerceAtLeast(64)

    var bitmap by remember(key, px) { mutableStateOf(key?.let { cache.get(it) }) }

    androidx.compose.runtime.LaunchedEffect(key, px) {
        if (key == null) return@LaunchedEffect
        if (cache.get(key) != null) {
            bitmap = cache.get(key)
            return@LaunchedEffect
        }

        val loaded = withContext(Dispatchers.IO) {
            runCatching { decode(resolver, key, px) }.getOrNull()
        }

        if (loaded != null) {
            cache.put(key, loaded)
            bitmap = loaded
        }
    }

    return bitmap
}

private fun decode(resolver: ContentResolver, key: String, px: Int): Bitmap? {
    val uri = if (key.startsWith("content://") || key.startsWith("file://")) {
        Uri.parse(key)
    } else {
        Uri.fromFile(java.io.File(key))
    }

    if (Build.VERSION.SDK_INT >= 29 && uri.scheme == "content") {
        runCatching {
            return resolver.loadThumbnail(uri, Size(px, px), null)
        }
    }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }

    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    while (bounds.outWidth / sample > px * 2 || bounds.outHeight / sample > px * 2) {
        sample *= 2
    }

    val options = BitmapFactory.Options().apply { inSampleSize = sample }

    return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
}