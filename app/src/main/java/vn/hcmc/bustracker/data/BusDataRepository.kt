package vn.hcmc.bustracker.data

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import vn.hcmc.bustracker.data.model.BusLine
import vn.hcmc.bustracker.data.model.BusStop
import vn.hcmc.bustracker.domain.BusDatasetValidator
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Parsed bus dataset: lines plus freshness metadata. [isCustom] marks data
 * imported from a user file (SAF) instead of the bundled asset.
 */
data class BusDataset(
    val lines: List<BusLine>,
    val generated: String?,
    val isCustom: Boolean,
)

/** Import failure taxonomy — the UI maps these to localized messages. */
enum class ImportFailure { TOO_LARGE, INVALID, IO }

/** Typed import failure; [failure] distinguishes the UI message. */
class BusDataImportException(val failure: ImportFailure) : Exception("Bus data import failed: $failure")

/**
 * Loads bus line data — bundled offline asset by default, plus an optional
 * user-imported custom file (files/custom_bus_lines.json). No network access —
 * the manifest intentionally does not declare INTERNET.
 *
 * To update the bundled lines: regenerate assets/bus_lines.json with
 * tools/fetch_ebms.py (source: apicms.ebms.vn), then rebuild — see README.md.
 */
@Singleton
class BusDataRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val mutex = Mutex()
    private var cache: BusDataset? = null

    private val _datasetVersion = MutableStateFlow(0)

    /** Bumped on custom import / reset so observers (HomeViewModel) reload. */
    val datasetVersion: StateFlow<Int> = _datasetVersion.asStateFlow()

    suspend fun getLines(): Result<List<BusLine>> = getDataset().map { it.lines }

    suspend fun getDataset(): Result<BusDataset> = mutex.withLock {
        cache?.let { return@withLock Result.success(it) }
        withContext(Dispatchers.IO) {
            // A corrupted custom file silently falls back to the bundled asset.
            val dataset = loadCustom() ?: loadBundled()
                ?: return@withContext Result.failure(IllegalStateException("Bus data unavailable"))
            cache = dataset
            Result.success(dataset)
        }
    }

    /**
     * SAF import: read (capped at 20 MB), parse, validate BEFORE touching disk,
     * then write atomically (.tmp -> renameTo) and bump [datasetVersion].
     */
    suspend fun importFromUri(uri: Uri): Result<BusDataset> = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val bytes = readCapped(uri)
                    ?: return@withContext Result.failure(BusDataImportException(ImportFailure.TOO_LARGE))
                val dataset = runCatching { parseDataset(String(bytes, Charsets.UTF_8)) }.getOrNull()
                    ?: return@withContext Result.failure(BusDataImportException(ImportFailure.INVALID))
                if (!BusDatasetValidator.validate(dataset.lines)) {
                    return@withContext Result.failure(BusDataImportException(ImportFailure.INVALID))
                }
                val custom = dataset.copy(isCustom = true)
                val tmp = File(context.filesDir, "$CUSTOM_FILE.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(File(context.filesDir, CUSTOM_FILE))) {
                    tmp.delete()
                    return@withContext Result.failure(BusDataImportException(ImportFailure.IO))
                }
                cache = custom
                _datasetVersion.update { it + 1 }
                Result.success(custom)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Result.failure(BusDataImportException(ImportFailure.IO))
            }
        }
    }

    /** Delete the custom file, reload the bundled asset, bump [datasetVersion]. */
    suspend fun resetToBundled(): Result<BusDataset> = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                File(context.filesDir, CUSTOM_FILE).delete()
                cache = null
                val dataset = loadBundled()
                    ?: return@withContext Result.failure(IllegalStateException("Bundled data unavailable"))
                cache = dataset
                _datasetVersion.update { it + 1 }
                Result.success(dataset)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    private fun loadCustom(): BusDataset? {
        val file = File(context.filesDir, CUSTOM_FILE)
        if (!file.exists()) return null
        return runCatching { parseDataset(file.readText()).copy(isCustom = true) }
            .getOrNull()
            ?.takeIf { BusDatasetValidator.validate(it.lines) }
    }

    private fun loadBundled(): BusDataset? = runCatching {
        parseDataset(context.assets.open(BUNDLED_FILE).bufferedReader().use { it.readText() })
    }.getOrNull()?.takeIf { BusDatasetValidator.validate(it.lines) }

    /**
     * Hard cap: refuse oversized documents without buffering them whole.
     * Returns null ONLY for oversize; an unopenable URI throws [IOException]
     * so importFromUri classifies it as IO, not TOO_LARGE.
     */
    private fun readCapped(uri: Uri): ByteArray? {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Cannot open stream for $uri")
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(CHUNK)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > MAX_IMPORT_BYTES) return null
            }
            return out.toByteArray()
        }
    }

    private fun parseDataset(json: String): BusDataset {
        val root = JSONObject(json)
        val array = root.getJSONArray("lines")
        val lines = buildList {
            for (i in 0 until array.length()) {
                val line = array.getJSONObject(i)
                val reverse = line.optJSONArray("reverse")
                add(
                    BusLine(
                        id = line.getString("id"),
                        name = line.getString("name"),
                        stops = parseStops(line.getJSONArray("stops")),
                        reverseStops = if (reverse != null) parseStops(reverse) else emptyList(),
                    )
                )
            }
        }
        val generated = root.optString("generated", "").ifBlank { null }
        return BusDataset(lines, generated, isCustom = false)
    }

    private fun parseStops(array: org.json.JSONArray): List<BusStop> = buildList {
        for (i in 0 until array.length()) {
            val stop = array.getJSONObject(i)
            add(BusStop(name = stop.getString("name"), latitude = stop.getDouble("lat"), longitude = stop.getDouble("lon")))
        }
    }

    private companion object {
        const val BUNDLED_FILE = "bus_lines.json"
        const val CUSTOM_FILE = "custom_bus_lines.json"
        const val MAX_IMPORT_BYTES = 20 * 1024 * 1024
        const val CHUNK = 16 * 1024
    }
}