package com.vibra.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.vibra.shared.domain.model.Playlist
import com.vibra.shared.domain.model.Song
import com.vibra.ui.components.DefaultVibraArtwork
import com.vibra.ui.components.FlowingNeonWaveCanvas
import com.vibra.ui.components.GlassCard
import com.vibra.ui.components.SectionHeader
import com.vibra.ui.components.SongMoreMenuButton
import com.vibra.ui.components.VibraColors

@Composable
fun HomeScreen(
    allSongs: List<Song>,
    recentSongs: List<Song>,
    recentlyAdded: List<Song>,
    favorites: List<Song>,
    playlists: List<Playlist>,
    onPlaySong: (Song, List<Song>, Int) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onAddToPlaylist: (String, Song) -> Unit,
    onGoToAlbum: (String) -> Unit,
    onGoToArtist: (String) -> Unit,
    onRemoveFromLibrary: (Song) -> Unit,
    onShareSong: (Song) -> Unit = {},
    onOpenWithSong: (Song) -> Unit = {},
    onScanLibrary: () -> Unit,
    onOpenLibrary: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var showHeroBanner by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }

    val albumsGrouped = remember(allSongs) { allSongs.groupBy { it.albumTitle }.entries.toList() }
    val artistsGrouped = remember(allSongs) { allSongs.groupBy { it.artistName }.entries.toList() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 860.dp

        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp)) {
            // Top Bar: search bar (replaces removed vibra logo / notification logo)
            SearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it }
            )
            Spacer(Modifier.height(18.dp))
            if (isWide) {
                val filteredSongs = remember(searchQuery, allSongs) {
                    allSongs.filter { song ->
                        song.title.contains(searchQuery, ignoreCase = true) ||
                        song.artistName.contains(searchQuery, ignoreCase = true) ||
                        song.albumTitle.contains(searchQuery, ignoreCase = true)
                    }
                }
                Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    // Left Main Column: Today's Fresh Beats + Recently Played + Curated Mixes
                    LazyColumn(
                        modifier = Modifier.weight(1.75f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(22.dp)
                    ) {
                        if (showHeroBanner) {
                            item {
                                FreshBeatsHeroCard(
                                    songCount = allSongs.size,
                                    onPlayNow = {
                                        if (allSongs.isNotEmpty()) {
                                            val shuffled = allSongs.shuffled()
                                            onPlaySong(shuffled.first(), shuffled, 0)
                                        } else {
                                            onScanLibrary()
                                        }
                                    },
                                    onShare = {
                                        clipboard.setText(AnnotatedString("Listening on VIBRA (${allSongs.size} tracks)"))
                                    },
                                    onClose = { showHeroBanner = false }
                                )
                            }
                        }

                        if (recentSongs.isNotEmpty() || filteredSongs.isNotEmpty()) {
                            item {
                                SectionHeader(title = "Recently Played", onActionClick = onOpenLibrary)
                                Spacer(Modifier.height(10.dp))
                                val displayList = recentSongs.ifEmpty { filteredSongs.take(8) }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    itemsIndexed(displayList.take(8)) { idx, song ->
                                        Column(
                                            modifier = Modifier.width(136.dp).clickable { onPlaySong(song, displayList, idx) }
                                        ) {
                                            DefaultVibraArtwork(song.artworkUri, song.title, 136.dp, 10.dp)
                                            Spacer(Modifier.height(8.dp))
                                            Text(song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = VibraColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(song.albumTitle, style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }

                        if (recentlyAdded.isNotEmpty() || playlists.isNotEmpty()) {
                            item {
                                SectionHeader(title = "Curated Mixes", onActionClick = onOpenLibrary)
                                Spacer(Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    itemsIndexed(filteredSongs.take(8)) { _, album ->
                                        val albumTracks = filteredSongs.filter { it.albumTitle == album.albumTitle }
                                        Column(
                                            modifier = Modifier.width(136.dp).clickable {
                                                if (albumTracks.isNotEmpty()) onPlaySong(albumTracks.first(), albumTracks, 0)
                                            }
                                        ) {
                                            DefaultVibraArtwork(albumTracks.firstOrNull()?.artworkUri, album.albumTitle, 136.dp, 10.dp)
                                            Spacer(Modifier.height(8.dp))
                                            Text(album.albumTitle, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = VibraColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${albumTracks.size} Songs", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }

                        if (allSongs.isEmpty() && filteredSongs.isEmpty()) {
                            item {
                                GlassCard(modifier = Modifier.fillMaxWidth(), onClick = onScanLibrary) {
                                    Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = VibraColors.Accent)
                                        Text("No tracks scanned yet. Click here to scan your Music folders.", color = VibraColors.TextSecondary)
                                    }
                                }
                            }
                        } else if (filteredSongs.isEmpty()) {
                            item {
                                GlassCard(modifier = Modifier.fillMaxWidth(), onClick = onScanLibrary) {
                                    Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Icon(Icons.Rounded.Search, contentDescription = null, tint = VibraColors.Accent)
                                        Text("No tracks match \"${searchQuery}\". Try adjusting your search.", color = VibraColors.TextSecondary)
                                    }
                                }
                            }
                        }
                    }

                    // Right Column: Quick Picks list + Quick Picks cards + Top Artists
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        if (allSongs.isNotEmpty()) {
                            item {
                                SectionHeader(title = "Quick Picks", onActionClick = onOpenLibrary)
                                Spacer(Modifier.height(8.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    allSongs.take(3).forEachIndexed { idx, song ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { onPlaySong(song, allSongs, idx) }
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            DefaultVibraArtwork(song.artworkUri, song.title, 44.dp, 8.dp)
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = VibraColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(song.artistName, style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            SongMoreMenuButton(
                                                song = song,
                                                playlists = playlists,
                                                onPlayNow = { onPlaySong(it, allSongs, idx) },
                                                onPlayNext = onPlayNext,
                                                onAddToQueue = onAddToQueue,
                                                onToggleFavorite = onToggleFavorite,
                                                onAddToPlaylist = onAddToPlaylist,
                                                onGoToAlbum = onGoToAlbum,
                                                onGoToArtist = onGoToArtist,
                                                onShare = onShareSong,
                                                onOpenWith = onOpenWithSong,
                                                onRemoveFromLibrary = onRemoveFromLibrary
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (favorites.isNotEmpty() || recentlyAdded.size > 3) {
                            val cardPicks = favorites.ifEmpty { recentlyAdded.drop(3) }.take(2)
                            item {
                                SectionHeader(title = "Quick Picks", onActionClick = onOpenLibrary)
                                Spacer(Modifier.height(8.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    cardPicks.forEachIndexed { idx, song ->
                                        GlassCard(onClick = { onPlaySong(song, cardPicks, idx) }) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                DefaultVibraArtwork(song.artworkUri, song.title, 46.dp, 8.dp)
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(song.artistName, style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (artistsGrouped.isNotEmpty()) {
                            item {
                                SectionHeader(title = "Top Artists", onActionClick = onOpenLibrary)
                                Spacer(Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    itemsIndexed(artistsGrouped.take(6)) { _, (artist, tracks) ->
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.width(72.dp).clickable { onGoToArtist(artist) }
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(62.dp)
                                                    .clip(CircleShape)
                                                    .background(VibraColors.CardActive)
                                                    .border(1.dp, VibraColors.Border, CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                val art = tracks.firstOrNull()?.artworkUri
                                                if (art != null) {
                                                    AsyncImage(model = art, contentDescription = artist, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                                } else {
                                                    Icon(Icons.Rounded.Person, contentDescription = null, tint = VibraColors.Accent)
                                                }
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            Text(artist, style = MaterialTheme.typography.labelSmall, color = VibraColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Phone layout: stacked column
                val filteredSongs = remember(searchQuery, allSongs) {
                    allSongs.filter { song ->
                        song.title.contains(searchQuery, ignoreCase = true) ||
                        song.artistName.contains(searchQuery, ignoreCase = true) ||
                        song.albumTitle.contains(searchQuery, ignoreCase = true)
                    }
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    if (showHeroBanner) {
                        item {
                            FreshBeatsHeroCard(
                                songCount = allSongs.size,
                                onPlayNow = {
                                    if (allSongs.isNotEmpty()) {
                                        val shuffled = allSongs.shuffled()
                                        onPlaySong(shuffled.first(), shuffled, 0)
                                    } else onScanLibrary()
                                },
                                onShare = { clipboard.setText(AnnotatedString("Listening on VIBRA")) },
                                onClose = { showHeroBanner = false }
                            )
                        }
                    }
                    if (recentSongs.isNotEmpty()) {
                        item {
                            SectionHeader(title = "Recently Played", onActionClick = onOpenLibrary)
                            Spacer(Modifier.height(8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                itemsIndexed(recentSongs.take(8)) { idx, song ->
                                    Column(modifier = Modifier.width(126.dp).clickable { onPlaySong(song, recentSongs, idx) }) {
                                        DefaultVibraArtwork(song.artworkUri, song.title, 126.dp, 10.dp)
                                        Spacer(Modifier.height(6.dp))
                                        Text(song.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                    if (allSongs.isNotEmpty()) {
                        item { SectionHeader(title = "Quick Picks", onActionClick = onOpenLibrary) }
                        itemsIndexed(allSongs.take(6)) { idx, song ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { onPlaySong(song, allSongs, idx) }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                DefaultVibraArtwork(song.artworkUri, song.title, 46.dp, 8.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(song.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(song.artistName, style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary, maxLines = 1)
                                }
                                SongMoreMenuButton(
                                    song = song,
                                    playlists = playlists,
                                    onPlayNow = { onPlaySong(it, allSongs, idx) },
                                    onPlayNext = onPlayNext,
                                    onAddToQueue = onAddToQueue,
                                    onToggleFavorite = onToggleFavorite,
                                    onAddToPlaylist = onAddToPlaylist,
                                    onGoToAlbum = onGoToAlbum,
                                    onGoToArtist = onGoToArtist,
                                    onShare = onShareSong,
                                    onOpenWith = onOpenWithSong,
                                    onRemoveFromLibrary = onRemoveFromLibrary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FreshBeatsHeroCard(
    songCount: Int,
    onPlayNow: () -> Unit,
    onShare: () -> Unit,
    onClose: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth().heightIn(min = 190.dp), cornerRadius = 14.dp, glowBorder = true) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 190.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xFF1A2238), Color(0xFF281F4A), Color(0xFF182234))
                    )
                )
        ) {
            FlowingNeonWaveCanvas(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxWidth(0.55f)
                    .height(160.dp)
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 16.dp, end = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(
                    onClick = onShare,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.4f))
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = "Share", tint = Color.White, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.4f))
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 190.dp)
                    .padding(start = 22.dp, top = 22.dp, bottom = 22.dp, end = 128.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Today's Fresh Beats",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Fresh picks and new beats for your day.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFB8C4D4)
                    )
                }

                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = onPlayNow,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = VibraColors.Accent)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (songCount > 0) "Play Now" else "Scan Music", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun ArtworkBox(
    artworkUri: String?,
    contentDescription: String,
    size: androidx.compose.ui.unit.Dp,
    cornerRadius: androidx.compose.ui.unit.Dp
) {
    DefaultVibraArtwork(
        artworkUri = artworkUri,
        contentDescription = contentDescription,
        size = size,
        cornerRadius = cornerRadius
    )
}

@Composable
fun SearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onVoiceSearch: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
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
            if (onVoiceSearch != null) {
                IconButton(onClick = onVoiceSearch, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Mic, contentDescription = "Voice Search", tint = VibraColors.Accent)
                }
            }
        }
    }
}
