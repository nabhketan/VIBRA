package com.vibra.shared.ai.natural_language

import com.vibra.shared.ai.models.SmartPlaylistCriteria

interface NaturalLanguageQueryParser {
    suspend fun parse(prompt: String): SmartPlaylistCriteria
}
