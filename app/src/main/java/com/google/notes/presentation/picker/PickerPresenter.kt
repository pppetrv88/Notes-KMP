package com.google.notes.presentation.picker

import com.google.notes.domain.repository.PickerEntry
import com.google.notes.domain.repository.PickerSource
import com.google.notes.domain.usecase.ImportEntries
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PickerTab { PHOTOS, FILES }

enum class PickerView { GRID, LIST }

data class PickerUiState(
    val tab: PickerTab = PickerTab.PHOTOS,
    val view: PickerView = PickerView.GRID,
    val path: List<PickerEntry> = emptyList(),
    val entries: List<PickerEntry> = emptyList(),
    val selected: Set<String> = emptySet(),
    val loading: Boolean = true,
    val mediaGranted: Boolean = false,
    val filesGranted: Boolean = false,
    val importing: Boolean = false,
    val importedCount: Int = 0,
    val importingName: String = "",
    val error: String? = null
) {
    val needsPermission: Boolean
        get() = when (tab) {
            PickerTab.PHOTOS -> !mediaGranted
            PickerTab.FILES -> !filesGranted
        }
}

class PickerPresenter(
    private val mediaSource: PickerSource,
    private val fileSource: PickerSource,
    private val importEntries: ImportEntries,
    private val targetParentId: Long,
    private val scope: CoroutineScope
) {

    private val _state = MutableStateFlow(PickerUiState())
    val state: StateFlow<PickerUiState> = _state.asStateFlow()

    private val source: PickerSource
        get() = if (_state.value.tab == PickerTab.PHOTOS) mediaSource else fileSource

    fun onPermissions(mediaGranted: Boolean, filesGranted: Boolean) {
        val before = _state.value.needsPermission

        _state.update {
            it.copy(mediaGranted = mediaGranted, filesGranted = filesGranted)
        }

        if (before && !_state.value.needsPermission) {
            reload()
        }
    }

    fun setTab(tab: PickerTab) {
        if (_state.value.tab == tab) return

        _state.update {
            it.copy(
                tab = tab,
                path = emptyList(),
                entries = emptyList(),
                selected = emptySet(),
                view = if (tab == PickerTab.PHOTOS) PickerView.GRID else PickerView.LIST,
                error = null
            )
        }

        reload()
    }

    fun toggleView() {
        _state.update {
            it.copy(
                view = if (it.view == PickerView.GRID) PickerView.LIST else PickerView.GRID
            )
        }
    }

    fun reload() {
        val currentPath = _state.value.path

        _state.update { it.copy(loading = true, error = null) }

        scope.launch {
            try {
                val entries = if (currentPath.isEmpty()) {
                    source.roots()
                } else {
                    source.children(currentPath.last())
                }

                _state.update { it.copy(entries = entries, loading = false) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(loading = false, entries = emptyList(), error = "Не удалось прочитать содержимое")
                }
            }
        }
    }

    fun open(entry: PickerEntry) {
        if (!entry.isDirectory) {
            toggleSelection(entry.key)
            return
        }

        _state.update { it.copy(path = it.path + entry) }
        reload()
    }

    fun back(): Boolean {
        val path = _state.value.path
        if (path.isEmpty()) return false

        _state.update { it.copy(path = path.dropLast(1)) }
        reload()
        return true
    }

    fun toggleSelection(key: String) {
        _state.update {
            it.copy(
                selected = if (key in it.selected) it.selected - key else it.selected + key
            )
        }
    }

    fun selectAll() {
        _state.update { it.copy(selected = it.entries.map { entry -> entry.key }.toSet()) }
    }

    fun clearSelection() {
        _state.update { it.copy(selected = emptySet()) }
    }

    fun importSelected(onFinished: (Int, Int) -> Unit) {
        val snapshot = _state.value
        if (snapshot.importing || snapshot.selected.isEmpty()) return

        val chosen = snapshot.entries.filter { it.key in snapshot.selected }
        val chosenSource = source

        _state.update {
            it.copy(importing = true, importedCount = 0, importingName = "", error = null)
        }

        scope.launch {
            val result = try {
                importEntries(
                    entries = chosen,
                    source = chosenSource,
                    targetParentId = targetParentId,
                    onProgress = { progress ->
                        _state.update {
                            it.copy(
                                importedCount = progress.done,
                                importingName = progress.currentName
                            )
                        }
                    }
                )
            } catch (e: Exception) {
                _state.update {
                    it.copy(importing = false, error = "Импорт прерван")
                }
                return@launch
            }

            _state.update {
                it.copy(importing = false, selected = emptySet())
            }

            onFinished(result.imported, result.failed)
        }
    }
}