package com.vibra.shared.di

import com.vibra.shared.ai.analysis.MetadataAnalysisEngine
import com.vibra.shared.ai.analysis.MusicAnalysisEngine
import com.vibra.shared.ai.repository.AiMetadataRepository
import com.vibra.shared.data.MusicRepositoryImpl
import com.vibra.shared.data.PlaylistRepositoryImpl
import com.vibra.shared.data.ThemeRepositoryImpl
import com.vibra.shared.data.createDatabase
import com.vibra.shared.domain.interfaces.LyricsRepository
import com.vibra.shared.domain.interfaces.MusicRepository
import com.vibra.shared.domain.interfaces.PlaylistRepository
import com.vibra.shared.domain.interfaces.ThemeRepository
import com.vibra.shared.lyrics.LyricsRepositoryImpl
import com.vibra.shared.online.DirectUrlProvider
import com.vibra.shared.online.InternetArchiveProvider
import com.vibra.shared.online.KtorHttpClientFactory
import com.vibra.shared.online.OnlineMusicRepository
import com.vibra.shared.online.UrlValidator
import com.vibra.shared.player.PlaybackStateRestorer
import com.vibra.shared.player.SleepTimerController
import com.vibra.shared.stats.ListeningSessionTracker
import com.vibra.shared.stats.StatisticsRepository
import org.koin.core.module.Module
import org.koin.dsl.module

expect fun platformModule(): Module

val commonModule = module {
    single { createDatabase(get()) }
    single { KtorHttpClientFactory.create() }
    single { UrlValidator(get()) }
    single { DirectUrlProvider(get()) }
    single { InternetArchiveProvider(get()) }
    single { OnlineMusicRepository(get(), get()) }
    single<MusicRepository> { MusicRepositoryImpl(get()) }
    single<PlaylistRepository> { PlaylistRepositoryImpl(get()) }
    single<LyricsRepository> { LyricsRepositoryImpl(get(), get()) }
    single<ThemeRepository> { ThemeRepositoryImpl(get()) }
    single { SleepTimerController(get()) }
    single { PlaybackStateRestorer(get(), get(), get()) }
    single { StatisticsRepository(get(), get()) }
    single { ListeningSessionTracker(get(), get()) }
    single { AiMetadataRepository(get()) }
    single<MusicAnalysisEngine> { MetadataAnalysisEngine(get(), get(), get(), get()) }
}
