package ru.rovno.finance

import kotlin.math.*

/** The subset of Mapbox Vector Tile v2 used by the OpenMapTiles schema. */
internal class VectorTile(val key: TileKey) {
    val forms = mutableListOf<Form>()
    val labels = mutableListOf<MapLabel>()
    val shops = mutableListOf<Shop>()
    data class Form(val layer: String, val kind: String, val rings: List<FloatArray>, val area: Boolean)
    data class MapLabel(val layer: String, val kind: String, val name: String, val x: Float,
                        val y: Float, val degrees: Float)

    companion object {
        private val layers = setOf("landcover","landuse","park","water","waterway","building",
            "transportation","transportation_name","place","housenumber","poi","boundary")
        fun read(key: TileKey, bytes: ByteArray): VectorTile {
            val tile = VectorTile(key)
            require(bytes.size <= 4_000_000)
            val root = Fields(bytes)
            while (root.more) {
                val field = root.number()
                if (field == 26) tile.layer(root.part()) else root.skip(field)
            }
            return tile
        }
    }

    private fun layer(data: Fields) {
        var name = ""
        var extent = 4096
        val keys = ArrayList<String>()
        val values = ArrayList<String>()
        val features = ArrayList<Fields>()
        while (data.more) when (val f = data.number()) {
            10 -> { name = data.string(); if (name !in layers) return }
            18 -> { require(features.size < 50_000); features += data.part() }
            26 -> keys += data.string()
            34 -> {
                val v = data.part()
                values += if (v.more && v.number() == 10) v.string() else ""
            }
            40 -> extent = data.number()
            else -> data.skip(f)
        }
        if (name !in layers) return
        require(extent in 1..65536)
        for (feature in features) {
            var kind = ""
            var sub = ""
            var title = ""
            var ru = ""
            var type = 0
            var geometry: Fields? = null
            while (feature.more) when (val f = feature.number()) {
                18 -> {
                    val fields = feature.part()
                    while (fields.more) {
                        val prop = keys[fields.number()]
                        val value = values[fields.number()]
                        when (prop) {
                            "class" -> kind = value
                            "subclass" -> sub = value
                            "name", "housenumber" -> title = value
                            "name:ru" -> ru = value
                        }
                    }
                }
                24 -> type = feature.number()
                34 -> geometry = feature.part()
                else -> feature.skip(f)
            }
            val stream = geometry ?: continue
            if (ru.isNotBlank()) title = ru
            if (name == "poi" && title.isEmpty()) continue
            if (type == 1) {
                if (title.isBlank() || !stream.more || stream.number() and 7 != 1) continue
                val x = stream.delta() / extent.toFloat()
                val y = stream.delta() / extent.toFloat()
                if (name == "poi") shops += Shop(title, key.point(x,y), sub)
                if (x in 0f..1f && y in 0f..1f)
                    labels += MapLabel(name, kind, title.take(70), x,y,0f)
            } else if (type == 2 || type == 3) {
                val lines = stream.lines(extent.toFloat())
                if (name == "transportation_name") {
                    if (title.isNotBlank()) for (line in lines) roadLabel(line, kind, title)
                } else if (lines.isNotEmpty()) forms += Form(name, kind, lines, type == 3)
            }
        }
    }

    private fun roadLabel(line: FloatArray, kind: String, name: String) {
        var longest = 0f
        var end = 0
        for (i in 2 until line.size step 2) {
            val length = hypot(line[i]-line[i-2], line[i+1]-line[i-1])
            if (length > longest) { longest = length; end = i }
        }
        if (end < 2) return
        val x = line[end]
        val y = line[end+1]
        val angle = atan2(y-line[end-1], x-line[end-2]) * 180f / PI.toFloat()
        labels += MapLabel("road", kind, name.take(60), (x+line[end-2])/2, (y+line[end-1])/2,
            (angle+270f)%180f - 90f)
    }
}

/** Bounded, zero-copy reads of length-delimited protobuf messages. */
private class Fields(private val bytes: ByteArray, private var index: Int = 0, private val end: Int = bytes.size) {
    val more get() = index < end
    fun number(): Int {
        var value = 0
        for (shift in 0..63 step 7) {
            require(more)
            val byte = bytes[index++].toInt() and 255
            if (shift < 32) value = value or ((byte and 127) shl shift)
            if (byte < 128) return value
        }
        throw IllegalArgumentException()
    }

    fun delta(): Int = number().let { (it ushr 1) xor -(it and 1) }

    fun part(): Fields {
        val n = number()
        require(n in 0..end-index)
        val start = index
        index += n
        return Fields(bytes,start,index)
    }

    fun string(): String {
        val field = part()
        return String(bytes,field.index,field.end-field.index, Charsets.UTF_8)
    }

    fun skip(tag: Int) {
        when (tag and 7) {
            0 -> number()
            1 -> index += 8
            2 -> part()
            5 -> index += 4
            else -> throw IllegalArgumentException()
        }
        require(index <= end)
    }

    fun lines(extent: Float): List<FloatArray> {
        val output = ArrayList<FloatArray>()
        var x = 0
        var y = 0
        var line = FloatArray(16)
        var used = 0
        fun flush() {
            if (used >= 4) output += line.copyOf(used)
            used = 0
        }
        while (more) {
            val tag = number()
            val n = tag ushr 3
            val cmd = tag and 7
            if (cmd == 7) { flush(); continue }
            require((cmd == 1 || cmd == 2) && n in 1..(end-index)/2)
            if (cmd == 1) flush()
            if (used+2*n > line.size) line = line.copyOf(max(line.size*2, used+2*n))
            repeat(n) {
                x += delta()
                y += delta()
                require(abs(x.toLong()) <= 2_000_000 && abs(y.toLong()) <= 2_000_000)
                line[used++] = x / extent
                line[used++] = y / extent
            }
        }
        flush()
        return output
    }
}
