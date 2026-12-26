package com.vibra.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.vibra.db.VibraDatabase
import com.vibra.shared.domain.interfaces.ThemeRepository
import com.vibra.shared.domain.model.ThemeMode
import com.vibra.shared.domain.model.ThemePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class ThemeRepositoryImpl(
    private val db: VibraDatabase
) : ThemeRepository {

    private val queries = db.vibraDatabaseQueries

    private val defaultPresets = listOf(
        ThemePreset(
            id = "dynamic_album_art",
            name = "Dynamic Album Art",
            mode = ThemeMode.DYNAMIC_ALBUM_ART,
            accentColorHex = "#FF7C5CFF",
            backgroundHex = "#FF0D0D12"
        ),
        ThemePreset(
            id = "amoled_black",
            name = "AMOLED Black",
            mode = ThemeMode.AMOLED_BLACK,
            accentColorHex = "#FF00E5FF",
            backgroundHex = "#FF000000"
        ),
        ThemePreset(
            id = "midnight_dark",
            name = "Dark",
            mode = ThemeMode.DARK,
            accentColorHex = "#FFFF4F79",
            backgroundHex = "#FF12131A"
        ),
        ThemePreset(
            id = "clean_light",
            name = "Light",
            mode = ThemeMode.LIGHT,
            accentColorHex = "#FF5B4BDB",
            backgroundHex = "#FFF7F7FA"
        )
    )

    private val activePresetFlow = MutableStateFlow(defaultPresets.first())

    private fun ensureDefaults() {
        val existing = queries.selectAllThemePresets().executeAsList()
        if (existing.isEmpty()) {
            defaultPresets.forEach { preset ->
                queries.upsertThemePreset(
                    id = preset.id,
                    name = preset.name,
                    mode = preset.mode.name,
                    accentColorHex = preset.accentColorHex,
                    backgroundHex = preset.backgroundHex,
                    transparency = preset.transparency.toDouble(),
                    blurRadius = preset.blurRadius.toDouble(),
                    cornerRadius = preset.cornerRadius.toDouble(),
                    artworkSize = preset.artworkSize.toDouble(),
                    fontScale = preset.fontScale.toDouble(),
                    animationsEnabled = if (preset.animationsEnabled) 1L else 0L,
                    isCustom = if (preset.isCustom) 1L else 0L
                )
            }
        }
        val activeId = queries.selectSetting("active_theme_preset_id").executeAsOneOrNull()
        if (activeId != null) {
            val found = queries.selectAllThemePresets().executeAsList().firstOrNull { it.id == activeId }
            if (found != null) {
                activePresetFlow.value = found.toDomain()
            }
        }
    }

    private fun com.vibra.db.ThemePreset.toDomain(): ThemePreset {
        return ThemePreset(
            id = id,
            name = name,
            mode = runCatching { ThemeMode.valueOf(mode) }.getOrDefault(ThemeMode.DYNAMIC_ALBUM_ART),
            accentColorHex = accentColorHex,
            backgroundHex = backgroundHex,
            transparency = transparency.toFloat(),
            blurRadius = blurRadius.toFloat(),
            cornerRadius = cornerRadius.toFloat(),
            artworkSize = artworkSize.toFloat(),
            fontScale = fontScale.toFloat(),
            animationsEnabled = animationsEnabled != 0L,
            isCustom = isCustom != 0L
        )
    }

    override fun observePresets(): Flow<List<ThemePreset>> {
        ensureDefaults()
        return queries.selectAllThemePresets()
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { list -> list.map { it.toDomain() } }
    }

    override fun observeActivePreset(): Flow<ThemePreset> {
        ensureDefaults()
        return activePresetFlow
    }

    override suspend fun setActivePreset(presetId: String) = withContext(Dispatchers.Default) {
        ensureDefaults()
        val found = queries.selectAllThemePresets().executeAsList().firstOrNull { it.id == presetId }
        if (found != null) {
            queries.upsertSetting("active_theme_preset_id", presetId)
            activePresetFlow.value = found.toDomain()
        }
    }

    override suspend fun saveCustomPreset(preset: ThemePreset) = withContext(Dispatchers.Default) {
        queries.upsertThemePreset(
            id = preset.id,
            name = preset.name,
            mode = preset.mode.name,
            accentColorHex = preset.accentColorHex,
            backgroundHex = preset.backgroundHex,
            transparency = preset.transparency.toDouble(),
            blurRadius = preset.blurRadius.toDouble(),
            cornerRadius = preset.cornerRadius.toDouble(),
            artworkSize = preset.artworkSize.toDouble(),
            fontScale = preset.fontScale.toDouble(),
            animationsEnabled = if (preset.animationsEnabled) 1L else 0L,
            isCustom = 1L
        )
        activePresetFlow.value = preset
        queries.upsertSetting("active_theme_preset_id", preset.id)
    }

    override suspend fun deletePreset(presetId: String) = withContext(Dispatchers.Default) {
        queries.deleteThemePresetById(presetId)
    }

    override suspend fun getSetting(key: String): String? = withContext(Dispatchers.Default) {
        queries.selectSetting(key).executeAsOneOrNull()
    }

    override suspend fun setSetting(key: String, value: String) = withContext(Dispatchers.Default) {
        queries.upsertSetting(key, value)
    }
}
