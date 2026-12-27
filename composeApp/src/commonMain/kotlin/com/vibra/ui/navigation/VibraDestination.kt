package com.vibra.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector

enum class VibraDestination(
    val label: String,
    val icon: ImageVector
) {
    HOME("Home", Icons.Outlined.Home),
    LIBRARY("Library", Icons.Outlined.LibraryMusic),
    SEARCH("Search", Icons.Outlined.Search),
    PLAYLISTS("Playlists", Icons.AutoMirrored.Outlined.QueueMusic),
    LEARNING("Learning", Icons.Outlined.Psychology),
    STATS("Stats", Icons.Outlined.BarChart),
    SETTINGS("Settings", Icons.Outlined.Settings)
}
