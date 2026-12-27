package com.vibra.shared.ai

import com.vibra.shared.ai.analysis.DecodedPcmSegment
import com.vibra.shared.ai.analysis.PlatformAudioDecoder
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

/**
 * Windows (JVM) audio segment decoder:
 * - WAV files: decoded directly via pure JDK javax.sound.sampled (zero subprocess overhead).
 * - Compressed formats (MP3, FLAC, M4A, AAC, OGG, OPUS, WMA, WEBM): decoded via headless
 *   VLC transcode into a temporary mono 22,050 Hz 16-bit PCM WAV with a strict timeout.
 * Original audio files are opened strictly read-only and never modified.
 */
class WindowsAudioDecoder : PlatformAudioDecoder {

    override val decoderName: String = "JDK AudioSystem (WAV) + Headless VLC (Compressed)"

    private val vlcExecutable: File? = listOf(
        File("C:\\Program Files\\VideoLAN\\VLC\\vlc.exe"),
        File("C:\\Program Files (x86)\\VideoLAN\\VLC\\vlc.exe")
    ).firstOrNull { it.exists() && it.isFile }

    override suspend fun decodeSegment(song: Song, maxDurationSec: Int): Result<DecodedPcmSegment> =
        withContext(Dispatchers.IO) {
            val file = File(song.filePath)
            if (!file.exists() || !file.isFile || !file.canRead()) {
                return@withContext Result.failure(IllegalStateException("Audio file unavailable: ${song.filePath}"))
            }

            if (file.extension.equals("wav", ignoreCase = true)) {
                return@withContext runCatching { readWavSegment(file, maxDurationSec) }
            }

            val vlc = vlcExecutable
                ?: return@withContext Result.failure(IllegalStateException("VLC executable not found for decoding ${file.extension}"))

            val tempWav = File(System.getProperty("java.io.tmpdir"), "vibra_dsp_${UUID.randomUUID()}.wav")
            try {
                val durSec = (song.durationMs / 1000L).coerceAtLeast(0L)
                val segLen = maxDurationSec.toLong().coerceAtLeast(10L)
                val startSec = if (durSec > segLen) ((durSec - segLen) * 0.35).toLong() else 0L
                val stopSec = if (durSec > 0L) (startSec + segLen).coerceAtMost(durSec) else segLen

                val sout = "#transcode{acodec=s16l,channels=1,samplerate=22050}:std{access=file,mux=wav,dst=${tempWav.absolutePath}}"
                val cmd = listOf(
                    vlc.absolutePath,
                    "-I", "dummy",
                    "--dummy-quiet",
                    "--no-video",
                    "--no-repeat",
                    "--no-loop",
                    "--start-time=$startSec",
                    "--stop-time=$stopSec",
                    "--sout=$sout",
                    file.absolutePath,
                    "vlc://quit"
                )
                val proc = ProcessBuilder(cmd)
                    .redirectErrorStream(true)
                    .start()

                // Drain combined stdout/stderr on background thread so process never deadlocks
                val drainThread = Thread {
                    runCatching { proc.inputStream.bufferedReader().forEachLine { } }
                }.apply { isDaemon = true; start() }

                val finished = proc.waitFor(30L, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return@withContext Result.failure(IllegalStateException("VLC decode timed out after 30s"))
                }
                drainThread.join(1000L)

                if (!tempWav.exists() || tempWav.length() < 4096L) {
                    return@withContext Result.failure(
                        IllegalStateException("VLC decode produced empty output (exit=${proc.exitValue()})")
                    )
                }

                Result.success(readWavSegment(tempWav, maxDurationSec))
            } catch (t: Throwable) {
                Result.failure(t)
            } finally {
                runCatching { if (tempWav.exists()) tempWav.delete() }
            }
        }

    private fun readWavSegment(wavFile: File, maxDurationSec: Int): DecodedPcmSegment {
        AudioSystem.getAudioInputStream(wavFile).use { rawStream ->
            val srcFormat = rawStream.format
            val targetFormat = AudioFormat(
                AudioFormat.Encoding.PCM_SIGNED,
                srcFormat.sampleRate,
                16,
                srcFormat.channels.coerceAtLeast(1),
                srcFormat.channels.coerceAtLeast(1) * 2,
                srcFormat.sampleRate,
                false
            )
            val pcmStream = if (srcFormat.encoding == AudioFormat.Encoding.PCM_SIGNED &&
                srcFormat.sampleSizeInBits == 16 &&
                !srcFormat.isBigEndian
            ) {
                rawStream
            } else {
                AudioSystem.getAudioInputStream(targetFormat, rawStream)
            }

            pcmStream.use { stream ->
                val channels = stream.format.channels.coerceAtLeast(1)
                val sampleRate = stream.format.sampleRate.toInt().coerceAtLeast(8000)
                val maxSamples = sampleRate * maxDurationSec
                val out = FloatArray(maxSamples)
                var count = 0
                val byteBuf = ByteArray(4096 * channels * 2)

                while (count < maxSamples) {
                    val read = stream.read(byteBuf)
                    if (read <= 0) break
                    val bb = ByteBuffer.wrap(byteBuf, 0, read).order(ByteOrder.LITTLE_ENDIAN)
                    val frames = read / (channels * 2)
                    for (f in 0 until frames) {
                        if (count >= maxSamples) break
                        var sum = 0f
                        for (c in 0 until channels) {
                            sum += bb.getShort().toFloat() / 32768f
                        }
                        out[count++] = sum / channels
                    }
                }

                require(count >= 4096) { "Decoded WAV segment too short ($count samples)" }
                val trimmed = if (count == out.size) out else out.copyOf(count)
                val analyzedMs = (count.toLong() * 1000L) / sampleRate.toLong()
                return DecodedPcmSegment(sampleRate, trimmed, analyzedMs)
            }
        }
    }
}
