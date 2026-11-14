package com.google.notes.domain.model

object NodeHierarchy {

    fun subtreeIds(nodes: Collection<NoteNode>, rootId: Long): Set<Long> {
        val childrenByParent = nodes.groupBy { it.parentId }
        val result = mutableSetOf(rootId)
        val stack = ArrayDeque<Long>()
        stack.addLast(rootId)

        while (stack.isNotEmpty()) {
            val current = stack.removeLast()

            childrenByParent[current]?.forEach { child ->
                if (result.add(child.id)) {
                    stack.addLast(child.id)
                }
            }
        }

        return result
    }

    fun pathTitles(nodes: Collection<NoteNode>, nodeId: Long): List<String> {
        val byId = nodes.associateBy { it.id }
        val titles = mutableListOf<String>()
        val visited = mutableSetOf<Long>()

        var current = byId[nodeId]

        while (current != null && visited.add(current.id)) {
            titles.add(current.title)
            current = byId[current.parentId]
        }

        return titles.asReversed()
    }
}