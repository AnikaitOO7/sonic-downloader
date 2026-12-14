package com.sonicdownloader.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.libtorrent4j.FileStorage
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentInfo
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

internal data class TorrentEntry(val index: Int, val path: String, val size: Long)

internal object TorrentMetadata {
    private const val MAX_BYTES = 8 * 1024 * 1024
    const val MAX_CHOICES = 2000

    fun descriptor(context: Context, id: String) = File(context.filesDir, "torrent-meta/$id.torrent")

    // Keep metadata outside the payload directory. A retry must use the same file indices.
    fun fetch(context: Context, task: TorrentTask): File {
        val temp = File.createTempFile("metadata-", ".tmp", context.cacheDir)
        try {
            if (task.source.startsWith("magnet:", true)) {
                val lookup = SessionManager()
                try {
                    lookup.start()
                    val data = lookup.fetchMagnet(task.source, 60, context.cacheDir)
                        ?: error("No metadata from peers. Retry when seeds are online.")
                    require(data.size in 1..MAX_BYTES) { "Invalid or oversized magnet metadata." }
                    temp.writeBytes(data)
                } finally { lookup.stop() }
            } else {
                val connection = URL(task.source).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                try {
                    require(connection.responseCode in 200..299) { "Torrent link returned HTTP ${connection.responseCode}." }
                    connection.inputStream.use { input ->
                        temp.outputStream().use { output ->
                            val buffer = ByteArray(16384)
                            var total = 0
                            while (true) {
                                if (Thread.interrupted()) throw InterruptedException()
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= MAX_BYTES) { "Torrent metadata exceeds 8 MiB." }
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                } finally { connection.disconnect() }
            }
            require(TorrentInfo(temp).numFiles() > 0) { "No files in this torrent." }
            return temp
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    fun entries(info: TorrentInfo): List<TorrentEntry> {
        val files = info.files()
        return (0 until info.numFiles()).mapNotNull { i ->
            if (files.padFileAt(i)) return@mapNotNull null
            require(files.fileFlags(i).and_(FileStorage.FLAG_SYMLINK).to_int() == 0) { "Links inside torrents are unsupported." }
            TorrentEntry(i, files.filePath(i), files.fileSize(i))
        }
    }

    fun choices(context: Context, id: String): String {
        require(TorrentTaskStore.list(context).any { it.id == id && it.status == "selecting" })
        val files = entries(TorrentInfo(descriptor(context, id)))
        return JSONArray().apply {
            files.forEach { put(JSONObject().put("index", it.index).put("path", it.path).put("size", it.size)) }
        }.toString()
    }
}
