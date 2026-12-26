package com.vibra.shared.domain.interfaces

import com.vibra.shared.domain.model.WidgetState

interface WidgetController {
    suspend fun updateWidget(state: WidgetState)
    suspend fun requestWidgetPinOrShow()
}
