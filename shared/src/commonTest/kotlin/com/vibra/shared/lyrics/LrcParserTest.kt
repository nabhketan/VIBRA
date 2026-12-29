package com.vibra.shared.lyrics

import com.vibra.shared.domain.model.LyricsFormat
import com.vibra.shared.domain.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LrcParserTest {

    private fun testSong(title: String, artist: String) = Song(
        id = "id_1",
        title = title,
        artistName = artist,
        albumTitle = "Test Album",
        durationMs = 200_000L,
        filePath = "/music/test.mp3",
        normalizedPath = "/music/test.mp3",
        dateAdded = 0L
    )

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

        val precisionLrc = "[01:35.00]Jump exact\n[01:35.250]Quarter second later\n[01:36]Next second"
        val (precFmt, precLines) = LrcParser.parse(precisionLrc)
        assertEquals(LyricsFormat.LRC, precFmt)
        assertEquals(95_000L, precLines[0].timestampMs)
        assertEquals(95_250L, precLines[1].timestampMs)
        assertEquals(96_000L, precLines[2].timestampMs)
    }

    @Test
    fun fallsBackToPlainLyricsWhenNoTimestamps() {
        val plain = "Line one\nLine two\nLine three"
        val (format, lines) = LrcParser.parse(plain)
        assertEquals(LyricsFormat.PLAIN, format)
        assertEquals(3, lines.size)
        assertTrue(lines.all { it.timestampMs == null })
    }

    @Test
    fun formatsTimestampsToHundredthsPrecision() {
        assertEquals("00:00.00", LrcParser.formatTimestamp(0L))
        assertEquals("00:12.00", LrcParser.formatTimestamp(12_000L))
        assertEquals("00:14.12", LrcParser.formatTimestamp(14_120L))
        assertEquals("01:05.99", LrcParser.formatTimestamp(65_999L))
        assertEquals("10:05.43", LrcParser.formatTimestamp(605_430L))
        assertEquals("00:00.00", LrcParser.formatTimestamp(-500L))
    }

    @Test
    fun splitsRawLyricsAndSkipsBlankAndMetadataLines() {
        val raw = """
            [ti:Sample]
            [ar:Artist]

            Never gonna give you up
               
            Never gonna let you down
            [00:17.45]Never gonna run around and desert you
        """.trimIndent()
        val lines = LrcParser.splitRawLyrics(raw)
        assertEquals(
            listOf(
                "Never gonna give you up",
                "Never gonna let you down",
                "Never gonna run around and desert you"
            ),
            lines
        )
    }

    @Test
    fun validatesMissingLinesDuplicatesAndDurationOverflow() {
        val missing = listOf(
            LrcEditorLine(1, "Line A", 1000L),
            LrcEditorLine(2, "Line B", null),
            LrcEditorLine(3, "Line C", null)
        )
        val resMissing = LrcParser.validateLrcLines(missing, 60_000L)
        assertFalse(resMissing.isValid)
        assertEquals(listOf(2, 3), resMissing.missingLineNumbers)

        val validWithWarnings = listOf(
            LrcEditorLine(1, "Line A", 5000L),
            LrcEditorLine(2, "Line B", 5000L),
            LrcEditorLine(3, "Line C", 70_000L)
        )
        val resWarn = LrcParser.validateLrcLines(validWithWarnings, 60_000L)
        assertTrue(resWarn.isValid)
        assertEquals(2, resWarn.warnings.size)
    }

    @Test
    fun buildsStandardChronologicalLrcPreservingOrderOnTies() {
        val lines = listOf(
            LrcEditorLine(1, "Later line", 21_300L),
            LrcEditorLine(2, "First tied", 12_000L),
            LrcEditorLine(3, "Second tied", 12_000L),
            LrcEditorLine(4, "Middle line", 14_120L)
        )
        val lrc = LrcParser.buildLrcContent(lines, title = "Song [Live]", artist = "Ed Sheeran", album = "Divide")
        val contentLines = lrc.lines()
        assertEquals("[ti:Song (Live)]", contentLines[0])
        assertEquals("[ar:Ed Sheeran]", contentLines[1])
        assertEquals("[al:Divide]", contentLines[2])
        assertEquals("[00:12.00]First tied", contentLines[3])
        assertEquals("[00:12.00]Second tied", contentLines[4])
        assertEquals("[00:14.12]Middle line", contentLines[5])
        assertEquals("[00:21.30]Later line", contentLines[6])

        // Round-trip parse & active line verification
        val (fmt, parsed) = LrcParser.parse(lrc)
        assertEquals(LyricsFormat.LRC, fmt)
        assertEquals(4, parsed.size)
        assertEquals("First tied", parsed[0].text)
        assertEquals("Second tied", parsed[1].text)
        assertEquals(2, LrcParser.findActiveLineIndex(parsed, 15_000L))
    }

    @Test
    fun nextUnrecordedIndexAdvancesAndWrapsWithoutAutoRecording() {
        val lines = listOf(
            LrcEditorLine(1, "A", null),
            LrcEditorLine(2, "B", 2000L),
            LrcEditorLine(3, "C", null),
            LrcEditorLine(4, "D", 6000L)
        )
        assertEquals(2, LrcParser.nextUnrecordedIndex(lines, 0))
        assertEquals(0, LrcParser.nextUnrecordedIndex(lines, 2))
        val allRecorded = lines.mapIndexed { idx, l -> l.copy(timestampMs = (idx + 1) * 1000L) }
        assertEquals(2, LrcParser.nextUnrecordedIndex(allRecorded, 2))
    }

    @Test
    fun parseEditableLinesHandlesMalformedInputSafely() {
        val malformed = """
            [ti:Broken]
            [00:99.00]Invalid seconds line
            [bad-tag]Recovered line
            [00:12.34]Good line
        """.trimIndent()
        val parsed = LrcParser.parseEditableLines(malformed)
        assertEquals(3, parsed.size)
        assertNull(parsed[0].timestampMs)
        assertEquals("Invalid seconds line", parsed[0].text)
        assertNull(parsed[1].timestampMs)
        assertEquals("Recovered line", parsed[1].text)
        assertEquals(12_340L, parsed[2].timestampMs)
        assertEquals("Good line", parsed[2].text)
    }

    @Test
    fun buildsDynamicLyricsSearchQueryAndEncodedUrl() {
        val normal = testSong("Perfect", "Ed Sheeran")
        assertEquals("Perfect Ed Sheeran lyrics", LyricsSearchHelper.buildLyricsSearchQuery(normal))
        assertEquals(
            "https://www.google.com/search?q=Perfect%20Ed%20Sheeran%20lyrics",
            LyricsSearchHelper.buildLyricsSearchUrl(normal)
        )

        val missingArtist = testSong("Perfect", "Unknown Artist")
        assertEquals("Perfect lyrics", LyricsSearchHelper.buildLyricsSearchQuery(missingArtist))
        assertEquals(
            "https://www.google.com/search?q=Perfect%20lyrics",
            LyricsSearchHelper.buildLyricsSearchUrl(missingArtist)
        )

        val special = testSong("Rock & Roll #1 (Live)", "A+B / 100%")
        val encoded = LyricsSearchHelper.buildLyricsSearchUrl(special)
        assertNotNull(encoded)
        assertTrue(encoded.contains("%26"))
        assertTrue(encoded.contains("%23"))
        assertTrue(encoded.contains("%2B"))
        assertTrue(encoded.contains("%25"))
        assertTrue(encoded.contains("%2F"))
        assertFalse(encoded.contains(" "))

        val emptyTitle = testSong("   ", "Ed Sheeran")
        assertNull(LyricsSearchHelper.buildLyricsSearchQuery(emptyTitle))
        assertNull(LyricsSearchHelper.buildLyricsSearchUrl(emptyTitle))
    }
}
