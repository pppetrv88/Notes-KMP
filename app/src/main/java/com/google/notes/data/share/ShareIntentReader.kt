package com.google.notes.data.share

import android.content.Intent

/** Разбор входящего текста из системного «Поделиться» и меню выделения. */
object ShareIntentReader {

    data class SharedText(val title: String, val text: String)

    private const val TITLE_LIMIT = 60

    fun read(intent: Intent?): SharedText? {
        if (intent == null) return null

        val raw = when (intent.action) {
            Intent.ACTION_SEND -> sendText(intent)
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }?.trim().orEmpty()

        if (raw.isEmpty()) return null

        val subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()?.trim()
        val title = subject?.takeIf { it.isNotEmpty() }
            ?: raw.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(TITLE_LIMIT)
            ?: "Заметка"

        return SharedText(title = title, text = raw)
    }

    private fun sendText(intent: Intent): String? {
        intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.let { return it }

        val clip = intent.clipData ?: return null
        if (clip.itemCount == 0) return null

        val item = clip.getItemAt(0)
        item.text?.toString()?.let { return it }
        item.uri?.let { uri ->
            if (uri.scheme == "content" || uri.scheme == "file") return null
            return uri.toString()
        }
        return null
    }
}