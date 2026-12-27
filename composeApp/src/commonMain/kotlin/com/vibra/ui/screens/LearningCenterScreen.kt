package com.vibra.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vibra.shared.ai.analysis.MusicAnalysisEngine
import com.vibra.shared.ai.learning.LearnedPatternRecord
import com.vibra.shared.ai.learning.LearningCenterSnapshot
import com.vibra.shared.ai.learning.PlaylistOrigin
import com.vibra.shared.ai.learning.RecommendationFeedbackAction
import com.vibra.shared.ai.learning.SelfLearningEngine
import com.vibra.shared.ai.models.AnalysisStage
import com.vibra.shared.ai.models.GenreCategory
import com.vibra.shared.ai.models.MoodCategory
import com.vibra.shared.ai.models.RecommendationItem
import com.vibra.shared.ai.playlist.SmartPlaylistGenerator
import com.vibra.shared.ai.recommendation.RecommendationEngine
import com.vibra.shared.domain.model.Song
import com.vibra.ui.components.GlassCard
import com.vibra.ui.components.SectionHeader
import com.vibra.ui.components.VibraColors
import com.vibra.ui.components.VibraFilterChip
import kotlinx.coroutines.launch

@Composable
fun LearningCenterScreen(
    allSongs: List<Song>,
    selfLearningEngine: SelfLearningEngine,
    analysisEngine: MusicAnalysisEngine,
    recommendationEngine: RecommendationEngine,
    playlistGenerator: SmartPlaylistGenerator,
    onPlaySong: (Song, List<Song>, Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    val snapshot by selfLearningEngine.snapshot.collectAsState()
    val analysisProgress by analysisEngine.progress.collectAsState()

    var statusBanner by remember { mutableStateOf<String?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var editPatternTarget by remember { mutableStateOf<LearnedPatternRecord?>(null) }
    var recommendations by remember { mutableStateOf<List<RecommendationItem>>(emptyList()) }
    var selectedSongId by remember { mutableStateOf<String?>(allSongs.firstOrNull()?.id) }
    var selectedMood by remember { mutableStateOf(MoodCategory.ENERGETIC.displayName) }
    var selectedGenre by remember { mutableStateOf(GenreCategory.POP.displayName) }
    var selectedContext by remember { mutableStateOf("Gym Mode") }
    var showSongPicker by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        selfLearningEngine.refreshSnapshot()
        recommendations = runCatching { recommendationEngine.getRecommendedTracks(limit = 8) }.getOrDefault(emptyList())
    }
    LaunchedEffect(allSongs.size) {
        if (selectedSongId == null && allSongs.isNotEmpty()) {
            selectedSongId = allSongs.first().id
        }
    }

    val selectedSong = allSongs.firstOrNull { it.id == selectedSongId }
    val contextOptions = listOf("Gym Mode", "Study Mode", "Relax Mode", "Party Mode", "Night Drive")

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header + actions
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "VIBRA Learning Center",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = VibraColors.TextPrimary
                        )
                        Text(
                            "100% offline self-learning personalization • Zero cloud uploads",
                            style = MaterialTheme.typography.labelMedium,
                            color = VibraColors.TextSecondary
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Personalize", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary, maxLines = 1, softWrap = false)
                        Switch(
                            checked = snapshot.isPersonalizationEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    selfLearningEngine.setPersonalizationEnabled(enabled)
                                    recommendations = runCatching { recommendationEngine.getRecommendedTracks(limit = 8) }.getOrDefault(emptyList())
                                    statusBanner = if (enabled) "Personalization enabled." else "Personalization disabled — using audio feature analysis."
                                }
                            }
                        )
                    }
                }

                if (!statusBanner.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(VibraColors.CardActive)
                            .border(1.dp, VibraColors.Accent, RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = VibraColors.Accent, modifier = Modifier.size(18.dp))
                            Text(statusBanner!!, style = MaterialTheme.typography.bodySmall, color = VibraColors.TextPrimary)
                        }
                        IconButton(onClick = { statusBanner = null }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = VibraColors.TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        // KPI summary strip
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                item { KpiStatCard("Corrections", snapshot.totalCorrections.toString(), Icons.Rounded.Edit) }
                item { KpiStatCard("Preferences Learned", snapshot.preferencesLearned.toString(), Icons.Rounded.AutoAwesome) }
                item { KpiStatCard("Improved Tracks", snapshot.improvedClassifications.toString(), Icons.Rounded.TrendingUp) }
                item {
                    KpiStatCard(
                        "Rec. Feedback",
                        "${snapshot.positiveFeedbackCount}+ / ${snapshot.negativeFeedbackCount}-",
                        Icons.Rounded.ThumbsUpDown
                    )
                }
            }
        }

        // Controls: Undo Last + Reset Profile
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    OutlinedButton(
                        enabled = snapshot.totalCorrections > 0,
                        onClick = {
                            scope.launch {
                                val undone = selfLearningEngine.undoLastCorrection()
                                recommendations = runCatching { recommendationEngine.getRecommendedTracks(limit = 8) }.getOrDefault(emptyList())
                                statusBanner = if (undone != null) "Undid correction for \"${undone.songTitle.ifBlank { "track" }}\"." else "No corrections to undo."
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Undo Last", maxLines = 1, softWrap = false)
                    }
                }
                item {
                    OutlinedButton(onClick = { showResetConfirm = true }) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Reset Learning Profile", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // Offline Library Analysis Card
        item {
            GlassCard {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "Offline Audio Analysis", actionText = if (analysisProgress.isRunning) "Running" else "Ready")
                    if (analysisProgress.isRunning || analysisProgress.totalCount > 0) {
                        val frac = if (analysisProgress.totalCount > 0) {
                            (analysisProgress.processedCount.toFloat() / analysisProgress.totalCount).coerceIn(0f, 1f)
                        } else 0f
                        LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth(), color = VibraColors.Accent)
                        Text(
                            "${analysisProgress.stage.name}: ${analysisProgress.processedCount}/${analysisProgress.totalCount} " +
                                "(ok=${analysisProgress.completedCount}, skip=${analysisProgress.skippedCount}, fail=${analysisProgress.failedCount}, unavail=${analysisProgress.unavailableCount})",
                            style = MaterialTheme.typography.labelMedium,
                            color = VibraColors.TextSecondary
                        )
                    } else {
                        Text(
                            "Run local metadata, audio DSP, and classification analysis across your ${allSongs.size} library tracks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = VibraColors.TextSecondary
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            Button(
                                enabled = !analysisProgress.isRunning && allSongs.isNotEmpty(),
                                onClick = {
                                    scope.launch {
                                        analysisEngine.analyzeLibrary(AnalysisStage.METADATA)
                                        val audio = analysisEngine.analyzeLibrary(AnalysisStage.AUDIO_FEATURES)
                                        val cls = analysisEngine.analyzeLibrary(AnalysisStage.CLASSIFICATION)
                                        selfLearningEngine.refreshSnapshot()
                                        recommendations = runCatching { recommendationEngine.getRecommendedTracks(limit = 8) }.getOrDefault(emptyList())
                                        statusBanner = "Analysis complete: ${audio.completedCount} analyzed, ${audio.skippedCount} cached, ${cls.completedCount} classified."
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = VibraColors.Accent)
                            ) {
                                Text("Analyze Library", maxLines = 1, softWrap = false)
                            }
                        }
                        if (analysisProgress.isRunning) {
                            item {
                                OutlinedButton(onClick = {
                                    if (analysisProgress.isPaused) analysisEngine.resume() else analysisEngine.pause()
                                }) {
                                    Text(if (analysisProgress.isPaused) "Resume" else "Pause", maxLines = 1, softWrap = false)
                                }
                            }
                            item {
                                OutlinedButton(onClick = { analysisEngine.cancel() }) {
                                    Text("Cancel", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Teach VIBRA / Correct Song Classification
        item {
            GlassCard(glowBorder = true) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Teach VIBRA This Preference",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = VibraColors.TextPrimary
                    )
                    OutlinedButton(onClick = { showSongPicker = true }) {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            selectedSong?.let { "${it.title} — ${it.artistName}" } ?: "Select a song",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false
                        )
                    }

                    Text("Mood correction", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(MoodCategory.entries) { m ->
                            VibraFilterChip(
                                label = m.displayName,
                                selected = selectedMood == m.displayName,
                                onClick = { selectedMood = m.displayName }
                            )
                        }
                    }

                    Text("Genre correction", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(GenreCategory.entries) { g ->
                            VibraFilterChip(
                                label = g.displayName,
                                selected = selectedGenre == g.displayName,
                                onClick = { selectedGenre = g.displayName }
                            )
                        }
                    }

                    Text("Playlist context", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(contextOptions) { ctx ->
                            VibraFilterChip(
                                label = ctx,
                                selected = selectedContext == ctx,
                                onClick = { selectedContext = ctx }
                            )
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            Button(
                                enabled = selectedSong != null,
                                onClick = {
                                    val song = selectedSong ?: return@Button
                                    scope.launch {
                                        selfLearningEngine.correctMood(song, selectedMood)
                                        selfLearningEngine.correctGenre(song, selectedGenre)
                                        selfLearningEngine.moveSongBetweenPlaylists(
                                            song = song,
                                            fromContext = null,
                                            toContext = selectedContext,
                                            fromOrigin = PlaylistOrigin.AI_GENERATED,
                                            toOrigin = PlaylistOrigin.AI_GENERATED
                                        )
                                        recommendations = runCatching { recommendationEngine.getRecommendedTracks(limit = 8) }.getOrDefault(emptyList())
                                        statusBanner = "Preference learned and saved."
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = VibraColors.Accent)
                            ) {
                                Text("Save Correction", maxLines = 1, softWrap = false)
                            }
                        }
                        item {
                            OutlinedButton(
                                enabled = selectedSong != null,
                                onClick = {
                                    val song = selectedSong ?: return@OutlinedButton
                                    scope.launch {
                                        selfLearningEngine.recordRemovalFromAiPlaylist(song, null, selectedContext)
                                        recommendations = runCatching { recommendationEngine.getRecommendedTracks(limit = 8) }.getOrDefault(emptyList())
                                        statusBanner = "Marked unsuitable for $selectedContext (file kept untouched)."
                                    }
                                }
                            ) {
                                Text("Reject for $selectedContext", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }

        // Generate Smart Playlists
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Generate AI Playlist", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = VibraColors.TextPrimary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(contextOptions) { preset ->
                        OutlinedButton(onClick = {
                            scope.launch {
                                val res = playlistGenerator.generateFromPreset(preset)
                                playlistGenerator.saveGeneratedPlaylist(res)
                                statusBanner = "Saved \"$preset\" (${res.tracks.size} tracks, ${res.totalDurationMs / 60_000L}m)."
                            }
                        }) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(preset, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        // Personalized Recommendations with feedback buttons
        if (recommendations.isNotEmpty()) {
            item {
                Text("Personalized Recommendations", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = VibraColors.TextPrimary)
            }
            items(recommendations, key = { it.song.id }) { rec ->
                GlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).clickable {
                            val queue = recommendations.map { it.song }
                            val idx = queue.indexOfFirst { it.id == rec.song.id }.coerceAtLeast(0)
                            onPlaySong(rec.song, queue, idx)
                        }) {
                            Text(rec.song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = VibraColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${rec.song.artistName} • Score ${(rec.score * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = VibraColors.Accent, maxLines = 1)
                            Text(rec.reason, style = MaterialTheme.typography.labelSmall, color = VibraColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = {
                            scope.launch {
                                selfLearningEngine.recordRecommendationFeedback(rec.song, RecommendationFeedbackAction.LIKE, reasonSnapshot = rec.reason)
                                recommendations = runCatching { recommendationEngine.getRecommendedTracks(limit = 8) }.getOrDefault(emptyList())
                                statusBanner = "Preference learned and saved."
                            }
                        }) {
                            Icon(Icons.Rounded.ThumbUp, contentDescription = "Like recommendation", tint = VibraColors.Accent, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = {
                            scope.launch {
                                selfLearningEngine.recordRecommendationFeedback(rec.song, RecommendationFeedbackAction.DISLIKE, reasonSnapshot = rec.reason)
                                recommendations = runCatching { recommendationEngine.getRecommendedTracks(limit = 8) }.getOrDefault(emptyList())
                                statusBanner = "Preference learned and saved."
                            }
                        }) {
                            Icon(Icons.Rounded.ThumbDown, contentDescription = "Dislike recommendation", tint = VibraColors.TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Learned Preferences
        item {
            Text("Learned Preferences (${snapshot.learnedPatterns.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = VibraColors.TextPrimary)
        }
        if (snapshot.learnedPatterns.isEmpty()) {
            item {
                Text(
                    "No patterns learned yet. Correct a song above to teach VIBRA your preferences.",
                    style = MaterialTheme.typography.bodySmall,
                    color = VibraColors.TextSecondary
                )
            }
        } else {
            items(snapshot.learnedPatterns, key = { it.patternId }) { pat ->
                GlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${pat.targetContext} • ${pat.genreLabel ?: "Any Genre"}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = VibraColors.TextPrimary
                            )
                            Text(
                                "Support: ${pat.supportCount} • Confidence: ${(pat.confidence * 100).toInt()}%" +
                                    (pat.bpmCenter?.let { " • ~${it.toInt()} BPM" } ?: "") +
                                    (pat.energyCenter?.let { " • E=${"%.2f".format(it)}" } ?: ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = VibraColors.TextSecondary
                            )
                        }
                        Switch(
                            checked = pat.isEnabled,
                            onCheckedChange = { en ->
                                scope.launch { selfLearningEngine.togglePatternEnabled(pat.patternId, en) }
                            }
                        )
                        IconButton(onClick = { editPatternTarget = pat }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit preference", tint = VibraColors.TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Recent Corrections & Learning Activity
        item {
            Text("Recently Corrected Songs (${snapshot.recentCorrections.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = VibraColors.TextPrimary)
        }
        items(snapshot.recentCorrections, key = { it.id }) { corr ->
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(corr.songTitle.ifBlank { corr.songId }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = VibraColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${corr.domain.name}: ${corr.originalValue ?: "Auto"} → ${corr.correctedValue}",
                            style = MaterialTheme.typography.labelSmall,
                            color = VibraColors.Accent
                        )
                    }
                    IconButton(onClick = {
                        scope.launch {
                            selfLearningEngine.undoCorrection(corr.id)
                            recommendations = runCatching { recommendationEngine.getRecommendedTracks(limit = 8) }.getOrDefault(emptyList())
                            statusBanner = "Undid correction."
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo correction", tint = VibraColors.TextSecondary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = {
                        scope.launch {
                            selfLearningEngine.removeCorrection(corr.id)
                            recommendations = runCatching { recommendationEngine.getRecommendedTracks(limit = 8) }.getOrDefault(emptyList())
                            statusBanner = "Removed correction."
                        }
                    }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove correction", tint = VibraColors.TextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    if (showSongPicker) {
        AlertDialog(
            onDismissRequest = { showSongPicker = false },
            title = { Text("Select Song to Correct") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(allSongs, key = { it.id }) { s ->
                        ListItem(
                            modifier = Modifier.clickable {
                                selectedSongId = s.id
                                showSongPicker = false
                            },
                            headlineContent = { Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(s.artistName, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSongPicker = false }) { Text("Close") } }
        )
    }

    val editingPat = editPatternTarget
    if (editingPat != null) {
        var ctx by remember(editingPat.patternId) { mutableStateOf(editingPat.targetContext) }
        var bpmText by remember(editingPat.patternId) { mutableStateOf(editingPat.bpmCenter?.toInt()?.toString().orEmpty()) }
        var energyText by remember(editingPat.patternId) { mutableStateOf(editingPat.energyCenter?.let { "%.2f".format(it) }.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editPatternTarget = null },
            title = { Text("Edit Learned Preference") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = ctx, onValueChange = { ctx = it }, label = { Text("Target context") }, singleLine = true)
                    OutlinedTextField(value = bpmText, onValueChange = { bpmText = it }, label = { Text("BPM center") }, singleLine = true)
                    OutlinedTextField(value = energyText, onValueChange = { energyText = it }, label = { Text("Energy center (0.0 - 1.0)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        selfLearningEngine.editLearnedPattern(
                            patternId = editingPat.patternId,
                            targetContext = ctx.ifBlank { editingPat.targetContext },
                            bpmCenter = bpmText.toFloatOrNull(),
                            energyCenter = energyText.toFloatOrNull()?.coerceIn(0f, 1f),
                            enabled = editingPat.isEnabled
                        )
                        editPatternTarget = null
                        statusBanner = "Preference learned and saved."
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editPatternTarget = null }) { Text("Cancel") } }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Reset Learning Profile?") },
            text = { Text("All learned preferences, corrections, and recommendation feedback will be cleared. Your songs, audio metadata, and personal playlists remain untouched.") },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        selfLearningEngine.resetLearningProfile()
                        recommendations = runCatching { recommendationEngine.getRecommendedTracks(limit = 8) }.getOrDefault(emptyList())
                        showResetConfirm = false
                        statusBanner = "Learning profile reset. Original music metadata preserved."
                    }
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { showResetConfirm = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun KpiStatCard(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    GlassCard(modifier = Modifier.widthIn(min = 148.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, contentDescription = null, tint = VibraColors.Accent, modifier = Modifier.size(20.dp))
            Column {
                Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = VibraColors.TextPrimary, maxLines = 1, softWrap = false)
                Text(label, style = MaterialTheme.typography.labelSmall, color = VibraColors.TextSecondary, maxLines = 1, softWrap = false)
            }
        }
    }
}
