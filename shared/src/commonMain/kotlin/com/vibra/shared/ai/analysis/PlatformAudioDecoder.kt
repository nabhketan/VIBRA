package com.vibra.shared.ai.analysis

import com.vibra.shared.domain.model.Song

/**
 * Decoded mono PCM window normalized to [-1f, 1f].
 */
class DecodedPcmSegment(
    val sampleRateHz: Int,
    val samples: FloatArray,
    val durationMs: Long
)

interface PlatformAudioDecoder {
    val decoderName: String
    suspend fun decodeSegment(song: Song, maxDurationSec: Int = 45): Result<DecodedPcmSegment>
}
