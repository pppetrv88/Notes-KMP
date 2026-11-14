package com.google.notes.presentation.editor

import com.google.notes.domain.usecase.DeleteNode
import com.google.notes.domain.usecase.ObserveNode
import com.google.notes.domain.usecase.SaveNoteContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EditorUiState(
    val title: String = "",
    val content: String = "",
    val isLoading: Boolean = true,
    val isSaving: Boolean = false
)

class EditorPresenter(
    private val nodeId: Long,
    observeNode: ObserveNode,
    private val saveNoteContent: SaveNoteContent,
    private val deleteNode: DeleteNode,
    private val scope: CoroutineScope
) {

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private var initialized = false
    private var leaving = false
    private var saveJob: Job? = null

    init {
        scope.launch {
            observeNode(nodeId).collect { node ->
                if (node == null) {
                    _state.update { it.copy(isLoading = false) }
                    return@collect
                }

                if (!initialized) {
                    initialized = true

                    _state.update {
                        it.copy(
                            title = node.title,
                            content = node.content,
                            isLoading = false
                        )
                    }
                } else {
                    _state.update { it.copy(title = node.title) }
                }
            }
        }
    }

    fun onContentChanged(content: String) {
        _state.update {
            it.copy(
                content = content,
                isSaving = true
            )
        }

        saveJob?.cancel()
        saveJob = scope.launch {
            delay(SaveDebounceMillis)
            saveNoteContent(nodeId, content)

            _state.update { it.copy(isSaving = false) }
        }
    }

    fun leave(onFinished: () -> Unit) {
        if (leaving) return
        leaving = true

        saveJob?.cancel()

        val current = _state.value

        if (!initialized) {
            onFinished()
            return
        }

        scope.launch {
            if (current.content.isBlank()) {
                deleteNode(nodeId)
            } else {
                saveNoteContent(nodeId, current.content)
            }

            onFinished()
        }
    }

    private companion object {
        const val SaveDebounceMillis = 300L
    }
}