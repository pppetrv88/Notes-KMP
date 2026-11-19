package com.google.notes.domain.model

object GeoPhotos {

    const val MAX = 5

    fun of(node: NoteNode?): List<String> = parse(node?.attachmentId)

    fun parse(raw: String?): List<String> =
        raw?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.take(MAX)
            ?: emptyList()

    fun encode(ids: List<String>): String? =
        ids.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX)
            .joinToString(",")
            .ifEmpty { null }

    fun slotsLeft(ids: List<String>): Int = (MAX - ids.size).coerceAtLeast(0)
}