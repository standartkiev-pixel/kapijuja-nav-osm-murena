// SPDX-License-Identifier: GPL-3.0-or-later
package earth.maps.cardinal.tileserver

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import earth.maps.cardinal.R
import earth.maps.cardinal.data.BoundingBox
import earth.maps.cardinal.data.EuropeanCountryDownloads
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.*

internal object CompactPlan {
    const val MAX_ZOOM = 11
    const val EUROPE = "europe-z11-v1"
    const val EUROPE_ROADS = "europe-graph-v1"
    val regions by lazy {
        EuropeanCountryDownloads.regions().map { it.boundingBox } + listOf(
            // European mainland east of the bounds in the country picker, up to the Urals.
            BoundingBox(69.9, 55.0, 41.0, 27.0),
            BoundingBox(67.0, 51.0, 60.0, 39.0),
            BoundingBox(56.0, 43.0, 51.0, 35.0),
            BoundingBox(51.1, 46.0, 56.0, 50.0),
            BoundingBox(55.5, 54.2, 22.9, 19.4),
            BoundingBox(62.5, 61.3, -6.1, -7.8),
            BoundingBox(36.3, 36.0, -5.2, -5.5)
        )
    }
    val envelope by lazy {
        BoundingBox(regions.maxOf { it.north }, regions.minOf { it.south },
            regions.maxOf { it.east }, regions.minOf { it.west })
    }
    data class MapKey(val z: Int, val x: Int, val y: Int) {
        val tms get() = (1 shl z) - 1 - y
    }

    // Build one zoom at a time. A tile covered by several countries occurs only once.
    fun mapKeys(bounds: List<BoundingBox>, z: Int): Set<MapKey> = buildSet {
        for (box in bounds) {
            val (x0, x1, y0, y1) = calculateTileRange(box, z)
            for (x in x0..x1) for (y in y0..y1) add(MapKey(z, x, y))
        }
    }

    fun graphKeys(bounds: List<BoundingBox>) = bounds.flatMap {
        ValhallaTileUtils.tilesForBoundingBox(it)
    }.distinct().sortedBy { it.first }

    // The first 25 little-endian bits of GraphTileHeader contain level + tile index.
    fun validGraphHeader(bytes: ByteArray, level: Int, index: Int): Boolean {
        if (bytes.size < 4) return false
        val key = (bytes[0].toInt() and 255) or ((bytes[1].toInt() and 255) shl 8) or
            ((bytes[2].toInt() and 255) shl 16) or ((bytes[3].toInt() and 1) shl 24)
        return key == ((index shl 3) or level)
    }
}

internal class CompactMaps(
    private val context: Context,
    private val db: SQLiteDatabase,
    private val id: String,
    private val report: (DownloadStage, Int, Int) -> Unit
) {
    private val template = context.getString(R.string.tile_url_template)
    private val graphs = File(context.filesDir, "valhalla_tiles")
    private val graphUrl = "https://tiles.maps.murena.com/valhalla-250825"
    private val reserve = 512L * 1024 * 1024
    private var lastReport = 0L
    private var lastStage: DownloadStage? = null
    private fun progress(stage: DownloadStage, done: Int, total: Int) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (stage != lastStage || now - lastReport >= 450 || done == total) {
            lastReport = now
            lastStage = stage
            report(stage, done, total)
        }
    }

    private class PermanentError(message: String) : IOException(message)

    private suspend fun <T> request(url: String, read: (HttpURLConnection) -> T): T? {
        repeat(4) { attempt ->
            currentCoroutineContext().ensureActive()
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 12000
                conn.readTimeout = 30000
                conn.setRequestProperty("User-Agent", "Kapijuja-Android/Europe-1")
                conn.setRequestProperty("Accept-Encoding", "identity")
                when (val status = conn.responseCode) {
                    204, 404 -> return null // e.g. open sea outside the routing network
                    200 -> return read(conn)
                    408, 429, in 500..599 -> throw IOException("HTTP $status")
                    else -> throw PermanentError("HTTP $status")
                }
            } catch (e: IOException) {
                if (e is PermanentError || attempt == 3) throw e
            } finally {
                conn.disconnect()
            }
            delay(1200L shl attempt)
        }
        error("Unreachable")
    }

    private fun space(bytes: Long = 0) {
        if (context.filesDir.usableSpace < reserve + bytes.coerceAtLeast(0))
            throw PermanentError("Недостаточно места. Оставляем 512 МБ свободными.")
    }

    // For missing tiles keep a separate ledger, never put an empty response into the map.
    private val gaps = mutableSetOf<String>()
    private fun gap(key: String) {
        gaps.add(key)
        db.execSQL("INSERT OR IGNORE INTO compact_gaps(area_id,k) VALUES(?,?)", arrayOf(id, key))
    }

    suspend fun run(box: BoundingBox, minZoom: Int): Pair<Long,Int> = withContext(Dispatchers.IO) {
        db.execSQL("CREATE TABLE IF NOT EXISTS compact_gaps(area_id TEXT,k TEXT,PRIMARY KEY(area_id,k))")
        db.rawQuery("SELECT k FROM compact_gaps WHERE area_id=?", arrayOf(id)).use {
            while (it.moveToNext()) gaps.add(it.getString(0))
        }
        val bounds = if (id == CompactPlan.EUROPE || id == CompactPlan.EUROPE_ROADS)
            CompactPlan.regions else listOf(box)
        val maps = if (id == CompactPlan.EUROPE_ROADS) 0L else downloadMap(bounds, minZoom)
        val roads = if (id == CompactPlan.EUROPE) 0L else downloadGraph(bounds)
        (maps + roads) to gaps.size
    }

    private suspend fun downloadMap(boxes: List<BoundingBox>, minZoom: Int): Long {
        val levels = minZoom..CompactPlan.MAX_ZOOM
        val total = levels.sumOf { CompactPlan.mapKeys(boxes, it).size }
        var done = 0
        var bytes = 0L
        progress(DownloadStage.BASEMAP, done, total)
        for (z in levels) {
            val keys = CompactPlan.mapKeys(boxes,z)
            val saved = hashSetOf<CompactPlan.MapKey>()
            db.rawQuery("SELECT tile_column,tile_row,length(tile_data) FROM tiles WHERE area_id=? AND zoom_level=?",
                arrayOf(id,z.toString())).use { c ->
                while (c.moveToNext()) {
                    saved.add(CompactPlan.MapKey(z,c.getInt(0),(1 shl z)-1-c.getInt(1)))
                    bytes += c.getLong(2)
                }
            }
            val needed = keys.filterNot { it in saved || "m/$z/${it.x}/${it.y}" in gaps }
            done += keys.size - needed.size
            for (chunk in needed.chunked(12)) {
                currentCoroutineContext().ensureActive()
                space()
                val batch = chunk.chunked(4).flatMap { group ->
                    coroutineScope {
                        group.map { key ->
                            async {
                                val url = template.replace("{z}", "$z").replace("{x}", key.x.toString())
                                    .replace("{y}", key.y.toString())
                                key to request(url) { conn ->
                                    val data = conn.inputStream.use { it.readBytes() }
                                    if (data.isEmpty() || (data[0].toInt() != 26 &&
                                        !(data.size >= 2 && data[0] == 31.toByte() && data[1] == (-117).toByte())))
                                        throw IOException("Некорректный тайл карты z$z")
                                    data
                                }
                            }
                        }.awaitAll()
                    }
                }
                db.beginTransaction()
                try {
                    for ((key, data) in batch) {
                        if (data == null) gap("m/$z/${key.x}/${key.y}")
                        else {
                            db.execSQL("INSERT OR REPLACE INTO tiles(zoom_level,tile_column,tile_row,tile_data,area_id) VALUES(?,?,?,?,?)",
                                arrayOf(z,key.x,key.tms,data,id))
                            bytes += data.size
                        }
                    }
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
                done += batch.size
                progress(DownloadStage.BASEMAP, done, total)
            }
        }
        check(bytes > 0) { "Нет доступных тайлов карты" }
        return bytes
    }

    private suspend fun downloadGraph(boxes: List<BoundingBox>): Long {
        val keys = CompactPlan.graphKeys(boxes)
        var bytes = 0L
        var localCount = 0
        progress(DownloadStage.VALHALLA, 0, keys.size)
        val stored = mutableSetOf<Pair<Int, Int>>()
        db.rawQuery("SELECT hierarchy_level,tile_index FROM valhalla_tiles WHERE area_id=?", arrayOf(id)).use {
            while (it.moveToNext()) stored.add(it.getInt(0) to it.getInt(1))
        }
        for ((i, key) in keys.withIndex()) {
            currentCoroutineContext().ensureActive()
            val (level,index) = key
            val token = "g/$level/$index"
            if (token !in gaps) {
                val file = ValhallaTileUtils.getLocalTileFilePath(graphs,level,index)
                val valid = file.length() > 256 && file.inputStream().use {
                    val header = ByteArray(4)
                    it.read(header) == 4 && CompactPlan.validGraphHeader(header,level,index)
                }
                val present = valid || fetchGraph(file,level,index)
                if (!present) gap(token)
                else {
                    if (key !in stored) db.execSQL(
                        "INSERT OR REPLACE INTO valhalla_tiles(hierarchy_level,tile_index,file_path,area_id) VALUES(?,?,?,?)",
                        arrayOf(level,index,file.absolutePath,id))
                    bytes += file.length()
                    if (level == 2) localCount++
                }
            }
            progress(DownloadStage.VALHALLA, i+1, keys.size)
        }
        check(localCount > 0) { "Не загружены локальные дороги Valhalla" }
        return bytes
    }

    private suspend fun fetchGraph(file: File, level: Int, index: Int): Boolean {
        space()
        val job = currentCoroutineContext()
        val temp = File(file.parentFile, file.name + ".part")
        try {
            return request(ValhallaTileUtils.getTileUrl(graphUrl,level,index)) { conn ->
                val gzip = conn.contentEncoding.equals("gzip",true)
                val size = conn.contentLengthLong
                space(size)
                val input = if (gzip) GZIPInputStream(conn.inputStream) else conn.inputStream
                input.buffered().use { source ->
                    val header = ByteArray(4)
                    java.io.DataInputStream(source).readFully(header)
                    if (!CompactPlan.validGraphHeader(header,level,index))
                        throw IOException("Неверный заголовок графа $level/$index")
                    temp.outputStream().buffered().use { out ->
                        out.write(header)
                        val buf = ByteArray(65536)
                        while (true) {
                            job.ensureActive()
                            val n = source.read(buf)
                            if (n < 0) break
                            out.write(buf,0,n)
                        }
                    }
                }
                if (temp.length() < 256 || (!gzip && size > 0 && temp.length() != size))
                    throw IOException("Неполный граф $level/$index")
                job.ensureActive()
                if (!temp.renameTo(file)) throw PermanentError("Не удалось сохранить граф")
                true
            } ?: false
        } finally { temp.delete() }
    }
}
