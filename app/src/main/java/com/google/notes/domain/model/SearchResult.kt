package com.google.notes.domain.model

data class TextSegment(
    val text: String,
    val highlighted: Boolean
)

data class SearchHit(
    val node: NoteNode,
    val path: List<String>,
    val titleSegments: List<TextSegment>,
    val snippetSegments: List<TextSegment>
)

object SearchEngine {

    private const val SNIPPET_RADIUS = 60

    fun search(nodes: List<NoteNode>, query: String): List<SearchHit> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()

        val byId = nodes.associateBy { it.id }

        return nodes
            .mapNotNull { node -> buildHit(node, byId, needle) }
            .sortedWith(
                compareByDescending<SearchHit> { hit ->
                    hit.titleSegments.any { it.highlighted }
                }
                    .thenBy { it.node.type != NodeType.FOLDER }
                    .thenBy { it.node.title.lowercase() }
            )
    }

    fun highlight(text: String, query: String): List<TextSegment> {
        if (query.isEmpty() || text.isEmpty()) {
            return if (text.isEmpty()) emptyList() else listOf(TextSegment(text, false))
        }

        val segments = mutableListOf<TextSegment>()
        var index = 0

        while (true) {
            val found = text.indexOf(query, startIndex = index, ignoreCase = true)

            if (found < 0) {
                if (index < text.length) {
                    segments.add(TextSegment(text.substring(index), false))
                }
                break
            }

            if (found > index) {
                segments.add(TextSegment(text.substring(index, found), false))
            }

            segments.add(TextSegment(text.substring(found, found + query.length), true))
            index = found + query.length
        }

        return segments
    }

    private fun buildHit(
        node: NoteNode,
        byId: Map<Long, NoteNode>,
        needle: String
    ): SearchHit? {
        val titleSegments = highlight(node.title, needle)
        val titleMatched = titleSegments.any { it.highlighted }
        val contentMatched = node.type == NodeType.NOTE &&
            node.content.contains(needle, ignoreCase = true)

        if (!titleMatched && !contentMatched) return null

        return SearchHit(
            node = node,
            path = pathOf(byId, node.parentId),
            titleSegments = titleSegments,
            snippetSegments = if (contentMatched) snippet(node.content, needle) else emptyList()
        )
    }

    private fun pathOf(byId: Map<Long, NoteNode>, parentId: Long): List<String> {
        val titles = mutableListOf<String>()
        val visited = mutableSetOf<Long>()
        var current = byId[parentId]

        while (current != null && visited.add(current.id)) {
            titles.add(current.title)
            current = byId[current.parentId]
        }

        return titles.asReversed()
    }

    private fun snippet(content: String, needle: String): List<TextSegment> {
        val flat = content.replace('\n', ' ')
        val index = flat.indexOf(needle, ignoreCase = true)
        if (index < 0) return emptyList()

        val start = (index - SNIPPET_RADIUS).coerceAtLeast(0)
        val end = (index + needle.length + SNIPPET_RADIUS).coerceAtMost(flat.length)

        return buildList {
            if (start > 0) add(TextSegment("…", false))
            addAll(highlight(flat.substring(start, end), needle))
            if (end < flat.length) add(TextSegment("…", false))
        }
    }
}