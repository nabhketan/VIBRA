package com.vibra.shared.di

import com.vibra.shared.ai.analysis.AudioFeatureExtractor
import com.vibra.shared.ai.analysis.AudioFeatureExtractorImpl
import com.vibra.shared.ai.analysis.MusicAnalysisEngine
import com.vibra.shared.ai.analysis.UnifiedMusicAnalysisEngine
import com.vibra.shared.ai.classification.GenreClassifier
import com.vibra.shared.ai.classification.HybridGenreClassifier
import com.vibra.shared.ai.classification.HybridMoodClassifier
import com.vibra.shared.ai.classification.HybridMusicClassifier
import com.vibra.shared.ai.classification.MoodClassifier
import com.vibra.shared.ai.classification.MusicClassifier
import com.vibra.shared.ai.learning.LearningRepository
import com.vibra.shared.ai.learning.SelfLearningEngine
import com.vibra.shared.ai.playlist.SmartPlaylistGenerator
import com.vibra.shared.ai.playlist.SmartPlaylistGeneratorImpl
import com.vibra.shared.ai.recommendation.ContentRecommendationEngine
import com.vibra.shared.ai.recommendation.ContentSimilarityEngine
import com.vibra.shared.ai.recommendation.RecommendationEngine
import com.vibra.shared.ai.recommendation.SimilarityEngine
import com.vibra.shared.ai.repository.AiAudioRepository
import com.vibra.shared.ai.repository.AiMetadataRepository
import com.vibra.shared.ai.shuffle.SmartShuffleEngine
import com.vibra.shared.ai.shuffle.SmartShuffleEngineImpl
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
import com.vibra.shared.selection.BulkActionManager
import com.vibra.shared.selection.SelectionManager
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
    single { AiAudioRepository(get()) }
    single { LearningRepository(get()) }
    single { SelfLearningEngine(get(), get(), get()) }
    single<AudioFeatureExtractor> { AudioFeatureExtractorImpl(get()) }
    single<MoodClassifier> { HybridMoodClassifier() }
    single<GenreClassifier> { HybridGenreClassifier() }
    single<MusicClassifier> { HybridMusicClassifier(get(), get(), get()) }
    single<MusicAnalysisEngine> { UnifiedMusicAnalysisEngine(get(), get(), get(), get(), get(), get(), get()) }
    single { ContentSimilarityEngine(get()) }
    single<SimilarityEngine> { get<ContentSimilarityEngine>() }
    single<RecommendationEngine> { ContentRecommendationEngine(get(), get(), get(), selfLearningEngine = get()) }
    single<SmartPlaylistGenerator> { SmartPlaylistGeneratorImpl(get(), get(), get(), selfLearningEngine = get()) }
    single<SmartShuffleEngine> { SmartShuffleEngineImpl(get(), get()) }
    single { SelectionManager() }
    single { BulkActionManager(get(), get(), get(), platformActions = get()) }
}
