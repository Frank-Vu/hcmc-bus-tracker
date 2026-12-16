package vn.hcmc.bustracker.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import vn.hcmc.bustracker.data.model.BusLine
import vn.hcmc.bustracker.data.model.BusStop
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Loads bus line data from the bundled offline asset (assets/bus_lines.json).
 * No network access — the manifest intentionally does not declare INTERNET.
 *
 * To update lines: regenerate assets/bus_lines.json with tools/fetch_ebms.py
 * (source: apicms.ebms.vn), then rebuild — see README.md.
 */
@Singleton
class BusDataRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val mutex = Mutex()
    private var cache: List<BusLine>? = null

    suspend fun getLines(): Result<List<BusLine>> = mutex.withLock {
        cache?.let { return@withLock Result.success(it) }
        withContext(Dispatchers.IO) {
            try {
                val json = context.assets.open("bus_lines.json").bufferedReader().use { it.readText() }
                val root = JSONObject(json)
                val lines = root.getJSONArray("lines")
                val result = buildList {
                    for (i in 0 until lines.length()) {
                        val l = lines.getJSONObject(i)
                        val stops = parseStops(l.getJSONArray("stops"))
                        var reverseStops: List<BusStop> = emptyList()
                        val reverseArr = l.optJSONArray("reverse")
                        if (reverseArr != null) reverseStops = parseStops(reverseArr)
                        add(
                            BusLine(
                                id = l.getString("id"),
                                name = l.getString("name"),
                                stops = stops,
                                reverseStops = reverseStops,
                            )
                        )
                    }
                }
                cache = result
                Result.success(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    private fun parseStops(arr: org.json.JSONArray): List<BusStop> = buildList {
        for (j in 0 until arr.length()) {
            val s = arr.getJSONObject(j)
            add(BusStop(name = s.getString("name"), latitude = s.getDouble("lat"), longitude = s.getDouble("lon")))
        }
    }
}