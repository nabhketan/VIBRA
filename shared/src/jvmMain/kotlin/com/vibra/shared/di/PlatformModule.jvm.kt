package com.vibra.shared.di

import com.vibra.shared.ai.WindowsAudioDecoder
import com.vibra.shared.ai.WindowsMetadataReader
import com.vibra.shared.ai.analysis.PlatformAudioDecoder
import com.vibra.shared.ai.analysis.PlatformMetadataReader
import com.vibra.shared.data.DatabaseDriverFactory
import com.vibra.shared.domain.interfaces.AudioPlayer
import com.vibra.shared.domain.interfaces.DeviceMediaScanner
import com.vibra.shared.domain.interfaces.WallpaperManager
import com.vibra.shared.domain.interfaces.WidgetController
import com.vibra.shared.platform.PlatformActions
import com.vibra.shared.player.VlcjAudioPlayer
import com.vibra.shared.scanner.WindowsMediaScanner
import com.vibra.shared.theme.ArtworkPaletteExtractor
import com.vibra.shared.visualizer.AudioVisualizer
import com.vibra.shared.visualizer.WindowsAudioVisualizer
import com.vibra.shared.widget.WindowsWidgetController
import com.vibra.shared.wireless.DesktopWirelessPhoneManager
import com.vibra.shared.wireless.WirelessPhoneManager
import org.koin.core.module.Module
import org.koin.dsl.module

actual fun platformModule(): Module = module {
    single { DatabaseDriverFactory() }
    single { WindowsAudioVisualizer() }
    single<AudioVisualizer> { get<WindowsAudioVisualizer>() }
    single<AudioPlayer> { VlcjAudioPlayer(get()) }
    single<DeviceMediaScanner> { WindowsMediaScanner(get(), get()) }
    single<WidgetController> { WindowsWidgetController() }
    single { ArtworkPaletteExtractor() }
    single { PlatformActions() }
    single<PlatformMetadataReader> { WindowsMetadataReader() }
    single<PlatformAudioDecoder> { WindowsAudioDecoder() }
    single<WirelessPhoneManager> { DesktopWirelessPhoneManager(get(), get()) }
}
