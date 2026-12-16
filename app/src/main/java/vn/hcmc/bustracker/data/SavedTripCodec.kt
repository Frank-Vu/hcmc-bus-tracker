package vn.hcmc.bustracker.data

import vn.hcmc.bustracker.data.model.Direction
import vn.hcmc.bustracker.data.model.SavedTrip

/**
 * Pure line-oriented codec + list operations for saved trips — no org.json,
 * 100% JVM-testable.
 *
 * Format: one record per line, six fields joined with '|' and percent-escaped:
 *   lineId|lineName|direction|destIndex|destName|savedAtMs
 * Only [A-Za-z0-9] survives unescaped, so delimiters inside names (including
 * newlines and '|') can never break a record. Malformed lines are skipped
 * silently instead of crashing: a corrupted preference must never brick the UI.
 */
object SavedTripCodec {

    fun encode(trips: List<SavedTrip>): String =
        trips.joinToString("\n") { trip ->
            listOf(
                encodeField(trip.lineId),
                encodeField(trip.lineName),
                if (trip.direction == Direction.FORWARD) "F" else "R",
                trip.destIndex.toString(),
                encodeField(trip.destName),
                trip.savedAtMs.toString(),
            ).joinToString("|")
        }

    fun decode(raw: String?): List<SavedTrip> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lines().mapNotNull(::decodeLine)
    }

    /** Adds [trip] when absent (newest first), removes it when present, caps at [maxItems]. */
    fun toggleFavorite(current: List<SavedTrip>, trip: SavedTrip, maxItems: Int = 20): List<SavedTrip> {
        val existing = current.firstOrNull { it.matches(trip.lineId, trip.direction, trip.destIndex) }
        return if (existing != null) {
            current.filterNot { it.matches(trip.lineId, trip.direction, trip.destIndex) }
        } else {
            (listOf(trip) + current).take(maxItems.coerceAtLeast(1))
        }
    }

    /** Deduplicates by logical identity, puts the newest entry first, caps at [maxItems]. */
    fun recordRecent(current: List<SavedTrip>, trip: SavedTrip, maxItems: Int = 5): List<SavedTrip> {
        val without = current.filterNot { it.matches(trip.lineId, trip.direction, trip.destIndex) }
        return (listOf(trip) + without).take(maxItems.coerceAtLeast(1))
    }

    private fun decodeLine(line: String): SavedTrip? {
        val parts = line.split('|')
        if (parts.size != 6) return null
        val lineId = decodeField(parts[0]) ?: return null
        val lineName = decodeField(parts[1]) ?: return null
        val direction = when (parts[2]) {
            "F" -> Direction.FORWARD
            "R" -> Direction.REVERSE
            else -> return null
        }
        val destIndex = parts[3].toIntOrNull() ?: return null
        val destName = decodeField(parts[4]) ?: return null
        val savedAtMs = parts[5].toLongOrNull() ?: return null
        if (lineId.isBlank() || destName.isBlank()) return null
        return SavedTrip(lineId, lineName, direction, destIndex, destName, savedAtMs)
    }

    private val SAFE: Set<Char> = (('a'..'z') + ('A'..'Z') + ('0'..'9')).toSet()

    private fun encodeField(value: String): String = buildString {
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val char = byte.toInt().toChar()
            if (char in SAFE) append(char) else append('%').append("%02X".format(byte))
        }
    }

    private fun decodeField(escaped: String): String? {
        val bytes = ByteArray(escaped.length)
        var size = 0
        var i = 0
        while (i < escaped.length) {
            val char = escaped[i]
            if (char == '%') {
                if (i + 2 >= escaped.length) return null
                val code = escaped.substring(i + 1, i + 3).toIntOrNull(16) ?: return null
                if (size == bytes.size) return null
                bytes[size++] = code.toByte()
                i += 3
            } else {
                if (size == bytes.size) return null
                bytes[size++] = char.code.toByte()
                i++
            }
        }
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        return runCatching {
            decoder.decode(java.nio.ByteBuffer.wrap(bytes, 0, size)).toString()
        }.getOrNull()
    }
}