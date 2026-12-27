package com.vibra.shared.ai.classification

import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.ai.models.LabelConfidence
import com.vibra.shared.ai.models.TrackClassificationResult
import com.vibra.shared.domain.model.Song

interface MoodClassifier {
    val modelVersion: String
    suspend fun classifyMoods(song: Song, audioFeatures: AudioFeatures?): List<LabelConfidence>
}

interface GenreClassifier {
    val modelVersion: String
    suspend fun classifyGenres(song: Song, audioFeatures: AudioFeatures?): List<LabelConfidence>
}

interface MusicClassifier {
    val modelVersion: String
    suspend fun classifyTrack(song: Song, audioFeatures: AudioFeatures?): TrackClassificationResult
    suspend fun overrideLabels(
        songId: String,
        moods: List<String>?,
        genres: List<String>?
    )
    suspend fun resetOverrides(songId: String)
}
