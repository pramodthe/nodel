package app.nodel.maps

import android.content.Context
import android.util.Log
import app.nodel.core.data.LedgerItem
import app.nodel.core.data.NodelDatabase
import io.github.pramodthe.relatememory.graph.Database
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/**
 * A region of OpenStreetMap Nodel can download, e.g. East Sussex (with Brighton and Hove).
 *
 * @param id Its file name, e.g. "east-sussex".
 * @param url Geofabrik's extract of it.
 */
data class MapRegion(val id: String, val name: String, val url: String)

/**
 * Nodel's own map: a region of OpenStreetMap downloaded by the phone when the user asks, and built into a street graph
 * on the phone ([StreetGraph]), in `files/maps/<region>.rl`. The download is the only thing that leaves the phone, and it
 * asks only for the region by name; it is written word for word to What left this phone. Nothing about the user's places
 * is sent: finding an address or a route happens on the phone.
 */
class Maps(private val context: Context, private val db: NodelDatabase) {
    private val lock = Mutex()
    private val dir get() = File(context.filesDir, "maps")

    /** The downloaded extract of [r]. */
    fun extract(r: MapRegion) = File(dir, "${r.id}.osm.pbf")

    /** The street graph built from [r]; it exists once built. */
    fun graph(r: MapRegion) = File(dir, "${r.id}.rl")

    /**
     * Downloads [r]'s extract, resuming a partial download, and logs the request in What left this phone.
     *
     * @param onProgress Told how many bytes have arrived of how many.
     * @return The extract.
     * @throws IllegalStateException If the server answers with an error or the download is incomplete.
     */
    suspend fun download(r: MapRegion, onProgress: (Long, Long) -> Unit = { _, _ -> }): File = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val part = File(extract(r).path + ".part")
        var have = part.length()
        val conn = (URL(r.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000; readTimeout = 60_000; instanceFollowRedirects = true
            if (have > 0) setRequestProperty("Range", "bytes=$have-")
        }
        var total = -1L
        val result = runCatching {
            val code = conn.responseCode
            total = when (code) {
                200 -> { have = 0; conn.contentLengthLong }
                206 -> conn.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1L
                else -> error("HTTP $code")
            }
            RandomAccessFile(part, "rw").use { out ->
                if (have == 0L) out.setLength(0)
                out.seek(have)
                conn.inputStream.use { input ->
                    val buf = ByteArray(1 shl 16); var last = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); have += n
                        if (have - last > 2_000_000) { last = have; onProgress(have, total) }
                    }
                }
            }
            check(total <= 0 || part.length() == total) { "incomplete download: ${part.length()} of $total bytes" }
            check(!extract(r).exists() || extract(r).delete()) { "couldn't replace the old map download" }
            check(part.renameTo(extract(r))) { "couldn't move the map download into place" }
            onProgress(have, total)
        }
        conn.disconnect()
        db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "map_download", consentLevel = "you asked",
            model = "OpenStreetMap, from download.geofabrik.de", payloadText = "GET ${r.url}", payloadBytes = r.url.length,
            responseBytes = (if (total > 0) total else have).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), assertionReportJson = "{}",
            status = if (result.isSuccess) "download" else "failed"))
        result.getOrThrow()
        extract(r)
    }

    /**
     * Builds [r]'s street graph from its downloaded extract, replacing an older one.
     *
     * @return What was built and how long it took.
     * @throws IllegalStateException If the extract isn't downloaded.
     */
    suspend fun build(r: MapRegion): StreetGraph.Counts = withContext(Dispatchers.IO) {
        check(extract(r).exists()) { "${r.name} isn't downloaded" }
        lock.withLock { StreetGraph.build(extract(r), graph(r), r.name, r.url) { Log.i(TAG, "${r.id}: $it") } }
    }

    /**
     * Runs [block] on [r]'s street graph, opened for this call only.
     *
     * @throws IllegalStateException If the map isn't built.
     */
    suspend fun <T> use(r: MapRegion, block: (Database) -> T): T = withContext(Dispatchers.IO) {
        check(graph(r).exists()) { "${r.name}'s map isn't built" }
        lock.withLock { Database(graph(r).absolutePath).use(block) }
    }

    companion object {
        const val TAG = "NodelMaps"

        /** The regions Nodel offers; East Sussex holds Brighton and Hove, where Maya (the synthetic demo persona) lives. */
        val REGIONS = listOf(
            MapRegion("east-sussex", "East Sussex, with Brighton and Hove", "https://download.geofabrik.de/europe/united-kingdom/england/east-sussex-latest.osm.pbf"),
        )

        /** The region called [id], e.g. "east-sussex"; null if Nodel doesn't offer it. */
        fun region(id: String) = REGIONS.firstOrNull { it.id == id }
    }
}
