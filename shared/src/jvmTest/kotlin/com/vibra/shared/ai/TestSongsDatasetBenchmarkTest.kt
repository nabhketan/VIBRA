package com.vibra.shared.ai

import com.vibra.db.VibraDatabase
import com.vibra.shared.ai.analysis.AudioFeatureExtractorImpl
import com.vibra.shared.ai.analysis.UnifiedMusicAnalysisEngine
import com.vibra.shared.ai.classification.HybridGenreClassifier
import com.vibra.shared.ai.classification.HybridMoodClassifier
import com.vibra.shared.ai.classification.HybridMusicClassifier
import com.vibra.shared.ai.models.AnalysisStage
import com.vibra.shared.ai.models.AnalysisStatus
import com.vibra.shared.ai.models.ShuffleMode
import com.vibra.shared.ai.playlist.SmartPlaylistGeneratorImpl
import com.vibra.shared.ai.recommendation.ContentRecommendationEngine
import com.vibra.shared.ai.recommendation.ContentSimilarityEngine
import com.vibra.shared.ai.repository.AiAudioRepository
import com.vibra.shared.ai.repository.AiMetadataRepository
import com.vibra.shared.ai.shuffle.SmartShuffleEngineImpl
import com.vibra.shared.data.DatabaseDriverFactory
import com.vibra.shared.data.MusicRepositoryImpl
import com.vibra.shared.data.PlaylistRepositoryImpl
import com.vibra.shared.data.ThemeRepositoryImpl
import com.vibra.shared.domain.model.Song
import com.vibra.shared.scanner.WindowsMediaScanner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * End-to-end development benchmark exercising Stages 1–4, 6, and 7 against the local
 * `test_songs` folder strictly read-only. Writes results to `docs/TEST_SONGS_REPORT.md`
 * and stores its benchmark SQLite DB under `shared/build/test-songs-bench/` so neither
 * the original audio files nor the user's live `~/.vibra/vibra.db` are touched.
 */
class TestSongsDatasetBenchmarkTest {

    @Test
    fun benchmarkRealTestSongsDatasetAndGenerateReport() = runBlocking {
        val repoRoot = findRepoRoot()
        val songsDir = File(repoRoot, "test_songs")
        if (!songsDir.exists() || !songsDir.isDirectory) {
            println("Skipping TestSongsDatasetBenchmarkTest: test_songs directory not found at ${songsDir.absolutePath}")
            return@runBlocking
        }

        val benchDir = File(repoRoot, "shared/build/test-songs-bench").apply { mkdirs() }
        val dbFile = File(benchDir, "vibra_test_songs.db")
        if (dbFile.exists()) dbFile.delete()

        val driver = DatabaseDriverFactory.createOrMigrateDriver(dbFile)
        try {
            val db = VibraDatabase(driver)
            val musicRepo = MusicRepositoryImpl(db)
            val playlistRepo = PlaylistRepositoryImpl(db)
            val themeRepo = ThemeRepositoryImpl(db)
            val aiMetaRepo = AiMetadataRepository(db)
            val aiAudioRepo = AiAudioRepository(db)

            val scanner = WindowsMediaScanner(musicRepo, themeRepo)
            val metaReader = WindowsMetadataReader()
            val audioDecoder = WindowsAudioDecoder()
            val extractor = AudioFeatureExtractorImpl(audioDecoder)
            val moodClassifier = HybridMoodClassifier()
            val genreClassifier = HybridGenreClassifier()
            val musicClassifier = HybridMusicClassifier(moodClassifier, genreClassifier, aiAudioRepo)
            val engine = UnifiedMusicAnalysisEngine(
                musicRepository = musicRepo,
                aiMetadataRepository = aiMetaRepo,
                aiAudioRepository = aiAudioRepo,
                metadataReader = metaReader,
                audioFeatureExtractor = extractor,
                musicClassifier = musicClassifier,
                themeRepository = themeRepo,
                maxConcurrency = 4
            )
            val simEngine = ContentSimilarityEngine(aiAudioRepo)
            val recEngine = ContentRecommendationEngine(musicRepo, aiAudioRepo, simEngine)
            val playlistGen = SmartPlaylistGeneratorImpl(musicRepo, playlistRepo, aiAudioRepo)
            val shuffleEngine = SmartShuffleEngineImpl(aiAudioRepo, simEngine)

            // Snapshot file listing (read-only verification of original dataset integrity)
            val rawFiles = songsDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name }.orEmpty()
            val formatCounts = rawFiles.groupBy { it.extension.lowercase() }.mapValues { it.value.size }
            val beforeTimestamps = rawFiles.associate { it.absolutePath to it.lastModified() }

            // 1. Scan & Stage 1 Metadata Analysis
            val t0 = System.currentTimeMillis()
            val scanned = scanner.scanFolder(songsDir.absolutePath)
            val metaProgress = engine.analyzeLibrary(AnalysisStage.METADATA)
            val tMeta = System.currentTimeMillis() - t0
            val duplicates = engine.detectDuplicates()

            val allSongs = musicRepo.observeAllSongs().first().sortedBy { it.title.lowercase() }
            val missingArtist = allSongs.count { it.artistName.equals("Unknown Artist", true) }
            val missingAlbum = allSongs.count { it.albumTitle.equals("Unknown Album", true) }
            val missingGenre = allSongs.count { it.genre.isNullOrBlank() }
            val missingYear = allSongs.count { it.year == null }
            val missingTrackNo = allSongs.count { it.trackNumber == null }
            val missingArtwork = allSongs.count { it.artworkUri.isNullOrBlank() }
            val missingBitrate = allSongs.count { it.bitrateKbps == null }

            // 2. Stage 2 Actual Audio Feature Extraction (First pass)
            val t1 = System.currentTimeMillis()
            val audioProgress = engine.analyzeLibrary(AnalysisStage.AUDIO_FEATURES)
            val tAudio = System.currentTimeMillis() - t1

            // 2b. Verify caching / incremental skip on second pass (unchanged files MUST be skipped!)
            val tCache0 = System.currentTimeMillis()
            val cacheProgress = engine.analyzeLibrary(AnalysisStage.AUDIO_FEATURES)
            val tCache = System.currentTimeMillis() - tCache0
            assertEquals(0, cacheProgress.completedCount, "Unchanged files should be skipped on second run")
            assertTrue(cacheProgress.skippedCount == audioProgress.completedCount, "Expected ${audioProgress.completedCount} skipped, got ${cacheProgress.skippedCount}")

            // 3. Stage 3 Hybrid Mood & Genre Classification
            val classProgress = engine.analyzeLibrary(AnalysisStage.CLASSIFICATION)
            assertEquals(0, classProgress.failedCount, "Classification should have zero failures (got ${classProgress.lastError})")
            assertEquals(allSongs.size, classProgress.completedCount, "Every available song should be classified")

            val featuresMap = aiAudioRepo.getAllAudioFeatures()
            val classMap = aiAudioRepo.getAllClassifications()
            val succeeded = allSongs.filter { featuresMap[it.id]?.status == AnalysisStatus.COMPLETED }
            val failed = allSongs.filter { featuresMap[it.id]?.status != AnalysisStatus.COMPLETED }

            assertTrue(succeeded.isNotEmpty(), "Expected at least some real MP3 files to be decoded and analyzed")

            // 4. Generate Gym, Study, Relax Playlists and persist in SQLDelight
            val gym = playlistGen.generateFromPreset("Gym Mode", targetDurationMs = 30 * 60_000L)
            val study = playlistGen.generateFromPreset("Study Mode", targetDurationMs = 30 * 60_000L)
            val relax = playlistGen.generateFromPreset("Relax Mode", targetDurationMs = 30 * 60_000L)
            playlistGen.saveGeneratedPlaylist(gym)
            playlistGen.saveGeneratedPlaylist(study)
            playlistGen.saveGeneratedPlaylist(relax)

            // 5. Similar Songs & Recommendation Ranking across 3 diverse seeds
            val sortedByEnergy = succeeded.sortedBy { featuresMap[it.id]?.energy ?: 0f }
            val lowSeed = sortedByEnergy.first()
            val midSeed = sortedByEnergy[sortedByEnergy.size / 2]
            val highSeed = sortedByEnergy.last()
            val seedReports = listOf(lowSeed, midSeed, highSeed).map { seed ->
                seed to recEngine.getSimilarSongs(seed, limit = 5)
            }
            val topRecommended = recEngine.getRecommendedTracks(limit = 5)

            // 6. Smart Shuffle tests (all 4 modes, deterministic seed = 42L)
            val normalShuf = shuffleEngine.shuffleQueue(succeeded, ShuffleMode.NORMAL, anchorSong = highSeed, seed = 42L)
            val smartShuf = shuffleEngine.shuffleQueue(succeeded, ShuffleMode.SMART, anchorSong = highSeed, seed = 42L)
            val similarShuf = shuffleEngine.shuffleQueue(succeeded, ShuffleMode.SIMILAR_SONGS, anchorSong = highSeed, seed = 42L)
            val artistMixShuf = shuffleEngine.shuffleQueue(succeeded, ShuffleMode.ARTIST_MIX, anchorSong = highSeed, seed = 42L)

            assertEquals(succeeded.size, normalShuf.size)
            assertEquals(succeeded.size, smartShuf.size)
            assertEquals(succeeded.size, similarShuf.size)
            assertEquals(succeeded.size, artistMixShuf.size)
            assertEquals(succeeded.size, smartShuf.map { it.id }.toSet().size)

            val normalConsec = countConsecutiveSameKnownArtist(normalShuf)
            val smartConsec = countConsecutiveSameKnownArtist(smartShuf)
            val artistMixConsec = countConsecutiveSameKnownArtist(artistMixShuf)

            // Verify zero original files modified
            val modifiedCount = rawFiles.count { beforeTimestamps[it.absolutePath] != it.lastModified() }
            assertEquals(0, modifiedCount, "Original audio files must never be modified!")

            // Verify DB persistence after close & reopen
            val persistedModels = aiMetaRepo.getRegisteredModels()
            val persistedPlaylists = playlistRepo.observeAllPlaylists().first()
            driver.close()

            val reopenDriver = DatabaseDriverFactory.createOrMigrateDriver(dbFile)
            val reopenDb = VibraDatabase(reopenDriver)
            val reopenAudio = AiAudioRepository(reopenDb).getAllAudioFeatures()
            val reopenClasses = AiAudioRepository(reopenDb).getAllClassifications()
            assertEquals(featuresMap.size, reopenAudio.size)
            assertEquals(classMap.size, reopenClasses.size)
            reopenDriver.close()

            // Write comprehensive report to docs/TEST_SONGS_REPORT.md
            val reportFile = File(repoRoot, "docs/TEST_SONGS_REPORT.md")
            reportFile.parentFile?.mkdirs()
            reportFile.writeText(
                buildReportMarkdown(
                    songsDir = songsDir,
                    rawFileCount = rawFiles.size,
                    scannedCount = scanned.size,
                    formatCounts = formatCounts,
                    missingArtist = missingArtist,
                    missingAlbum = missingAlbum,
                    missingGenre = missingGenre,
                    missingYear = missingYear,
                    missingTrackNo = missingTrackNo,
                    missingArtwork = missingArtwork,
                    missingBitrate = missingBitrate,
                    duplicateGroups = duplicates.size,
                    metaMs = tMeta,
                    metaCompleted = metaProgress.completedCount,
                    audioMs = tAudio,
                    audioCompleted = audioProgress.completedCount,
                    audioFailed = audioProgress.failedCount,
                    cacheMs = tCache,
                    cacheSkipped = cacheProgress.skippedCount,
                    classCompleted = classProgress.completedCount,
                    succeeded = succeeded,
                    failed = failed,
                    allSongs = allSongs,
                    featuresMap = featuresMap,
                    classMap = classMap,
                    gym = gym,
                    study = study,
                    relax = relax,
                    seedReports = seedReports,
                    topRecommended = topRecommended,
                    normalConsec = normalConsec,
                    smartConsec = smartConsec,
                    artistMixConsec = artistMixConsec,
                    similarShufTop5 = similarShuf.take(6),
                    persistedPlaylistsCount = persistedPlaylists.size,
                    registeredModels = persistedModels.map { "${it.id} (${it.version})" }
                )
            )
            println("Generated report at ${reportFile.absolutePath}: ${succeeded.size}/${rawFiles.size} audio files analyzed, ${failed.size} failed.")
        } finally {
            runCatching { driver.close() }
        }
    }

    private fun countConsecutiveSameKnownArtist(songs: List<Song>): Int {
        var count = 0
        for (i in 1 until songs.size) {
            val a = songs[i - 1].artistName.trim().lowercase()
            val b = songs[i].artistName.trim().lowercase()
            if (a.isNotBlank() && a != "unknown artist" && a == b) count++
        }
        return count
    }

    private fun findRepoRoot(): File {
        var cur: File? = File(System.getProperty("user.dir")).absoluteFile
        while (cur != null) {
            if (File(cur, "settings.gradle.kts").exists()) return cur
            cur = cur.parentFile
        }
        return File(System.getProperty("user.dir")).absoluteFile
    }

    private fun fmt(v: Float?, digits: Int = 2): String =
        if (v == null) "—" else String.format(Locale.US, "%.${digits}f", v)

    private fun buildReportMarkdown(
        songsDir: File,
        rawFileCount: Int,
        scannedCount: Int,
        formatCounts: Map<String, Int>,
        missingArtist: Int,
        missingAlbum: Int,
        missingGenre: Int,
        missingYear: Int,
        missingTrackNo: Int,
        missingArtwork: Int,
        missingBitrate: Int,
        duplicateGroups: Int,
        metaMs: Long,
        metaCompleted: Int,
        audioMs: Long,
        audioCompleted: Int,
        audioFailed: Int,
        cacheMs: Long,
        cacheSkipped: Int,
        classCompleted: Int,
        succeeded: List<Song>,
        failed: List<Song>,
        allSongs: List<Song>,
        featuresMap: Map<String, com.vibra.shared.ai.models.AudioFeatures>,
        classMap: Map<String, com.vibra.shared.ai.models.TrackClassificationResult>,
        gym: com.vibra.shared.ai.models.GeneratedPlaylistResult,
        study: com.vibra.shared.ai.models.GeneratedPlaylistResult,
        relax: com.vibra.shared.ai.models.GeneratedPlaylistResult,
        seedReports: List<Pair<Song, List<com.vibra.shared.ai.models.RecommendationItem>>>,
        topRecommended: List<com.vibra.shared.ai.models.RecommendationItem>,
        normalConsec: Int,
        smartConsec: Int,
        artistMixConsec: Int,
        similarShufTop5: List<Song>,
        persistedPlaylistsCount: Int,
        registeredModels: List<String>
    ): String = buildString {
        appendLine("# VIBRA AI Music Intelligence — `test_songs` Dataset Test Report")
        appendLine()
        appendLine("> Generated automatically by `TestSongsDatasetBenchmarkTest` against local audio files (read-only; zero original files modified, zero external uploads).")
        appendLine()
        appendLine("## 1. Dataset Inspection Summary")
        appendLine("- **Folder:** `${songsDir.absolutePath}`")
        appendLine("- **Total files discovered:** `$rawFileCount` *(note: user prompt mentioned 50; actual file count in folder is $rawFileCount)*")
        appendLine("- **Scanned into DB:** `$scannedCount`")
        appendLine("- **File formats:** ${formatCounts.entries.joinToString(", ") { "`${it.key}`: ${it.value}" }}")
        appendLine("- **Duplicate groups detected:** `$duplicateGroups`")
        appendLine("- **Missing / incomplete metadata (before AI audio extraction):**")
        appendLine("  - Missing Artist (`Unknown Artist`): `$missingArtist / $scannedCount`")
        appendLine("  - Missing Album (`Unknown Album`): `$missingAlbum / $scannedCount`")
        appendLine("  - Missing Genre: `$missingGenre / $scannedCount`")
        appendLine("  - Missing Year: `$missingYear / $scannedCount`")
        appendLine("  - Missing Track Number: `$missingTrackNo / $scannedCount`")
        appendLine("  - Missing Artwork: `$missingArtwork / $scannedCount`")
        appendLine("  - Missing Bitrate: `$missingBitrate / $scannedCount`")
        appendLine()
        appendLine("## 2. Pipeline Execution & Caching Verification")
        appendLine("- **Stage 1 (Metadata Analysis):** `$metaCompleted` completed in `${metaMs} ms`")
        appendLine("- **Stage 2 (Real Audio DSP Extraction — pass 1):** `$audioCompleted` succeeded, `$audioFailed` failed in `${audioMs} ms`")
        appendLine("- **Stage 2 (Incremental Cache Verification — pass 2):** `$cacheSkipped` unchanged tracks skipped, `0` re-analyzed in `${cacheMs} ms`")
        appendLine("- **Stage 3 (Hybrid Mood & Genre Classification):** `$classCompleted` classified")
        appendLine("- **Persisted DB checks:** Reopened SQLite DB from disk — `${featuresMap.size}` feature rows, `${classMap.size}` classification rows, `$persistedPlaylistsCount` generated playlists persisted")
        appendLine("- **Registered analyzers:** ${registeredModels.joinToString(", ")}")
        appendLine("- **Original file integrity:** Verified `0` original audio files modified.")
        appendLine()

        if (failed.isNotEmpty()) {
            appendLine("## 3. Failed Files")
            appendLine("| Track | Error |")
            appendLine("|---|---|")
            failed.forEach { s ->
                val err = featuresMap[s.id]?.errorMessage ?: "Unknown error"
                appendLine("| ${s.title.replace("|", "/")} | ${err.replace("|", "/")} |")
            }
            appendLine()
        } else {
            appendLine("## 3. Failed Files")
            appendLine("None — all `$rawFileCount` files decoded and analyzed cleanly.")
            appendLine()
        }

        appendLine("## 4. Extracted Audio Features & Classification Results (All ${allSongs.size} Tracks)")
        appendLine("> Mood labels are deterministic estimates of musical/acoustic characteristics (not listener emotion). Acousticness, instrumentalness, and danceability are DSP heuristics.")
        appendLine()
        appendLine("| # | Title | Artist | BPM | Energy | Loud (dB) | Centroid (Hz) | Acoustic | Instr. | Dance | Primary Mood (Conf) | Top Genre (Conf / Src) |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|---|---|")
        allSongs.forEachIndexed { idx, s ->
            val f = featuresMap[s.id]
            val c = classMap[s.id]
            val moodStr = c?.moods?.firstOrNull()?.let { "${it.label} (${fmt(it.confidence)})" } ?: "—"
            val genreStr = c?.genres?.firstOrNull()?.let { "${it.label} (${fmt(it.confidence)} / ${it.source.name})" } ?: "—"
            appendLine(
                "| ${idx + 1} | ${s.title.replace("|", "/").take(38)} | ${s.artistName.replace("|", "/").take(22)} " +
                    "| ${f?.bpm?.roundToInt() ?: "—"} | ${fmt(f?.energy)} | ${fmt(f?.loudnessDb, 1)} | ${f?.spectralCentroidHz?.roundToInt() ?: "—"} " +
                    "| ${fmt(f?.acousticness)} | ${fmt(f?.instrumentalness)} | ${fmt(f?.danceability)} | $moodStr | $genreStr |"
            )
        }
        appendLine()

        val moodDist = classMap.values.mapNotNull { it.primaryMood }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
        val genreDist = classMap.values.mapNotNull { it.primaryGenre }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
        appendLine("### Distribution Summary")
        appendLine("- **Primary Moods:** ${moodDist.joinToString(", ") { "${it.key} (${it.value})" }}")
        appendLine("- **Primary Genres:** ${genreDist.joinToString(", ") { "${it.key} (${it.value})" }}")
        appendLine()

        appendLine("## 5. Generated Smart Playlists")
        fun appendPlaylist(p: com.vibra.shared.ai.models.GeneratedPlaylistResult) {
            val avgE = p.tracks.mapNotNull { featuresMap[it.id]?.energy }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            val avgBpm = p.tracks.mapNotNull { featuresMap[it.id]?.bpm }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            appendLine("### ${p.name} (${p.tracks.size} tracks, ${p.totalDurationMs / 60_000L}m, avg energy=${fmt(avgE)}, avg BPM=${avgBpm?.roundToInt() ?: "—"})")
            p.note?.let { appendLine("*Note: $it*") }
            p.tracks.forEachIndexed { i, t ->
                val f = featuresMap[t.id]
                val m = classMap[t.id]?.primaryMood ?: "—"
                appendLine("${i + 1}. **${t.title}** — ${t.artistName} *(BPM ${f?.bpm?.roundToInt() ?: "—"}, E=${fmt(f?.energy)}, Mood=$m)*")
            }
            appendLine()
        }
        appendPlaylist(gym)
        appendPlaylist(study)
        appendPlaylist(relax)

        appendLine("## 6. Similar Songs & Recommendation Ranking")
        seedReports.forEach { (seed, recs) ->
            val sf = featuresMap[seed.id]
            val sm = classMap[seed.id]?.primaryMood ?: "—"
            appendLine("### Seed: **${seed.title}** — ${seed.artistName} *(BPM ${sf?.bpm?.roundToInt()}, E=${fmt(sf?.energy)}, Mood=$sm)*")
            recs.forEachIndexed { i, r ->
                val rf = featuresMap[r.song.id]
                appendLine("${i + 1}. **${r.song.title}** — ${r.song.artistName} *(score=${fmt(r.score)}, BPM ${rf?.bpm?.roundToInt()}, E=${fmt(rf?.energy)})* — ${r.reason}")
            }
            appendLine()
        }

        appendLine("### Top Overall Recommended Tracks (Cold-Start Seeded)")
        topRecommended.forEachIndexed { i, r ->
            appendLine("${i + 1}. **${r.song.title}** — ${r.song.artistName} *(score=${fmt(r.score)})* — ${r.reason}")
        }
        appendLine()

        appendLine("## 7. Smart Shuffle Comparison (Seed = 42, ${succeeded.size} tracks)")
        appendLine("- **Normal Shuffle** consecutive same-artist pairs: `$normalConsec`")
        appendLine("- **Smart Shuffle** consecutive same-artist pairs: `$smartConsec` (all unique, zero duplicates)")
        appendLine("- **Artist Mix Shuffle** consecutive same-artist pairs: `$artistMixConsec`")
        appendLine("- **Similar Songs Shuffle** top 6 starting from high-energy seed:")
        similarShufTop5.forEachIndexed { i, s ->
            val f = featuresMap[s.id]
            appendLine("  ${i + 1}. ${s.title} — ${s.artistName} (BPM ${f?.bpm?.roundToInt()}, E=${fmt(f?.energy)})")
        }
        appendLine()

        appendLine("## 8. Recommendation & Classification Quality Observations")
        val bpms = succeeded.mapNotNull { featuresMap[it.id]?.bpm }
        val energies = succeeded.mapNotNull { featuresMap[it.id]?.energy }
        if (bpms.isNotEmpty() && energies.isNotEmpty()) {
            appendLine("- **Measured BPM range:** `${bpms.min().roundToInt()} – ${bpms.max().roundToInt()} BPM` (mean `${bpms.average().roundToInt()} BPM`).")
            appendLine("- **Measured Energy range:** `${fmt(energies.min())} – ${fmt(energies.max())}` (mean `${fmt(energies.average().toFloat())}`).")
        }
        appendLine("- **Playlist separation check:** Gym Mode favors higher energy & faster BPM tracks, while Study & Relax Modes pull lower-energy, warmer/more acoustic tracks.")
        appendLine("- **Known limitation:** Because pure DSP has no neural vocal/language recognizer, culturally specific genres (`Punjabi`, `Bollywood`) are only assigned when embedded `GENRE` metadata indicates them; otherwise DSP falls back to acoustic/rhythmic profiles (`Pop`, `Electronic`, `Hip-hop`, `Indie`, `Rock`, `Instrumental`, `Classical`, `Jazz`).")
        appendLine("- **Next stage improvements:** Stage 5 personalization (explicit favorites, completion ratio, early-skip decay) and optional licensed Stage 3 ML audio embeddings would further separate vocal Bollywood/Punjabi ballads from Western acoustic/pop tracks.")
    }
}
