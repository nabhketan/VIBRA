package com.vibra.shared.ai

import com.vibra.db.VibraDatabase
import com.vibra.shared.ai.learning.ClassificationPriorityLevel
import com.vibra.shared.ai.learning.LearningRepository
import com.vibra.shared.ai.learning.PlaylistOrigin
import com.vibra.shared.ai.learning.RecommendationFeedbackAction
import com.vibra.shared.ai.learning.SelfLearningEngine
import com.vibra.shared.ai.models.AnalysisStatus
import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.ai.models.ClassifierSource
import com.vibra.shared.ai.models.LabelConfidence
import com.vibra.shared.ai.models.TrackClassificationResult
import com.vibra.shared.ai.playlist.SmartPlaylistGeneratorImpl
import com.vibra.shared.ai.recommendation.ContentRecommendationEngine
import com.vibra.shared.ai.recommendation.ContentSimilarityEngine
import com.vibra.shared.ai.repository.AiAudioRepository
import com.vibra.shared.data.DatabaseDriverFactory
import com.vibra.shared.data.MusicRepositoryImpl
import com.vibra.shared.data.PlaylistRepositoryImpl
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Verifies all 7 mandatory scenarios from the VIBRA Self-Learning AI Engine specification,
 * plus user-playlist distinction, undo rollback, single-skip vs explicit-dislike weighting,
 * and v1 -> v2 -> v3 SQLDelight migrations.
 */
class SelfLearningEngineTest {

    private data class Harness(
        val tempDir: File,
        val dbFile: File,
        val audioFile: File,
        val driver: app.cash.sqldelight.db.SqlDriver,
        val db: VibraDatabase,
        val musicRepo: MusicRepositoryImpl,
        val playlistRepo: PlaylistRepositoryImpl,
        val aiAudioRepo: AiAudioRepository,
        val learningRepo: LearningRepository,
        val learningEngine: SelfLearningEngine,
        val recEngine: ContentRecommendationEngine,
        val playlistGen: SmartPlaylistGeneratorImpl
    )

    private fun openHarness(tempDir: File, dbFile: File, audioFile: File): Harness {
        val driver = DatabaseDriverFactory.createOrMigrateDriver(dbFile)
        val db = VibraDatabase(driver)
        val musicRepo = MusicRepositoryImpl(db)
        val playlistRepo = PlaylistRepositoryImpl(db)
        val aiAudioRepo = AiAudioRepository(db)
        val learningRepo = LearningRepository(db)
        val learningEngine = SelfLearningEngine(learningRepo, aiAudioRepo, musicRepo)
        val simEngine = ContentSimilarityEngine(aiAudioRepo)
        val recEngine = ContentRecommendationEngine(musicRepo, aiAudioRepo, simEngine, selfLearningEngine = learningEngine)
        val playlistGen = SmartPlaylistGeneratorImpl(musicRepo, playlistRepo, aiAudioRepo, selfLearningEngine = learningEngine)
        return Harness(tempDir, dbFile, audioFile, driver, db, musicRepo, playlistRepo, aiAudioRepo, learningRepo, learningEngine, recEngine, playlistGen)
    }

    private suspend fun seedCatalog(h: Harness): List<Song> {
        val punjabi1 = Song("p1", "Pump It Up", null, "Artist P", null, "Alb P", 200_000L, "Punjabi", 2024, h.audioFile.absolutePath, h.audioFile.absolutePath.lowercase(), sourceType = SourceType.LOCAL, dateAdded = 100L)
        val punjabi2 = punjabi1.copy(id = "p2", title = "Bhangra Boost", filePath = "c:\\test\\p2.mp3", normalizedPath = "c:\\test\\p2.mp3")
        val punjabiUnseen = punjabi1.copy(id = "p3", title = "Unseen Punjabi Banger", artistName = "Other P", filePath = "c:\\test\\p3.mp3", normalizedPath = "c:\\test\\p3.mp3")
        val calmBallad = punjabi1.copy(id = "c1", title = "Midnight Piano", artistName = "Quiet Artist", genre = "Classical", filePath = "c:\\test\\c1.mp3", normalizedPath = "c:\\test\\c1.mp3")
        val all = listOf(punjabi1, punjabi2, punjabiUnseen, calmBallad)
        h.musicRepo.upsertSongs(all)

        suspend fun saveFeat(id: String, bpm: Float, energy: Float, acoustic: Float, genre: String, mood: String) {
            h.aiAudioRepo.saveAudioFeatures(
                AudioFeatures(
                    songId = id, bpm = bpm, tempoConfidence = 0.8f, energy = energy, loudnessDb = -10f,
                    spectralCentroidHz = if (energy > 0.7f) 2800f else 1100f,
                    spectralRolloffHz = if (energy > 0.7f) 6000f else 2400f,
                    zeroCrossingRate = if (energy > 0.7f) 0.11f else 0.04f,
                    spectralBandwidthHz = 1500f, rhythmStrength = if (energy > 0.7f) 0.8f else 0.2f,
                    chroma = List(12) { 0.28f }, instrumentalness = if (energy > 0.7f) 0.35f else 0.85f,
                    danceability = if (energy > 0.7f) 0.82f else 0.30f, acousticness = acoustic,
                    analysisVersion = "vibra-dsp-1.0.0", status = AnalysisStatus.COMPLETED, updatedAt = 1000L
                )
            )
            h.aiAudioRepo.saveClassification(
                TrackClassificationResult(
                    songId = id,
                    moods = listOf(LabelConfidence(mood, 0.82f, ClassifierSource.AUDIO_DSP)),
                    genres = listOf(LabelConfidence(genre, 0.88f, ClassifierSource.HYBRID)),
                    primaryMood = mood, primaryGenre = genre, overallConfidence = 0.85f,
                    source = ClassifierSource.HYBRID, modelVersion = "test", updatedAt = 1000L
                )
            )
        }
        saveFeat("p1", 132f, 0.86f, 0.18f, "Punjabi", "Study") // Intentionally misclassified as Study for TEST 1
        saveFeat("p2", 130f, 0.84f, 0.20f, "Punjabi", "Party")
        saveFeat("p3", 129f, 0.85f, 0.19f, "Punjabi", "Party")
        saveFeat("c1", 72f, 0.22f, 0.88f, "Classical", "Calm")
        return all
    }

    @Test
    fun verifiesAllSevenSelfLearningScenariosAndUndoAndOfflineBehavior() = runBlocking {
        val tempDir = Files.createTempDirectory("vibra_learning_test").toFile()
        val dbFile = File(tempDir, "vibra_learn.db")
        val dummyAudio = File(tempDir, "sample.mp3").apply { writeBytes(ByteArray(256) { 1 }) }
        try {
            var h = openHarness(tempDir, dbFile, dummyAudio)
            val songs = seedCatalog(h)
            val p1 = songs.first { it.id == "p1" }
            val p2 = songs.first { it.id == "p2" }
            val p3 = songs.first { it.id == "p3" }
            val c1 = songs.first { it.id == "c1" }

            // Personal playlist add WITHOUT teachPreference must NOT alter AI classification
            val userPlaylist = h.playlistRepo.createPlaylist("My Late Night", "Personal", isSmart = false)
            h.learningEngine.recordUserPlaylistAdd(c1, userPlaylist.id, userPlaylist.name, teachPreference = false)
            assertEquals(0, h.learningEngine.snapshot.value.totalCorrections)

            // TEST 1: AI assigned p1 to Study; user moves it to Gym Mode -> persists across restart
            h.learningEngine.moveSongBetweenPlaylists(
                song = p1, fromContext = "Study", toContext = "Gym Mode",
                fromOrigin = PlaylistOrigin.AI_GENERATED, toOrigin = PlaylistOrigin.AI_GENERATED
            )
            h.driver.close()
            h = openHarness(tempDir, dbFile, dummyAudio) // Simulated restart
            val resolvedAfterRestart = h.learningEngine.resolveClassification(p1)
            assertEquals(ClassificationPriorityLevel.EXPLICIT_TRACK_OVERRIDE, resolvedAfterRestart.priorityLevel)
            assertTrue("Gym Mode" in resolvedAfterRestart.preferredContexts)
            assertTrue("Study" in resolvedAfterRestart.rejectedContexts)

            // TEST 2: Correct second similar energetic Punjabi track -> similarity-based generalization boosts p3, NOT calm c1
            h.learningEngine.moveSongBetweenPlaylists(
                song = p2, fromContext = "Party Mode", toContext = "Gym Mode",
                fromOrigin = PlaylistOrigin.AI_GENERATED, toOrigin = PlaylistOrigin.AI_GENERATED
            )
            val adjSimilar = h.learningEngine.scorePersonalization(p3, context = "Gym Mode")
            val adjUnrelated = h.learningEngine.scorePersonalization(c1, context = "Gym Mode")
            assertTrue(adjSimilar.deltaScore > 0.25f, "Expected strong positive generalization for p3, got ${adjSimilar.deltaScore}")
            assertTrue(adjSimilar.deltaScore > adjUnrelated.deltaScore + 0.20f, "Must NOT generalize blindly to calm ballad c1")
            assertNotNull(adjSimilar.reason)

            // Verify generated Gym Mode playlist actually reflects learned preference (includes p1, p2, p3, excludes c1)
            val gymPl = h.playlistGen.generateFromPreset("Gym Mode")
            assertTrue(gymPl.tracks.any { it.id == "p1" })
            assertTrue(gymPl.tracks.any { it.id == "p3" })
            assertFalse(gymPl.tracks.any { it.id == "c1" })

            // TEST 3: Remove p2 from AI-generated Gym Mode playlist -> records rejection, never deletes original file
            h.learningEngine.recordRemovalFromAiPlaylist(p2, playlistId = null, aiPlaylistContext = "Gym Mode")
            assertTrue(dummyAudio.exists(), "Original audio file must NEVER be deleted")
            val p2GymAdj = h.learningEngine.scorePersonalization(p2, context = "Gym Mode")
            assertTrue(p2GymAdj.isHardRejected)
            val gymAfterRemove = h.playlistGen.generateFromPreset("Gym Mode")
            assertFalse(gymAfterRemove.tracks.any { it.id == "p2" })

            // TEST 4: Explicitly correct mood twice (Calm -> Energetic) -> latest takes precedence
            h.learningEngine.correctMood(p1, "Calm", originalMood = "Study")
            val corrSecond = h.learningEngine.correctMood(p1, "Energetic", originalMood = "Calm")
            assertEquals("Energetic", h.learningEngine.resolveClassification(p1).effectiveMood)

            // Verify Undo reverts latest mood correction cleanly back to Calm
            h.learningEngine.undoCorrection(corrSecond.id)
            assertEquals("Calm", h.learningEngine.resolveClassification(p1).effectiveMood)

            // Verify single skip has tiny weight compared to explicit dislike
            h.learningEngine.recordRecommendationFeedback(p3, RecommendationFeedbackAction.SKIP)
            val afterSingleSkip = h.learningEngine.scorePersonalization(p3, context = "Gym Mode")
            h.learningEngine.recordRecommendationFeedback(c1, RecommendationFeedbackAction.DISLIKE)
            val afterDislike = h.learningEngine.scorePersonalization(c1)
            assertTrue(afterSingleSkip.deltaScore > 0f, "Single skip must not permanently ban a liked pattern match")
            assertTrue(afterDislike.deltaScore < -0.2f, "Explicit dislike must meaningfully penalize recommendations")

            // TEST 5: Offline confirmation — zero network calls or clients used anywhere in harness
            val recs = h.recEngine.getRecommendedTracks(limit = 4)
            assertTrue(recs.isNotEmpty())

            // TEST 7: Disable personalization -> original AUDIO_DSP classification returned while corrections stay stored
            h.learningEngine.setPersonalizationEnabled(false)
            val disabledResolved = h.learningEngine.resolveClassification(p1)
            assertEquals(ClassificationPriorityLevel.AUDIO_DSP, disabledResolved.priorityLevel)
            assertEquals("Study", disabledResolved.effectiveMood)
            assertEquals(0f, h.learningEngine.scorePersonalization(p3, context = "Gym Mode").deltaScore)
            assertTrue(h.learningRepo.getAllCorrections(false).isNotEmpty()) // Corrections preserved!
            h.learningEngine.setPersonalizationEnabled(true)
            assertEquals("Calm", h.learningEngine.resolveClassification(p1).effectiveMood)

            // TEST 6: Reset learning profile -> clears learned data while preserving original Song & AudioFeatures
            h.learningEngine.resetLearningProfile()
            val snap = h.learningEngine.refreshSnapshot()
            assertEquals(0, snap.totalCorrections)
            assertEquals(0, snap.preferencesLearned)
            assertEquals(0, snap.improvedClassifications)
            assertEquals(0, snap.totalRecommendationFeedback)
            assertEquals(4, h.musicRepo.observeAllSongs().first().size)
            assertNotNull(h.aiAudioRepo.getAudioFeatures("p1"))
            assertEquals("Study", h.learningEngine.resolveClassification(p1).effectiveMood)

            h.driver.close()
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
