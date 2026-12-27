package com.vibra.shared.selection

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Immutable UI snapshot of active multi-select state (completely separate from playback state).
 * Uses track IDs (never list positions or song titles) and preserves insertion order.
 */
data class SelectionState(
    val isSelectionMode: Boolean = false,
    val selectedTrackIds: LinkedHashSet<String> = linkedSetOf()
) {
    val selectedCount: Int get() = selectedTrackIds.size
    val hasSelection: Boolean get() = selectedTrackIds.isNotEmpty()
    fun isSelected(trackId: String): Boolean = trackId in selectedTrackIds
}

class SelectionManager {

    private val _state = MutableStateFlow(SelectionState())
    val state: StateFlow<SelectionState> = _state.asStateFlow()

    val selectedTrackIds: Set<String> get() = _state.value.selectedTrackIds

    fun enterSelectionMode(initialTrackId: String? = null) {
        _state.update {
            val next = linkedSetOf<String>()
            if (!initialTrackId.isNullOrBlank()) next.add(initialTrackId)
            SelectionState(isSelectionMode = true, selectedTrackIds = next)
        }
    }

    fun toggleSelection(trackId: String) {
        _state.update { current ->
            val next = LinkedHashSet(current.selectedTrackIds)
            if (!next.add(trackId)) {
                next.remove(trackId)
            }
            // Automatically exit selection mode when the last selected song is deselected
            SelectionState(
                isSelectionMode = next.isNotEmpty(),
                selectedTrackIds = next
            )
        }
    }

    fun selectAll(trackIds: Collection<String>) {
        _state.update {
            val next = LinkedHashSet(trackIds)
            SelectionState(
                isSelectionMode = next.isNotEmpty(),
                selectedTrackIds = next
            )
        }
    }

    fun deselectAll() {
        _state.update { current ->
            if (!current.isSelectionMode) current
            else SelectionState(isSelectionMode = true, selectedTrackIds = linkedSetOf())
        }
    }

    fun clearSelection() {
        _state.update { current ->
            current.copy(selectedTrackIds = linkedSetOf())
        }
    }

    fun exitSelectionMode() {
        _state.value = SelectionState(isSelectionMode = false, selectedTrackIds = linkedSetOf())
    }

    /**
     * Removes any track IDs that are no longer present in the active library view.
     */
    fun pruneUnavailable(validTrackIds: Set<String>) {
        _state.update { current ->
            if (!current.isSelectionMode) return@update current
            val filtered = current.selectedTrackIds.filterTo(linkedSetOf()) { it in validTrackIds }
            if (filtered.size == current.selectedTrackIds.size) current
            else SelectionState(
                isSelectionMode = filtered.isNotEmpty(),
                selectedTrackIds = filtered
            )
        }
    }
}
