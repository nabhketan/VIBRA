package com.vibra.shared.widget

import com.vibra.shared.domain.interfaces.WidgetController
import com.vibra.shared.domain.model.WidgetState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class WindowsWidgetController : WidgetController {
    private val _widgetState = MutableStateFlow(WidgetState())
    val widgetState: StateFlow<WidgetState> = _widgetState.asStateFlow()

    private val _miniPlayerVisible = MutableStateFlow(false)
    val miniPlayerVisible: StateFlow<Boolean> = _miniPlayerVisible.asStateFlow()

    override suspend fun updateWidget(state: WidgetState) {
        _widgetState.value = state
    }

    override suspend fun requestWidgetPinOrShow() {
        _miniPlayerVisible.value = true
    }

    fun hideMiniPlayer() {
        _miniPlayerVisible.value = false
    }
}
