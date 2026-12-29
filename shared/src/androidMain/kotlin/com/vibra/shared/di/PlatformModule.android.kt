package com.vibra.shared.di

import com.vibra.shared.ai.AndroidAudioDecoder
import com.vibra.shared.ai.AndroidMetadataReader
import com.vibra.shared.ai.analysis.PlatformAudioDecoder
import com.vibra.shared.ai.analysis.PlatformMetadataReader
import com.vibra.shared.data.DatabaseDriverFactory
import com.vibra.shared.domain.interfaces.AudioPlayer
import com.vibra.shared.domain.interfaces.DeviceMediaScanner
import com.vibra.shared.domain.interfaces.WallpaperManager
import com.vibra.shared.domain.interfaces.WidgetController
import com.vibra.shared.platform.PlatformActions
import com.vibra.shared.player.Media3AudioPlayer
import com.vibra.shared.scanner.AndroidMediaScanner
import com.vibra.shared.theme.ArtworkPaletteExtractor
import com.vibra.shared.visualizer.AndroidAudioVisualizer
import com.vibra.shared.visualizer.AudioVisualizer
import com.vibra.shared.widget.AndroidWidgetController
import com.vibra.shared.wireless.AndroidWirelessPhoneManager
import com.vibra.shared.wireless.WirelessPhoneManager
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module

actual fun platformModule(): Module = module {
    single { DatabaseDriverFactory(androidContext()) }
    single<AudioPlayer> { Media3AudioPlayer(androidContext()) }
    single<DeviceMediaScanner> { AndroidMediaScanner(androidContext(), get(), get()) }
    single<WidgetController> { AndroidWidgetController(androidContext()) }
    single<AudioVisualizer> { AndroidAudioVisualizer(androidContext(), get()) }
    single { ArtworkPaletteExtractor(androidContext()) }
    single { PlatformActions(androidContext()) }
    single<PlatformMetadataReader> { AndroidMetadataReader(androidContext()) }
    single<PlatformAudioDecoder> { AndroidAudioDecoder(androidContext()) }
    single<WirelessPhoneManager> { AndroidWirelessPhoneManager() }
}
