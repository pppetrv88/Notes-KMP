package com.google.notes.presentation.picker

import android.content.Context
import com.google.notes.domain.repository.PickerEntry
import com.google.notes.domain.repository.PickerSource
import com.google.notes.domain.usecase.ImportEntries
import com.google.notes.utils.AppPreferences
import com.google.notes.utils.FileLogger
import com.google.notes.utils.OriginalFileAction
import com.google.notes.utils.SecureDelete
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
    val mediaPartial: Boolean = false,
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
    private val context: Context,
    private val appPreferences: AppPreferences,
    private val mediaSource: PickerSource,
    private val fileSource: PickerSource,
    private val importEntries: ImportEntries,
    private val targetParentId: Long,
    private val scope: CoroutineScope
) {

    private val _state = MutableStateFlow(PickerUiState())
    val state: StateFlow<PickerUiState> = _state.asStateFlow()

    private val selectedEntries = linkedMapOf<String, PickerEntry>()

    private val source: PickerSource
        get() = if (_state.value.tab == PickerTab.PHOTOS) mediaSource else fileSource

    fun onPermissions(
        mediaGranted: Boolean,
        filesGranted: Boolean,
        mediaPartial: Boolean
    ) {
        val before = _state.value.needsPermission

        _state.update {
            it.copy(
                mediaGranted = mediaGranted,
                filesGranted = filesGranted,
                mediaPartial = mediaPartial
            )
        }

        if (before && !_state.value.needsPermission) {
            reload()
        }
    }

    fun setTab(tab: PickerTab) {
        if (_state.value.tab == tab) return

        selectedEntries.clear()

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
        val currentSource = source

        _state.update { it.copy(loading = true, error = null) }

        scope.launch {
            try {
                val entries = if (currentPath.isEmpty()) {
                    currentSource.roots()
                } else {
                    currentSource.children(currentPath.last())
                }

                _state.update { it.copy(entries = entries, loading = false) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        loading = false,
                        entries = emptyList(),
                        error = "Не удалось прочитать содержимое"
                    )
                }
            }
        }
    }

    fun open(entry: PickerEntry) {
        if (!entry.isDirectory) {
            toggleSelection(entry)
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

    fun toggleSelection(entry: PickerEntry) {
        if (selectedEntries.containsKey(entry.key)) {
            selectedEntries.remove(entry.key)
        } else {
            selectedEntries[entry.key] = entry
        }

        syncSelection()
    }

    fun toggleSelectAll() {
        val visible = _state.value.entries
        val allVisibleSelected = visible.isNotEmpty() &&
            visible.all { selectedEntries.containsKey(it.key) }

        if (allVisibleSelected) {
            selectedEntries.clear()
        } else {
            visible.forEach { entry ->
                selectedEntries[entry.key] = entry
            }
        }

        syncSelection()
    }

    fun clearSelection() {
        selectedEntries.clear()
        syncSelection()
    }

    fun importSelected(onFinished: (Int, Int) -> Unit) {
        val snapshot = _state.value
        if (snapshot.importing || selectedEntries.isEmpty()) return

        val chosen = selectedEntries.values.toList()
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
                _state.update { it.copy(importing = false, error = "Импорт прерван") }
                return@launch
            }

            // Применяем выбранное действие к оригиналам
            handleOriginalFiles(result.importedUris)

            selectedEntries.clear()

            _state.update { it.copy(importing = false, selected = emptySet()) }

            onFinished(result.imported, result.failed)
        }
    }

    private suspend fun handleOriginalFiles(uris: List<android.net.Uri>) {
        val action = appPreferences.originalFileAction
        if (action == OriginalFileAction.KEEP) return

        uris.forEach { uri ->
            try {
                val success = when (action) {
                    OriginalFileAction.DELETE -> SecureDelete.delete(context, uri)
                    OriginalFileAction.SHRED -> SecureDelete.shred(context, uri)
                    OriginalFileAction.KEEP -> true
                }
                
                if (success) {
                    FileLogger.i("PickerPresenter", "Original handled ($action): $uri")
                }
            } catch (e: Exception) {
                FileLogger.e("PickerPresenter", "Failed to handle original: $uri", e)
            }
        }
    }

    private fun syncSelection() {
        _state.update { it.copy(selected = selectedEntries.keys.toSet()) }
    }
}