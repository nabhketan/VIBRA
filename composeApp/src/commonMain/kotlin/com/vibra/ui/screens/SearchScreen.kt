package com.vibra.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibra.shared.domain.interfaces.PlaylistRepository
import com.vibra.shared.domain.model.Playlist
import com.vibra.shared.domain.model.Song
import com.vibra.shared.online.DirectUrlProvider
import com.vibra.shared.online.InternetArchiveProvider
import com.vibra.shared.online.OnlineMusicRepository
import com.vibra.ui.components.GlassCard
import com.vibra.ui.components.VibraColors

private data class BrowseCategory(
    val title: String,
    val icon: ImageVector,
    val gradient: List<Color>
)

@Composable
fun SearchScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    allSongs: List<Song>,
    currentSongId: String?,
    recentSongs: List<Song>,
    playlists: List<Playlist>,
    playlistRepository: PlaylistRepository,
    directUrlProvider: DirectUrlProvider,
    internetArchiveProvider: InternetArchiveProvider,
    onlineMusicRepository: OnlineMusicRepository,
    isListeningForVoice: Boolean = false,
    voiceStatusMessage: String? = null,
    onDismissVoiceStatus: () -> Unit = {},
    onVoiceSearch: () -> Unit,
    onPlaySong: (Song, List<Song>, Int) -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) }
    val recentChips = remember { mutableStateListOf("Pop", "Electronic & Synth", "Hip-Hop", "Lo-Fi Beats", "Chill", "Rock", "Focus") }

    val categories = remember {
        listOf(
            BrowseCategory("Pop", Icons.Rounded.MusicNote, listOf(Color(0xFF42A4F0), Color(0xFFEC4899), Color(0xFFFB923C))),
            BrowseCategory("Electronic & Synth", Icons.Rounded.GraphicEq, listOf(Color(0xFF8B4FE8), Color(0xFF3DD6C0))),
            BrowseCategory("Lo-Fi Beats", Icons.Rounded.Headphones, listOf(Color(0xFF4338CA), Color(0xFFA66BE8))),
            BrowseCategory("Chill", Icons.Rounded.Nightlight, listOf(Color(0xFF0284C7), Color(0xFF3DD6C0))),
            BrowseCategory("Hip-Hop", Icons.Rounded.Mic, listOf(Color(0xFF222C34), Color(0xFFD97706))),
            BrowseCategory("Rock", Icons.Rounded.Bolt, listOf(Color(0xFF222C34), Color(0xFFE11D48))),
            BrowseCategory("Workout", Icons.Rounded.FitnessCenter, listOf(Color(0xFFEF4444), Color(0xFFFACC15))),
            BrowseCategory("Focus", Icons.Rounded.CenterFocusStrong, listOf(Color(0xFF334155), Color(0xFF64748B)))
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 780.dp

        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp)) {
            // Centered glowing pill search bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isWide) 64.dp else 0.dp)
                    .shadow(12.dp, RoundedCornerShape(999.dp), ambientColor = VibraColors.GlowStart.copy(alpha = 0.25f))
                    .clip(RoundedCornerShape(999.dp))
                    .background(VibraColors.Card)
                    .border(1.5.dp, VibraColors.GlowGradient, RoundedCornerShape(999.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = VibraColors.TextSecondary)
                    Spacer(Modifier.width(12.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text("Search songs, artists, albums…", color = VibraColors.TextSecondary)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = onQueryChange,
                            singleLine = true,
                            textStyle = TextStyle(color = VibraColors.TextPrimary, fontSize = 15.sp),
                            cursorBrush = SolidColor(VibraColors.Accent),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = VibraColors.TextSecondary)
                        }
                    }
                    IconButton(onClick = onVoiceSearch, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Rounded.Mic,
                            contentDescription = "Voice Search",
                            tint = if (isListeningForVoice) VibraColors.Accent else VibraColors.TextSecondary
                        )
                    }
                }
            }

            if (isListeningForVoice) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isWide) 64.dp else 0.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(VibraColors.CardActive)
                        .border(1.dp, VibraColors.Accent, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = VibraColors.Accent, modifier = Modifier.size(18.dp))
                    Text(
                        "Listening… Speak a song, artist, or album",
                        style = MaterialTheme.typography.bodySmall,
                        color = VibraColors.TextPrimary
                    )
                }
            } else if (!voiceStatusMessage.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isWide) 64.dp else 0.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(VibraColors.Card)
                        .border(1.dp, VibraColors.Border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.MicOff, contentDescription = null, tint = Color(0xFFFFA73A), modifier = Modifier.size(18.dp))
                        Text(
                            voiceStatusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = VibraColors.TextPrimary
                        )
                    }
                    IconButton(onClick = onDismissVoiceStatus, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = VibraColors.TextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(selected = selectedTab == 0, onClick = { selectedTab = 0 }, label = { Text("Local Library") })
                FilterChip(selected = selectedTab == 1, onClick = { selectedTab = 1 }, label = { Text("Online Music & URLs") })
            }

            Spacer(Modifier.height(14.dp))

            if (selectedTab == 1) {
                OnlineMusicScreen(
                    directUrlProvider = directUrlProvider,
                    internetArchiveProvider = internetArchiveProvider,
                    onlineMusicRepository = onlineMusicRepository,
                    playlistRepository = playlistRepository,
                    playlists = playlists,
                    recentOnlineSongs = recentSongs,
                    onPlaySong = onPlaySong
                )
                return@Column
            }

            if (query.isBlank()) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    item {
                        Text("Recent Searches", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(recentChips) { chip ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(VibraColors.Card)
                                        .border(1.dp, VibraColors.Border, RoundedCornerShape(999.dp))
                                        .clickable { onQueryChange(chip) }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    Text(chip, style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                                }
                            }
                        }
                    }

                    item {
                        Text("Browse All Categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(10.dp))
                        LazyVerticalGrid(
                            columns = if (isWide) GridCells.Fixed(4) else GridCells.Fixed(2),
                            modifier = Modifier.fillMaxWidth().height(if (isWide) 195.dp else 380.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(categories) { cat ->
                                Box(
                                    modifier = Modifier
                                        .height(88.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Brush.linearGradient(cat.gradient))
                                        .clickable { onQueryChange(cat.title.substringBefore(" ")) }
                                        .padding(12.dp)
                                ) {
                                    Icon(
                                        cat.icon,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.22f),
                                        modifier = Modifier.size(56.dp).align(Alignment.BottomEnd)
                                    )
                                    Column(verticalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxHeight()) {
                                        Icon(cat.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        Text(cat.title, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    // Bottom: Live Trending Search Suggestions beside Featured Artist Spotlight
                    item {
                        val spotlight = allSongs.firstOrNull()
                        val suggestions = allSongs.take(4)
                        if (isWide) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                Column(modifier = Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Live Trending Search Suggestions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    if (suggestions.isEmpty()) {
                                        listOf("Discover Weekly", "Electronic & Synth", "Lo-Fi Beats", "Chill Mix").forEach { s ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth().clickable { onQueryChange(s) }.padding(vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Rounded.Search, contentDescription = null, tint = VibraColors.TextSecondary, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(10.dp))
                                                Text(s, style = MaterialTheme.typography.bodyMedium, color = VibraColors.TextSecondary)
                                            }
                                        }
                                    } else {
                                        suggestions.forEachIndexed { idx, song ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth().clickable { onPlaySong(song, allSongs, idx) }.padding(vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Rounded.Search, contentDescription = null, tint = VibraColors.TextSecondary, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(10.dp))
                                                Text("${song.title} — ${song.artistName}", style = MaterialTheme.typography.bodyMedium, color = VibraColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Featured Artist Spotlight", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    GlassCard(
                                        modifier = Modifier.fillMaxWidth().height(130.dp),
                                        onClick = { if (spotlight != null) onPlaySong(spotlight, allSongs, 0) }
                                    ) {
                                        Row(modifier = Modifier.fillMaxSize().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                            ArtworkBox(spotlight?.artworkUri, spotlight?.artistName ?: "Artist", 96.dp, 12.dp)
                                            Column {
                                                Text(spotlight?.artistName ?: "VIBRA Spotlight", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                                Text(spotlight?.albumTitle ?: "Scan library to feature your top artist", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                val filtered = remember(query, allSongs) {
                    allSongs.filter {
                        it.title.contains(query, ignoreCase = true) ||
                            it.artistName.contains(query, ignoreCase = true) ||
                            it.albumTitle.contains(query, ignoreCase = true) ||
                            (it.genre?.contains(query, ignoreCase = true) == true)
                    }
                }
                if (filtered.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No local tracks match \"$query\". Try Online Music & URLs.", color = VibraColors.TextSecondary)
                    }
                } else {
                    SongList(
                        songs = filtered,
                        currentSongId = currentSongId,
                        onPlaySong = onPlaySong,
                        onToggleFavorite = {}
                    )
                }
            }
        }
    }
}
