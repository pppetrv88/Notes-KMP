package com.google.notes.domain.model

object NoteTitlePolicy {

    const val FALLBACK_TITLE = "Новая заметка"
    const val MAX_TITLE_LENGTH = 40

    private val whitespace = Regex("\\s+")

    fun fromContent(content: String): String {
        val firstLine = content.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?: return FALLBACK_TITLE

        val normalized = firstLine.replace(whitespace, " ")

        return if (normalized.length <= MAX_TITLE_LENGTH) {
            normalized
        } else {
            normalized.take(MAX_TITLE_LENGTH).trimEnd() + "…"
        }
    }
}