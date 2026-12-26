package com.vibra.shared.domain.interfaces

import com.vibra.shared.domain.model.ThemePreset
import kotlinx.coroutines.flow.Flow

interface ThemeRepository {
    fun observePresets(): Flow<List<ThemePreset>>
    fun observeActivePreset(): Flow<ThemePreset>
    suspend fun setActivePreset(presetId: String)
    suspend fun saveCustomPreset(preset: ThemePreset)
    suspend fun deletePreset(presetId: String)
    suspend fun getSetting(key: String): String?
    suspend fun setSetting(key: String, value: String)
}
