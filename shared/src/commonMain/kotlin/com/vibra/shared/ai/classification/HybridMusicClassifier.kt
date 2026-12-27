package com.vibra.shared.ai.classification

import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.ai.models.ClassifierSource
import com.vibra.shared.ai.models.LabelConfidence
import com.vibra.shared.ai.models.TrackClassificationResult
import com.vibra.shared.ai.repository.AiAudioRepository
import com.vibra.shared.domain.model.Song
import kotlinx.datetime.Clock

class HybridMusicClassifier(
    private val moodClassifier: MoodClassifier,
    private val genreClassifier: GenreClassifier,
    private val aiAudioRepository: AiAudioRepository
) : MusicClassifier {

    override val modelVersion: String = MODEL_VERSION

    override suspend fun classifyTrack(
        song: Song,
        audioFeatures: AudioFeatures?
    ): TrackClassificationResult {
        val existing = aiAudioRepository.getClassification(song.id)
        if (existing?.isUserOverride == true) {
            return existing // Respect manual user corrections unless explicitly reset
        }

        val moods = moodClassifier.classifyMoods(song, audioFeatures)
        val genres = genreClassifier.classifyGenres(song, audioFeatures)
        val topMood = moods.firstOrNull()
        val topGenre = genres.firstOrNull()
        val overallConf = listOfNotNull(topMood?.confidence, topGenre?.confidence)
            .takeIf { it.isNotEmpty() }
            ?.average()?.toFloat() ?: 0f

        val src = when {
            topGenre?.source == ClassifierSource.HYBRID -> ClassifierSource.HYBRID
            audioFeatures?.bpm != null -> ClassifierSource.AUDIO_DSP
            else -> ClassifierSource.METADATA
        }

        val result = TrackClassificationResult(
            songId = song.id,
            moods = moods,
            genres = genres,
            primaryMood = topMood?.label,
            primaryGenre = topGenre?.label,
            overallConfidence = overallConf,
            source = src,
            isUserOverride = false,
            modelVersion = modelVersion,
            updatedAt = Clock.System.now().toEpochMilliseconds()
        )
        aiAudioRepository.saveClassification(result)
        return result
    }

    override suspend fun overrideLabels(
        songId: String,
        moods: List<String>?,
        genres: List<String>?
    ) {
        val existing = aiAudioRepository.getClassification(songId)
        val moodLabels = moods?.map {
            LabelConfidence(it, 1.0f, ClassifierSource.USER_OVERRIDE, isUserOverride = true)
        } ?: existing?.moods.orEmpty()
        val genreLabels = genres?.map {
            LabelConfidence(it, 1.0f, ClassifierSource.USER_OVERRIDE, isUserOverride = true)
        } ?: existing?.genres.orEmpty()

        val result = TrackClassificationResult(
            songId = songId,
            moods = moodLabels,
            genres = genreLabels,
            primaryMood = moodLabels.firstOrNull()?.label,
            primaryGenre = genreLabels.firstOrNull()?.label,
            overallConfidence = 1.0f,
            source = ClassifierSource.USER_OVERRIDE,
            isUserOverride = true,
            modelVersion = "user-override",
            updatedAt = Clock.System.now().toEpochMilliseconds()
        )
        aiAudioRepository.saveClassification(result)
    }

    override suspend fun resetOverrides(songId: String) {
        aiAudioRepository.clearClassificationOverrides(songId)
    }

    companion object {
        const val MODEL_VERSION = "vibra-classifier-hybrid-1.0.0"
    }
}
