package com.vibra.shared.ai.analysis

/**
 * Memory-efficient partial content fingerprinting using SHA-256 over:
 *   8-byte big-endian fileSize + head chunk + middle chunk + tail chunk.
 * Uses at most 3 * 64 KB = 192 KB regardless of total audio file size.
 */
object FileFingerprint {
    const val CHUNK_SIZE_BYTES = 64 * 1024
    const val FULL_READ_THRESHOLD_BYTES = CHUNK_SIZE_BYTES * 3L

    fun compute(
        fileSizeBytes: Long,
        readRange: (offset: Long, length: Int) -> ByteArray
    ): String {
        val safeSize = fileSizeBytes.coerceAtLeast(0L)
        val sizeHeader = ByteArray(8)
        for (i in 0 until 8) {
            sizeHeader[7 - i] = ((safeSize ushr (i * 8)) and 0xFFL).toByte()
        }

        val combined: ByteArray = if (safeSize <= FULL_READ_THRESHOLD_BYTES) {
            val all = if (safeSize > 0L) readRange(0L, safeSize.toInt()) else ByteArray(0)
            ByteArray(8 + all.size).also { out ->
                sizeHeader.copyInto(out, 0)
                all.copyInto(out, 8)
            }
        } else {
            val head = readRange(0L, CHUNK_SIZE_BYTES)
            val midOffset = ((safeSize - CHUNK_SIZE_BYTES) / 2L).coerceAtLeast(0L)
            val mid = readRange(midOffset, CHUNK_SIZE_BYTES)
            val tailOffset = (safeSize - CHUNK_SIZE_BYTES).coerceAtLeast(0L)
            val tail = readRange(tailOffset, CHUNK_SIZE_BYTES)
            ByteArray(8 + head.size + mid.size + tail.size).also { out ->
                var pos = 0
                sizeHeader.copyInto(out, pos); pos += 8
                head.copyInto(out, pos); pos += head.size
                mid.copyInto(out, pos); pos += mid.size
                tail.copyInto(out, pos)
            }
        }

        return Sha256.hashHex(combined)
    }
}
