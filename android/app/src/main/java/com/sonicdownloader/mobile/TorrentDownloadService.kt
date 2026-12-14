package com.sonicdownloader.mobile

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import org.json.JSONArray
import org.json.JSONObject
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.torrent_flags_t
import java.io.File
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

internal data class TorrentTask(
    val id: String, val source: String, val name: String, val status: String, val progress: Int,
    val error: String = "", val review: Boolean = false, val sequential: Boolean = false,
    val down: Int = 0, val up: Int = 0, val selected: List<Int> = emptyList()
) {
    fun json() = JSONObject().put("id", id).put("source", source).put("name", name)
        .put("status", status).put("progress", progress).put("error", error)
        .put("review", review).put("sequential", sequential).put("down", down).put("up", up)
        .put("selected", JSONArray(selected))

    companion object {
        fun from(j: JSONObject): TorrentTask {
            val files = j.optJSONArray("selected") ?: JSONArray()
            return TorrentTask(j.getString("id"), j.getString("source"), j.optString("name", "Torrent"),
                j.optString("status", "queued"), j.optInt("progress"), j.optString("error"),
                j.optBoolean("review"), j.optBoolean("sequential"), j.optInt("down"), j.optInt("up"),
                (0 until files.length()).map { files.getInt(it) })
        }
    }
}

internal object TorrentTaskStore {
    private const val PREFS = "sonic_torrent_tasks"
    fun list(c: Context): List<TorrentTask> = runCatching {
        val a = JSONArray(c.getSharedPreferences(PREFS, 0).getString("tasks", "[]"))
        (0 until a.length()).map { TorrentTask.from(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())
    // Rates change every tick. Keep telemetry out of SharedPreferences.
    val live = ConcurrentHashMap<String, JSONObject>()
    fun serialized(c: Context) = JSONArray().apply {
        list(c).forEach { task ->
            val summary = task.json()
            summary.remove("selected")
            summary.put("selectedCount", task.selected.size)
            if (task.status == "downloading") summary.put("live", live[task.id])
            put(summary)
        }
    }.toString()
    @Synchronized fun put(c: Context, task: TorrentTask) {
        val current = list(c).toMutableList()
        val index = current.indexOfFirst { it.id == task.id }
        if (index >= 0) current[index] = task else current.add(task)
        save(c, current)
    }
    @Synchronized fun remove(c: Context, id: String) = save(c, list(c).filterNot { it.id == id })
    private fun save(c: Context, tasks: List<TorrentTask>) { c.getSharedPreferences(PREFS, 0).edit().putString("tasks", JSONArray().apply { tasks.forEach { put(it.json()) } }.toString()).apply() }
}

class TorrentDownloadService : Service() {
    // All task transitions and handle operations run on the same thread.
    private val io = Executors.newSingleThreadScheduledExecutor()
    private val network = Executors.newFixedThreadPool(2)
    private val pending = mutableMapOf<String, Future<*>>()
    private val handles = mutableMapOf<String, TorrentHandle>()
    private var session: SessionManager? = null
    private var lastStart = 0

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Torrent downloads", NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(this, NOTIFICATION, notification("Torrent manager ready"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        io.execute {
            TorrentTaskStore.list(this).filter { it.status in setOf("queued", "downloading") }.forEach { prepare(it) }
        }
        io.scheduleWithFixedDelay({ refreshProgress() }, 1, 1, TimeUnit.SECONDS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        io.execute {
            lastStart = startId
            if (intent?.action == ACTION_ADD) {
                val source = intent.getStringExtra(EXTRA_SOURCE).orEmpty()
                if (source.isNotBlank()) prepare(TorrentTask(UUID.randomUUID().toString(), source, sourceName(source),
                    "queued", 0, review = intent.getBooleanExtra("review", false),
                    sequential = intent.getBooleanExtra("sequential", false),
                    down = intent.getIntExtra("down", 0), up = intent.getIntExtra("up", 0)))
            } else {
                val id = intent?.getStringExtra(EXTRA_ID) ?: return@execute
                val task = TorrentTaskStore.list(this).find { it.id == id } ?: return@execute
                runCatching { control(task, intent) }.onFailure { fail(task, it) }
            }
        }
        return START_STICKY
    }

    private fun control(task: TorrentTask, intent: Intent) {
        val id = task.id
        val handle = handles[id]
        when (intent.action) {
            ACTION_SELECT -> if (task.status == "selecting") {
                val selected = intent.getIntArrayExtra("indices")?.distinct().orEmpty()
                require(selected.isNotEmpty()) { "Choose at least one file." }
                prepare(task.copy(review = false, selected = selected))
            }
            ACTION_PAUSE -> if (task.status == "downloading") {
                handle?.pause()
                TorrentTaskStore.live.remove(id)
                TorrentTaskStore.put(this, task.copy(status = "paused"))
            }
            ACTION_RESUME -> if (task.status in setOf("paused", "failed", "cancelled")) {
                if (handle != null && handle.isValid) {
                    handle.resume()
                    TorrentTaskStore.put(this, task.copy(status = "downloading", error = ""))
                } else prepare(task)
            }
            ACTION_CANCEL, ACTION_REMOVE -> {
                if (intent.action == ACTION_CANCEL && task.status == "completed") return
                detach(id)
                File(filesDir, "torrent-downloads/$id").deleteRecursively()
                if (intent.action == ACTION_REMOVE || task.selected.isEmpty()) TorrentMetadata.descriptor(this, id).delete()
                if (intent.action == ACTION_REMOVE) TorrentTaskStore.remove(this, id)
                else TorrentTaskStore.put(this, task.copy(status = "cancelled", progress = 0))
            }
        }
    }

    private fun detach(id: String) {
        pending.remove(id)?.cancel(true)
        handles.remove(id)?.let { session?.remove(it) }
        TorrentTaskStore.live.remove(id)
    }

    private fun fail(task: TorrentTask, cause: Throwable) {
        detach(task.id)
        TorrentTaskStore.put(this, task.copy(status = "failed", error = cause.message ?: "Could not process this torrent."))
    }

    private fun prepare(previous: TorrentTask) {
        val task = previous.copy(status = "queued", error = "")
        val id = task.id
        TorrentTaskStore.put(this, task)
        val meta = TorrentMetadata.descriptor(this, id)
        if (meta.isFile || task.selected.isNotEmpty() || (!task.review && task.source.startsWith("magnet:", true))) {
            addTask(task, meta)
            return
        }
        // A cancelled or superseded request cannot put itself back into the queue.
        lateinit var request: Future<*>
        request = network.submit {
            val result = runCatching { TorrentMetadata.fetch(this, task) }
            if (io.isShutdown) result.getOrNull()?.delete()
            else io.execute {
                if (pending[id] !== request) {
                    result.getOrNull()?.delete()
                } else {
                    pending.remove(id)
                    runCatching {
                        val temp = result.getOrThrow()
                        meta.parentFile?.mkdirs()
                        if (!temp.renameTo(meta)) {
                            temp.delete()
                            error("Could not save torrent metadata.")
                        }
                        addTask(task, meta)
                    }.onFailure { fail(task, it) }
                }
            }
        }
        pending[id] = request
    }

    private fun addTask(task: TorrentTask, meta: File) {
        try {
            val info = if (meta.isFile) TorrentInfo(meta) else null
            require(info != null || task.selected.isEmpty()) { "Missing file list. Add this torrent again." }
            if (task.review && info != null) {
                require(info.numFiles() <= TorrentMetadata.MAX_CHOICES) { "Too many entries for the picker. Add without Choose files." }
                require(TorrentMetadata.entries(info).isNotEmpty()) { "No selectable files." }
                TorrentTaskStore.put(this, task.copy(name = info.name(), status = "selecting"))
                return
            }
            val active = session ?: SessionManager().also { it.start(); session = it }
            val root = File(filesDir, "torrent-downloads/${task.id}").apply { mkdirs() }
            val hash = info?.infoHashes()?.getBest()
                ?: org.libtorrent4j.AddTorrentParams.parseMagnetUri(task.source).getInfoHashes().getBest()
            require(active.find(hash)?.isValid != true) { "This torrent is already active." }
            val flags = if (task.sequential) TorrentFlags.SEQUENTIAL_DOWNLOAD else torrent_flags_t()
            if (info == null) active.download(task.source, root, flags)
            else {
                val selected = task.selected.toSet()
                val files = TorrentMetadata.entries(info)
                require(files.isNotEmpty() && files.count { it.index in selected } == selected.size) { "Invalid file selection." }
                val priorities = if (selected.isEmpty()) null else Array(info.numFiles()) {
                    if (it in selected) Priority.DEFAULT else Priority.IGNORE
                }
                active.download(info, root, null, priorities, null, flags)
            }
            var handle = active.find(hash)
            for (attempt in 1..30) {
                if (handle?.isValid == true) break
                Thread.sleep(100)
                handle = active.find(hash)
            }
            check(handle != null && handle.isValid) { "Torrent engine did not accept the transfer. Try again." }
            handles[task.id] = handle
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.setDownloadLimit(task.down * 1024)
            handle.setUploadLimit(task.up * 1024)
            handle.resume()
            TorrentTaskStore.put(this, task.copy(name = info?.name() ?: task.name, status = "downloading"))
        } catch (error: Throwable) { fail(task, error) }
    }

    private fun refreshProgress() {
        val started = lastStart
        val snapshot = TorrentTaskStore.list(this).associateBy { it.id }
        handles.toMap().forEach { (id, handle) ->
            val previous = snapshot[id] ?: return@forEach
            if (previous.status != "downloading") return@forEach
            runCatching {
                val status = handle.status()
                val code = status.errorCode()
                check(code == null || code.getValue() == 0) { code.getMessage() }
                val done = status.totalWantedDone()
                val total = status.totalWanted()
                TorrentTaskStore.live[id] = JSONObject().put("down", status.downloadPayloadRate())
                    .put("up", status.uploadPayloadRate()).put("peers", status.numPeers())
                    .put("seeds", status.numSeeds()).put("done", done).put("total", total)
                    .put("metadata", status.hasMetadata())
                val name = status.name().ifBlank { previous.name }
                if (status.hasMetadata() && status.isFinished() && done >= total) {
                    handle.pause()
                    val root = File(filesDir, "torrent-downloads/$id")
                    val selected = previous.selected.toSet()
                    val files = TorrentMetadata.entries(handle.torrentFile()).filter { selected.isEmpty() || it.index in selected }
                    require(files.isNotEmpty() && (selected.isEmpty() || selected.size == files.size))
                    exportFiles(root, files)
                    detach(id)
                    TorrentTaskStore.put(this, previous.copy(name = name, status = "completed", progress = 100))
                    root.deleteRecursively()
                    TorrentMetadata.descriptor(this, id).delete()
                } else {
                    val progress = if (total > 0) (done * 100.0 / total).toInt().coerceIn(0, 99) else 0
                    val updated = previous.copy(name = name, progress = progress)
                    if (previous != updated) TorrentTaskStore.put(this, updated)
                }
            }.onFailure { fail(previous, it) }
        }
        val tasks = TorrentTaskStore.list(this)
        val running = tasks.filter { it.status == "downloading" }
        if (started != 0 && running.isEmpty() && tasks.none { it.status == "queued" }) {
            // Let any pending resume or add command finish before releasing the foreground service.
            io.execute {
                if (TorrentTaskStore.list(this).none { it.status == "downloading" || it.status == "queued" }) {
                    stopSelfResult(started)
                }
            }
            return
        }
        val percent = running.takeIf { it.isNotEmpty() }?.map { it.progress }?.average()?.toInt()
        val message = when {
            running.size == 1 -> "${running.first().progress}% · ${running.first().name}"
            running.size > 1 -> "${running.size} active · $percent% average"
            tasks.any { it.status == "queued" } -> "Preparing torrent"
            else -> "No active transfers"
        }
        if (message != lastMessage) {
            lastMessage = message
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION, notification(message, percent))
        }
    }

    private fun exportFiles(root: File, files: List<TorrentEntry>) {
        val created = mutableListOf<android.net.Uri>()
        val directory = root.canonicalFile
        val prefix = directory.path + File.separator
        try {
            for (entry in files) {
                val file = File(directory, entry.path)
                require(file.canonicalPath.startsWith(prefix) && file.canonicalFile == file.absoluteFile &&
                    file.isFile && file.length() == entry.size) { "A selected file is incomplete or unavailable." }
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE,
                        android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
                            ?: "application/octet-stream")
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/Sonic")
                    put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("Could not create ${file.name} in Downloads.")
                created.add(uri)
                val copied = contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                check(copied == entry.size) { "Could not save ${file.name}." }
            }
            val ready = android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0) }
            created.forEach { check(contentResolver.update(it, ready, null, null) == 1) { "Could not publish download." } }
        } catch (error: Throwable) {
            for (uri in created) runCatching { contentResolver.delete(uri, null, null) }
            throw error
        }
    }

    private var lastMessage = ""
    private fun notification(message: String, percent: Int? = null) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("SONIC torrent manager")
        .setContentText(message).setOngoing(true).setOnlyAlertOnce(true)
        .setContentIntent(SonicNotifications.open(this, "torrent"))
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setProgress(if (percent == null) 0 else 100, percent ?: 0, false).build()
    private fun sourceName(source: String) = runCatching { UriName.name(source) }.getOrDefault("Torrent")
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        network.shutdownNow()
        io.execute {
            handles.keys.forEach { TorrentTaskStore.live.remove(it) }
            session?.stop()
        }
        io.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "sonic-torrents"
        private const val NOTIFICATION = 8132
        private const val EXTRA_SOURCE = "torrent_source"
        private const val EXTRA_ID = "torrent_id"
        private const val ACTION_ADD = "com.sonicdownloader.torrent.ADD"
        private const val ACTION_PAUSE = "com.sonicdownloader.torrent.PAUSE"
        private const val ACTION_RESUME = "com.sonicdownloader.torrent.RESUME"
        private const val ACTION_CANCEL = "com.sonicdownloader.torrent.CANCEL"
        private const val ACTION_REMOVE = "com.sonicdownloader.torrent.REMOVE"
        private const val ACTION_SELECT = "com.sonicdownloader.torrent.SELECT"
        fun enqueue(context: Context, source: String, review: Boolean = false, sequential: Boolean = false, down: Int = 0, up: Int = 0) =
            context.startForegroundService(Intent(context, TorrentDownloadService::class.java).setAction(ACTION_ADD)
                .putExtra(EXTRA_SOURCE, source).putExtra("review", review).putExtra("sequential", sequential)
                .putExtra("down", down).putExtra("up", up))

        fun select(context: Context, id: String, indices: IntArray) =
            context.startForegroundService(Intent(context, TorrentDownloadService::class.java).setAction(ACTION_SELECT)
                .putExtra(EXTRA_ID, id).putExtra("indices", indices))

        fun control(context: Context, id: String, action: String) { val mapped = when (action) { "pause" -> ACTION_PAUSE; "resume" -> ACTION_RESUME; "cancel" -> ACTION_CANCEL; "remove" -> ACTION_REMOVE; else -> return }; context.startForegroundService(Intent(context, TorrentDownloadService::class.java).setAction(mapped).putExtra(EXTRA_ID, id)) }
    }
}

private object UriName { fun name(raw: String): String = if (raw.startsWith("magnet:", true)) UriDecode.decode(raw.substringAfter("dn=", "Torrent").substringBefore('&')) else URL(raw).path.substringAfterLast('/').ifBlank { "Torrent" }.removeSuffix(".torrent") }
private object UriDecode { fun decode(raw: String) = java.net.URLDecoder.decode(raw, "UTF-8") }
