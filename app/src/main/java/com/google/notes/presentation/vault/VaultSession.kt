package com.google.notes.presentation.vault

import com.google.notes.di.VaultGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object VaultSession {

    private val _graph = MutableStateFlow<VaultGraph?>(null)
    val graph: StateFlow<VaultGraph?> = _graph.asStateFlow()

    fun unlock(graph: VaultGraph) {
        _graph.value = graph
    }

    fun lock() {
        _graph.value = null
    }
}