package ru.rovno.finance

import android.os.Handler
import android.os.Looper
import android.util.LruCache
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

private const val PLANET = "https://tiles.openfreemap.org/planet"
private const val WEEK = 604_800_000L

/** Only a public XYZ address goes on the wire. No geocoder, location arguments or ledger data. */
internal class TileSource(private val folder: File) {
    private var base = ""
    private var checked = 0L

    private fun download(address: String, limit: Int): ByteArray {
        val c = URL(address).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 4000
            c.readTimeout = 5500
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent","Rovno/1.9 (ru.rovno.finance; Android)")
            check(c.responseCode == 200)
            return c.inputStream.buffered().use { body ->
                // Android usually inflates gzip transparently. Some tile servers omit the header.
                body.mark(2)
                val gzip = body.read() == 31 && body.read() == 139
                body.reset()
                (if (gzip) GZIPInputStream(body) else body).use { input ->
                    val bytes = ByteArrayOutputStream()
                    val buffer = ByteArray(16384)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        require(bytes.size() + n <= limit)
                        bytes.write(buffer,0,n)
                    }
                    bytes.toByteArray()
                }
            }
        } finally { c.disconnect() }
    }

    @Synchronized private fun prefix(): String {
        val now = System.currentTimeMillis()
        if (base.isNotBlank() && now - checked in 0 until 86400000L) return base
        val metadata = File(folder, "source")
        val stored = runCatching { metadata.readText() }.getOrNull()
        val suffix = "{z}/{x}/{y}.pbf"
        fun valid(s: String) = s.startsWith("$PLANET/") && s.endsWith('/') &&
            s.removePrefix("$PLANET/").matches(Regex("[a-zA-Z0-9_/-]*"))
        if (stored != null && valid(stored) && now-metadata.lastModified() in 0 until 86400000L) {
            checked = metadata.lastModified()
            base = stored
        } else {
            val text = String(download(PLANET,512_000), Charsets.UTF_8)
            val template = JSONObject(text).getJSONArray("tiles").getString(0)
            require(template.endsWith(suffix))
            base = template.removeSuffix(suffix).also { require(valid(it)) }
            checked = now
            runCatching { metadata.writeText(base) }
        }
        return base
    }

    @Synchronized private fun store(file: File, bytes: ByteArray) {
        val temp = File.createTempFile("map", ".part", folder)
        try {
            temp.writeBytes(bytes)
            check(temp.renameTo(file))
        } finally { temp.delete() }
        var used = 0L
        folder.listFiles()?.filter { it.extension == "pbf" }?.sortedByDescending { it.lastModified() }
            ?.forEach {
                used += it.length()
                if (used > 32_000_000L) it.delete()
            }
    }

    fun read(key: TileKey): VectorTile? {
        folder.mkdirs()
        val file = File(folder, key.path.replace('/','_'))
        val previous = runCatching {
            require(file.length() in 1..4_000_000L)
            VectorTile.read(key,file.readBytes())
        }.getOrNull()
        if (previous != null && System.currentTimeMillis()-file.lastModified() in 0 until WEEK) return previous
        return runCatching {
            val bytes = download(prefix() + key.path,4_000_000)
            val tile = VectorTile.read(key,bytes)
            runCatching { store(file,bytes) }
            tile
        }.getOrNull() ?: previous
    }
}

/** Main-thread subscriptions share a bounded tile cache and off-UI decoding. */
internal class MapTiles(private val load: (TileKey) -> VectorTile?) {
    private val threads = Executors.newFixedThreadPool(3)
    private val ui = Handler(Looper.getMainLooper())
    private val memory = LruCache<TileKey, VectorTile>(15)
    private class Waiting : LinkedHashMap<Any,(VectorTile?) -> Unit>() { @Volatile var abandoned = false }
    private val pending = mutableMapOf<TileKey, Waiting>()

    fun request(key: TileKey, owner: Any, onReady: (VectorTile?) -> Unit) {
        if (threads.isShutdown) return
        memory.get(key)?.let { onReady(it); return }
        val listeners = pending.getOrPut(key) { Waiting() }
        val new = listeners.isEmpty()
        listeners[owner] = onReady
        if (!new) return
        threads.execute {
            if (listeners.abandoned) return@execute
            val tile = runCatching { load(key) }.getOrNull()
            ui.post {
                if (threads.isShutdown) return@post
                if (tile != null) memory.put(key,tile)
                if (pending[key] === listeners) {
                    pending.remove(key)
                    listeners.values.toList().forEach { it(tile) }
                }
            }
        }
    }

    fun cancel(owner: Any, keep: Set<TileKey> = emptySet()) {
        val iterator = pending.iterator()
        while (iterator.hasNext()) {
            val (key, callbacks) = iterator.next()
            if (key !in keep) callbacks.remove(owner)
            if (callbacks.isEmpty()) { callbacks.abandoned = true; iterator.remove() }
        }
    }

    fun close() {
        pending.clear()
        threads.shutdownNow()
        memory.evictAll()
    }
}
