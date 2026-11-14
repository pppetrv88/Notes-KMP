package com.google.notes.presentation.browser

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.google.notes.domain.model.NodeType
import com.google.notes.domain.model.NoteNode
import kotlin.math.abs

@Stable
class NodeDragDropState internal constructor(
    private val listState: LazyListState,
    private val haptic: HapticFeedback,
    private val edgePx: Float,
    private val maxStepPx: Float,
    private val onCommitOrder: (List<Long>) -> Unit,
    private val onMoveIntoFolder: (Long, Long) -> Unit,
    private val canDropInto: (Long, Long) -> Boolean
) {

    var draggingNodeId by mutableStateOf<Long?>(null)
        private set

    var previewNodes by mutableStateOf<List<NoteNode>>(emptyList())
        private set

    var pointerY by mutableFloatStateOf(0f)
        private set

    var grabOffsetY by mutableFloatStateOf(0f)
        private set

    var dragDeltaX by mutableFloatStateOf(0f)
        private set

    var hoverFolderId by mutableStateOf<Long?>(null)
        private set

    var armedFolderId by mutableStateOf<Long?>(null)
        private set

    var pendingOrder by mutableStateOf<List<Long>?>(null)
        private set

    private var originalOrder: List<Long> = emptyList()
    private var startPointerY = 0f
    private var totalDeltaY = 0f

    val isDragging: Boolean
        get() = draggingNodeId != null

    val draggingNode: NoteNode?
        get() = previewNodes.firstOrNull { it.id == draggingNodeId }

    fun start(node: NoteNode, currentNodes: List<NoteNode>, grabOffsetY: Float) {
        if (isDragging) return

        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == node.id } ?: return

        pendingOrder = null
        this.grabOffsetY = grabOffsetY
        startPointerY = info.offset.toFloat() + grabOffsetY
        pointerY = startPointerY
        totalDeltaY = 0f
        dragDeltaX = 0f
        originalOrder = currentNodes.map { it.id }
        previewNodes = currentNodes
        draggingNodeId = node.id
        hoverFolderId = null
        armedFolderId = null

        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun onDrag(delta: Offset) {
        if (!isDragging) return

        totalDeltaY += delta.y
        dragDeltaX += delta.x
        pointerY = startPointerY + totalDeltaY

        updateTarget()
    }

    fun finish() {
        val dragged = draggingNodeId ?: return
        val armed = armedFolderId
        val order = previewNodes.map { it.id }
        val changed = order != originalOrder

        reset()

        when {
            armed != null -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onMoveIntoFolder(dragged, armed)
            }

            changed -> {
                pendingOrder = order
                onCommitOrder(order)
            }
        }
    }

    fun cancel() {
        reset()
    }

    fun arm(folderId: Long) {
        if (isDragging && hoverFolderId == folderId) {
            armedFolderId = folderId
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    fun disarm() {
        armedFolderId = null
    }

    fun nodesFor(actual: List<NoteNode>): List<NoteNode> {
        if (isDragging) return previewNodes

        val pending = pendingOrder ?: return actual
        val byId = actual.associateBy { it.id }
        val ordered = pending.mapNotNull { byId[it] }

        return if (ordered.size == actual.size) ordered else actual
    }

    fun syncPending(actual: List<NoteNode>) {
        val pending = pendingOrder ?: return

        if (actual.size != pending.size || actual.map { it.id } == pending) {
            pendingOrder = null
        }
    }

    suspend fun autoScroll(): Boolean {
        if (!isDragging) return false

        val viewport = listState.layoutInfo.viewportSize.height.toFloat()
        if (viewport <= 0f) return false

        val step = when {
            pointerY < edgePx -> {
                -maxStepPx * ((edgePx - pointerY) / edgePx).coerceIn(0f, 1f)
            }

            pointerY > viewport - edgePx -> {
                maxStepPx * ((pointerY - (viewport - edgePx)) / edgePx).coerceIn(0f, 1f)
            }

            else -> 0f
        }

        if (abs(step) < 0.5f) return false

        val consumed = listState.scrollBy(step)
        if (abs(consumed) < 0.01f) return false

        updateTarget()
        return true
    }

    private fun updateTarget() {
        val dragged = draggingNodeId ?: return
        val layout = listState.layoutInfo

        val target = layout.visibleItemsInfo.firstOrNull { item ->
            item.key != dragged &&
                pointerY >= item.offset &&
                pointerY < item.offset + item.size
        }

        if (target == null) {
            hoverFolderId = null
            armedFolderId = null
            return
        }

        val targetId = target.key as? Long ?: return
        val targetNode = previewNodes.firstOrNull { it.id == targetId } ?: return

        if (targetNode.type == NodeType.FOLDER && canDropInto(dragged, targetId)) {
            if (hoverFolderId != targetId) {
                hoverFolderId = targetId
                armedFolderId = null
            }
        } else {
            hoverFolderId = null
            armedFolderId = null
        }

        if (armedFolderId != null) return

        val from = previewNodes.indexOfFirst { it.id == dragged }
        val to = previewNodes.indexOfFirst { it.id == targetId }
        if (from == -1 || to == -1 || from == to) return

        val center = target.offset + target.size / 2f
        val crossed = if (to > from) pointerY > center else pointerY < center

        if (crossed) {
            previewNodes = previewNodes.toMutableList().apply {
                add(to, removeAt(from))
            }
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    private fun reset() {
        draggingNodeId = null
        previewNodes = emptyList()
        hoverFolderId = null
        armedFolderId = null
        pointerY = 0f
        grabOffsetY = 0f
        dragDeltaX = 0f
        totalDeltaY = 0f
    }
}

@Composable
fun rememberNodeDragDropState(
    listState: LazyListState,
    onCommitOrder: (List<Long>) -> Unit,
    onMoveIntoFolder: (Long, Long) -> Unit,
    canDropInto: (Long, Long) -> Boolean
): NodeDragDropState {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val edgePx = with(density) { 96.dp.toPx() }
    val maxStepPx = with(density) { 22.dp.toPx() }

    val commit = rememberUpdatedState(onCommitOrder)
    val move = rememberUpdatedState(onMoveIntoFolder)
    val canDrop = rememberUpdatedState(canDropInto)

    return remember(listState, haptic, edgePx, maxStepPx) {
        NodeDragDropState(
            listState = listState,
            haptic = haptic,
            edgePx = edgePx,
            maxStepPx = maxStepPx,
            onCommitOrder = { commit.value(it) },
            onMoveIntoFolder = { id, folder -> move.value(id, folder) },
            canDropInto = { id, folder -> canDrop.value(id, folder) }
        )
    }
}