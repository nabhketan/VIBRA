package com.vibra.shared.lyrics

import com.vibra.shared.domain.model.LyricLine
import com.vibra.shared.domain.model.LyricsFormat

object LrcParser {

    private val timestampRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    fun parse(content: String, format: LyricsFormat? = null): Pair<LyricsFormat, List<LyricLine>> {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return LyricsFormat.PLAIN to emptyList()

        val timedLines = mutableListOf<LyricLine>()
        val plainLines = mutableListOf<LyricLine>()

        for (rawLine in trimmed.lines()) {
            val matches = timestampRegex.findAll(rawLine).toList()
            if (matches.isNotEmpty()) {
                val text = rawLine.replace(timestampRegex, "").trim()
                for (match in matches) {
                    val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                    val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                    val fracStr = match.groupValues[3]
                    val millis = when (fracStr.length) {
                        0 -> 0L
                        1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                        else -> fracStr.take(3).toLongOrNull() ?: 0L
                    }
                    val totalMs = minutes * 60_000L + seconds * 1000L + millis
                    timedLines.add(LyricLine(timestampMs = totalMs, text = text))
                }
            } else {
                val cleaned = rawLine.trim()
                if (cleaned.isNotEmpty() && !cleaned.startsWith("[")) {
                    plainLines.add(LyricLine(timestampMs = null, text = cleaned))
                }
            }
        }

        return if (timedLines.isNotEmpty() && format != LyricsFormat.PLAIN) {
            LyricsFormat.LRC to timedLines.sortedBy { it.timestampMs ?: 0L }
        } else {
            val fallback = if (plainLines.isNotEmpty()) plainLines else trimmed.lines().map { LyricLine(null, it) }
            LyricsFormat.PLAIN to fallback
        }
    }

    fun findActiveLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var active = -1
        for (i in lines.indices) {
            val ts = lines[i].timestampMs ?: continue
            if (ts <= positionMs) {
                active = i
            } else {
                break
            }
        }
        return active
    }
}
