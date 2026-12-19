package com.sonicdownloader.mobile

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal data class ManagedDownload(
    val id: String,
    val url: String,
    val filename: String,
    val status: String,
    val bytes: Long,
    val total: Long,
    val category: String,
    val scheduledAt: Long,
    val error: String = "",
    val contentUri: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val validator: String = "",
    val retries: Int = 0,
    val retryAt: Long = 0
) {
    fun json() = JSONObject().put("id", id).put("url", url).put("filename", filename)
        .put("status", status).put("bytes", bytes).put("total", total).put("category", category)
        .put("scheduledAt", scheduledAt).put("error", error).put("contentUri", contentUri)
        .put("createdAt", createdAt).put("validator", validator)
        .put("retries", retries).put("retryAt", retryAt)

    companion object {
        fun from(json: JSONObject) = ManagedDownload(
            id = json.optString("id"), url = json.optString("url"), filename = json.optString("filename"),
            status = json.optString("status", "queued"), bytes = json.optLong("bytes"), total = json.optLong("total"),
            category = json.optString("category", "other"), scheduledAt = json.optLong("scheduledAt"),
            error = json.optString("error"), contentUri = json.optString("contentUri"), createdAt = json.optLong("createdAt", System.currentTimeMillis()),
            validator = json.optString("validator"), retries = json.optInt("retries"),
            retryAt = json.optLong("retryAt")
        )
    }
}

internal object ManagedDownloadStore {
    private const val PREFS = "sonic_managed_downloads"
    private const val TASKS = "tasks"
    private val lock = Any()

    fun list(context: Context): List<ManagedDownload> = synchronized(lock) {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TASKS, "[]") ?: "[]"
        runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index -> runCatching { ManagedDownload.from(array.getJSONObject(index)) }.getOrNull() }
                .sortedByDescending { it.createdAt }
        }.getOrDefault(emptyList())
    }

    // Keep frequent speed and progress samples out of the persistent task list.
    val live = ConcurrentHashMap<String, TransferSample>()

    fun serialized(context: Context): String = JSONArray().apply {
        val now = SystemClock.elapsedRealtime()
        list(context).forEach { task ->
            val item = task.json()
            item.remove("validator")
            if (task.retryAt > 0) {
                item.put("retryLimit", DirectRetry.limit)
                item.put("retrySeconds", (task.retryAt - System.currentTimeMillis() + 999).coerceAtLeast(0) / 1000)
            }
            item.put("canResume", task.validator.isNotBlank())
            if (task.status == "downloading") live[task.id]?.let { sample ->
                item.put("bytes", sample.bytes).put("bytesPerSecond", sample.rateAt(now))
            }
            put(item)
        }
    }.toString()

    fun setAllPaused(context: Context, pause: Boolean): List<String> = synchronized(lock) {
        val changed = mutableListOf<String>()
        val next = listUnsafe(context).map { task ->
            when {
                pause && task.status in setOf("queued", "downloading") -> {
                    changed.add(task.id)
                    task.copy(status = "paused", retryAt = 0, retries = 0, bytes = part(context, task.id).length(), error = "")
                }
                !pause && task.status == "paused" -> {
                    changed.add(task.id)
                    task.copy(status = "queued", error = "")
                }
                else -> task
            }
        }
        if (changed.isNotEmpty()) write(context, next)
        changed
    }

    fun part(context: Context, id: String) = File(context.filesDir, "managed-downloads/$id.part")

    fun add(context: Context, url: String, preferredName: String, scheduledAt: Long): String {
        val normalized = URL(url.trim())
        require(normalized.protocol.equals("http", true) || normalized.protocol.equals("https", true)) { "Use an HTTP or HTTPS file link." }
        require(normalized.userInfo == null) { "Links with embedded usernames or passwords are not accepted." }
        val id = UUID.randomUUID().toString()
        val fallback = URLUtil.guessFileName(normalized.toString(), null, null).ifBlank { "download" }
        val filename = cleanName(preferredName.ifBlank { fallback })
        val scheduled = scheduledAt > System.currentTimeMillis() + 5_000
        val task = ManagedDownload(id, normalized.toString(), filename, if (scheduled) "scheduled" else "queued", 0, 0, categoryFor(filename), if (scheduled) scheduledAt else 0)
        synchronized(lock) {
            val tasks = listUnsafe(context)
            require(tasks.none { it.status in listOf("scheduled", "queued", "downloading", "paused") &&
                it.url.substringBefore('#') == task.url.substringBefore('#') }) { "This link is already in the download manager." }
            write(context, tasks + task)
        }
        if (scheduled) schedule(context, task)
        return id
    }

    fun update(context: Context, id: String, transform: (ManagedDownload) -> ManagedDownload): ManagedDownload? = synchronized(lock) {
        var updated: ManagedDownload? = null
        val next = listUnsafe(context).map { task -> if (task.id == id) transform(task).also { updated = it } else task }
        write(context, next)
        updated
    }

    fun remove(context: Context, id: String) = synchronized(lock) {
        write(context, listUnsafe(context).filterNot { it.id == id })
        part(context, id).delete()
        cancelAlarm(context, id)
    }

    // Android can discard alarms and stop the process while a transfer is active.
    fun restore(context: Context) {
        val tasks = list(context)
        val now = System.currentTimeMillis()
        var start = tasks.any { it.status == "queued" || it.status == "downloading" }
        for (task in tasks.filter { it.status == "scheduled" }) {
            if (task.scheduledAt > now) schedule(context, task)
            else if (queueIfDue(context, task.id)) start = true
        }
        if (start) DirectDownloadService.start(context)
    }

    fun queueIfDue(context: Context, id: String): Boolean = update(context, id) {
        if (it.status == "scheduled" && it.scheduledAt <= System.currentTimeMillis())
            it.copy(status = "queued", scheduledAt = 0) else it
    }?.status == "queued"

    private fun schedule(context: Context, task: ManagedDownload) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ManagedDownloadAlarmReceiver::class.java).putExtra("taskId", task.id)
        val pending = PendingIntent.getBroadcast(context, task.id.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, task.scheduledAt, pending)
    }

    private fun cancelAlarm(context: Context, id: String) {
        val intent = Intent(context, ManagedDownloadAlarmReceiver::class.java).putExtra("taskId", id)
        val pending = PendingIntent.getBroadcast(context, id.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
    }

    private fun listUnsafe(context: Context): List<ManagedDownload> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TASKS, "[]") ?: "[]"
        val array = JSONArray(raw)
        return (0 until array.length()).mapNotNull { runCatching { ManagedDownload.from(array.getJSONObject(it)) }.getOrNull() }
    }

    private fun write(context: Context, tasks: List<ManagedDownload>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(TASKS, JSONArray().apply { tasks.forEach { put(it.json()) } }.toString()).commit()
    }

    private fun cleanName(value: String) = value.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(180).ifBlank { "download" }
    private fun categoryFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp3", "m4a", "aac", "ogg", "opus", "flac", "wav" -> "audio"
        "mp4", "m4v", "mov", "webm", "mkv", "avi", "3gp" -> "video"
        "jpg", "jpeg", "png", "gif", "webp", "svg", "bmp" -> "images"
        "zip", "rar", "7z", "gz", "tar", "bz2", "xz" -> "archives"
        "pdf", "doc", "docx", "txt", "rtf", "xls", "xlsx", "ppt", "pptx", "epub" -> "documents"
        else -> "other"
    }
}

class ManagedDownloadAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val taskId = intent?.getStringExtra("taskId") ?: return
        if (ManagedDownloadStore.queueIfDue(context, taskId)) {
            // A restricted background start leaves the job queued for the next launch.
            try { DirectDownloadService.start(context) } catch (_: IllegalStateException) { }
        }
    }
}

class DirectDownloadService : Service() {
    private val workers = Executors.newFixedThreadPool(2)
    private val active = ConcurrentHashMap.newKeySet<String>()
    private val connections = ConcurrentHashMap<String, HttpURLConnection>()
    private val main = Handler(Looper.getMainLooper())
    private val retryWakeup = Runnable { pump() }
    @Volatile private var destroyed = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        channel()
        ManagedDownloadStore.list(this).filter { it.status == "downloading" }.forEach { task ->
            ManagedDownloadStore.update(this, task.id) { it.copy(status = "queued", error = "Resuming after app restart.") }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        val id = intent?.getStringExtra(EXTRA_ID)
        when (intent?.action) {
            ACTION_PAUSE_ALL -> ManagedDownloadStore.setAllPaused(this, true).forEach { connections.remove(it)?.disconnect() }
            ACTION_RESUME_ALL -> ManagedDownloadStore.setAllPaused(this, false)
            ACTION_PAUSE -> id?.let { control(it, "paused") }
            ACTION_CANCEL -> id?.let { control(it, "cancelled") }
            ACTION_RESUME, ACTION_RETRY -> id?.let { ManagedDownloadStore.update(this, it) { task ->
                when {
                    task.status == "queued" && task.retryAt > 0 -> task.copy(retryAt = 0, error = "")
                    task.status in setOf("paused", "scheduled", "failed", "cancelled") ->
                        task.copy(status = "queued", error = "", scheduledAt = 0, retries = 0, retryAt = 0)
                    else -> task
                }
            } }
            ACTION_REMOVE -> id?.let { control(it, "cancelled"); ManagedDownloadStore.remove(this, it) }
        }
        pump()
        return START_STICKY
    }

    private fun control(id: String, state: String) {
        val part = ManagedDownloadStore.part(this, id)
        val task = ManagedDownloadStore.update(this, id) {
            if (it.status !in setOf("downloading", "queued", "paused", "scheduled")) it
            else if (state == "cancelled") it.copy(status = state, retryAt = 0, retries = 0, bytes = 0, error = "Cancelled.", validator = "")
            else it.copy(status = state, retryAt = 0, retries = 0, bytes = part.length(), error = "")
        }
        if (task?.status != state) return
        connections.remove(id)?.disconnect()
        if (state == "cancelled") part.delete()
    }

    // One timer for the next retry. Waiting files do not occupy either worker.
    private fun pump() {
        if (destroyed) return
        main.removeCallbacks(retryWakeup)
        val now = System.currentTimeMillis()
        val pending = ManagedDownloadStore.list(this)
            .filter { it.status == "queued" && it.id !in active }.sortedBy { it.createdAt }
        var wakeAt: Long? = null
        for (task in pending) {
            if (active.size >= 2) break
            if (task.retryAt > now) {
                wakeAt = minOf(wakeAt ?: task.retryAt, task.retryAt)
                continue
            }
            active.add(task.id)
            workers.execute { runTask(task.id) }
        }
        if (wakeAt != null) main.postDelayed(retryWakeup, wakeAt - now)
        if (active.isEmpty() && pending.isEmpty()) {
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            acquireWakeLock()
            updateNotification()
        }
    }

    private fun runTask(id: String) {
        try {
            val started = ManagedDownloadStore.update(this, id) { if (it.status == "queued") it.copy(status = "downloading", error = "", retryAt = 0) else it }
            if (started?.status != "downloading") return
            download(started)
        } catch (error: Throwable) {
            ManagedDownloadStore.update(this, id) {
                if (it.status != "downloading" || destroyed) return@update it
                val delay = DirectRetry.delayMillis(error, it.retries)
                val bytes = ManagedDownloadStore.part(this, id).length()
                if (delay == null) it.copy(status = "failed", bytes = bytes,
                    error = error.message?.take(220) ?: "Download failed.")
                else it.copy(status = "queued", bytes = bytes, retries = it.retries + 1,
                    retryAt = System.currentTimeMillis() + delay, error = "")
            }
        } finally {
            connections.remove(id)?.disconnect()
            ManagedDownloadStore.live.remove(id)
            val current = ManagedDownloadStore.list(this).firstOrNull { it.id == id }
            if (current == null || current.status == "cancelled") ManagedDownloadStore.part(this, id).delete()
            main.post {
                active.remove(id)
                pump()
            }
        }
    }

    private fun download(task: ManagedDownload, allowResume: Boolean = true) {
        val part = ManagedDownloadStore.part(this, task.id)
        val folder = requireNotNull(part.parentFile).apply { mkdirs() }
        var offset = if (allowResume) DirectTransfer.resumeOffset(part.length(), task.total, task.validator) else 0L
        val connection = URL(task.url).openConnection() as HttpURLConnection
        connections[task.id] = connection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "SONIC-Downloader/1.0 (Android)")
            connection.setRequestProperty("Accept", "*/*")
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0) {
                connection.setRequestProperty("Range", "bytes=$offset-")
                connection.setRequestProperty("If-Range", task.validator)
            }
            if (ManagedDownloadStore.list(this).none { it.id == task.id && it.status == "downloading" }) return
            val code = connection.responseCode
            val length = connection.getHeaderFieldLong("Content-Length", -1L)
            val validator = DirectTransfer.validator(connection)
            val partial = if (code == HttpURLConnection.HTTP_PARTIAL)
                DirectTransfer.verifiedTotal(offset, task.total, task.validator, validator,
                    connection.getHeaderField("Content-Range"), length) else null
            if (offset > 0 && (code == 416 || (code == HttpURLConnection.HTTP_PARTIAL && partial == null))) {
                // Refuse to join incompatible pieces. Make at most one clean request.
                if (connections.remove(task.id, connection)) {
                    connection.disconnect()
                    download(task, allowResume = false)
                }
                return
            }
            val total = when {
                partial != null -> partial
                code == HttpURLConnection.HTTP_OK -> {
                    offset = 0
                    length
                }
                code == HttpURLConnection.HTTP_PARTIAL -> error("The server returned an invalid file range.")
                else -> throw TransferHttpError(code, connection.getHeaderField("Retry-After"))
            }
            if (connections[task.id] !== connection) return
            // The old bytes cannot be paired with the new validator, even after a process restart.
            if (offset == 0L && part.exists()) check(part.delete()) { "Could not restart this transfer." }
            if (total > 0) {
                val free = folder.usableSpace
                check(total <= free && total - offset <= free - total) {
                    "Not enough space to download and save this file. Free some storage, then retry."
                }
            }
            val mime = connection.contentType
            val filename = chooseFilename(task.filename, task.url, connection.getHeaderField("Content-Disposition"), mime)
            val current = ManagedDownloadStore.update(this, task.id) {
                if (it.status != "downloading") it else it.copy(filename = filename, category = categoryFor(filename),
                    total = total, bytes = offset, validator = validator)
            }
            if (current?.status != "downloading" || connections[task.id] !== connection) return
            val meter = TransferMeter(offset, SystemClock.elapsedRealtime())
            val buffer = ByteArray(64 * 1024)
            connection.inputStream.use { input -> FileOutputStream(part, offset > 0).use { output ->
                while (connections[task.id] === connection) {
                    val read = input.read(buffer)
                    if (connections[task.id] !== connection) return
                    if (read < 0) break
                    check(total < 0 || read <= total - offset) { "Server sent more data than expected." }
                    output.write(buffer, 0, read)
                    offset += read
                    meter.sample(offset, SystemClock.elapsedRealtime())?.let { sample ->
                        ManagedDownloadStore.live[task.id] = sample
                        updateNotification()
                    }
                }
                output.fd.sync()
            } }
            if (connections[task.id] !== connection) return
            if (total >= 0 && part.length() != total) throw EOFException("The file ended before the full download arrived.")
            ManagedDownloadStore.live[task.id] = TransferSample(offset, 0, SystemClock.elapsedRealtime())
            val uri = saveFile(part, filename, mime)
            val result = ManagedDownloadStore.update(this, task.id) {
                if (it.status != "downloading" || connections[task.id] !== connection) it
                else it.copy(status = "completed", filename = filename, bytes = offset, total = offset,
                    contentUri = uri.toString(), error = "", validator = "")
            }
            if (result?.contentUri != uri.toString()) {
                contentResolver.delete(uri, null, null)
                return
            }
            part.delete()
            showCompletion(filename)
        } finally {
            if (connections.remove(task.id, connection)) connection.disconnect()
        }
    }

    private fun saveFile(source: File, filename: String, remoteMime: String?): Uri {
        val extension = filename.substringAfterLast('.', "").lowercase()
        val mime = remoteMime?.substringBefore(';')?.takeIf { it.contains('/') } ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Sonic")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Android could not create the destination file.")
        try {
            val copied = contentResolver.openOutputStream(uri)?.use { out -> source.inputStream().use { it.copyTo(out) } }
            check(copied == source.length()) { "Android could not save the complete file." }
            check(contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) == 1) {
                "Android could not publish the saved file."
            }
            return uri
        } catch (error: Throwable) {
            contentResolver.delete(uri, null, null)
            throw error
        }
    }

    private fun chooseFilename(current: String, url: String, disposition: String?, mime: String?): String {
        val guessed = URLUtil.guessFileName(url, disposition, mime)
        val candidate = if (current.isBlank() || current == "download") guessed else current
        return candidate.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(180).ifBlank { "download" }
    }

    private fun categoryFor(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
        "mp3", "m4a", "aac", "ogg", "opus", "flac", "wav" -> "audio"
        "mp4", "m4v", "mov", "webm", "mkv", "avi", "3gp" -> "video"
        "jpg", "jpeg", "png", "gif", "webp", "svg", "bmp" -> "images"
        "zip", "rar", "7z", "gz", "tar", "bz2", "xz" -> "archives"
        "pdf", "doc", "docx", "txt", "rtf", "xls", "xlsx", "ppt", "pptx", "epub" -> "documents"
        else -> "other"
    }

    private fun channel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Direct file downloads", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun notification(title: String, text: String, percent: Int? = null): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(title).setContentText(text)
        .setContentIntent(SonicNotifications.open(this, "manager"))
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .addAction(android.R.drawable.ic_media_pause, "Pause all", PendingIntent.getForegroundService(
            this, NOTIFICATION_ID, Intent(this, DirectDownloadService::class.java).setAction(ACTION_PAUSE_ALL),
            PendingIntent.FLAG_IMMUTABLE))
        .setProgress(100, percent ?: 0, percent == null)
        .setOngoing(true).setOnlyAlertOnce(true).setCategory(NotificationCompat.CATEGORY_PROGRESS).build()

    private fun updateNotification() {
        if (destroyed) return
        val tasks = ManagedDownloadStore.list(this)
        val current = tasks.filter { it.status == "downloading" }
        if (current.isEmpty()) {
            val next = tasks.filter { it.status == "queued" && it.retryAt > 0 }.minByOrNull { it.retryAt } ?: return
            val time = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(next.retryAt))
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID,
                notification(next.filename, "Retry ${next.retries} of ${DirectRetry.limit} at $time"))
            return
        }
        val percent = if (current.isEmpty() || current.any { it.total <= 0 }) null else
            (100.0 * current.sumOf { ManagedDownloadStore.live[it.id]?.bytes ?: it.bytes } / current.sumOf { it.total }).toInt().coerceIn(0, 100)
        val title = current.singleOrNull()?.filename ?: if (current.isEmpty()) "Preparing download" else "Downloading ${current.size} files"
        val now = SystemClock.elapsedRealtime()
        val rate = current.sumOf { ManagedDownloadStore.live[it.id]?.rateAt(now) ?: 0L }
        val text = (percent?.let { "$it% downloaded" } ?: "Downloading · size unknown") +
            if (rate > 0) " · " + android.text.format.Formatter.formatShortFileSize(this, rate) + "/s" else ""
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification(title, text, percent))
    }

    private fun startAsForeground() {
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification("Download manager ready", "Preparing your downloads"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun acquireWakeLock() {
        val lock = wakeLock ?: (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sonic:DirectDownloads").apply { setReferenceCounted(false) }
            .also { wakeLock = it }
        if (!lock.isHeld) lock.acquire(TimeUnit.HOURS.toMillis(5))
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
    }

    private fun showCompletion(filename: String) {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("Download complete")
            .setContentText(filename).setContentIntent(SonicNotifications.open(this, "downloads")).setAutoCancel(true).build())
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        destroyed = true
        main.removeCallbacks(retryWakeup)
        connections.values.forEach { it.disconnect() }
        releaseWakeLock()
        workers.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "sonic-direct-downloads"
        private const val NOTIFICATION_ID = 47632
        const val ACTION_START = "com.sonicdownloader.mobile.managed.START"
        const val ACTION_PAUSE_ALL = "com.sonicdownloader.mobile.managed.PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.sonicdownloader.mobile.managed.RESUME_ALL"
        const val ACTION_PAUSE = "com.sonicdownloader.mobile.managed.PAUSE"
        const val ACTION_CANCEL = "com.sonicdownloader.mobile.managed.CANCEL"
        const val ACTION_RESUME = "com.sonicdownloader.mobile.managed.RESUME"
        const val ACTION_RETRY = "com.sonicdownloader.mobile.managed.RETRY"
        const val ACTION_REMOVE = "com.sonicdownloader.mobile.managed.REMOVE"
        const val EXTRA_ID = "managedDownloadId"

        fun start(context: Context, id: String? = null, action: String = ACTION_START) {
            val intent = Intent(context, DirectDownloadService::class.java).setAction(action)
            if (id != null) intent.putExtra(EXTRA_ID, id)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }
    }
}
