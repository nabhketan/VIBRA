package com.vibra.shared.ai.playlist

import com.vibra.shared.ai.learning.SelfLearningEngine
import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.ai.models.GeneratedPlaylistResult
import com.vibra.shared.ai.models.SmartPlaylistCriteria
import com.vibra.shared.ai.models.TrackClassificationResult
import com.vibra.shared.ai.repository.AiAudioRepository
import com.vibra.shared.domain.interfaces.MusicRepository
import com.vibra.shared.domain.interfaces.PlaylistRepository
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.abs

class SmartPlaylistGeneratorImpl(
    private val musicRepository: MusicRepository,
    private val playlistRepository: PlaylistRepository,
    private val aiAudioRepository: AiAudioRepository,
    private val selfLearningEngine: SelfLearningEngine? = null
) : SmartPlaylistGenerator {

    private val json = Json { encodeDefaults = true }

    override suspend fun generateFromPreset(presetType: String, targetDurationMs: Long?): GeneratedPlaylistResult {
        val criteria = presetCriteria(presetType, targetDurationMs)
        return generateFromCriteria(criteria)
    }

    override suspend fun generateFromCriteria(criteria: SmartPlaylistCriteria): GeneratedPlaylistResult {
        val allSongs = musicRepository.observeAllSongs().first().filter { it.isAvailable && it.id !in criteria.excludedSongIds }
        val features = aiAudioRepository.getAllAudioFeatures()
        val classes = aiAudioRepository.getAllClassifications()

        val contextName = criteria.presetType ?: criteria.title
        val scored = allSongs.mapNotNull { song ->
            val feat = features[song.id]
            val cls = classes[song.id]
            val baseScore = scoreSong(song, feat, cls, criteria)
            val adj = selfLearningEngine?.scorePersonalization(song, contextName, feat, cls)
            if (adj?.isHardRejected == true) {
                null
            } else {
                val finalScore = (baseScore + (adj?.deltaScore ?: 0f)).coerceIn(0f, 1.5f)
                if (finalScore <= 0.15f) null else Pair(song, finalScore)
            }
        }.sortedByDescending { it.second }

        // Select diverse tracks with artist variety cap and optional duration cap
        val selected = mutableListOf<Song>()
        val artistCounts = mutableMapOf<String, Int>()
        val usedIds = mutableSetOf<String>()
        var accumulatedMs = 0L
        val targetMs = criteria.targetDurationMs

        // First pass: max 2 songs per known artist for healthy variety
        for ((song, _) in scored) {
            if (song.id in usedIds) continue
            val artistKey = (song.normalizedArtist ?: song.artistName.lowercase()).trim()
            val isKnownArtist = artistKey.isNotBlank() && artistKey != "unknown artist"
            if (isKnownArtist && (artistCounts[artistKey] ?: 0) >= 2) continue
            if (targetMs != null && accumulatedMs + song.durationMs > targetMs + 240_000L && selected.size >= 3) continue
            selected += song
            usedIds += song.id
            if (isKnownArtist) artistCounts[artistKey] = (artistCounts[artistKey] ?: 0) + 1
            accumulatedMs += song.durationMs.coerceAtLeast(0L)
            if (targetMs != null && accumulatedMs >= targetMs) break
        }

        // Second pass: relax artist cap if duration target still unmet
        if (targetMs != null && accumulatedMs < targetMs) {
            for ((song, _) in scored) {
                if (song.id in usedIds) continue
                if (accumulatedMs + song.durationMs > targetMs + 240_000L && selected.size >= 3) continue
                selected += song
                usedIds += song.id
                accumulatedMs += song.durationMs.coerceAtLeast(0L)
                if (accumulatedMs >= targetMs) break
            }
        }

        val ordered = when (criteria.sortEnergyAscending) {
            true -> selected.sortedBy { features[it.id]?.energy ?: 0.5f }
            false -> selected.sortedByDescending { features[it.id]?.energy ?: 0.5f }
            null -> selected
        }

        val note = when {
            ordered.isEmpty() -> "No songs in your library matched the criteria for \"${criteria.title}\"."
            targetMs != null && accumulatedMs < targetMs ->
                "Library had ${ordered.size} matching songs (${accumulatedMs / 60_000L}m of requested ${targetMs / 60_000L}m)."
            else -> null
        }

        return GeneratedPlaylistResult(
            name = criteria.title,
            tracks = ordered,
            totalDurationMs = accumulatedMs,
            criteria = criteria,
            note = note
        )
    }

    override suspend fun saveGeneratedPlaylist(result: GeneratedPlaylistResult): String {
        val criteriaJson = json.encodeToString(result.criteria)
        val desc = buildString {
            append("AI Generated")
            result.criteria.presetType?.let { append(" • $it") }
            append(" • ${result.tracks.size} tracks • ${result.totalDurationMs / 60_000L}m")
        }
        val playlist = playlistRepository.createPlaylist(
            name = result.name,
            description = desc,
            isSmart = true,
            smartRuleJson = criteriaJson
        )
        result.tracks.forEach { song ->
            playlistRepository.addTrackToPlaylist(playlist.id, song.id)
        }
        aiAudioRepository.recordPlaylistGeneration(
            playlistId = playlist.id,
            prompt = result.criteria.rawPrompt.ifBlank { result.name },
            presetType = result.criteria.presetType,
            criteriaJson = criteriaJson,
            requestedDurationMs = result.criteria.targetDurationMs,
            actualDurationMs = result.totalDurationMs,
            trackCount = result.tracks.size
        )
        return playlist.id
    }

    private fun scoreSong(
        song: Song,
        feat: AudioFeatures?,
        cls: TrackClassificationResult?,
        c: SmartPlaylistCriteria
    ): Float {
        if (c.presetType == "Favorites Mix" && !song.isFavorite && song.playCount == 0L) return 0f

        var weightedSum = 0f
        var totalWeight = 0f

        // Energy fit
        if (c.minEnergy != null || c.maxEnergy != null) {
            val e = feat?.energy ?: return 0.1f
            val low = c.minEnergy ?: 0f
            val high = c.maxEnergy ?: 1f
            val fit = when {
                e in low..high -> 1f
                e < low -> (1f - (low - e) / 0.35f).coerceIn(0f, 1f)
                else -> (1f - (e - high) / 0.35f).coerceIn(0f, 1f)
            }
            weightedSum += fit * 0.35f
            totalWeight += 0.35f
        }

        // BPM fit
        if (c.minBpm != null || c.maxBpm != null) {
            val bpm = feat?.bpm ?: return 0.1f
            val low = c.minBpm ?: 60f
            val high = c.maxBpm ?: 190f
            val fit = when {
                bpm in low..high -> 1f
                bpm < low -> (1f - (low - bpm) / 35f).coerceIn(0f, 1f)
                else -> (1f - (bpm - high) / 35f).coerceIn(0f, 1f)
            }
            weightedSum += fit * 0.25f
            totalWeight += 0.25f
        }

        // Desired moods match
        if (c.desiredMoods.isNotEmpty()) {
            val targetSet = c.desiredMoods.map { it.lowercase() }.toSet()
            val bestMoodConf = cls?.moods
                ?.filter { it.label.lowercase() in targetSet }
                ?.maxOfOrNull { it.confidence } ?: 0f
            weightedSum += bestMoodConf * 0.30f
            totalWeight += 0.30f
        }

        // Desired genres match
        if (c.desiredGenres.isNotEmpty()) {
            val targetSet = c.desiredGenres.map { it.lowercase() }.toSet()
            val bestGenreConf = cls?.genres
                ?.filter { it.label.lowercase() in targetSet }
                ?.maxOfOrNull { it.confidence } ?: 0f
            weightedSum += bestGenreConf * 0.20f
            totalWeight += 0.20f
        }

        // Preferred artist bonus
        if (c.preferredArtists.isNotEmpty()) {
            val match = c.preferredArtists.any { song.artistName.contains(it, ignoreCase = true) }
            weightedSum += (if (match) 1f else 0.2f) * 0.15f
            totalWeight += 0.15f
        }

        // Preset-specific audio tie-breakers
        when (c.presetType) {
            "Gym Mode", "Running Mode" -> {
                val r = feat?.rhythmStrength ?: 0f
                val d = feat?.danceability ?: 0f
                weightedSum += (0.6f * r + 0.4f * d) * 0.20f
                totalWeight += 0.20f
            }
            "Study Mode" -> {
                val instr = feat?.instrumentalness ?: 0f
                val ac = feat?.acousticness ?: 0f
                weightedSum += (0.6f * instr + 0.4f * ac) * 0.25f
                totalWeight += 0.25f
            }
            "Relax Mode", "Sleep Mode" -> {
                val ac = feat?.acousticness ?: 0f
                val calm = 1f - (feat?.energy ?: 0.5f)
                weightedSum += (0.5f * ac + 0.5f * calm) * 0.25f
                totalWeight += 0.25f
            }
            "Discovery Mix" -> {
                val novelty = 1f / (1f + song.playCount.toFloat())
                weightedSum += novelty * 0.35f
                totalWeight += 0.35f
            }
            "Favorites Mix" -> {
                val favScore = (if (song.isFavorite) 0.7f else 0f) + (song.playCount.coerceAtMost(10) / 10f) * 0.3f
                weightedSum += favScore * 0.40f
                totalWeight += 0.40f
            }
            else -> {
                if (totalWeight == 0f) {
                    val base = feat?.energy ?: 0.5f
                    weightedSum += (1f - abs(base - 0.55f)).coerceIn(0f, 1f)
                    totalWeight = 1f
                }
            }
        }

        return if (totalWeight > 0f) (weightedSum / totalWeight).coerceIn(0f, 1f) else 0f
    }

    private fun presetCriteria(presetType: String, targetDurationMs: Long?): SmartPlaylistCriteria {
        val defaultDur = targetDurationMs ?: (45 * 60_000L)
        return when (presetType.lowercase()) {
            "gym mode", "gym" -> SmartPlaylistCriteria(
                title = "Gym Mode",
                presetType = "Gym Mode",
                desiredMoods = listOf("Energetic", "Motivational", "Party"),
                minEnergy = 0.62f,
                minBpm = 115f,
                targetDurationMs = defaultDur,
                activity = "workout",
                rawPrompt = "Gym Mode"
            )
            "study mode", "study" -> SmartPlaylistCriteria(
                title = "Study Mode",
                presetType = "Study Mode",
                desiredMoods = listOf("Focus", "Calm", "Relaxing"),
                maxEnergy = 0.62f,
                maxBpm = 128f,
                targetDurationMs = defaultDur,
                activity = "study",
                rawPrompt = "Study Mode"
            )
            "relax mode", "relax" -> SmartPlaylistCriteria(
                title = "Relax Mode",
                presetType = "Relax Mode",
                desiredMoods = listOf("Relaxing", "Calm", "Romantic", "Melancholic"),
                maxEnergy = 0.58f,
                maxBpm = 118f,
                targetDurationMs = defaultDur,
                activity = "relax",
                rawPrompt = "Relax Mode"
            )
            "night drive" -> SmartPlaylistCriteria(
                title = "Night Drive",
                presetType = "Night Drive",
                desiredMoods = listOf("Calm", "Melancholic", "Romantic", "Focus"),
                minEnergy = 0.35f,
                maxEnergy = 0.78f,
                minBpm = 85f,
                maxBpm = 135f,
                targetDurationMs = defaultDur,
                activity = "driving",
                rawPrompt = "Night Drive"
            )
            "party mode", "party" -> SmartPlaylistCriteria(
                title = "Party Mode",
                presetType = "Party Mode",
                desiredMoods = listOf("Party", "Energetic", "Happy"),
                minEnergy = 0.58f,
                minBpm = 105f,
                maxBpm = 150f,
                targetDurationMs = defaultDur,
                activity = "party",
                rawPrompt = "Party Mode"
            )
            "running mode", "running" -> SmartPlaylistCriteria(
                title = "Running Mode",
                presetType = "Running Mode",
                desiredMoods = listOf("Energetic", "Motivational"),
                minEnergy = 0.60f,
                minBpm = 128f,
                maxBpm = 175f,
                targetDurationMs = defaultDur,
                activity = "running",
                rawPrompt = "Running Mode"
            )
            "sleep mode", "sleep" -> SmartPlaylistCriteria(
                title = "Sleep Mode",
                presetType = "Sleep Mode",
                desiredMoods = listOf("Calm", "Relaxing", "Sad"),
                maxEnergy = 0.48f,
                maxBpm = 100f,
                targetDurationMs = defaultDur,
                activity = "sleep",
                rawPrompt = "Sleep Mode"
            )
            "discovery mix" -> SmartPlaylistCriteria(
                title = "Discovery Mix",
                presetType = "Discovery Mix",
                targetDurationMs = defaultDur,
                rawPrompt = "Discovery Mix"
            )
            "favorites mix" -> SmartPlaylistCriteria(
                title = "Favorites Mix",
                presetType = "Favorites Mix",
                targetDurationMs = defaultDur,
                rawPrompt = "Favorites Mix"
            )
            else -> SmartPlaylistCriteria(
                title = "Daily Mix",
                presetType = "Daily Mix",
                targetDurationMs = defaultDur,
                rawPrompt = presetType
            )
        }
    }
}
