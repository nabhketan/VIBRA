package com.vibra.shared.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import com.vibra.shared.domain.interfaces.WidgetController
import com.vibra.shared.domain.model.WidgetState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AndroidWidgetController(
    private val context: Context
) : WidgetController {
    private val _widgetState = MutableStateFlow(WidgetState())
    val widgetState: StateFlow<WidgetState> = _widgetState.asStateFlow()

    override suspend fun updateWidget(state: WidgetState) {
        _widgetState.value = state
        val intent = Intent("com.vibra.widget.STATE_SYNC").apply {
            setPackage(context.packageName)
            putExtra("extra_title", state.songTitle)
            putExtra("extra_artist", state.artistName)
            putExtra("extra_is_playing", state.isPlaying)
            putExtra("extra_bg_hex", state.backgroundColorHex)
        }
        context.sendBroadcast(intent)
    }

    override suspend fun requestWidgetPinOrShow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = AppWidgetManager.getInstance(context)
            val provider = ComponentName(context.packageName, "com.vibra.widget.VibraWidgetProvider")
            if (manager.isRequestPinAppWidgetSupported) {
                manager.requestPinAppWidget(provider, null, null)
            }
        }
    }
}
