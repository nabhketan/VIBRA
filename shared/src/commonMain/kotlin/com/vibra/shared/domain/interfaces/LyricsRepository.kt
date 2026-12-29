package com.vibra.shared.domain.interfaces

import com.vibra.shared.domain.model.LyricsData
import com.vibra.shared.domain.model.LyricsFormat
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.Flow

interface LyricsRepository {
    fun observeLyricsForSong(songId: String): Flow<LyricsData?>
    suspend fun getLyricsForSong(songId: String): LyricsData?
    suspend fun saveLyrics(songId: String, format: LyricsFormat, content: String, source: String = "MANUAL")
    suspend fun saveSyncedLrc(
        songId: String,
        lrcContent: String,
        filePath: String? = null,
        source: String = "LRC_CREATOR"
    ): Result<LyricsData>
    suspend fun importLrcContent(songId: String, lrcContent: String)
    suspend fun fetchOnlineLyrics(song: Song): LyricsData?
    suspend fun deleteLyrics(songId: String)
}
