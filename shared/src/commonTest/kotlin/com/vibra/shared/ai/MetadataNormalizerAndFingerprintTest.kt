package com.vibra.shared.ai

import com.vibra.shared.ai.analysis.DuplicateDetector
import com.vibra.shared.ai.analysis.FileFingerprint
import com.vibra.shared.ai.analysis.MetadataNormalizer
import com.vibra.shared.ai.analysis.Sha256
import com.vibra.shared.ai.models.DuplicateMatchType
import com.vibra.shared.ai.models.RawTrackMetadata
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetadataNormalizerAndFingerprintTest {

    @Test
    fun sha256MatchesStandardVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            Sha256.hashHex("")
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.hashHex("abc")
        )
    }

    @Test
    fun fileFingerprintHandlesSmallAndLargeDataDeterministically() {
        val small = ByteArray(1024) { (it % 127).toByte() }
        val fp1 = FileFingerprint.compute(small.size.toLong()) { off, len ->
            small.copyOfRange(off.toInt(), (off + len).toInt())
        }
        val fp2 = FileFingerprint.compute(small.size.toLong()) { off, len ->
            small.copyOfRange(off.toInt(), (off + len).toInt())
        }
        assertEquals(fp1, fp2)

        val largeSize = 512L * 1024L
        var reads = 0
        val fpLargeA = FileFingerprint.compute(largeSize) { off, len ->
            reads++
            ByteArray(len) { i -> ((off + i) % 251).toByte() }
        }
        assertEquals(3, reads) // Only head, mid, tail chunks read

        // Mutating a byte in the middle chunk must change the fingerprint
        val midPos = (largeSize - FileFingerprint.CHUNK_SIZE_BYTES) / 2L + 10L
        val fpLargeB = FileFingerprint.compute(largeSize) { off, len ->
            ByteArray(len) { i ->
                val abs = off + i
                if (abs == midPos) 0x7F else (abs % 251).toByte()
            }
        }
        assertNotEquals(fpLargeA, fpLargeB)
    }

    @Test
    fun normalizerCleansJunkTagsAndExtractsFallbackTitle() {
        assertNull(MetadataNormalizer.cleanTag("<unknown>"))
        assertNull(MetadataNormalizer.cleanTag("  N/A  "))
        assertEquals("Rock", MetadataNormalizer.cleanGenre("(17)Rock / Alternative"))
        assertNull(MetadataNormalizer.cleanGenre("(13)"))
        assertEquals(3, MetadataNormalizer.parseTrackNumber("03/12"))
        assertEquals(2024, MetadataNormalizer.parseYear("2024-05-10"))
        assertEquals("My Favorite Song", MetadataNormalizer.titleFromPath("C:\\Music\\01 - My_Favorite_Song.mp3"))
        assertEquals("FLAC", MetadataNormalizer.detectAudioFormat(null, "track.flac", null))
        assertEquals("MP3", MetadataNormalizer.detectAudioFormat(null, "stream", "audio/mpeg"))

        val base = Song(
            id = "s1",
            title = "<unknown>",
            artistName = "<unknown>",
            albumTitle = "null",
            durationMs = 0L,
            filePath = "C:\\Music\\07. Night_Drive.m4a",
            normalizedPath = "c:\\music\\07. night_drive.m4a",
            sourceType = SourceType.LOCAL,
            dateAdded = 100L
        )
        val raw = RawTrackMetadata(
            filePath = base.filePath,
            normalizedPath = base.normalizedPath,
            title = null,
            artist = "  ",
            album = "Unknown Album",
            genre = "(17)Synthwave",
            year = 2023,
            trackNumber = 7,
            durationMs = 215_000L,
            bitrateKbps = 256,
            fileSizeBytes = 6_800_000L,
            fileFingerprint = "abc123"
        )
        val normalized = MetadataNormalizer.normalize(base, raw)
        assertEquals("Night Drive", normalized.title)
        assertEquals("Unknown Artist", normalized.artistName)
        assertEquals("Unknown Album", normalized.albumTitle)
        assertEquals("Synthwave", normalized.genre)
        assertEquals("M4A", normalized.audioFormat)
        assertEquals(7, normalized.trackNumber)
        assertTrue(normalized.metadataQualityScore in 0.5f..0.9f)
        assertTrue("artist" in normalized.missingFields)
        assertTrue("album" in normalized.missingFields)
    }

    @Test
    fun duplicateDetectorDistinguishesSameTitleDifferentArtistOrDuration() {
        val base = Song(
            id = "1",
            title = "Dreams",
            artistName = "Fleetwood",
            albumTitle = "Rumours",
            durationMs = 240_000L,
            filePath = "C:\\Music\\a.mp3",
            normalizedPath = "c:\\music\\a.mp3",
            dateAdded = 100L,
            fileSizeBytes = 1000L,
            fileFingerprint = "fp_same",
            metadataQuality = 0.8f
        )
        val movedCopy = base.copy(
            id = "2",
            filePath = "D:\\Backup\\a_copy.mp3",
            normalizedPath = "d:\\backup\\a_copy.mp3",
            metadataQuality = 0.4f
        )
        val sameTitleOtherArtist = base.copy(
            id = "3",
            artistName = "Other Band",
            filePath = "C:\\Music\\b.mp3",
            normalizedPath = "c:\\music\\b.mp3",
            fileFingerprint = "fp_other"
        )
        val sameTitleArtistDifferentDur = base.copy(
            id = "4",
            durationMs = 310_000L, // > 2s difference (e.g., remix/extended)
            filePath = "C:\\Music\\c.mp3",
            normalizedPath = "c:\\music\\c.mp3",
            fileFingerprint = "fp_remix"
        )
        val metaMatch = base.copy(
            id = "5",
            durationMs = 241_000L, // within +-2s
            filePath = "C:\\Music\\d.mp3",
            normalizedPath = "c:\\music\\d.mp3",
            fileFingerprint = "fp_reencoded",
            metadataQuality = 0.95f
        )

        val groups = DuplicateDetector.findDuplicates(
            listOf(base, movedCopy, sameTitleOtherArtist, sameTitleArtistDifferentDur, metaMatch)
        )
        val exact = groups.filter { it.matchType == DuplicateMatchType.EXACT_FINGERPRINT }
        assertEquals(1, exact.size)
        assertEquals(setOf("1", "2"), exact.first().songs.map { it.id }.toSet())
        assertEquals("1", exact.first().primarySongId)

        // Ensure same title with different artist or duration is NOT grouped
        val allGroupedIds = groups.flatMap { g -> g.songs.map { it.id } }.toSet()
        assertTrue("3" !in allGroupedIds)
        assertTrue("4" !in allGroupedIds)
    }
}
