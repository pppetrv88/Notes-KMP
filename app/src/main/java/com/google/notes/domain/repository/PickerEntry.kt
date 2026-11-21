package com.google.notes.domain.repository

import android.net.Uri
import java.io.InputStream

data class PickerEntry(
    val key: String,
    val name: String,
    val isDirectory: Boolean,
    val mimeType: String? = null,
    val sizeBytes: Long = 0L,
    val modifiedAt: Long = 0L,
    val previewKey: String? = null,
    val childCount: Int = 0,
    val uri: Uri? = null
) {
    val isImage: Boolean
        get() = mimeType?.startsWith("image/") == true

    val isVideo: Boolean
        get() = mimeType?.startsWith("video/") == true
}