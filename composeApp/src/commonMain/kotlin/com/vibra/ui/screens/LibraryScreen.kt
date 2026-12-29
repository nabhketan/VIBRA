package com.vibra.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vibra.shared.domain.interfaces.ScanProgress
import com.vibra.shared.domain.model.Playlist
import com.vibra.shared.domain.model.Song
import com.vibra.shared.selection.BulkActionManager
import com.vibra.shared.selection.BulkActionResult
import com.vibra.shared.selection.SelectionManager
import com.vibra.shared.selection.SelectionState
import com.vibra.ui.components.BulkActionBar
import com.vibra.ui.components.BulkAddToPlaylistDialog
import com.vibra.ui.components.BulkCreatePlaylistDialog
import com.vibra.ui.components.BulkResultBanner
import com.vibra.ui.components.ConfirmBulkDeleteDialog
import com.vibra.ui.components.ConfirmBulkRemoveDialog
import com.vibra.ui.components.DefaultVibraArtwork
import com.vibra.ui.components.GlassCard
import com.vibra.ui.components.SectionHeader
import com.vibra.ui.components.SelectionTopToolbar
import com.vibra.ui.components.SongMoreMenuButton
import com.vibra.ui.components.VibraColors
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import vibra.composeapp.generated.resources.Res
import vibra.composeapp.generated.resources.vibra_logo

enum class LibraryCategory(val label: String, val icon: ImageVector) {
    ALL_SONGS("All Songs", Icons.Rounded.MusicNote),
    FAVORITES("Liked Songs", Icons.Rounded.Favorite),
    ALBUMS("Albums", Icons.Rounded.Album),
    ARTISTS("Artists", Icons.Rounded.Person),
    FOLDERS("Downloaded", Icons.Rounded.DownloadDone),
    RECENTLY_ADDED("Recently Added", Icons.Rounded.NewReleases),
    RECENTLY_PLAYED("Recently Played", Icons.Rounded.History),
    MOST_PLAYED("Most Played", Icons.Rounded.TrendingUp)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    allSongs: List<Song>,
    recentSongs: List<Song>,
    recentlyAdded: List<Song>,
    mostPlayed: List<Song>,
    favorites: List<Song>,
    playlists: List<Playlist> = emptyList(),
    currentSongId: String?,
    scanProgress: ScanProgress,
    onPlaySong: (Song, List<Song>, Int) -> Unit,
    onPlayNext: (Song) -> Unit = {},
    onAddToQueue: (Song) -> Unit = {},
    onAddToPlaylist: (String, Song) -> Unit = { _, _ -> },
    onShareSong: (Song) -> Unit = {},
    onOpenWithSong: (Song) -> Unit = {},
    onRemoveFromLibrary: (Song) -> Unit = {},
    onToggleFavorite: (String) -> Unit,
    onScanLibrary: () -> Unit,
    onAddFolder: () -> Unit,
    selectionManager: SelectionManager? = null,
    bulkActionManager: BulkActionManager? = null,
    onOpenCreatedPlaylist: (() -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val selectionState by (selectionManager?.state?.collectAsState()
        ?: remember { mutableStateOf(SelectionState()) })
    val isBulkExecuting by (bulkActionManager?.isExecuting?.collectAsState()
        ?: remember { mutableStateOf(false) })
    var selectedCategory by remember { mutableStateOf(LibraryCategory.ALL_SONGS) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedGroupKey by remember { mutableStateOf<String?>(null) }
    var sortAlphabetical by remember { mutableStateOf(false) }

    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showRemoveConfirm by remember { mutableStateOf(false) }
    var showAddPlaylistDialog by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var bulkResult by remember { mutableStateOf<BulkActionResult?>(null) }
    var storageFilter by remember { mutableStateOf<com.vibra.shared.domain.model.SourceType?>(null) }

    val sortedAllSongs = remember(allSongs, sortAlphabetical) {
        if (sortAlphabetical) allSongs.sortedBy { it.title.lowercase() } else allSongs
    }
    val visibleSongs: List<Song> = remember(selectedCategory, selectedGroupKey, sortedAllSongs, recentSongs, recentlyAdded, mostPlayed, favorites, searchQuery, storageFilter) {
        val base = when (selectedCategory) {
            LibraryCategory.ALL_SONGS -> sortedAllSongs
            LibraryCategory.FAVORITES -> favorites
            LibraryCategory.RECENTLY_ADDED -> recentlyAdded
            LibraryCategory.RECENTLY_PLAYED -> recentSongs
            LibraryCategory.MOST_PLAYED -> mostPlayed
            LibraryCategory.ALBUMS -> if (selectedGroupKey != null) sortedAllSongs.filter { it.albumTitle == selectedGroupKey } else emptyList()
            LibraryCategory.ARTISTS -> if (selectedGroupKey != null) sortedAllSongs.filter { it.artistName == selectedGroupKey } else emptyList()
            LibraryCategory.FOLDERS -> if (selectedGroupKey != null) {
                sortedAllSongs.filter { song ->
                    val path = song.filePath
                    val sep = maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\'))
                    (if (sep > 0) path.substring(0, sep) else "Root") == selectedGroupKey
                }
            } else emptyList()
        }
        val byStorage = if (storageFilter == null) base else base.filter { it.sourceType == storageFilter }
        if (searchQuery.isBlank()) byStorage else byStorage.filter { song ->
            song.title.contains(searchQuery, ignoreCase = true) ||
            song.artistName.contains(searchQuery, ignoreCase = true) ||
            song.albumTitle.contains(searchQuery, ignoreCase = true)
        }
    }

    val listState = rememberLazyListState()
    var showTabs by remember { mutableStateOf(true) }
    var prevIndex by remember { mutableStateOf(0) }
    var prevOffset by remember { mutableStateOf(0) }

    LaunchedEffect(selectedCategory, selectedGroupKey) {
        listState.scrollToItem(0)
        showTabs = true
        prevIndex = 0
        prevOffset = 0
        selectionManager?.exitSelectionMode()
    }
    LaunchedEffect(visibleSongs) {
        if (selectionState.isSelectionMode) {
            selectionManager?.pruneUnavailable(visibleSongs.map { it.id }.toSet())
        }
    }
    LaunchedEffect(selectionState.isSelectionMode) {
        if (selectionState.isSelectionMode) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (idx, off) ->
                if (idx == 0 && off < 24) {
                    showTabs = true
                } else if (idx > prevIndex || (idx == prevIndex && off > prevOffset + 12)) {
                    showTabs = false
                } else if (idx < prevIndex || (idx == prevIndex && off < prevOffset - 12)) {
                    showTabs = true
                }
                prevIndex = idx
                prevOffset = off
            }
    }

    val spinTransition = rememberInfiniteTransition()
    val scanRotation by spinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && selectionManager != null) {
                    when {
                        event.key == Key.Escape && selectionState.isSelectionMode -> {
                            selectionManager.exitSelectionMode()
                            true
                        }
                        event.key == Key.A && event.isCtrlPressed && visibleSongs.isNotEmpty() -> {
                            selectionManager.selectAll(visibleSongs.map { it.id })
                            true
                        }
                        else -> false
                    }
                } else false
            }
    ) {
        val isWide = maxWidth >= 780.dp

        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp)) {
            if (selectionState.isSelectionMode && selectionManager != null) {
                SelectionTopToolbar(
                    selectedCount = selectionState.selectedCount,
                    totalCount = visibleSongs.size,
                    onSelectAll = { selectionManager.selectAll(visibleSongs.map { it.id }) },
                    onDeselectAll = { selectionManager.deselectAll() },
                    onClose = { selectionManager.exitSelectionMode() }
                )
            } else {
            // Row 1: Library title on left
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selectedGroupKey != null) {
                        IconButton(onClick = { selectedGroupKey = null }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = VibraColors.TextPrimary)
                        }
                    }
                    Text(
                        text = selectedGroupKey ?: "Library",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = VibraColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Search bar (replaces removed vibra logo / notification logo)
            SearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it }
            )

            Spacer(Modifier.height(8.dp))

            // Row 2: Right-aligned icon-only Add Folder & Rescan buttons (44x44, 8dp apart)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                    tooltip = { PlainTooltip { Text("Add Folder") } },
                    state = rememberTooltipState()
                ) {
                    IconButton(
                        onClick = onAddFolder,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(VibraColors.Card)
                            .border(1.dp, VibraColors.Border, RoundedCornerShape(10.dp))
                    ) {
                        Icon(
                            Icons.Rounded.CreateNewFolder,
                            contentDescription = "Add Folder",
                            tint = VibraColors.TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                TooltipBox(
                    positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                    tooltip = { PlainTooltip { Text(if (scanProgress.isScanning) "Stop Scanning" else "Rescan Library") } },
                    state = rememberTooltipState()
                ) {
                    IconButton(
                        onClick = onScanLibrary,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(VibraColors.Accent)
                    ) {
                        Icon(
                            if (scanProgress.isScanning) Icons.Rounded.Close else Icons.Rounded.Refresh,
                            contentDescription = if (scanProgress.isScanning) "Stop Scanning" else "Rescan Library",
                            tint = Color.White,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer {
                                    if (scanProgress.isScanning) rotationZ = scanRotation
                                }
                        )
                    }
                }
            }
            } // end else !isSelectionMode

            bulkResult?.let { res ->
                Spacer(Modifier.height(10.dp))
                BulkResultBanner(
                    result = res,
                    onOpenPlaylist = if (res.createdPlaylistId != null && onOpenCreatedPlaylist != null) {
                        {
                            bulkResult = null
                            onOpenCreatedPlaylist()
                        }
                    } else null,
                    onDismiss = { bulkResult = null }
                )
            }

            if (scanProgress.isScanning) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = VibraColors.Accent)
                Text(
                    "Scanning (${scanProgress.scannedCount}): ${scanProgress.currentFile ?: ""}",
                    style = MaterialTheme.typography.labelMedium,
                    color = VibraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Storage location filter chips (All / Local Laptop / Wireless Phone / Online)
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val options = listOf(
                    null to "All Storage",
                    com.vibra.shared.domain.model.SourceType.LOCAL to "Local Laptop",
                    com.vibra.shared.domain.model.SourceType.WIRELESS_PHONE to "Wireless Phone",
                    com.vibra.shared.domain.model.SourceType.ONLINE_URL to "Online"
                )
                items(options) { (type, label) ->
                    FilterChip(
                        selected = storageFilter == type,
                        onClick = { storageFilter = type },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (isWide) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    AnimatedVisibility(
                        visible = showTabs,
                        enter = expandHorizontally(tween(200)) + fadeIn(tween(200)),
                        exit = shrinkHorizontally(tween(200)) + fadeOut(tween(200))
                    ) {
                        // Inner left menu
                        Column(
                            modifier = Modifier.width(190.dp).fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LibraryCategory.entries.forEach { cat ->
                                val selected = selectedCategory == cat
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) VibraColors.CardActive else Color.Transparent)
                                        .clickable {
                                            selectedCategory = cat
                                            selectedGroupKey = null
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        cat.icon,
                                        contentDescription = null,
                                        tint = if (selected) VibraColors.Accent else VibraColors.TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        cat.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) VibraColors.TextPrimary else VibraColors.TextSecondary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        LibraryContentArea(
                            listState = listState,
                            selectedCategory = selectedCategory,
                            selectedGroupKey = selectedGroupKey,
                            onSelectGroup = { selectedGroupKey = it },
                            sortAlphabetical = sortAlphabetical,
                            onToggleSort = { sortAlphabetical = !sortAlphabetical },
                            allSongs = sortedAllSongs,
                            recentSongs = recentSongs,
                            recentlyAdded = recentlyAdded,
                            mostPlayed = mostPlayed,
                            favorites = favorites,
                            playlists = playlists,
                            currentSongId = currentSongId,
                            selectionState = selectionState,
                            onEnterSelection = if (selectionManager != null) { s -> selectionManager.enterSelectionMode(s.id) } else null,
                            onToggleSelect = if (selectionManager != null) { s -> selectionManager.toggleSelection(s.id) } else null,
                            onPlaySong = onPlaySong,
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue,
                            onAddToPlaylist = onAddToPlaylist,
                            onShareSong = onShareSong,
                            onOpenWithSong = onOpenWithSong,
                            onRemoveFromLibrary = onRemoveFromLibrary,
                            onToggleFavorite = onToggleFavorite
                        )
                    }
                }
            } else {
                AnimatedVisibility(
                    visible = showTabs,
                    enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(200)) + fadeOut(tween(200))
                ) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 12.dp)
                    ) {
                        items(LibraryCategory.entries) { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = {
                                    selectedCategory = cat
                                    selectedGroupKey = null
                                },
                                label = { Text(cat.label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LibraryContentArea(
                        listState = listState,
                        selectedCategory = selectedCategory,
                        selectedGroupKey = selectedGroupKey,
                        onSelectGroup = { selectedGroupKey = it },
                        sortAlphabetical = sortAlphabetical,
                        onToggleSort = { sortAlphabetical = !sortAlphabetical },
                        allSongs = sortedAllSongs,
                        recentSongs = recentSongs,
                        recentlyAdded = recentlyAdded,
                        mostPlayed = mostPlayed,
                        favorites = favorites,
                        playlists = playlists,
                        currentSongId = currentSongId,
                        selectionState = selectionState,
                        onEnterSelection = if (selectionManager != null) { s -> selectionManager.enterSelectionMode(s.id) } else null,
                        onToggleSelect = if (selectionManager != null) { s -> selectionManager.toggleSelection(s.id) } else null,
                        onPlaySong = onPlaySong,
                        onPlayNext = onPlayNext,
                        onAddToQueue = onAddToQueue,
                        onAddToPlaylist = onAddToPlaylist,
                        onShareSong = onShareSong,
                        onOpenWithSong = onOpenWithSong,
                        onRemoveFromLibrary = onRemoveFromLibrary,
                        onToggleFavorite = onToggleFavorite
                    )
                }
            }

            AnimatedVisibility(
                visible = selectionState.isSelectionMode && bulkActionManager != null,
                enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(180))
            ) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    BulkActionBar(
                        enabled = selectionState.hasSelection,
                        isExecuting = isBulkExecuting,
                        onDelete = { showDeleteConfirm = true },
                        onRemoveFromLibrary = { showRemoveConfirm = true },
                        onAddToPlaylist = { showAddPlaylistDialog = true },
                        onCreatePlaylist = { showCreatePlaylistDialog = true }
                    )
                }
            }
        }
    }

    if (showDeleteConfirm && bulkActionManager != null) {
        ConfirmBulkDeleteDialog(
            selectedCount = selectionState.selectedCount,
            onConfirm = {
                showDeleteConfirm = false
                scope.launch { bulkResult = bulkActionManager.deleteSelectedSongs(visibleSongs) }
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }

    if (showRemoveConfirm && bulkActionManager != null) {
        ConfirmBulkRemoveDialog(
            selectedCount = selectionState.selectedCount,
            onConfirm = {
                showRemoveConfirm = false
                scope.launch { bulkResult = bulkActionManager.removeSelectedFromLibrary(visibleSongs) }
            },
            onDismiss = { showRemoveConfirm = false }
        )
    }

    if (showAddPlaylistDialog && bulkActionManager != null) {
        BulkAddToPlaylistDialog(
            playlists = playlists,
            selectedCount = selectionState.selectedCount,
            onSelectPlaylist = { pl ->
                showAddPlaylistDialog = false
                scope.launch { bulkResult = bulkActionManager.addSelectedToPlaylist(pl.id, visibleSongs) }
            },
            onDismiss = { showAddPlaylistDialog = false }
        )
    }

    if (showCreatePlaylistDialog && bulkActionManager != null) {
        val orderedSelected = remember(selectionState.selectedTrackIds, visibleSongs) {
            val map = visibleSongs.associateBy { it.id }
            selectionState.selectedTrackIds.mapNotNull { map[it] }
        }
        BulkCreatePlaylistDialog(
            selectedSongs = orderedSelected,
            existingPlaylistNames = playlists.map { it.name }.toSet(),
            onConfirm = { name, desc, artwork ->
                showCreatePlaylistDialog = false
                scope.launch {
                    bulkResult = bulkActionManager.createPlaylistFromSelection(
                        name = name,
                        description = desc,
                        artworkUri = artwork,
                        availableSongs = visibleSongs
                    )
                }
            },
            onDismiss = { showCreatePlaylistDialog = false }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryContentArea(
    listState: LazyListState,
    selectedCategory: LibraryCategory,
    selectedGroupKey: String?,
    onSelectGroup: (String) -> Unit,
    sortAlphabetical: Boolean,
    onToggleSort: () -> Unit,
    allSongs: List<Song>,
    recentSongs: List<Song>,
    recentlyAdded: List<Song>,
    mostPlayed: List<Song>,
    favorites: List<Song>,
    playlists: List<Playlist> = emptyList(),
    currentSongId: String?,
    selectionState: SelectionState = SelectionState(),
    onEnterSelection: ((Song) -> Unit)? = null,
    onToggleSelect: ((Song) -> Unit)? = null,
    onPlaySong: (Song, List<Song>, Int) -> Unit,
    onPlayNext: (Song) -> Unit = {},
    onAddToQueue: (Song) -> Unit = {},
    onAddToPlaylist: (String, Song) -> Unit = { _, _ -> },
    onShareSong: (Song) -> Unit = {},
    onOpenWithSong: (Song) -> Unit = {},
    onRemoveFromLibrary: (Song) -> Unit = {},
    onToggleFavorite: (String) -> Unit
) {
    when (selectedCategory) {
        LibraryCategory.ALBUMS -> {
            val grouped = remember(allSongs) { allSongs.groupBy { it.albumTitle } }
            if (selectedGroupKey != null) {
                SongList(
                    songs = grouped[selectedGroupKey].orEmpty(),
                    currentSongId = currentSongId,
                    onPlaySong = onPlaySong,
                    onToggleFavorite = onToggleFavorite,
                    listState = listState,
                    playlists = playlists,
                    selectionState = selectionState,
                    onEnterSelection = onEnterSelection,
                    onToggleSelect = onToggleSelect,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onAddToPlaylist = onAddToPlaylist,
                    onShareSong = onShareSong,
                    onOpenWithSong = onOpenWithSong,
                    onRemoveFromLibrary = onRemoveFromLibrary
                )
            } else {
                GroupList(
                    groups = grouped.map { (album, list) ->
                        Triple(album, "${list.size} tracks • ${list.firstOrNull()?.artistName ?: ""}", list.firstOrNull()?.artworkUri)
                    },
                    icon = Icons.Rounded.Album,
                    listState = listState,
                    onSelect = onSelectGroup
                )
            }
        }
        LibraryCategory.ARTISTS -> {
            val grouped = remember(allSongs) { allSongs.groupBy { it.artistName } }
            if (selectedGroupKey != null) {
                SongList(
                    songs = grouped[selectedGroupKey].orEmpty(),
                    currentSongId = currentSongId,
                    onPlaySong = onPlaySong,
                    onToggleFavorite = onToggleFavorite,
                    listState = listState,
                    playlists = playlists,
                    selectionState = selectionState,
                    onEnterSelection = onEnterSelection,
                    onToggleSelect = onToggleSelect,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onAddToPlaylist = onAddToPlaylist,
                    onShareSong = onShareSong,
                    onOpenWithSong = onOpenWithSong,
                    onRemoveFromLibrary = onRemoveFromLibrary
                )
            } else {
                GroupList(
                    groups = grouped.map { (artist, list) ->
                        Triple(artist, "${list.size} tracks", list.firstOrNull()?.artworkUri)
                    },
                    icon = Icons.Rounded.Person,
                    listState = listState,
                    onSelect = onSelectGroup
                )
            }
        }
        LibraryCategory.FOLDERS -> {
            val grouped = remember(allSongs) {
                allSongs.groupBy { song ->
                    val path = song.filePath
                    val sep = maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\'))
                    if (sep > 0) path.substring(0, sep) else "Root"
                }
            }
            if (selectedGroupKey != null) {
                SongList(
                    songs = grouped[selectedGroupKey].orEmpty(),
                    currentSongId = currentSongId,
                    onPlaySong = onPlaySong,
                    onToggleFavorite = onToggleFavorite,
                    listState = listState,
                    playlists = playlists,
                    selectionState = selectionState,
                    onEnterSelection = onEnterSelection,
                    onToggleSelect = onToggleSelect,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onAddToPlaylist = onAddToPlaylist,
                    onShareSong = onShareSong,
                    onOpenWithSong = onOpenWithSong,
                    onRemoveFromLibrary = onRemoveFromLibrary
                )
            } else {
                GroupList(
                    groups = grouped.map { (folder, list) -> Triple(folder, "${list.size} tracks", null) },
                    icon = Icons.Rounded.Folder,
                    listState = listState,
                    onSelect = onSelectGroup
                )
            }
        }
        LibraryCategory.ALL_SONGS -> {
            val artists = remember(allSongs) { allSongs.groupBy { it.artistName }.entries.take(10) }
            val favPool = favorites.ifEmpty { allSongs.take(5) }
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                // Favorites 5 square covers (first is 2x2 collage with heart)
                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Favorites", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = VibraColors.TextPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                "Recent",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (!sortAlphabetical) VibraColors.TextPrimary else VibraColors.TextSecondary,
                                modifier = Modifier.clickable { if (sortAlphabetical) onToggleSort() }
                            )
                            Text(
                                "Alphabetical",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (sortAlphabetical) VibraColors.TextPrimary else VibraColors.TextSecondary,
                                modifier = Modifier.clickable { if (!sortAlphabetical) onToggleSort() }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        // First tile: 2x2 collage with heart
                        item {
                            Box(
                                modifier = Modifier
                                    .size(116.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(VibraColors.NeonGradient)
                                    .clickable { if (favPool.isNotEmpty()) onPlaySong(favPool.first(), favPool, 0) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Favorite, contentDescription = "Favorites", tint = Color.White, modifier = Modifier.size(36.dp))
                            }
                        }
                        itemsIndexed(favPool.take(4)) { idx, song ->
                            ArtworkBox(song.artworkUri, song.title, 116.dp, 10.dp)
                        }
                    }
                }

                // Artists circular avatars
                if (artists.isNotEmpty()) {
                    item {
                        SectionHeader(title = "Artists", onActionClick = { onSelectGroup(artists.first().key) })
                        Spacer(Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(artists.toList(), key = { it.key }) { (artist, list) ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.width(86.dp).clickable {
                                        if (list.isNotEmpty()) onPlaySong(list.first(), list, 0)
                                    }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(78.dp)
                                            .clip(CircleShape)
                                            .background(VibraColors.CardActive)
                                            .border(1.5.dp, VibraColors.Border, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val art = list.firstOrNull()?.artworkUri
                                        if (art != null) {
                                            AsyncImage(model = art, contentDescription = artist, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                        } else {
                                            Icon(Icons.Rounded.Person, contentDescription = null, tint = VibraColors.Accent)
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(artist, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                // Pinned Popular heading & Filter
                stickyHeader {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(VibraColors.Bg)
                            .padding(vertical = 4.dp)
                    ) {
                        SectionHeader(title = "Popular", actionText = "Filter", onActionClick = onToggleSort)
                    }
                }

                // Glowing Favorites banner
                item {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        glowBorder = true,
                        onClick = { if (favorites.isNotEmpty()) onPlaySong(favorites.first(), favorites, 0) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(VibraColors.GradientEnd.copy(alpha = 0.20f), VibraColors.GradientStart.copy(alpha = 0.14f))
                                    )
                                )
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(VibraColors.NeonGradient),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Color.White)
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Favorites", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("${favorites.size} Songs", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = VibraColors.TextSecondary)
                        }
                    }
                }

                // Tracks list
                itemsIndexed(allSongs, key = { _, s -> s.id }) { index, song ->
                    SongRowItem(
                        song = song,
                        isCurrent = song.id == currentSongId,
                        isSelectionMode = selectionState.isSelectionMode,
                        isSelected = selectionState.isSelected(song.id),
                        playlists = playlists,
                        onClick = { onPlaySong(song, allSongs, index) },
                        onLongClick = if (onEnterSelection != null && onToggleSelect != null) {
                            {
                                if (selectionState.isSelectionMode) onToggleSelect(song)
                                else onEnterSelection(song)
                            }
                        } else null,
                        onToggleSelect = if (onToggleSelect != null) { { onToggleSelect(song) } } else null,
                        onSelectMenu = onEnterSelection,
                        onPlayNext = onPlayNext,
                        onAddToQueue = onAddToQueue,
                        onAddToPlaylist = onAddToPlaylist,
                        onGoToAlbum = { onSelectGroup(it) },
                        onGoToArtist = { onSelectGroup(it) },
                        onShareSong = onShareSong,
                        onOpenWithSong = onOpenWithSong,
                        onRemoveFromLibrary = onRemoveFromLibrary,
                        onToggleFavorite = { onToggleFavorite(song.id) }
                    )
                }
            }
        }
        LibraryCategory.RECENTLY_ADDED -> SongList(
            songs = recentlyAdded, currentSongId = currentSongId, onPlaySong = onPlaySong, onToggleFavorite = onToggleFavorite, listState = listState,
            playlists = playlists, selectionState = selectionState, onEnterSelection = onEnterSelection, onToggleSelect = onToggleSelect,
            onPlayNext = onPlayNext, onAddToQueue = onAddToQueue, onAddToPlaylist = onAddToPlaylist, onShareSong = onShareSong, onOpenWithSong = onOpenWithSong, onRemoveFromLibrary = onRemoveFromLibrary
        )
        LibraryCategory.RECENTLY_PLAYED -> SongList(
            songs = recentSongs, currentSongId = currentSongId, onPlaySong = onPlaySong, onToggleFavorite = onToggleFavorite, listState = listState,
            playlists = playlists, selectionState = selectionState, onEnterSelection = onEnterSelection, onToggleSelect = onToggleSelect,
            onPlayNext = onPlayNext, onAddToQueue = onAddToQueue, onAddToPlaylist = onAddToPlaylist, onShareSong = onShareSong, onOpenWithSong = onOpenWithSong, onRemoveFromLibrary = onRemoveFromLibrary
        )
        LibraryCategory.MOST_PLAYED -> SongList(
            songs = mostPlayed, currentSongId = currentSongId, onPlaySong = onPlaySong, onToggleFavorite = onToggleFavorite, listState = listState,
            playlists = playlists, selectionState = selectionState, onEnterSelection = onEnterSelection, onToggleSelect = onToggleSelect,
            onPlayNext = onPlayNext, onAddToQueue = onAddToQueue, onAddToPlaylist = onAddToPlaylist, onShareSong = onShareSong, onOpenWithSong = onOpenWithSong, onRemoveFromLibrary = onRemoveFromLibrary
        )
        LibraryCategory.FAVORITES -> SongList(
            songs = favorites, currentSongId = currentSongId, onPlaySong = onPlaySong, onToggleFavorite = onToggleFavorite, listState = listState,
            playlists = playlists, selectionState = selectionState, onEnterSelection = onEnterSelection, onToggleSelect = onToggleSelect,
            onPlayNext = onPlayNext, onAddToQueue = onAddToQueue, onAddToPlaylist = onAddToPlaylist, onShareSong = onShareSong, onOpenWithSong = onOpenWithSong, onRemoveFromLibrary = onRemoveFromLibrary
        )
    }
}

@Composable
private fun GroupList(
    groups: List<Triple<String, String, String?>>,
    icon: ImageVector,
    listState: LazyListState = rememberLazyListState(),
    onSelect: (String) -> Unit
) {
    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(groups, key = { it.first }) { (title, subtitle, artworkUri) ->
            GlassCard(onClick = { onSelect(title) }) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(VibraColors.CardActive),
                        contentAlignment = Alignment.Center
                    ) {
                        if (artworkUri != null) {
                            AsyncImage(model = artworkUri, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Icon(icon, contentDescription = null, tint = VibraColors.Accent)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(subtitle, style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary, maxLines = 1)
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = VibraColors.TextSecondary)
                }
            }
        }
    }
}

@Composable
fun SongList(
    songs: List<Song>,
    currentSongId: String?,
    onPlaySong: (Song, List<Song>, Int) -> Unit,
    onToggleFavorite: (String) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    playlists: List<Playlist> = emptyList(),
    selectionState: SelectionState = SelectionState(),
    onEnterSelection: ((Song) -> Unit)? = null,
    onToggleSelect: ((Song) -> Unit)? = null,
    onPlayNext: (Song) -> Unit = {},
    onAddToQueue: (Song) -> Unit = {},
    onAddToPlaylist: (String, Song) -> Unit = { _, _ -> },
    onShareSong: (Song) -> Unit = {},
    onOpenWithSong: (Song) -> Unit = {},
    onRemoveFromLibrary: (Song) -> Unit = {}
) {
    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(songs, key = { _, s -> s.id }) { index, song ->
            SongRowItem(
                song = song,
                isCurrent = song.id == currentSongId,
                isSelectionMode = selectionState.isSelectionMode,
                isSelected = selectionState.isSelected(song.id),
                playlists = playlists,
                onClick = { onPlaySong(song, songs, index) },
                onLongClick = if (onEnterSelection != null && onToggleSelect != null) {
                    {
                        if (selectionState.isSelectionMode) onToggleSelect(song)
                        else onEnterSelection(song)
                    }
                } else null,
                onToggleSelect = if (onToggleSelect != null) { { onToggleSelect(song) } } else null,
                onSelectMenu = onEnterSelection,
                onPlayNext = onPlayNext,
                onAddToQueue = onAddToQueue,
                onAddToPlaylist = onAddToPlaylist,
                onShareSong = onShareSong,
                onOpenWithSong = onOpenWithSong,
                onRemoveFromLibrary = onRemoveFromLibrary,
                onToggleFavorite = { onToggleFavorite(song.id) }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRowItem(
    song: Song,
    isCurrent: Boolean,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    playlists: List<Playlist> = emptyList(),
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onToggleSelect: (() -> Unit)? = null,
    onSelectMenu: ((Song) -> Unit)? = null,
    onPlayNext: (Song) -> Unit = {},
    onAddToQueue: (Song) -> Unit = {},
    onAddToPlaylist: (String, Song) -> Unit = { _, _ -> },
    onGoToAlbum: (String) -> Unit = {},
    onGoToArtist: (String) -> Unit = {},
    onShareSong: (Song) -> Unit = {},
    onOpenWithSong: (Song) -> Unit = {},
    onRemoveFromLibrary: (Song) -> Unit = {},
    onToggleFavorite: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) VibraColors.Accent.copy(alpha = 0.16f) else VibraColors.Card,
        animationSpec = tween(160)
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) VibraColors.Accent else VibraColors.Border,
        animationSpec = tween(160)
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(
                width = if (isSelected || isCurrent) 1.5.dp else 1.dp,
                color = if (isSelected) borderColor else if (isCurrent) VibraColors.GlowStart else VibraColors.Border,
                shape = RoundedCornerShape(14.dp)
            )
            .combinedClickable(
                onClick = {
                    if (isSelectionMode) {
                        onToggleSelect?.invoke()
                    } else {
                        onClick()
                    }
                },
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = isSelectionMode,
                enter = expandHorizontally(tween(150)) + fadeIn(tween(150)),
                exit = shrinkHorizontally(tween(150)) + fadeOut(tween(150))
            ) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect?.invoke() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = VibraColors.Accent,
                        checkmarkColor = Color.White,
                        uncheckedColor = VibraColors.TextSecondary
                    ),
                    modifier = Modifier.padding(end = 6.dp)
                )
            }
            DefaultVibraArtwork(song.artworkUri, song.title, 46.dp, 8.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    song.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (isSelected || isCurrent) VibraColors.Accent else VibraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sourceLabel = when (song.sourceType) {
                    com.vibra.shared.domain.model.SourceType.WIRELESS_PHONE -> "Wireless Phone"
                    com.vibra.shared.domain.model.SourceType.LOCAL -> "Local Laptop"
                    else -> "Online"
                }
                Text(
                    "${song.artistName} • ${song.albumTitle} • $sourceLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = VibraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(formatTimeMs(song.durationMs), style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
            if (!isSelectionMode) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        if (song.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (song.isFavorite) Color(0xFFEC4899) else VibraColors.TextSecondary
                    )
                }
                SongMoreMenuButton(
                    song = song,
                    playlists = playlists,
                    onPlayNow = { onClick() },
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onToggleFavorite = { onToggleFavorite() },
                    onAddToPlaylist = onAddToPlaylist,
                    onGoToAlbum = onGoToAlbum,
                    onGoToArtist = onGoToArtist,
                    onShare = onShareSong,
                    onOpenWith = onOpenWithSong,
                    onSelect = onSelectMenu,
                    onRemoveFromLibrary = onRemoveFromLibrary
                )
            }
        }
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
