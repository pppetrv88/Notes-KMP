package com.google.notes.data.share

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Результат приёма текста извне. Экран может наблюдать lastCreatedNoteId
 * и сразу открыть созданную заметку.
 */
object ShareInbox {

    private val _lastCreatedNoteId = MutableStateFlow<Long?>(null)
    val lastCreatedNoteId: StateFlow<Long?> = _lastCreatedNoteId.asStateFlow()

    fun noteCreated(id: Long) {
        _lastCreatedNoteId.value = id
    }

    fun consume(): Long? {
        val value = _lastCreatedNoteId.value
        _lastCreatedNoteId.value = null
        return value
    }
}