package com.vibra.shared.lyrics

import com.vibra.shared.domain.model.Song

object LyricsSearchHelper {

    private val placeholderArtists = setOf(
        "unknown artist",
        "unknown",
        "<unknown>",
        "n/a",
        "various artists"
    )

    fun buildLyricsSearchQuery(song: Song?): String? {
        if (song == null) return null
        val title = song.title.trim()
        if (title.isEmpty()) return null
        val rawArtist = song.artistName.trim()
        val hasValidArtist = rawArtist.isNotEmpty() && rawArtist.lowercase() !in placeholderArtists
        return if (hasValidArtist) {
            "$title $rawArtist lyrics"
        } else {
            "$title lyrics"
        }
    }

    fun buildLyricsSearchUrl(song: Song?): String? {
        val query = buildLyricsSearchQuery(song) ?: return null
        return "https://www.google.com/search?q=${encodeQueryComponent(query)}"
    }

    /**
     * Pure KMP UTF-8 RFC 3986 percent-encoder so special characters, spaces,
     * quotes, ampersands, plus signs, hashes, and non-ASCII text encode consistently
     * across both Android and Windows desktop.
     */
    fun encodeQueryComponent(value: String): String {
        val bytes = value.encodeToByteArray()
        val out = StringBuilder(bytes.size * 2)
        val hex = "0123456789ABCDEF"
        for (b in bytes) {
            val code = b.toInt() and 0xFF
            val isUnreserved = (code in 'A'.code..'Z'.code) ||
                (code in 'a'.code..'z'.code) ||
                (code in '0'.code..'9'.code) ||
                code == '-'.code ||
                code == '_'.code ||
                code == '.'.code ||
                code == '~'.code
            if (isUnreserved) {
                out.append(code.toChar())
            } else {
                out.append('%')
                out.append(hex[(code shr 4) and 0x0F])
                out.append(hex[code and 0x0F])
            }
        }
        return out.toString()
    }
}
