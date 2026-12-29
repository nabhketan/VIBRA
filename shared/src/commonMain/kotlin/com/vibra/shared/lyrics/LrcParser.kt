package com.vibra.shared.lyrics

import com.vibra.shared.domain.model.LyricLine
import com.vibra.shared.domain.model.LyricsFormat

data class LrcEditorLine(
    val lineNumber: Int,
    val text: String,
    val timestampMs: Long? = null
)

data class LrcValidationResult(
    val isValid: Boolean,
    val missingLineNumbers: List<Int> = emptyList(),
    val warnings: List<String> = emptyList(),
    val errorMessage: String? = null
)

object LrcParser {

    private val timestampRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val metadataTagRegex = Regex("""^\[(?:ti|ar|al|au|by|length|offset|re|ve):.*]$""", RegexOption.IGNORE_CASE)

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
                if (cleaned.isNotEmpty() && !metadataTagRegex.matches(cleaned) && !cleaned.startsWith("[")) {
                    plainLines.add(LyricLine(timestampMs = null, text = cleaned))
                }
            }
        }

        return if (timedLines.isNotEmpty() && format != LyricsFormat.PLAIN) {
            LyricsFormat.LRC to timedLines.withIndex()
                .sortedWith(compareBy<IndexedValue<LyricLine>> { it.value.timestampMs ?: 0L }.thenBy { it.index })
                .map { it.value }
        } else {
            val fallback = if (plainLines.isNotEmpty()) plainLines else trimmed.lines().map { LyricLine(null, it) }
            LyricsFormat.PLAIN to fallback
        }
    }

    /**
     * Converts raw pasted lyrics (or plain text) into individual non-empty lines
     * while preserving order and stripping pure LRC metadata tags.
     */
    fun splitRawLyrics(rawText: String): List<String> {
        val result = mutableListOf<String>()
        for (raw in rawText.lines()) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            if (metadataTagRegex.matches(trimmed)) continue
            val stripped = trimmed.replace(timestampRegex, "").trim()
            if (stripped.isNotEmpty()) {
                result.add(stripped)
            }
        }
        return result
    }

    /**
     * Loads existing LRC or plain-text lyrics into editable line entries.
     * Malformed lines never crash — invalid timestamp fragments are stripped safely
     * and loaded as unrecorded lines so the user can fix them.
     */
    fun parseEditableLines(content: String): List<LrcEditorLine> {
        val entries = mutableListOf<LrcEditorLine>()
        for (raw in content.lines()) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            if (metadataTagRegex.matches(trimmed)) continue

            val matches = timestampRegex.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val text = trimmed.replace(timestampRegex, "").trim()
                if (text.isEmpty()) continue
                for (match in matches) {
                    val minutes = match.groupValues[1].toLongOrNull()
                    val seconds = match.groupValues[2].toLongOrNull()
                    val fracStr = match.groupValues[3]
                    val validSeconds = seconds != null && seconds in 0..59
                    val totalMs = if (minutes != null && validSeconds) {
                        val millis = when (fracStr.length) {
                            0 -> 0L
                            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                            else -> fracStr.take(3).toLongOrNull() ?: 0L
                        }
                        minutes * 60_000L + seconds!! * 1000L + millis
                    } else {
                        null
                    }
                    entries.add(LrcEditorLine(entries.size + 1, text, totalMs))
                }
            } else {
                // Keep plain lines and recover gracefully from malformed bracket prefixes
                val cleaned = trimmed.replace(Regex("""^\[[^\]]*]\s*"""), "").trim()
                if (cleaned.isNotEmpty()) {
                    entries.add(LrcEditorLine(entries.size + 1, cleaned, null))
                }
            }
        }
        return entries
    }

    /**
     * Formats milliseconds into standard LRC timestamp precision: mm:ss.xx (hundredths of a second).
     */
    fun formatTimestamp(positionMs: Long): String {
        val totalCs = positionMs.coerceAtLeast(0L) / 10L
        val minutes = totalCs / 6000L
        val seconds = (totalCs % 6000L) / 100L
        val centis = totalCs % 100L
        val minStr = minutes.toString().padStart(2, '0')
        val secStr = seconds.toString().padStart(2, '0')
        val csStr = centis.toString().padStart(2, '0')
        return "$minStr:$secStr.$csStr"
    }

    fun nextUnrecordedIndex(lines: List<LrcEditorLine>, afterIndex: Int): Int {
        if (lines.isEmpty()) return 0
        for (i in (afterIndex + 1)..lines.lastIndex) {
            if (lines[i].timestampMs == null) return i
        }
        for (i in 0 until afterIndex.coerceAtMost(lines.size)) {
            if (lines[i].timestampMs == null) return i
        }
        return afterIndex.coerceIn(0, lines.lastIndex)
    }

    fun validateLrcLines(lines: List<LrcEditorLine>, songDurationMs: Long = 0L): LrcValidationResult {
        val nonEmpty = lines.filter { it.text.isNotBlank() }
        if (nonEmpty.isEmpty()) {
            return LrcValidationResult(
                isValid = false,
                errorMessage = "Please add at least one lyric line before saving."
            )
        }
        val missing = nonEmpty.filter { it.timestampMs == null }.map { it.lineNumber }
        if (missing.isNotEmpty()) {
            return LrcValidationResult(
                isValid = false,
                missingLineNumbers = missing,
                errorMessage = "Missing timestamps on line(s): ${missing.joinToString(", ")}. Record every line before saving."
            )
        }
        if (nonEmpty.any { (it.timestampMs ?: 0L) < 0L }) {
            return LrcValidationResult(
                isValid = false,
                errorMessage = "Negative timestamps are not allowed."
            )
        }
        val warnings = mutableListOf<String>()
        val dupTimes = nonEmpty.groupBy { it.timestampMs }.count { it.value.size > 1 }
        if (dupTimes > 0) {
            warnings.add("Multiple lines share the same timestamp; original line order will be preserved.")
        }
        if (songDurationMs > 0L && nonEmpty.any { (it.timestampMs ?: 0L) > songDurationMs }) {
            warnings.add("Some timestamps are beyond the track duration.")
        }
        return LrcValidationResult(isValid = true, warnings = warnings)
    }

    /**
     * Generates a valid standard LRC document with [mm:ss.xx]Lyric text entries,
     * sorted chronologically while preserving user line order when timestamps are equal.
     */
    fun buildLrcContent(
        lines: List<LrcEditorLine>,
        title: String? = null,
        artist: String? = null,
        album: String? = null
    ): String {
        val cleanMeta: (String) -> String = { raw ->
            raw.replace("[", "(").replace("]", ")").replace("\n", " ").replace("\r", " ").trim()
        }
        val sb = StringBuilder()
        title?.takeIf { it.isNotBlank() }?.let { sb.appendLine("[ti:${cleanMeta(it)}]") }
        artist?.takeIf { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) }
            ?.let { sb.appendLine("[ar:${cleanMeta(it)}]") }
        album?.takeIf { it.isNotBlank() && !it.equals("Unknown Album", ignoreCase = true) }
            ?.let { sb.appendLine("[al:${cleanMeta(it)}]") }

        val sorted = lines
            .filter { it.text.isNotBlank() && it.timestampMs != null }
            .withIndex()
            .sortedWith(compareBy<IndexedValue<LrcEditorLine>> { it.value.timestampMs ?: 0L }.thenBy { it.index })
            .map { it.value }

        for (line in sorted) {
            sb.append('[')
            sb.append(formatTimestamp(line.timestampMs ?: 0L))
            sb.append(']')
            sb.appendLine(line.text.trim())
        }
        return sb.toString().trimEnd()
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
