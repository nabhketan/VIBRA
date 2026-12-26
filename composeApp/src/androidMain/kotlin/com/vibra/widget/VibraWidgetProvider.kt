package com.vibra.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.RemoteViews
import com.vibra.MainActivity
import com.vibra.R
import com.vibra.shared.domain.interfaces.AudioPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class VibraWidgetProvider : AppWidgetProvider(), KoinComponent {

    private val audioPlayer: AudioPlayer by inject()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val state = audioPlayer.playbackState.value
        for (appWidgetId in appWidgetIds) {
            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            updateAppWidget(
                context = context,
                appWidgetManager = appWidgetManager,
                appWidgetId = appWidgetId,
                options = options,
                title = state.currentSong?.title ?: "Not Playing",
                artist = state.currentSong?.artistName ?: "VIBRA",
                isPlaying = state.isPlaying,
                backgroundColorHex = "#FF14141C"
            )
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val state = audioPlayer.playbackState.value
        updateAppWidget(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetId = appWidgetId,
            options = newOptions,
            title = state.currentSong?.title ?: "Not Playing",
            artist = state.currentSong?.artistName ?: "VIBRA",
            isPlaying = state.isPlaying,
            backgroundColorHex = "#FF14141C"
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_PLAY_PAUSE -> CoroutineScope(Dispatchers.Main).launch { audioPlayer.togglePlayPause() }
            ACTION_NEXT -> CoroutineScope(Dispatchers.Main).launch { audioPlayer.skipToNext() }
            ACTION_PREV -> CoroutineScope(Dispatchers.Main).launch { audioPlayer.skipToPrevious() }
            ACTION_STATE_SYNC -> {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, VibraWidgetProvider::class.java))
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Not Playing"
                val artist = intent.getStringExtra(EXTRA_ARTIST) ?: "VIBRA"
                val isPlaying = intent.getBooleanExtra(EXTRA_IS_PLAYING, false)
                val bgHex = intent.getStringExtra(EXTRA_BG_HEX) ?: "#FF14141C"
                for (id in ids) {
                    updateAppWidget(
                        context = context,
                        appWidgetManager = manager,
                        appWidgetId = id,
                        options = manager.getAppWidgetOptions(id),
                        title = title,
                        artist = artist,
                        isPlaying = isPlaying,
                        backgroundColorHex = bgHex
                    )
                }
            }
        }
    }

    private fun updateAppWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        options: Bundle?,
        title: String,
        artist: String,
        isPlaying: Boolean,
        backgroundColorHex: String
    ) {
        val minWidth = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 180
        val minHeight = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) ?: 60

        val layoutId = when {
            minHeight >= 130 -> R.layout.widget_large
            minWidth < 160 -> R.layout.widget_small
            else -> R.layout.widget_medium
        }

        val views = RemoteViews(context.packageName, layoutId)
        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_artist, artist)
        views.setImageViewResource(
            R.id.widget_play_pause,
            if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )

        runCatching { Color.parseColor(backgroundColorHex) }.getOrNull()?.let { color ->
            views.setInt(R.id.widget_root, "setBackgroundColor", color)
        }

        val openAppIntent = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        views.setOnClickPendingIntent(R.id.widget_root, openAppIntent)

        views.setOnClickPendingIntent(R.id.widget_play_pause, actionPendingIntent(context, ACTION_PLAY_PAUSE, 1))
        if (layoutId != R.layout.widget_small) {
            views.setOnClickPendingIntent(R.id.widget_prev, actionPendingIntent(context, ACTION_PREV, 2))
            views.setOnClickPendingIntent(R.id.widget_next, actionPendingIntent(context, ACTION_NEXT, 3))
        }

        appWidgetManager.updateAppWidget(appWidgetId, views)
    }

    private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, VibraWidgetProvider::class.java).apply { this.action = action }
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "com.vibra.widget.PLAY_PAUSE"
        const val ACTION_NEXT = "com.vibra.widget.NEXT"
        const val ACTION_PREV = "com.vibra.widget.PREV"
        const val ACTION_STATE_SYNC = "com.vibra.widget.STATE_SYNC"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_ARTIST = "extra_artist"
        const val EXTRA_IS_PLAYING = "extra_is_playing"
        const val EXTRA_BG_HEX = "extra_bg_hex"
    }
}
