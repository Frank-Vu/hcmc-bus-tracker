package vn.hcmc.bustracker.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.hcmc.bustracker.data.model.BusStop
import vn.hcmc.bustracker.domain.GpsPoint
import vn.hcmc.bustracker.domain.TripProgress
import java.io.File

/**
 * JVM test that reads the bundled asset straight from src/main/assets.
 * A tiny hand-rolled JSON parser keeps the test dependency-free (the org.json
 * in android.jar is a stub that throws in unit tests).
 */
class BusDataAssetTest {

    private val root: Map<*, *> by lazy {
        MiniJson(assetFile().readText()).parse() as Map<*, *>
    }

    private fun assetFile(): File {
        val fromModule = File("src/main/assets/bus_lines.json")
        return if (fromModule.exists()) fromModule else File("../app/src/main/assets/bus_lines.json")
    }

    @Test
    fun assetIsWellFormed() {
        val lines = root["lines"] as List<*>
        assertTrue("expected >= 150 lines, got ${lines.size}", lines.size >= 150)
        val ids = lines.map { (it as Map<*, *>)["id"] }
        assertEquals(ids.size, ids.distinct().size)
        for (line in lines) {
            val lineId = (line as Map<*, *>)["id"]
            val stops = line["stops"] as List<*>
            assertTrue("line $lineId has ${stops.size} stops", stops.size >= 2)
            val reverse = line["reverse"] as List<*>?
            if (reverse != null) assertTrue("line $lineId reverse too short", reverse.size >= 2)
            val stopLists: List<List<*>> = if (reverse != null) listOf(stops, reverse) else listOf(stops)
            for (sl in stopLists) for (s in sl) {
                val stop = s as Map<*, *>
                val lat = (stop["lat"] as Number).toDouble()
                val lon = (stop["lon"] as Number).toDouble()
                assertTrue("lat $lat out of Vietnam bounds", lat in 8.0..15.0)
                assertTrue("lon $lon out of Vietnam bounds", lon in 104.0..110.0)
            }
        }
    }

    @Test
    fun simulatedRideOnCoincidentLoopLine() {
        val line = (root["lines"] as List<*>).first { (it as Map<*, *>)["id"] == "155" } as Map<*, *>
        val stops = (line["stops"] as List<*>).map {
            val s = it as Map<*, *>
            BusStop(s["name"] as String, (s["lat"] as Number).toDouble(), (s["lon"] as Number).toDouble())
        }
        assertEquals(stops.first().latitude, stops.last().latitude, 0.0)
        assertEquals(stops.first().longitude, stops.last().longitude, 0.0)

        val progress = TripProgress(stops, destIndex = stops.lastIndex)
        val boarded = progress.update(GpsPoint(stops.first().latitude, stops.first().longitude))
        assertEquals(0, boarded.currentIndex)
        assertFalse("boarding at stop 0 of a coincident loop must not arrive", boarded.arrived)

        var snapshot = boarded
        for (i in 1 until stops.size) {
            snapshot = progress.update(GpsPoint(stops[i].latitude, stops[i].longitude))
            if (i < stops.lastIndex) {
                assertFalse("arrival fired early at stop $i", snapshot.arrived)
            }
        }
        assertTrue(snapshot.arrived)
        assertEquals(100, snapshot.percent)
        assertEquals(0, snapshot.remainingStops)
        assertFalse(snapshot.pastDestination)
    }

    @Test
    fun loopDirectionLabelsDifferAThirdOfTheWay() {
        // JourneyScreen labels shared-origin (loop) directions with the stop a
        // third of the way along each direction — the exact midpoint is the same
        // stop on odd-length loops. On every bundled loop line the two labels
        // must be distinct.
        val lines = root["lines"] as List<*>
        var loopCount = 0
        for (line in lines) {
            val map = line as Map<*, *>
            val fwd = (map["stops"] as List<*>).map { (it as Map<*, *>)["name"] as String }
            val reverseRaw = map["reverse"] as List<*>?
            val rev = if (reverseRaw != null) {
                reverseRaw.map { (it as Map<*, *>)["name"] as String }
            } else {
                fwd.asReversed()
            }
            if (fwd.first() != rev.first()) continue // not a shared-origin loop
            loopCount++
            val fwdLabel = fwd[fwd.size / 3]
            val revLabel = rev[rev.size / 3]
            assertTrue(
                "line ${map["id"]}: direction labels collide at size/3 ('$fwdLabel')",
                fwdLabel != revLabel,
            )
        }
        assertEquals(25, loopCount)
    }
}

/** Minimal recursive-descent JSON reader (objects, arrays, strings, numbers). */
private class MiniJson(private val text: String) {
    private var pos = 0

    fun parse(): Any? {
        skipWs()
        return when (text[pos]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            else -> readNumber()
        }
    }

    private fun skipWs() {
        while (pos < text.length && text[pos].isWhitespace()) pos++
    }

    private fun readObject(): Map<String, Any?> {
        pos++ // {
        val map = LinkedHashMap<String, Any?>()
        skipWs()
        if (text[pos] == '}') { pos++; return map }
        while (true) {
            skipWs()
            val key = readString()
            skipWs()
            require(text[pos] == ':') { "expected ':'" }
            pos++
            map[key] = parse()
            skipWs()
            when (text[pos]) {
                ',' -> pos++
                '}' -> { pos++; return map }
                else -> error("unexpected '${text[pos]}' in object")
            }
        }
    }

    private fun readArray(): List<Any?> {
        pos++ // [
        val list = ArrayList<Any?>()
        skipWs()
        if (text[pos] == ']') { pos++; return list }
        while (true) {
            list.add(parse())
            skipWs()
            when (text[pos]) {
                ',' -> pos++
                ']' -> { pos++; return list }
                else -> error("unexpected '${text[pos]}' in array")
            }
        }
    }

    private fun readString(): String {
        require(text[pos] == '"') { "expected string" }
        pos++
        val sb = StringBuilder()
        while (true) {
            val c = text[pos++]
            if (c == '"') return sb.toString()
            if (c == '\\') {
                when (val esc = text[pos++]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        sb.append(text.substring(pos, pos + 4).toInt(16).toChar())
                        pos += 4
                    }
                    else -> error("bad escape \\$esc")
                }
            } else sb.append(c)
        }
    }

    private fun readNumber(): Double {
        val start = pos
        while (pos < text.length && text[pos] in "0123456789+-.eE") pos++
        return text.substring(start, pos).toDouble()
    }
}