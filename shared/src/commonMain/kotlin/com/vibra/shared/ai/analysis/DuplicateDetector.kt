package com.vibra.shared.ai.analysis

import com.vibra.shared.ai.models.DuplicateGroup
import com.vibra.shared.ai.models.DuplicateMatchType
import com.vibra.shared.domain.model.Song
import kotlin.math.abs

/**
 * Multi-tier duplicate detector that does not rely on song title alone:
 * 1. Exact content fingerprint match (SHA-256 chunks + file size).
 * 2. Exact normalized path match.
 * 3. Probable metadata match (normalized title + non-unknown artist + duration within +-2s).
 */
object DuplicateDetector {

    private const val DURATION_TOLERANCE_MS = 2_000L

    fun findDuplicates(songs: List<Song>): List<DuplicateGroup> {
        val groups = mutableListOf<DuplicateGroup>()
        val alreadyGroupedIds = mutableSetOf<String>()

        // 1. Exact content fingerprint duplicates
        songs.filter { !it.fileFingerprint.isNullOrBlank() && (it.fileSizeBytes ?: 0L) > 0L }
            .groupBy { "${it.fileFingerprint}:${it.fileSizeBytes}" }
            .forEach { (key, list) ->
                if (list.size > 1) {
                    val primary = pickPrimary(list)
                    groups += DuplicateGroup(
                        matchType = DuplicateMatchType.EXACT_FINGERPRINT,
                        matchKey = key,
                        songs = list,
                        primarySongId = primary.id
                    )
                    alreadyGroupedIds.addAll(list.map { it.id })
                }
            }

        // 2. Normalized path duplicates
        songs.filter { it.id !in alreadyGroupedIds }
            .groupBy { MetadataNormalizer.normalizePath(it.normalizedPath) }
            .forEach { (pathKey, list) ->
                if (list.size > 1) {
                    val primary = pickPrimary(list)
                    groups += DuplicateGroup(
                        matchType = DuplicateMatchType.NORMALIZED_PATH,
                        matchKey = pathKey,
                        songs = list,
                        primarySongId = primary.id
                    )
                    alreadyGroupedIds.addAll(list.map { it.id })
                }
            }

        // 3. Metadata similarity duplicates (must have known artist + title + comparable duration)
        val remaining = songs.filter { it.id !in alreadyGroupedIds }
        val byTitleArtist = remaining.mapNotNull { song ->
            val normTitle = song.normalizedTitle ?: MetadataNormalizer.normalizeKey(song.title)
            val normArtist = song.normalizedArtist ?: MetadataNormalizer.normalizeKey(song.artistName)
            if (normTitle.isBlank() || normArtist.isBlank() ||
                normTitle == "unknown title" || normArtist == "unknown artist"
            ) {
                null
            } else {
                "$normTitle|$normArtist" to song
            }
        }.groupBy({ it.first }, { it.second })

        byTitleArtist.forEach { (key, candidates) ->
            if (candidates.size < 2) return@forEach
            val clusters = mutableListOf<MutableList<Song>>()
            for (song in candidates) {
                val matchingCluster = clusters.firstOrNull { cluster ->
                    val rep = cluster.first()
                    if (rep.durationMs <= 0L || song.durationMs <= 0L) {
                        false // Do not merge when duration is missing
                    } else {
                        abs(rep.durationMs - song.durationMs) <= DURATION_TOLERANCE_MS
                    }
                }
                if (matchingCluster != null) {
                    matchingCluster += song
                } else {
                    clusters += mutableListOf(song)
                }
            }
            clusters.filter { it.size > 1 }.forEach { cluster ->
                val primary = pickPrimary(cluster)
                groups += DuplicateGroup(
                    matchType = DuplicateMatchType.METADATA_MATCH,
                    matchKey = key,
                    songs = cluster,
                    primarySongId = primary.id
                )
            }
        }

        return groups
    }

    private fun pickPrimary(songs: List<Song>): Song {
        return songs.sortedWith(
            compareByDescending<Song> { it.isAvailable }
                .thenByDescending { it.metadataQuality }
                .thenByDescending { it.bitrateKbps ?: 0 }
                .thenByDescending { it.playCount }
                .thenBy { it.dateAdded }
        ).first()
    }
}
