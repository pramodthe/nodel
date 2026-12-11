package app.nodel.maps

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.util.zip.Inflater

/**
 * Reads an OpenStreetMap extract in its binary form (`.osm.pbf`, as Geofabrik serves them): every node with its
 * coordinates and tags, every way with its nodes and tags. Relations are skipped. Nodel's own small reader, so no
 * library and no protobuf runtime: the format is a series of zlib-compressed blocks of protobuf messages
 * (https://wiki.openstreetmap.org/wiki/PBF_Format).
 *
 * Limits: only zlib-compressed or raw blocks (Geofabrik's); a pass reads the whole file, about 23 MB for East Sussex.
 */
object OsmPbf {
    /**
     * One node's or way's tags, read from its block's string table; valid only inside the callback that gets it.
     */
    class Tags internal constructor(private val strings: Array<String>, private val kv: IntArray, private val from: Int, private val to: Int) {
        /** Returns the value of [key], e.g. "highway" → "residential"; null when the tag isn't there. */
        operator fun get(key: String): String? {
            var i = from
            while (i + 1 < to) { if (strings[kv[i]] == key) return strings[kv[i + 1]]; i += 2 }
            return null
        }

        val isEmpty get() = to <= from
    }

    /**
     * Reads [file] once, calling [node] for each node and [way] for each way; pass null to skip a kind.
     *
     * @param node Called with the node's id, latitude, longitude and tags.
     * @param way Called with the way's id, its nodes' ids in order and its tags.
     * @throws IllegalStateException If a block is compressed some other way than zlib.
     */
    fun read(file: File, node: ((Long, Double, Double, Tags) -> Unit)?, way: ((Long, LongArray, Tags) -> Unit)?) {
        DataInputStream(BufferedInputStream(file.inputStream(), 1 shl 16)).use { input ->
            while (true) {
                val headerSize = try { input.readInt() } catch (_: EOFException) { break }
                val header = ByteArray(headerSize).also(input::readFully)
                var type = ""; var dataSize = 0
                Pb(header).run {
                    while (more()) {
                        val t = tag()
                        when (t ushr 3) { 1 -> type = string(); 3 -> dataSize = varint().toInt(); else -> skip(t and 7) }
                    }
                }
                val blob = ByteArray(dataSize).also(input::readFully)
                if (type != "OSMData") continue
                block(unpack(blob), node, way)
            }
        }
    }

    // A blob: raw bytes, or zlib bytes with their unpacked size.
    private fun unpack(blob: ByteArray): ByteArray {
        var raw: ByteArray? = null; var size = 0; var zlib: Pb? = null
        Pb(blob).run {
            while (more()) {
                val t = tag()
                when (t ushr 3) { 1 -> raw = bytes(); 2 -> size = varint().toInt(); 3 -> zlib = sub(); else -> skip(t and 7) }
            }
        }
        raw?.let { return it }
        val z = zlib ?: error("an OSM block compressed in a way Nodel doesn't read")
        val out = ByteArray(size)
        val inflater = Inflater()
        try {
            inflater.setInput(z.b, z.pos, z.end - z.pos)
            var n = 0
            while (n < size) { val k = inflater.inflate(out, n, size - n); if (k == 0 && (inflater.finished() || inflater.needsInput())) break; n += k }
        } finally { inflater.end() }
        return out
    }

    // A PrimitiveBlock: the string table and offsets come with the groups, so groups are read after the rest.
    private fun block(data: ByteArray, node: ((Long, Double, Double, Tags) -> Unit)?, way: ((Long, LongArray, Tags) -> Unit)?) {
        val strings = ArrayList<String>()
        val groups = ArrayList<Pb>()
        var granularity = 100L; var latOffset = 0L; var lonOffset = 0L
        Pb(data).run {
            while (more()) {
                val t = tag()
                when (t ushr 3) {
                    1 -> sub().run { while (more()) { val s = tag(); if (s ushr 3 == 1) strings += string() else skip(s and 7) } }
                    2 -> groups += sub()
                    17 -> granularity = varint()
                    19 -> latOffset = varint()
                    20 -> lonOffset = varint()
                    else -> skip(t and 7)
                }
            }
        }
        val table = strings.toTypedArray()
        fun lat(v: Long) = 1e-9 * (latOffset + granularity * v)
        fun lon(v: Long) = 1e-9 * (lonOffset + granularity * v)
        for (g in groups) g.run {
            while (more()) {
                val t = tag()
                when (t ushr 3) {
                    1 -> if (node != null) plainNode(sub(), table, node, ::lat, ::lon) else skip(t and 7)
                    2 -> if (node != null) denseNodes(sub(), table, node, ::lat, ::lon) else skip(t and 7)
                    3 -> if (way != null) readWay(sub(), table, way) else skip(t and 7)
                    else -> skip(t and 7)
                }
            }
        }
    }

    private fun denseNodes(p: Pb, table: Array<String>, node: (Long, Double, Double, Tags) -> Unit, lat: (Long) -> Double, lon: (Long) -> Double) {
        var ids = Longs(); var lats = Longs(); var lons = Longs(); var kv = Ints()
        while (p.more()) {
            val t = p.tag()
            when (t ushr 3) {
                1 -> ids = p.packedLongs(zigzag = true)
                8 -> lats = p.packedLongs(zigzag = true)
                9 -> lons = p.packedLongs(zigzag = true)
                10 -> kv = p.packedInts()
                else -> p.skip(t and 7)
            }
        }
        var id = 0L; var la = 0L; var lo = 0L; var k = 0
        for (i in 0 until ids.size) {
            id += ids[i]; la += lats[i]; lo += lons[i]
            val from = k
            if (kv.size > 0) { while (k < kv.size && kv[k] != 0) k += 2 }
            node(id, lat(la), lon(lo), Tags(table, kv.array, from, k))
            if (kv.size > 0) k++ // the 0 that ends this node's tags
        }
    }

    private fun plainNode(p: Pb, table: Array<String>, node: (Long, Double, Double, Tags) -> Unit, lat: (Long) -> Double, lon: (Long) -> Double) {
        var id = 0L; var la = 0L; var lo = 0L; var keys = Ints(); var vals = Ints()
        while (p.more()) {
            val t = p.tag()
            when (t ushr 3) {
                1 -> id = zig(p.varint()); 2 -> keys = p.packedInts(); 3 -> vals = p.packedInts()
                8 -> la = zig(p.varint()); 9 -> lo = zig(p.varint()); else -> p.skip(t and 7)
            }
        }
        node(id, lat(la), lon(lo), tags(table, keys, vals))
    }

    private fun readWay(p: Pb, table: Array<String>, way: (Long, LongArray, Tags) -> Unit) {
        var id = 0L; var keys = Ints(); var vals = Ints(); var refs = Longs()
        while (p.more()) {
            val t = p.tag()
            when (t ushr 3) { 1 -> id = p.varint(); 2 -> keys = p.packedInts(); 3 -> vals = p.packedInts(); 8 -> refs = p.packedLongs(zigzag = true); else -> p.skip(t and 7) }
        }
        val nodes = LongArray(refs.size)
        var r = 0L
        for (i in 0 until refs.size) { r += refs[i]; nodes[i] = r }
        way(id, nodes, tags(table, keys, vals))
    }

    private fun tags(table: Array<String>, keys: Ints, vals: Ints): Tags {
        val n = minOf(keys.size, vals.size)
        val kv = IntArray(2 * n)
        for (i in 0 until n) { kv[2 * i] = keys[i]; kv[2 * i + 1] = vals[i] }
        return Tags(table, kv, 0, kv.size)
    }

    internal fun zig(v: Long) = (v ushr 1) xor -(v and 1)

    // ---- Protobuf, only what the format needs ----
    internal class Pb(val b: ByteArray, var pos: Int = 0, val end: Int = b.size) {
        fun more() = pos < end
        fun varint(): Long {
            var r = 0L; var s = 0
            while (true) { val x = b[pos++].toInt(); r = r or ((x and 0x7f).toLong() shl s); if (x and 0x80 == 0) return r; s += 7 }
        }
        fun tag() = varint().toInt()
        fun sub(): Pb { val n = varint().toInt(); val p = Pb(b, pos, pos + n); pos += n; return p }
        fun bytes(): ByteArray { val n = varint().toInt(); return b.copyOfRange(pos, pos + n).also { pos += n } }
        fun string(): String { val n = varint().toInt(); return String(b, pos, n, Charsets.UTF_8).also { pos += n } }
        fun skip(wire: Int) {
            // The length is read before it's added: `pos += varint()` would add it to the position before the length.
            when (wire) { 0 -> varint(); 1 -> pos += 8; 2 -> { val n = varint().toInt(); pos += n }; 5 -> pos += 4; else -> error("protobuf wire type $wire") }
        }
        fun packedLongs(zigzag: Boolean): Longs { val p = sub(); val out = Longs(); while (p.more()) { val v = p.varint(); out.add(if (zigzag) zig(v) else v) }; return out }
        fun packedInts(): Ints { val p = sub(); val out = Ints(); while (p.more()) out.add(p.varint().toInt()); return out }
    }

    internal class Longs { var array = LongArray(16); var size = 0
        fun add(v: Long) { if (size == array.size) array = array.copyOf(size * 2); array[size++] = v }
        operator fun get(i: Int) = array[i] }
    internal class Ints { var array = IntArray(16); var size = 0
        fun add(v: Int) { if (size == array.size) array = array.copyOf(size * 2); array[size++] = v }
        operator fun get(i: Int) = array[i] }
}
