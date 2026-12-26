package com.vibra.shared.lyrics

import com.vibra.shared.domain.model.LyricsFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LrcParserTest {

    @Test
    fun parsesSyncedLrcAndFindsActiveLine() {
        val lrc = """
            [ti:Test Song]
            [00:05.00]First line
            [00:12.50][00:30.00]Chorus line
            [00:20.00]Second line
        """.trimIndent()

        val (format, lines) = LrcParser.parse(lrc)
        assertEquals(LyricsFormat.LRC, format)
        assertEquals(4, lines.size)
        assertEquals(5000L, lines[0].timestampMs)
        assertEquals("First line", lines[0].text)
        assertEquals(12500L, lines[1].timestampMs)
        assertEquals("Chorus line", lines[1].text)
        assertEquals(20000L, lines[2].timestampMs)
        assertEquals(30000L, lines[3].timestampMs)

        assertEquals(-1, LrcParser.findActiveLineIndex(lines, 1000L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 5000L))
        assertEquals(1, LrcParser.findActiveLineIndex(lines, 15000L))
        assertEquals(3, LrcParser.findActiveLineIndex(lines, 35000L))
    }

    @Test
    fun fallsBackToPlainLyricsWhenNoTimestamps() {
        val plain = "Line one\nLine two\nLine three"
        val (format, lines) = LrcParser.parse(plain)
        assertEquals(LyricsFormat.PLAIN, format)
        assertEquals(3, lines.size)
        assertTrue(lines.all { it.timestampMs == null })
    }
}
