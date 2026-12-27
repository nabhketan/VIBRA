package com.vibra.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vibra.shared.domain.interfaces.AudioPlayer
import com.vibra.shared.domain.interfaces.DeviceMediaScanner
import com.vibra.shared.domain.interfaces.LyricsRepository
import com.vibra.shared.domain.interfaces.MusicRepository
import com.vibra.shared.domain.interfaces.PlaylistRepository
import com.vibra.shared.domain.interfaces.ScanProgress
import com.vibra.shared.domain.interfaces.ThemeRepository
import com.vibra.shared.domain.interfaces.WidgetController
import com.vibra.shared.platform.PlatformActions
import com.vibra.shared.domain.model.PlaybackState
import com.vibra.shared.domain.model.Playlist
import com.vibra.shared.domain.model.RepeatMode
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.ThemePreset
import com.vibra.shared.domain.model.WidgetState
import com.vibra.shared.online.DirectUrlProvider
import com.vibra.shared.online.InternetArchiveProvider
import com.vibra.shared.online.OnlineMusicRepository
import com.vibra.shared.player.PlaybackStateRestorer
import com.vibra.shared.player.SleepTimerController
import com.vibra.shared.stats.ListeningSessionTracker
import com.vibra.shared.stats.StatisticsRepository
import com.vibra.shared.theme.ArtworkPaletteExtractor
import com.vibra.shared.theme.DynamicPalette
import com.vibra.shared.visualizer.AudioVisualizer
import com.vibra.ui.components.AddFolderAndDevicesDialog
import com.vibra.ui.components.DefaultVibraArtwork
import com.vibra.ui.components.EmbeddedAudioVisualizer
import com.vibra.ui.components.EmbeddedLyricsView
import com.vibra.ui.components.EqualizerDialog
import com.vibra.ui.components.QueueDialog
import com.vibra.ui.components.SidebarWaveformLogo
import com.vibra.ui.components.SongMoreMenuButton
import com.vibra.ui.components.VibraColors
import com.vibra.ui.navigation.VibraDestination
import com.vibra.ui.screens.HomeScreen
import com.vibra.ui.screens.LibraryScreen
import com.vibra.ui.screens.OnlineMusicScreen
import com.vibra.ui.screens.PlaylistsScreen
import com.vibra.ui.screens.SearchScreen
import com.vibra.ui.screens.SettingsScreen
import com.vibra.ui.screens.StatisticsScreen
import com.vibra.ui.theme.VibraTheme
import org.jetbrains.compose.resources.painterResource
import vibra.composeapp.generated.resources.Res
import vibra.composeapp.generated.resources.vibra_logo
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

sealed class VoiceSearchEvent {
    data object Listening : VoiceSearchEvent()
    data class Success(val text: String) : VoiceSearchEvent()
    data class Error(val message: String) : VoiceSearchEvent()
}

@Composable
fun VibraApp(
    onRequestPermissions: (() -> Unit)? = null,
    onRequestAudioPermission: (() -> Unit)? = null,
    onVoiceSearch: (((VoiceSearchEvent) -> Unit) -> Unit)? = null,
    onEnterPip: (() -> Unit)? = null,
    onRequestOverlayPermission: (() -> Unit)? = null,
    onPickFolder: (((String) -> Unit) -> Unit)? = null
) {
    val audioPlayer: AudioPlayer = koinInject()
    val musicRepository: MusicRepository = koinInject()
    val playlistRepository: PlaylistRepository = koinInject()
    val themeRepository: ThemeRepository = koinInject()
    val mediaScanner: DeviceMediaScanner = koinInject()
    val lyricsRepository: LyricsRepository = koinInject()
    val sleepTimer: SleepTimerController = koinInject()
    val playbackRestorer: PlaybackStateRestorer = koinInject()
    val directUrlProvider: DirectUrlProvider = koinInject()
    val internetArchiveProvider: InternetArchiveProvider = koinInject()
    val onlineMusicRepository: OnlineMusicRepository = koinInject()
    val paletteExtractor: ArtworkPaletteExtractor = koinInject()
    val widgetController: WidgetController = koinInject()
    val audioVisualizer: AudioVisualizer = koinInject()
    val statisticsRepository: StatisticsRepository = koinInject()
    val sessionTracker: ListeningSessionTracker = koinInject()
    val platformActions: PlatformActions = koinInject()
    val selectionManager: com.vibra.shared.selection.SelectionManager = koinInject()
    val bulkActionManager: com.vibra.shared.selection.BulkActionManager = koinInject()

    var sidebarCollapsed by remember { mutableStateOf(false) }
    var eqBandsDb by remember { mutableStateOf(List(10) { 0f }) }
    var crossfadeMs by remember { mutableStateOf(0) }
    var gaplessEnabled by remember { mutableStateOf(true) }
    var normalizationEnabled by remember { mutableStateOf(false) }
    var audioBoosterEnabled by remember { mutableStateOf(false) }
    var audioBoosterPercent by remember { mutableStateOf(100) }

    LaunchedEffect(Unit) {
        playbackRestorer.startObservingAndRestore()
        sessionTracker.startTracking()
        val savedBoostEnabled = themeRepository.getSetting("audio_booster_enabled") == "true"
        val savedBoostPercent = (themeRepository.getSetting("audio_booster_percent")?.toIntOrNull() ?: 100).coerceIn(100, 600)
        audioBoosterEnabled = savedBoostEnabled
        audioBoosterPercent = savedBoostPercent
        audioPlayer.setVolumeBoost(if (savedBoostEnabled) savedBoostPercent else 100)
        sidebarCollapsed = themeRepository.getSetting("sidebar_collapsed") == "true"
        val savedEq = themeRepository.getSetting("eq_bands_db")
        if (!savedEq.isNullOrBlank()) {
            val parsed = savedEq.split(",").mapNotNull { it.toFloatOrNull() }
            if (parsed.size == 10) {
                eqBandsDb = parsed
                audioPlayer.setEqualizerBands(parsed)
            }
        }
        val savedCrossfade = themeRepository.getSetting("crossfade_ms")?.toIntOrNull() ?: 0
        crossfadeMs = savedCrossfade.coerceIn(0, 12000)
        audioPlayer.setCrossfadeDurationMs(crossfadeMs)
        val savedGapless = themeRepository.getSetting("gapless_enabled") != "false"
        gaplessEnabled = savedGapless
        audioPlayer.setGaplessEnabled(savedGapless)
        val savedNorm = themeRepository.getSetting("normalization_enabled") == "true"
        normalizationEnabled = savedNorm
        audioPlayer.setAudioNormalizationEnabled(savedNorm)
    }

    val isOnline by platformActions.isOnline.collectAsState()

    val activePreset by themeRepository.observeActivePreset().collectAsState(
        initial = ThemePreset(
            id = "dynamic_album_art",
            name = "Dynamic Album Art",
            mode = com.vibra.shared.domain.model.ThemeMode.DYNAMIC_ALBUM_ART
        )
    )
    val presets by themeRepository.observePresets().collectAsState(initial = emptyList())
    val playbackState by audioPlayer.playbackState.collectAsState()
    val allSongs by musicRepository.observeAllSongs().collectAsState(initial = emptyList())
    val recentSongs by musicRepository.observeRecentlyPlayed(15).collectAsState(initial = emptyList())
    val recentlyAdded by musicRepository.observeRecentlyAdded(15).collectAsState(initial = emptyList())
    val mostPlayed by musicRepository.observeMostPlayed(30).collectAsState(initial = emptyList())
    val favorites by musicRepository.observeFavorites().collectAsState(initial = emptyList())
    val playlists by playlistRepository.observeAllPlaylists().collectAsState(initial = emptyList())
    val scanProgress by mediaScanner.scanProgress.collectAsState(initial = ScanProgress())

    var currentDestination by remember { mutableStateOf(VibraDestination.HOME) }
    LaunchedEffect(currentDestination) {
        if (currentDestination != VibraDestination.LIBRARY) {
            selectionManager.exitSelectionMode()
        }
    }
    var showNowPlaying by remember { mutableStateOf(false) }
    var showQueueDialog by remember { mutableStateOf(false) }
    var showEqualizerDialog by remember { mutableStateOf(false) }
    var showAddFolderDialog by remember { mutableStateOf(false) }
    var showVoiceFallbackDialog by remember { mutableStateOf(false) }
    var watchedFolders by remember { mutableStateOf<List<String>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var isListeningForVoice by remember { mutableStateOf(false) }
    var voiceStatusMessage by remember { mutableStateOf<String?>(null) }
    val sleepRemainingMs by sleepTimer.remainingMs.collectAsState()
    val sleepEndOfTrack by sleepTimer.endOfTrackEnabled.collectAsState()
    val scope = rememberCoroutineScope()
    var dynamicPalette by remember { mutableStateOf<DynamicPalette?>(null) }

    LaunchedEffect(playbackState.currentSong?.artworkUri) {
        dynamicPalette = paletteExtractor.extractPalette(playbackState.currentSong?.artworkUri)
    }

    LaunchedEffect(playbackState.currentSong, playbackState.isPlaying, activePreset, dynamicPalette) {
        val song = playbackState.currentSong
        val accentHex = dynamicPalette?.let { "#%08X".format(it.accentArgb) } ?: activePreset.accentColorHex
        val bgHex = dynamicPalette?.let { "#%08X".format(it.darkBackgroundArgb) } ?: activePreset.backgroundHex
        widgetController.updateWidget(
            WidgetState(
                songTitle = song?.title ?: "Not Playing",
                artistName = song?.artistName ?: "VIBRA",
                artworkUri = song?.artworkUri,
                isPlaying = playbackState.isPlaying,
                accentColorHex = accentHex,
                backgroundColorHex = bgHex
            )
        )
    }

    VibraTheme(preset = activePreset) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground
        ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize()
        ) {
            val isDesktopLayout = maxWidth >= 840.dp
            val sidebarWidth by animateDpAsState(if (sidebarCollapsed) 76.dp else 200.dp)

            if (isDesktopLayout) {
                // Desktop / Tablet adaptive layout
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        // Collapsible Left Sidebar
                        Row(modifier = Modifier.fillMaxHeight()) {
                            Column(
                                modifier = Modifier
                                    .width(sidebarWidth)
                                    .fillMaxHeight()
                                    .background(VibraColors.Sidebar)
                                    .padding(horizontal = 12.dp, vertical = 18.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = if (sidebarCollapsed) Arrangement.Center else Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)
                                    ) {
                                        if (!sidebarCollapsed) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                SidebarWaveformLogo(modifier = Modifier.size(30.dp, 22.dp))
                                                Text(
                                                    "VIBRA",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = VibraColors.TextPrimary,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                sidebarCollapsed = !sidebarCollapsed
                                                scope.launch {
                                                    themeRepository.setSetting("sidebar_collapsed", sidebarCollapsed.toString())
                                                }
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                if (sidebarCollapsed) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft,
                                                contentDescription = if (sidebarCollapsed) "Expand sidebar" else "Collapse sidebar",
                                                tint = VibraColors.TextSecondary
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    listOf(
                                        VibraDestination.HOME to "Home",
                                        VibraDestination.SEARCH to "Search",
                                        VibraDestination.LIBRARY to "Library",
                                        VibraDestination.PLAYLISTS to "Playlists",
                                        VibraDestination.LEARNING to "Learning",
                                        VibraDestination.STATS to "Stats",
                                        VibraDestination.SETTINGS to "Settings"
                                    ).forEach { (dest, label) ->
                                        val selected = currentDestination == dest
                                        SidebarNavItem(
                                            icon = dest.icon,
                                            label = label,
                                            selected = selected,
                                            collapsed = sidebarCollapsed,
                                            onClick = {
                                                currentDestination = dest
                                            }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(VibraColors.Border))
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                if (!isOnline) {
                                    OfflineBanner(onRetry = { platformActions.refreshNetworkStatus() })
                                }
                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    MainContent(
                                        destination = currentDestination,
                                        allSongs = allSongs,
                                        recentSongs = recentSongs,
                                        recentlyAdded = recentlyAdded,
                                        mostPlayed = mostPlayed,
                                        favorites = favorites,
                                        playlists = playlists,
                                        playlistRepository = playlistRepository,
                                        directUrlProvider = directUrlProvider,
                                        internetArchiveProvider = internetArchiveProvider,
                                        onlineMusicRepository = onlineMusicRepository,
                                        playbackState = playbackState,
                                        scanProgress = scanProgress,
                                        searchQuery = searchQuery,
                                        onSearchQueryChange = { searchQuery = it },
                                        activePreset = activePreset,
                                        themeRepository = themeRepository,
                                        widgetController = widgetController,
                                        statisticsRepository = statisticsRepository,
                                        eqBandsDb = eqBandsDb,
                                        crossfadeMs = crossfadeMs,
                                        gaplessEnabled = gaplessEnabled,
                                        normalizationEnabled = normalizationEnabled,
                                        audioBoosterEnabled = audioBoosterEnabled,
                                        audioBoosterPercent = audioBoosterPercent,
                                        onApplyEqBands = { bands ->
                                            eqBandsDb = bands
                                            audioPlayer.setEqualizerBands(bands)
                                            scope.launch {
                                                themeRepository.setSetting("eq_bands_db", bands.joinToString(","))
                                            }
                                        },
                                        onCrossfadeChange = { ms ->
                                            crossfadeMs = ms
                                            audioPlayer.setCrossfadeDurationMs(ms)
                                            scope.launch { themeRepository.setSetting("crossfade_ms", ms.toString()) }
                                        },
                                        onGaplessChange = { en ->
                                            gaplessEnabled = en
                                            audioPlayer.setGaplessEnabled(en)
                                            scope.launch { themeRepository.setSetting("gapless_enabled", en.toString()) }
                                        },
                                        onNormalizationChange = { en ->
                                            normalizationEnabled = en
                                            audioPlayer.setAudioNormalizationEnabled(en)
                                            scope.launch { themeRepository.setSetting("normalization_enabled", en.toString()) }
                                        },
                                        onAudioBoosterEnabledChange = { en ->
                                            audioBoosterEnabled = en
                                            audioPlayer.setVolumeBoost(if (en) audioBoosterPercent else 100)
                                            scope.launch { themeRepository.setSetting("audio_booster_enabled", en.toString()) }
                                        },
                                        onAudioBoosterPercentChange = { percent ->
                                            val clamped = percent.coerceIn(100, 600)
                                            audioBoosterPercent = clamped
                                            if (audioBoosterEnabled) {
                                                audioPlayer.setVolumeBoost(clamped)
                                            }
                                            scope.launch { themeRepository.setSetting("audio_booster_percent", clamped.toString()) }
                                        },
                                        onRequestOverlayPermission = onRequestOverlayPermission,
                                        onNavigateToLibrary = { currentDestination = VibraDestination.LIBRARY },
                                        onOpenPlaylists = { currentDestination = VibraDestination.PLAYLISTS },
                                        isListeningForVoice = isListeningForVoice,
                                        voiceStatusMessage = voiceStatusMessage,
                                        onDismissVoiceStatus = { voiceStatusMessage = null },
                                        onVoiceSearch = {
                                            if (!isOnline) {
                                                isListeningForVoice = false
                                                voiceStatusMessage = "No internet connection. Connect to the internet for voice search."
                                            } else if (onVoiceSearch != null) {
                                                onVoiceSearch { event ->
                                                    when (event) {
                                                        VoiceSearchEvent.Listening -> {
                                                            isListeningForVoice = true
                                                            voiceStatusMessage = null
                                                        }
                                                        is VoiceSearchEvent.Success -> {
                                                            isListeningForVoice = false
                                                            voiceStatusMessage = null
                                                            searchQuery = event.text
                                                            currentDestination = VibraDestination.SEARCH
                                                        }
                                                        is VoiceSearchEvent.Error -> {
                                                            isListeningForVoice = false
                                                            voiceStatusMessage = event.message
                                                        }
                                                    }
                                                }
                                            } else {
                                                voiceStatusMessage = "Voice search is unavailable on desktop. Please type your search query."
                                            }
                                        },
                                        onPlayNext = { song -> audioPlayer.addToQueue(song) },
                                        onAddToQueue = { song -> audioPlayer.addToQueue(song) },
                                        onAddToPlaylist = { plId, song -> scope.launch { playlistRepository.addTrackToPlaylist(plId, song.id) } },
                                        onShareSong = { song -> platformActions.shareSong(song) },
                                        onOpenWithSong = { song -> platformActions.openWithSong(song) },
                                        onRemoveFromLibrary = { song -> scope.launch { musicRepository.deleteSong(song.id) } },
                                        onPlaySong = { song, queue, idx ->
                                            scope.launch {
                                                audioPlayer.playSong(song, queue, idx)
                                                musicRepository.recordPlayback(song.id, 0L)
                                            }
                                        },
                                        onToggleFavorite = { songId ->
                                            scope.launch { musicRepository.toggleFavorite(songId) }
                                        },
                                        onScanLibrary = {
                                            if (scanProgress.isScanning) {
                                                scope.launch { mediaScanner.cancelScan() }
                                            } else {
                                                onRequestPermissions?.invoke()
                                                scope.launch { mediaScanner.scanDefaultLocations() }
                                            }
                                        },
                                        onAddFolder = {
                                            scope.launch {
                                                watchedFolders = mediaScanner.getWatchedFolders()
                                                showAddFolderDialog = true
                                            }
                                        },
                                        onCreatePlaylist = { name ->
                                            scope.launch { playlistRepository.createPlaylist(name) }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    DesktopPlayerBar(
                        state = playbackState,
                        onTogglePlay = {
                            scope.launch {
                                if (playbackState.currentSong == null && allSongs.isNotEmpty()) {
                                    val pool = if (playbackState.isShuffleEnabled) allSongs.shuffled() else allSongs
                                    audioPlayer.playSong(pool.first(), pool, 0)
                                } else {
                                    audioPlayer.togglePlayPause()
                                }
                            }
                        },
                        onNext = { scope.launch { audioPlayer.skipToNext() } },
                        onPrevious = { scope.launch { audioPlayer.skipToPrevious() } },
                        onSeek = { pos -> scope.launch { audioPlayer.seekTo(pos) } },
                        onVolumeChange = { audioPlayer.setVolume(it) },
                        onToggleShuffle = { audioPlayer.setShuffleEnabled(!playbackState.isShuffleEnabled) },
                        onCycleRepeat = {
                            val next = when (playbackState.repeatMode) {
                                RepeatMode.OFF -> RepeatMode.ALL
                                RepeatMode.ALL -> RepeatMode.ONE
                                RepeatMode.ONE -> RepeatMode.OFF
                            }
                            audioPlayer.setRepeatMode(next)
                        },
                        onOpenQueue = { showQueueDialog = true },
                        onOpenSecondPanel = { scope.launch { widgetController.requestWidgetPinOrShow() } },
                        onExpandNowPlaying = { showNowPlaying = true }
                    )
                }
            } else {
                // Mobile adaptive layout
                val drawerState = rememberDrawerState(DrawerValue.Closed)
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        // Hamburger (three parallel lines) at top-left; nav options display under it
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Rounded.Menu, contentDescription = "Menu", tint = VibraColors.TextPrimary)
                            }
                            Text(
                                text = currentDestination.label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = VibraColors.TextPrimary
                            )
                        }
                    },
                    bottomBar = {
                        Column {
                            if (playbackState.currentSong != null) {
                                MobileMiniPlayer(
                                    state = playbackState,
                                    onTogglePlay = { scope.launch { audioPlayer.togglePlayPause() } },
                                    onNext = { scope.launch { audioPlayer.skipToNext() } },
                                    onClick = { showNowPlaying = true }
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    ModalNavigationDrawer(
                        drawerState = drawerState,
                        drawerContent = {
                            ModalDrawerSheet {
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    "VIBRA",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = VibraColors.TextPrimary,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                                )
                                HorizontalDivider(color = VibraColors.Border)
                                VibraDestination.entries.forEach { dest ->
                                    NavigationDrawerItem(
                                        icon = { Icon(dest.icon, contentDescription = null) },
                                        label = { Text(dest.label) },
                                        selected = currentDestination == dest,
                                        onClick = {
                                            currentDestination = dest
                                            scope.launch { drawerState.close() }
                                        }
                                    )
                                }
                            }
                        }
                    ) {
                        Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
                            if (!isOnline) {
                                OfflineBanner(onRetry = { platformActions.refreshNetworkStatus() })
                            }
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            MainContent(
                                destination = currentDestination,
                                allSongs = allSongs,
                                recentSongs = recentSongs,
                                recentlyAdded = recentlyAdded,
                                mostPlayed = mostPlayed,
                                favorites = favorites,
                                playlists = playlists,
                                playlistRepository = playlistRepository,
                                directUrlProvider = directUrlProvider,
                                internetArchiveProvider = internetArchiveProvider,
                                onlineMusicRepository = onlineMusicRepository,
                                playbackState = playbackState,
                                scanProgress = scanProgress,
                                searchQuery = searchQuery,
                                onSearchQueryChange = { searchQuery = it },
                                activePreset = activePreset,
                                themeRepository = themeRepository,
                                widgetController = widgetController,
                                statisticsRepository = statisticsRepository,
                                eqBandsDb = eqBandsDb,
                                crossfadeMs = crossfadeMs,
                                gaplessEnabled = gaplessEnabled,
                                normalizationEnabled = normalizationEnabled,
                                audioBoosterEnabled = audioBoosterEnabled,
                                audioBoosterPercent = audioBoosterPercent,
                                onApplyEqBands = { bands ->
                                    eqBandsDb = bands
                                    audioPlayer.setEqualizerBands(bands)
                                    scope.launch {
                                        themeRepository.setSetting("eq_bands_db", bands.joinToString(","))
                                    }
                                },
                                onCrossfadeChange = { ms ->
                                    crossfadeMs = ms
                                    audioPlayer.setCrossfadeDurationMs(ms)
                                    scope.launch { themeRepository.setSetting("crossfade_ms", ms.toString()) }
                                },
                                onGaplessChange = { en ->
                                    gaplessEnabled = en
                                    audioPlayer.setGaplessEnabled(en)
                                    scope.launch { themeRepository.setSetting("gapless_enabled", en.toString()) }
                                },
                                onNormalizationChange = { en ->
                                    normalizationEnabled = en
                                    audioPlayer.setAudioNormalizationEnabled(en)
                                    scope.launch { themeRepository.setSetting("normalization_enabled", en.toString()) }
                                },
                                onAudioBoosterEnabledChange = { en ->
                                    audioBoosterEnabled = en
                                    audioPlayer.setVolumeBoost(if (en) audioBoosterPercent else 100)
                                    scope.launch { themeRepository.setSetting("audio_booster_enabled", en.toString()) }
                                },
                                onAudioBoosterPercentChange = { percent ->
                                    val clamped = percent.coerceIn(100, 600)
                                    audioBoosterPercent = clamped
                                    if (audioBoosterEnabled) {
                                        audioPlayer.setVolumeBoost(clamped)
                                    }
                                    scope.launch { themeRepository.setSetting("audio_booster_percent", clamped.toString()) }
                                },
                                onRequestOverlayPermission = onRequestOverlayPermission,
                                onNavigateToLibrary = { currentDestination = VibraDestination.LIBRARY },
                                onOpenPlaylists = { currentDestination = VibraDestination.PLAYLISTS },
                                isListeningForVoice = isListeningForVoice,
                                voiceStatusMessage = voiceStatusMessage,
                                onDismissVoiceStatus = { voiceStatusMessage = null },
                                onVoiceSearch = {
                                    if (!isOnline) {
                                        isListeningForVoice = false
                                        voiceStatusMessage = "No internet connection. Connect to the internet for voice search."
                                    } else if (onVoiceSearch != null) {
                                        onVoiceSearch { event ->
                                            when (event) {
                                                VoiceSearchEvent.Listening -> {
                                                    isListeningForVoice = true
                                                    voiceStatusMessage = null
                                                }
                                                is VoiceSearchEvent.Success -> {
                                                    isListeningForVoice = false
                                                    voiceStatusMessage = null
                                                    searchQuery = event.text
                                                    currentDestination = VibraDestination.SEARCH
                                                }
                                                is VoiceSearchEvent.Error -> {
                                                    isListeningForVoice = false
                                                    voiceStatusMessage = event.message
                                                }
                                            }
                                        }
                                    } else {
                                        voiceStatusMessage = "Voice search is unavailable on desktop. Please type your search query."
                                    }
                                },
                                onPlayNext = { song -> audioPlayer.addToQueue(song) },
                                onAddToQueue = { song -> audioPlayer.addToQueue(song) },
                                onAddToPlaylist = { plId, song -> scope.launch { playlistRepository.addTrackToPlaylist(plId, song.id) } },
                                onShareSong = { song -> platformActions.shareSong(song) },
                                onOpenWithSong = { song -> platformActions.openWithSong(song) },
                                onRemoveFromLibrary = { song -> scope.launch { musicRepository.deleteSong(song.id) } },
                                onPlaySong = { song, queue, idx ->
                                    scope.launch {
                                        audioPlayer.playSong(song, queue, idx)
                                        musicRepository.recordPlayback(song.id, 0L)
                                    }
                                },
                                onToggleFavorite = { songId ->
                                    scope.launch { musicRepository.toggleFavorite(songId) }
                                },
                                onScanLibrary = {
                                    if (scanProgress.isScanning) {
                                        scope.launch { mediaScanner.cancelScan() }
                                    } else {
                                        onRequestPermissions?.invoke()
                                        scope.launch { mediaScanner.scanDefaultLocations() }
                                    }
                                },
                                onAddFolder = {
                                    scope.launch {
                                        watchedFolders = mediaScanner.getWatchedFolders()
                                        showAddFolderDialog = true
                                    }
                                },
                                onCreatePlaylist = { name ->
                                    scope.launch { playlistRepository.createPlaylist(name) }
                                }
                            )
                        }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showNowPlaying && playbackState.currentSong != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                NowPlayingOverlay(
                    state = playbackState,
                    playlists = playlists,
                    audioVisualizer = audioVisualizer,
                    lyricsRepository = lyricsRepository,
                    onRequestAudioPermission = onRequestAudioPermission,
                    onClose = { showNowPlaying = false },
                    onTogglePlay = { scope.launch { audioPlayer.togglePlayPause() } },
                    onNext = { scope.launch { audioPlayer.skipToNext() } },
                    onPrevious = { scope.launch { audioPlayer.skipToPrevious() } },
                    onSeek = { pos -> scope.launch { audioPlayer.seekTo(pos) } },
                    onToggleShuffle = { audioPlayer.setShuffleEnabled(!playbackState.isShuffleEnabled) },
                    onCycleRepeat = {
                        val next = when (playbackState.repeatMode) {
                            RepeatMode.OFF -> RepeatMode.ALL
                            RepeatMode.ALL -> RepeatMode.ONE
                            RepeatMode.ONE -> RepeatMode.OFF
                        }
                        audioPlayer.setRepeatMode(next)
                    },
                    onPlayNext = { song -> audioPlayer.addToQueue(song) },
                    onAddToQueue = { song -> audioPlayer.addToQueue(song) },
                    onToggleFavorite = { song -> scope.launch { musicRepository.toggleFavorite(song.id) } },
                    onAddToPlaylist = { plId, song -> scope.launch { playlistRepository.addTrackToPlaylist(plId, song.id) } },
                    onGoToAlbum = { showNowPlaying = false; currentDestination = VibraDestination.LIBRARY },
                    onGoToArtist = { showNowPlaying = false; currentDestination = VibraDestination.LIBRARY },
                    onShareSong = { song -> platformActions.shareSong(song) },
                    onOpenWithSong = { song -> platformActions.openWithSong(song) },
                    onRemoveFromLibrary = { song -> scope.launch { musicRepository.deleteSong(song.id) } },
                    onOpenQueue = { showQueueDialog = true },
                    onEnterPip = onEnterPip,
                    onOpenEqualizer = { showEqualizerDialog = true },
                    sleepRemainingMs = sleepRemainingMs,
                    sleepEndOfTrack = sleepEndOfTrack,
                    onStartSleepMinutes = { sleepTimer.startTimerMinutes(it) },
                    onStartSleepEndOfTrack = { sleepTimer.startEndOfTrackTimer() },
                    onCancelSleep = { sleepTimer.cancel() }
                )
            }

            if (showAddFolderDialog) {
                AddFolderAndDevicesDialog(
                    watchedFolders = watchedFolders,
                    onScanPath = { path ->
                        scope.launch {
                            mediaScanner.addWatchedFolder(path)
                            mediaScanner.scanFolder(path)
                        }
                    },
                    onRemoveFolder = { path ->
                        scope.launch {
                            mediaScanner.removeWatchedFolder(path)
                            watchedFolders = mediaScanner.getWatchedFolders()
                        }
                    },
                    onBrowseNativePicker = {
                        onPickFolder?.invoke { path ->
                            scope.launch {
                                mediaScanner.addWatchedFolder(path)
                                mediaScanner.scanFolder(path)
                            }
                        }
                    },
                    onDismiss = { showAddFolderDialog = false }
                )
            }

            if (showVoiceFallbackDialog) {
                AlertDialog(
                    onDismissRequest = { showVoiceFallbackDialog = false },
                    title = { Text("Voice Search") },
                    text = { Text("Offline speech-to-text is not available on Windows Desktop without a system speech engine. Type in the search bar or use Android Voice Search on mobile.") },
                    confirmButton = {
                        TextButton(onClick = { showVoiceFallbackDialog = false }) { Text("OK") }
                    }
                )
            }

            if (showQueueDialog) {
                QueueDialog(
                    state = playbackState,
                    onDismiss = { showQueueDialog = false },
                    onSkipToIndex = { idx -> scope.launch { audioPlayer.skipToIndex(idx) } },
                    onRemoveAt = { idx -> audioPlayer.removeFromQueue(idx) },
                    onMoveItem = { from, to -> audioPlayer.reorderQueue(from, to) },
                    onClearQueue = { audioPlayer.clearQueue() }
                )
            }

            if (showEqualizerDialog) {
                EqualizerDialog(
                    initialBandsDb = eqBandsDb,
                    initialCrossfadeMs = crossfadeMs,
                    initialNormalization = normalizationEnabled,
                    onApplyBands = { bands ->
                        eqBandsDb = bands
                        audioPlayer.setEqualizerBands(bands)
                    },
                    onCrossfadeChange = { ms ->
                        crossfadeMs = ms
                        audioPlayer.setCrossfadeDurationMs(ms)
                    },
                    onNormalizationChange = { enabled ->
                        normalizationEnabled = enabled
                        audioPlayer.setAudioNormalizationEnabled(enabled)
                    },
                    onDismiss = { showEqualizerDialog = false }
                )
            }
        }
        }
    }
}

@Composable
private fun MainContent(
    destination: VibraDestination,
    allSongs: List<Song>,
    recentSongs: List<Song>,
    recentlyAdded: List<Song>,
    mostPlayed: List<Song>,
    favorites: List<Song>,
    playlists: List<Playlist>,
    playlistRepository: PlaylistRepository,
    directUrlProvider: DirectUrlProvider,
    internetArchiveProvider: InternetArchiveProvider,
    onlineMusicRepository: OnlineMusicRepository,
    playbackState: PlaybackState,
    scanProgress: ScanProgress,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    activePreset: ThemePreset,
    themeRepository: ThemeRepository,
    widgetController: WidgetController,
    statisticsRepository: StatisticsRepository,
    eqBandsDb: List<Float>,
    crossfadeMs: Int,
    gaplessEnabled: Boolean,
    normalizationEnabled: Boolean,
    audioBoosterEnabled: Boolean,
    audioBoosterPercent: Int,
    onApplyEqBands: (List<Float>) -> Unit,
    onCrossfadeChange: (Int) -> Unit,
    onGaplessChange: (Boolean) -> Unit,
    onNormalizationChange: (Boolean) -> Unit,
    onAudioBoosterEnabledChange: (Boolean) -> Unit,
    onAudioBoosterPercentChange: (Int) -> Unit,
    onRequestOverlayPermission: (() -> Unit)?,
    onNavigateToLibrary: () -> Unit,
    onOpenPlaylists: () -> Unit = {},
    isListeningForVoice: Boolean,
    voiceStatusMessage: String?,
    onDismissVoiceStatus: () -> Unit,
    onVoiceSearch: () -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (String, Song) -> Unit,
    onShareSong: (Song) -> Unit,
    onOpenWithSong: (Song) -> Unit,
    onRemoveFromLibrary: (Song) -> Unit,
    onPlaySong: (Song, List<Song>, Int) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onScanLibrary: () -> Unit,
    onAddFolder: () -> Unit,
    onCreatePlaylist: (String) -> Unit
) {
    when (destination) {
        VibraDestination.HOME -> HomeScreen(
            allSongs = allSongs,
            recentSongs = recentSongs,
            recentlyAdded = recentlyAdded,
            favorites = favorites,
            playlists = playlists,
            onPlaySong = onPlaySong,
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onToggleFavorite = { onToggleFavorite(it.id) },
            onAddToPlaylist = onAddToPlaylist,
            onGoToAlbum = { onNavigateToLibrary() },
            onGoToArtist = { onNavigateToLibrary() },
            onShareSong = onShareSong,
            onOpenWithSong = onOpenWithSong,
            onRemoveFromLibrary = onRemoveFromLibrary,
            onScanLibrary = onScanLibrary,
            onOpenLibrary = onNavigateToLibrary
        )
        VibraDestination.LIBRARY -> LibraryScreen(
            allSongs = allSongs,
            recentSongs = recentSongs,
            recentlyAdded = recentlyAdded,
            mostPlayed = mostPlayed,
            favorites = favorites,
            playlists = playlists,
            currentSongId = playbackState.currentSong?.id,
            scanProgress = scanProgress,
            onPlaySong = onPlaySong,
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onAddToPlaylist = onAddToPlaylist,
            onShareSong = onShareSong,
            onOpenWithSong = onOpenWithSong,
            onRemoveFromLibrary = onRemoveFromLibrary,
            onToggleFavorite = onToggleFavorite,
            onScanLibrary = onScanLibrary,
            onAddFolder = onAddFolder,
            selectionManager = koinInject(),
            bulkActionManager = koinInject(),
            onOpenCreatedPlaylist = { onOpenPlaylists() }
        )
        VibraDestination.SEARCH -> SearchScreen(
            query = searchQuery,
            onQueryChange = onSearchQueryChange,
            allSongs = allSongs,
            currentSongId = playbackState.currentSong?.id,
            recentSongs = recentSongs,
            playlists = playlists,
            playlistRepository = playlistRepository,
            directUrlProvider = directUrlProvider,
            internetArchiveProvider = internetArchiveProvider,
            onlineMusicRepository = onlineMusicRepository,
            isListeningForVoice = isListeningForVoice,
            voiceStatusMessage = voiceStatusMessage,
            onDismissVoiceStatus = onDismissVoiceStatus,
            onVoiceSearch = onVoiceSearch,
            onPlaySong = onPlaySong
        )
        VibraDestination.PLAYLISTS -> PlaylistsScreen(
            playlists = playlists,
            allSongs = allSongs,
            favorites = favorites,
            mostPlayed = mostPlayed,
            recentlyAdded = recentlyAdded,
            currentSongId = playbackState.currentSong?.id,
            playlistRepository = playlistRepository,
            onPlaySong = onPlaySong
        )
        VibraDestination.LEARNING -> com.vibra.ui.screens.LearningCenterScreen(
            allSongs = allSongs,
            selfLearningEngine = koinInject(),
            analysisEngine = koinInject(),
            recommendationEngine = koinInject(),
            playlistGenerator = koinInject(),
            onPlaySong = onPlaySong
        )
        VibraDestination.STATS -> StatisticsScreen(
            statisticsRepository = statisticsRepository,
            allSongs = allSongs,
            playlists = playlists,
            onPlaySong = onPlaySong,
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onToggleFavorite = { onToggleFavorite(it.id) },
            onAddToPlaylist = onAddToPlaylist,
            onGoToAlbum = { onNavigateToLibrary() },
            onGoToArtist = { onNavigateToLibrary() },
            onShareSong = onShareSong,
            onOpenWithSong = onOpenWithSong,
            onRemoveFromLibrary = onRemoveFromLibrary
        )
        VibraDestination.SETTINGS -> SettingsScreen(
            activePreset = activePreset,
            allSongs = allSongs,
            favorites = favorites,
            eqBandsDb = eqBandsDb,
            crossfadeMs = crossfadeMs,
            gaplessEnabled = gaplessEnabled,
            normalizationEnabled = normalizationEnabled,
            audioBoosterEnabled = audioBoosterEnabled,
            audioBoosterPercent = audioBoosterPercent,
            onApplyEqBands = onApplyEqBands,
            onCrossfadeChange = onCrossfadeChange,
            onGaplessChange = onGaplessChange,
            onNormalizationChange = onNormalizationChange,
            onAudioBoosterEnabledChange = onAudioBoosterEnabledChange,
            onAudioBoosterPercentChange = onAudioBoosterPercentChange,
            onRequestOverlayPermission = onRequestOverlayPermission,
            themeRepository = themeRepository,
            widgetController = widgetController,
            onScanLibrary = onScanLibrary,
            onAddFolder = onAddFolder
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SidebarNavItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    collapsed: Boolean,
    onClick: () -> Unit
) {
    val itemContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (selected) VibraColors.CardActive else Color.Transparent)
                .clickable(onClick = onClick)
                .padding(horizontal = if (collapsed) 0.dp else 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (selected) VibraColors.Accent else VibraColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
            if (!collapsed) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) VibraColors.TextPrimary else VibraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (collapsed) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
            tooltip = { PlainTooltip { Text(label) } },
            state = rememberTooltipState()
        ) {
            itemContent()
        }
    } else {
        itemContent()
    }
}

@Composable
private fun OfflineBanner(onRetry: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF2B2219))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = Color(0xFFFFA73A), modifier = Modifier.size(18.dp))
            Text(
                "Offline mode — Local playback works normally; online streams require internet.",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFFFE0B2)
            )
        }
        TextButton(onClick = onRetry) {
            Text("Retry", color = VibraColors.Accent)
        }
    }
}

@Composable
private fun DesktopPlayerBar(
    state: PlaybackState,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSecondPanel: () -> Unit,
    onExpandNowPlaying: () -> Unit
) {
    val progress = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
            .background(VibraColors.Sidebar.copy(alpha = 0.96f))
    ) {
        // Thin progress line on top edge
        Box(modifier = Modifier.fillMaxWidth().height(3.dp).background(VibraColors.Border)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(VibraColors.NeonGradient)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().height(84.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Artwork, Title, Artist
            Row(
                modifier = Modifier.weight(0.28f).clickable(enabled = state.currentSong != null) { onExpandNowPlaying() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                DefaultVibraArtwork(state.currentSong?.artworkUri, state.currentSong?.title ?: "VIBRA", 48.dp, 8.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        state.currentSong?.title ?: "Not Playing",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = VibraColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        state.currentSong?.artistName ?: "VIBRA",
                        style = MaterialTheme.typography.labelMedium,
                        color = VibraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Center: Shuffle, Prev, White Round Play/Pause, Next, Repeat + Slider Seekbar & Times below
            Column(
                modifier = Modifier.weight(0.44f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    IconButton(onClick = onToggleShuffle, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Rounded.Shuffle,
                            contentDescription = "Shuffle",
                            tint = if (state.isShuffleEnabled) VibraColors.Accent else VibraColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onPrevious, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = VibraColors.TextPrimary, modifier = Modifier.size(22.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable(onClick = onTogglePlay),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = Color(0xFF10151B),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = VibraColors.TextPrimary, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = onCycleRepeat, modifier = Modifier.size(30.dp)) {
                        Icon(
                            if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            contentDescription = "Repeat",
                            tint = if (state.repeatMode != RepeatMode.OFF) VibraColors.Accent else VibraColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(formatDuration(state.positionMs), style = MaterialTheme.typography.labelSmall, color = VibraColors.TextSecondary)
                    Slider(
                        value = progress,
                        onValueChange = { frac ->
                            if (state.durationMs > 0) onSeek((frac * state.durationMs).toLong())
                        },
                        modifier = Modifier.weight(1f).height(20.dp)
                    )
                    Text(formatDuration(state.durationMs), style = MaterialTheme.typography.labelSmall, color = VibraColors.TextSecondary)
                }
            }

            // Right: Queue, Second-panel icon, Volume icon + slider
            Row(
                modifier = Modifier.weight(0.28f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = onOpenQueue, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = "Queue", tint = VibraColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onOpenSecondPanel, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = "Mini-Player Window", tint = VibraColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
                Icon(Icons.Rounded.VolumeUp, contentDescription = "Volume", tint = VibraColors.TextSecondary, modifier = Modifier.size(18.dp))
                Slider(
                    value = state.volume,
                    onValueChange = onVolumeChange,
                    modifier = Modifier.width(84.dp)
                )
            }
        }
    }
}

@Composable
private fun MobileMiniPlayer(
    state: PlaybackState,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(state.currentSong?.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    state.currentSong?.artistName ?: "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            IconButton(onClick = onTogglePlay) {
                Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "Play/Pause")
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next")
            }
        }
    }
}

private enum class ThumbnailDisplayMode {
    ARTWORK,
    VISUALIZER,
    LYRICS;

    fun next(): ThumbnailDisplayMode = when (this) {
        ARTWORK -> VISUALIZER
        VISUALIZER -> LYRICS
        LYRICS -> ARTWORK
    }
}

@Composable
private fun NowPlayingOverlay(
    state: PlaybackState,
    playlists: List<Playlist>,
    audioVisualizer: AudioVisualizer,
    lyricsRepository: LyricsRepository,
    onRequestAudioPermission: (() -> Unit)?,
    onClose: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onAddToPlaylist: (String, Song) -> Unit,
    onGoToAlbum: (String) -> Unit,
    onGoToArtist: (String) -> Unit,
    onShareSong: (Song) -> Unit,
    onOpenWithSong: (Song) -> Unit,
    onRemoveFromLibrary: (Song) -> Unit,
    onOpenQueue: () -> Unit,
    onEnterPip: (() -> Unit)?,
    onOpenEqualizer: () -> Unit,
    sleepRemainingMs: Long?,
    sleepEndOfTrack: Boolean,
    onStartSleepMinutes: (Int) -> Unit,
    onStartSleepEndOfTrack: () -> Unit,
    onCancelSleep: () -> Unit
) {
    val song = state.currentSong ?: return
    var showSleepMenu by remember { mutableStateOf(false) }
    var displayMode by remember(song.id) { mutableStateOf(ThumbnailDisplayMode.ARTWORK) }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val thumbnailSize = if (maxWidth >= 600.dp && maxHeight >= 700.dp) 320.dp else 280.dp
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Close")
                    }
                    Text("Now Playing", style = MaterialTheme.typography.titleMedium)
                    Row {
                        Box {
                            IconButton(onClick = { showSleepMenu = true }) {
                                Icon(
                                    Icons.Rounded.Bedtime,
                                    contentDescription = "Sleep Timer",
                                    tint = if (sleepRemainingMs != null || sleepEndOfTrack) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            DropdownMenu(expanded = showSleepMenu, onDismissRequest = { showSleepMenu = false }) {
                                listOf(15, 30, 45, 60).forEach { mins ->
                                    DropdownMenuItem(
                                        text = { Text("$mins minutes") },
                                        onClick = {
                                            onStartSleepMinutes(mins)
                                            showSleepMenu = false
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("End of Track") },
                                    onClick = {
                                        onStartSleepEndOfTrack()
                                        showSleepMenu = false
                                    }
                                )
                                if (sleepRemainingMs != null || sleepEndOfTrack) {
                                    DropdownMenuItem(
                                        text = { Text("Cancel Timer") },
                                        onClick = {
                                            onCancelSleep()
                                            showSleepMenu = false
                                        }
                                    )
                                }
                            }
                        }
                        if (onEnterPip != null) {
                            IconButton(onClick = onEnterPip) {
                                Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = "Picture in Picture")
                            }
                        }
                        IconButton(onClick = onOpenEqualizer) {
                            Icon(Icons.Rounded.Equalizer, contentDescription = "Equalizer")
                        }
                        IconButton(onClick = onOpenQueue) {
                            Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = "Queue")
                        }
                        SongMoreMenuButton(
                            song = song,
                            playlists = playlists,
                            onPlayNow = {},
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

                Spacer(Modifier.weight(1f))

                // Interactive 3-state thumbnail: Artwork -> Audio Visualizer -> Lyrics -> Artwork
                Box(
                    modifier = Modifier
                        .size(thumbnailSize)
                        .clip(RoundedCornerShape(24.dp))
                ) {
                    AnimatedContent(
                        targetState = displayMode,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "thumbnail_display_mode",
                        modifier = Modifier.fillMaxSize()
                    ) { mode ->
                        when (mode) {
                            ThumbnailDisplayMode.ARTWORK -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clickable { displayMode = displayMode.next() }
                                ) {
                                    DefaultVibraArtwork(song.artworkUri, song.title, thumbnailSize, 24.dp)
                                }
                            }
                            ThumbnailDisplayMode.VISUALIZER -> {
                                EmbeddedAudioVisualizer(
                                    song = song,
                                    isPlaying = state.isPlaying,
                                    audioVisualizer = audioVisualizer,
                                    onRequestAudioPermission = onRequestAudioPermission,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clickable { displayMode = displayMode.next() }
                                )
                            }
                            ThumbnailDisplayMode.LYRICS -> {
                                EmbeddedLyricsView(
                                    song = song,
                                    positionMs = state.positionMs,
                                    durationMs = state.durationMs,
                                    lyricsRepository = lyricsRepository,
                                    onSeekTo = onSeek,
                                    onCycleState = { displayMode = displayMode.next() },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ThumbnailDisplayMode.entries.forEach { mode ->
                        val active = mode == displayMode
                        val width by animateDpAsState(if (active) 20.dp else 6.dp, label = "mode_dot_width")
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(width)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                )
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))
                Text(song.title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artistName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Spacer(Modifier.height(20.dp))
                Slider(
                    value = if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f,
                    onValueChange = { frac ->
                        if (state.durationMs > 0) onSeek((frac * state.durationMs).toLong())
                    },
                    modifier = Modifier.fillMaxWidth(0.9f)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(0.9f),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(formatDuration(state.positionMs), style = MaterialTheme.typography.labelMedium)
                    Text(formatDuration(state.durationMs), style = MaterialTheme.typography.labelMedium)
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    IconButton(onClick = onToggleShuffle) {
                        Icon(
                            Icons.Rounded.Shuffle,
                            contentDescription = "Shuffle",
                            tint = if (state.isShuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onPrevious) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(36.dp))
                    }
                    FilledIconButton(
                        onClick = onTogglePlay,
                        modifier = Modifier.size(64.dp),
                        shape = CircleShape
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play/Pause",
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    IconButton(onClick = onNext) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(36.dp))
                    }
                    IconButton(onClick = onCycleRepeat) {
                        Icon(
                            if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            contentDescription = "Repeat",
                            tint = if (state.repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (sleepRemainingMs != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Sleep timer: ${formatDuration(sleepRemainingMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else if (sleepEndOfTrack) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Sleep timer: End of Track",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(Modifier.weight(1f))
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}
