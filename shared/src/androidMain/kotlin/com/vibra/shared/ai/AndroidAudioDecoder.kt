package com.vibra.shared.ai

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.vibra.shared.ai.analysis.DecodedPcmSegment
import com.vibra.shared.ai.analysis.PlatformAudioDecoder
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder

/**
 * Memory-bounded Android audio segment decoder using built-in MediaExtractor + MediaCodec.
 * Decodes up to [maxDurationSec] seconds from a representative window into mono PCM floats.
 */
class AndroidAudioDecoder(
    private val context: Context
) : PlatformAudioDecoder {

    override val decoderName: String = "Android MediaExtractor+MediaCodec"

    override suspend fun decodeSegment(song: Song, maxDurationSec: Int): Result<DecodedPcmSegment> =
        withContext(Dispatchers.IO) {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                val uri = if (song.filePath.startsWith("content://") || song.filePath.startsWith("file://")) {
                    Uri.parse(song.filePath)
                } else {
                    val file = File(song.filePath)
                    if (!file.exists() || !file.canRead()) {
                        return@withContext Result.failure(IllegalStateException("Audio file unavailable: ${song.filePath}"))
                    }
                    Uri.fromFile(file)
                }

                if (uri.scheme == "content") {
                    extractor.setDataSource(context, uri, null)
                } else {
                    extractor.setDataSource(uri.path ?: song.filePath)
                }

                var audioTrackIndex = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val tf = extractor.getTrackFormat(i)
                    val mime = tf.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        format = tf
                        break
                    }
                }
                if (audioTrackIndex < 0 || format == null) {
                    return@withContext Result.failure(IllegalStateException("No audio track found"))
                }

                extractor.selectTrack(audioTrackIndex)
                val mime = format.getString(MediaFormat.KEY_MIME)!!
                val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    format.getLong(MediaFormat.KEY_DURATION)
                } else {
                    song.durationMs * 1000L
                }

                val targetUs = maxDurationSec.toLong() * 1_000_000L
                val startUs = if (durationUs > targetUs) ((durationUs - targetUs) * 0.35).toLong() else 0L
                if (startUs > 0L) {
                    extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                }

                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(format, null, null, 0)
                codec.start()

                val maxSamples = sampleRate * maxDurationSec
                val outputList = FloatArray(maxSamples)
                var sampleCount = 0

                val bufferInfo = MediaCodec.BufferInfo()
                var sawInputEos = false
                var sawOutputEos = false

                while (!sawOutputEos && sampleCount < maxSamples) {
                    if (!sawInputEos) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            val read = extractor.readSampleData(inBuf, 0)
                            if (read < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            while (shortBuf.remaining() >= channels && sampleCount < maxSamples) {
                                var sum = 0f
                                for (c in 0 until channels) {
                                    sum += shortBuf.get().toFloat() / 32768f
                                }
                                outputList[sampleCount++] = sum / channels
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                    }
                }

                if (sampleCount < 4096) {
                    return@withContext Result.failure(IllegalStateException("Decoded segment too short ($sampleCount samples)"))
                }
                val trimmed = if (sampleCount == outputList.size) outputList else outputList.copyOf(sampleCount)
                val analyzedMs = (sampleCount.toLong() * 1000L) / sampleRate.toLong()
                Result.success(DecodedPcmSegment(sampleRate, trimmed, analyzedMs))
            } catch (t: Throwable) {
                Result.failure(t)
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor.release() }
            }
        }
}
