package com.sonicdownloader.mobile

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.ClipData
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.widget.FrameLayout
import android.provider.MediaStore
import android.content.ContentUris
import android.content.pm.PackageManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import org.json.JSONObject
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import java.util.Date
import org.json.JSONArray
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private lateinit var api: LocalApiServer
    private lateinit var appUpdater: AppUpdater
    private val playback = PlaybackBarConnection(this) { state ->
        if (::webView.isInitialized && !isDestroyed && !isFinishing) {
            val data = JSONObject.quote(state?.toString() ?: "null")
            webView.evaluateJavascript("window.dispatchEvent(new CustomEvent('sonic-playback', {detail: JSON.parse($data)}))", null)
        }
    }
    private val pendingShare = AtomicReference("")
    private val notificationTarget = AtomicReference("")
    private val libraryWorker = Executors.newSingleThreadExecutor()
    private var updateReceiverRegistered = false
    private val updateResultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            dispatchAppUpdateEvent(JSONObject()
                .put("type", intent.getStringExtra(AppUpdateInstallReceiver.EXTRA_TYPE) ?: "install-failed")
                .put("message", intent.getStringExtra(AppUpdateInstallReceiver.EXTRA_MESSAGE) ?: "Android installer status changed."))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receiveIntent(intent)
        runCatching { SonicNotifications.initialize(this) }
        runCatching { ManagedDownloadStore.restore(this) }
        window.statusBarColor = android.graphics.Color.rgb(9, 14, 24)
        window.navigationBarColor = android.graphics.Color.rgb(9, 14, 24)
        try {
            prepareMediaEngine()
            YoutubeDL.getInstance().init(applicationContext)
            FFmpeg.getInstance().init(applicationContext)
        } catch (error: Exception) {
            android.widget.Toast.makeText(this, "Media engine could not start: ${error.message}", android.widget.Toast.LENGTH_LONG).show()
        }
        if (TorrentTaskStore.list(this).any { it.status == "queued" || it.status == "downloading" }) {
            runCatching { startForegroundService(Intent(this, TorrentDownloadService::class.java)) }
        }

        api = LocalApiServer(this)
        try {
            api.start(10_000, false)
        } catch (error: Exception) {
            android.widget.Toast.makeText(this, "Local media service could not start: ${error.message}", android.widget.Toast.LENGTH_LONG).show()
            finish(); return
        }

        appUpdater = AppUpdater(this, ::dispatchAppUpdateEvent)
        webView = WebView(this).apply {
            setBackgroundColor(android.graphics.Color.rgb(9, 14, 24))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
                    handleWebNavigation(request?.url)

                @Suppress("DEPRECATION")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean =
                    handleWebNavigation(url?.let(Uri::parse))
            }
            addJavascriptInterface(AndroidDownloads(api), "sonicAndroidDownloads")
            loadUrl("http://${LocalApiServer.HOST}/")
        }
        if (Build.VERSION.SDK_INT >= 35) {
            // Keep the sticky WebView header clear of the status bar in edge-to-edge mode.
            setContentView(FrameLayout(this).apply {
                setBackgroundColor(android.graphics.Color.rgb(8, 12, 24))
                addView(webView)
                setOnApplyWindowInsetsListener { view, insets ->
                    val edges = insets.getInsets(WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                    view.setPadding(edges.left, edges.top, edges.right, edges.bottom)
                    WindowInsets.CONSUMED
                }
            })
        } else setContentView(webView)
        val updateFilter = IntentFilter(AppUpdateInstallReceiver.ACTION_UPDATE_RESULT)
        ContextCompat.registerReceiver(this, updateResultReceiver, updateFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        updateReceiverRegistered = true
    }

    // The library extracts its engine only on a fresh install. Upgrade that copy too,
    // preserving any newer stable release installed from Settings.
    private fun prepareMediaEngine() {
        val bundled = getString(R.string.engine_version)
        val prefs = getSharedPreferences("sonic_engine", MODE_PRIVATE)
        val target = java.io.File(noBackupFilesDir, "youtubedl-android/yt-dlp/yt-dlp")
        if (target.isFile && (prefs.getString("bundled", "") == bundled ||
                YoutubeDL.getInstance().version(applicationContext).orEmpty() >= bundled)) return
        val directory = requireNotNull(target.parentFile)
        directory.mkdirs()
        val temp = java.io.File.createTempFile("engine-", ".tmp", directory)
        try {
            resources.openRawResource(R.raw.ytdlp).use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            }
            check(temp.renameTo(target)) { "Could not install the bundled media engine." }
            prefs.edit().putString("bundled", bundled).apply()
        } finally {
            temp.delete()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveIntent(intent)
    }

    private fun receiveIntent(intent: Intent) {
        if (intent.action == SonicNotifications.VIEW) {
            val screen = intent.getStringExtra("screen") ?: return
            if (screen !in SonicNotifications.targets) return
            notificationTarget.set(screen)
            if (::webView.isInitialized) webView.evaluateJavascript("window.dispatchEvent(new Event('sonic-notification'))", null)
            return
        }
        if (intent.action != Intent.ACTION_SEND || intent.type != "text/plain") return
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.take(32768)?.toString() ?: return
        pendingShare.updateAndGet { previous -> (previous + "\n" + text).takeLast(65536) }
        if (::webView.isInitialized) {
            webView.evaluateJavascript("window.dispatchEvent(new Event('sonic-share'))", null)
        }
    }

    private fun dispatchAppUpdateEvent(event: JSONObject) {
        if (!::webView.isInitialized || isFinishing || isDestroyed) return
        val serialized = JSONObject.quote(event.toString())
        webView.evaluateJavascript(
            "window.dispatchEvent(new CustomEvent('sonic-app-update', { detail: JSON.parse($serialized) }));",
            null
        )
    }

    private fun handleWebNavigation(uri: Uri?): Boolean {
        if (uri == null) return false
        if (uri.scheme == "http" && uri.encodedAuthority == LocalApiServer.HOST) return false
        if (uri.scheme == "https" || uri.scheme == "http") {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            return true
        }
        return true
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode == 741 && ::webView.isInitialized) {
            webView.evaluateJavascript("window.dispatchEvent(new Event('sonic-alert-permission'))", null)
        }
    }

    override fun onStart() {
        super.onStart()
        if (::webView.isInitialized) playback.start()
    }

    override fun onStop() {
        playback.stop()
        super.onStop()
    }

    override fun onBackPressed() {
        if (!::webView.isInitialized) return super.onBackPressed()
        webView.evaluateJavascript(
            """(() => {
                const dialog = document.querySelector('dialog.patch-notes[open], dialog.playlist-editor[open]');
                if (!dialog || document.querySelector('dialog.shared-links[open]')) return false;
                dialog.close();
                return true;
            })()"""
        ) { handled ->
            if (handled != "true" && !isFinishing && !isDestroyed) navigateBack()
        }
    }

    private fun navigateBack() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        libraryWorker.shutdownNow()
        if (updateReceiverRegistered) unregisterReceiver(updateResultReceiver)
        if (::appUpdater.isInitialized) appUpdater.close()
        if (::webView.isInitialized) webView.destroy()
        if (::api.isInitialized) api.stop()
        super.onDestroy()
    }

    private inner class AndroidDownloads(private val localApi: LocalApiServer) {
        @JavascriptInterface
        fun takeNotificationTarget(): String = notificationTarget.getAndSet("")

        @JavascriptInterface
        fun notificationSettings(): String {
            val prefs = SonicNotifications.prefs(this@MainActivity)
            val manager = getSystemService(NotificationManager::class.java)
            return JSONObject().put("allowed", manager.areNotificationsEnabled())
                .put("updates", prefs.getBoolean("updates", true))
                .put("progress", prefs.getBoolean("progress", true)).toString()
        }

        @JavascriptInterface
        fun setNotificationOption(option: String, enabled: Boolean): Boolean {
            if (option != "updates" && option != "progress") return false
            val context = this@MainActivity
            val prefs = SonicNotifications.prefs(context)
            prefs.edit().putBoolean(option, enabled).apply()
            if (option == "progress" && !enabled) DownloadProgress.clearAll(context)
            if (option == "updates" && !runCatching { SonicNotifications.schedule(context) }.getOrDefault(false)) {
                prefs.edit().putBoolean(option, !enabled).apply()
                return false
            }
            if (enabled) requestNotifications()
            return true
        }

        @JavascriptInterface
        fun openNotificationSettings() {
            runOnUiThread {
                startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
            }
        }

        @JavascriptInterface
        fun promptForAlertsOnce() {
            val prefs = SonicNotifications.prefs(this@MainActivity)
            if (prefs.getBoolean("prompted", false)) return
            prefs.edit().putBoolean("prompted", true).apply()
            if (prefs.getBoolean("progress", true) || prefs.getBoolean("updates", true)) requestNotifications()
        }

        @JavascriptInterface
        fun takeSharedText(): String = pendingShare.getAndSet("")

        @JavascriptInterface
        fun getStorageSpace(): String = runCatching {
            val volume = android.os.StatFs(requireNotNull(getExternalFilesDir(null)).absolutePath)
            JSONObject().put("free", volume.availableBytes).put("total", volume.totalBytes).toString()
        }.getOrDefault("{}")

        @JavascriptInterface
        fun getAppVersion(): String = this@MainActivity.packageManager
            .getPackageInfo(this@MainActivity.packageName, 0).versionName.orEmpty()

        @JavascriptInterface
        fun checkAppUpdate() = appUpdater.check()

        @JavascriptInterface
        fun downloadAppUpdate() = appUpdater.download()

        @JavascriptInterface
        fun installAppUpdate() = appUpdater.install()

        @JavascriptInterface
        fun getApiToken(): String = localApi.apiToken

        @JavascriptInterface
        fun readClipboard(): String = runCatching {
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString().orEmpty()
        }.getOrDefault("")

        @JavascriptInterface
        fun requestNotifications(): Boolean {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                runOnUiThread { requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 741) }
            }
            return true
        }

        @JavascriptInterface
        fun notify(title: String, message: String): Boolean = runCatching {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel("sonic-downloads", "SONIC downloads", NotificationManager.IMPORTANCE_DEFAULT))
            val notification = NotificationCompat.Builder(this@MainActivity, "sonic-downloads")
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title).setContentText(message).setAutoCancel(true)
                .setContentIntent(SonicNotifications.open(this@MainActivity, "downloads")).build()
            manager.notify(System.currentTimeMillis().toInt(), notification)
            true
        }.getOrDefault(false)

        @JavascriptInterface
        fun refreshLibrary(requestId: Int) {
            libraryWorker.execute {
                val result = runCatching { listSavedDownloads() }.getOrNull()
                val payload = JSONObject().put("requestId", requestId).put("files", result)
                val encoded = JSONObject.quote(payload.toString())
                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    webView.evaluateJavascript(
                        "window.dispatchEvent(new CustomEvent('sonic-library', { detail: JSON.parse($encoded) }))", null
                    )
                }
            }
        }

        private fun listSavedDownloads(): JSONArray {
            val rows = JSONArray()
            val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.RELATIVE_PATH)
            val cursor = contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection,
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.IS_PENDING} = 0",
                arrayOf("Download/Sonic/"), "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")
            requireNotNull(cursor).use {
                while (it.moveToNext()) {
                    val id = it.getLong(it.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                    val name = it.getString(it.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)) ?: "media"
                    val size = it.getLong(it.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE))
                    val modified = it.getLong(it.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED))
                    val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                    rows.put(org.json.JSONObject().put("id", uri.toString()).put("filename", name).put("size", size)
                        .put("savedAt", Date(modified * 1000).toInstant().toString()).put("exists", true))
                }
            }
            return rows
        }

        private fun libraryUri(id: String): Uri {
            val row = id.substringAfterLast('/').toLong()
            require(row > 0)
            val uri = listOf(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY))
                .map { ContentUris.withAppendedId(it, row) }.first { it.toString() == id }
            val columns = arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.IS_PENDING)
            require(contentResolver.query(uri, columns, null, null, null)?.use {
                it.moveToFirst() && it.getString(0) == "Download/Sonic/" && it.getInt(1) == 0
            } == true) { "File unavailable in Downloads/Sonic." }
            return uri
        }

        @JavascriptInterface
        fun shareSavedDownload(id: String): Boolean = runCatching {
            val uri = libraryUri(id)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = contentResolver.getType(uri) ?: "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("SONIC", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Share file"))
            true
        }.getOrDefault(false)

        @JavascriptInterface
        fun openSavedDownload(id: String): Boolean = runCatching {
            val uri = libraryUri(id)
            val mime = contentResolver.getType(uri) ?: "*/*"
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            true
        }.getOrDefault(false)

        @JavascriptInterface
        fun setPlayerMotionReduced(still: Boolean) {
            getSharedPreferences("player", MODE_PRIVATE).edit().putBoolean("still", still).apply()
        }

        @JavascriptInterface
        fun controlPlayback(action: String) {
            runOnUiThread { if (hasWindowFocus() || action == "sync") playback.control(action) }
        }

        @JavascriptInterface
        fun playNext(id: String): Boolean = runCatching {
            val uri = libraryUri(id)
            val title = contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: return false
            require(AudioQueue.isAudio(title))
            runOnUiThread { if (hasWindowFocus()) playback.playNext(AudioTrack(uri.toString(), title)) }
            true
        }.getOrDefault(false)

        @JavascriptInterface
        fun playAudioQueue(idsJson: String, shuffle: Boolean): Boolean = runCatching {
            val requested = JSONArray(idsJson)
            require(requested.length() > 0)
            libraryWorker.execute {
                val tracks = runCatching {
                    val files = listSavedDownloads()
                    val library = List(files.length()) { index ->
                        val file = files.getJSONObject(index)
                        AudioTrack(file.getString("id"), file.getString("filename"))
                    }
                    AudioQueue.select(List(requested.length()) { requested.getString(it) }, library, shuffle)
                }.getOrDefault(emptyList())
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (tracks.isEmpty()) {
                        android.widget.Toast.makeText(this@MainActivity, "No tracks available. Refresh your library.",
                            android.widget.Toast.LENGTH_SHORT).show()
                    } else PlayerActivity.startQueue(this@MainActivity, tracks)
                }
            }
            true
        }.getOrDefault(false)

        @JavascriptInterface
        fun playSavedDownload(id: String): Boolean = runCatching {
            val uri = libraryUri(id)
            val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH)
            val details = contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) null else Pair(
                    cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)) ?: "media",
                    cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)) ?: ""
                )
            } ?: error("This saved file is no longer available.")
            require(details.second == "Download/Sonic/") { "Sonic can only play files from its own library." }
            val extension = details.first.replace(Regex(""" \(\d+\)$"""), "").substringAfterLast('.', "").lowercase()
            val audio = AudioQueue.isAudio(details.first)
            require(audio || extension in setOf("mp4", "m4v", "mov", "webm", "mkv", "3gp")) {
                "This file format is not supported by the Sonic player."
            }
            val launch = Intent(this@MainActivity, PlayerActivity::class.java)
                .setData(uri)
                .putExtra(PlayerActivity.EXTRA_TITLE, details.first)
                .putExtra(PlayerActivity.EXTRA_IS_AUDIO, audio)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runOnUiThread { startActivity(launch) }
            true
        }.getOrDefault(false)

        @JavascriptInterface
        fun listManagedDownloads(): String = runCatching { ManagedDownloadStore.serialized(this@MainActivity) }.getOrDefault("[]")

        @JavascriptInterface
        fun listTorrents(): String = runCatching { TorrentTaskStore.serialized(this@MainActivity) }.getOrDefault("[]")

        @JavascriptInterface
        fun enqueueTorrent(source: String): String = enqueueTorrentOptions(source, false, false, 0, 0)

        @JavascriptInterface
        fun enqueueTorrentOptions(source: String, review: Boolean, sequential: Boolean, down: Int, up: Int): String = runCatching {
            val value = source.trim()
            require(value.length <= 8192 && (value.startsWith("magnet:?", true) || URL(value).protocol in setOf("http", "https"))) { "Enter a magnet link or torrent URL." }
            require(down in 0..1000000 && up in 0..1000000) { "Use speeds between 0 and 1,000,000 KiB/s." }
            TorrentDownloadService.enqueue(this@MainActivity, value, review, sequential, down, up)
            JSONObject().put("ok", true).toString()
        }.getOrElse { JSONObject().put("ok", false).put("error", it.message ?: "Could not add that torrent.").toString() }

        @JavascriptInterface
        fun torrentFiles(id: String): String = runCatching { TorrentMetadata.choices(this@MainActivity, id) }.getOrDefault("[]")

        @JavascriptInterface
        fun selectTorrentFiles(id: String, indices: String): Boolean = runCatching {
            require(indices.length <= 24000)
            val array = org.json.JSONArray(indices)
            require(array.length() in 1..TorrentMetadata.MAX_CHOICES)
            val choice = IntArray(array.length()) { array.getInt(it) }
            require(TorrentTaskStore.list(this@MainActivity).any { it.id == id && it.status == "selecting" })
            TorrentDownloadService.select(this@MainActivity, id, choice)
            true
        }.getOrDefault(false)

        @JavascriptInterface
        fun controlTorrent(id: String, action: String): Boolean = runCatching {
            require(id.matches(Regex("[A-Fa-f0-9-]{36}")))
            TorrentDownloadService.control(this@MainActivity, id, action)
            true
        }.getOrDefault(false)

        @JavascriptInterface
        fun openDownloadBrowser(url: String = ""): Boolean = runCatching {
            runOnUiThread {
                val intent = Intent(this@MainActivity, DownloadBrowserActivity::class.java)
                if (url.isNotBlank()) intent.putExtra(DownloadBrowserActivity.EXTRA_URL, url)
                startActivity(intent)
            }
            true
        }.getOrDefault(false)

        @JavascriptInterface
        fun enqueueManagedDownload(url: String, filename: String, scheduledAt: Long): String = runCatching {
            val id = ManagedDownloadStore.add(this@MainActivity, url, filename, scheduledAt)
            DirectDownloadService.start(this@MainActivity, id)
            JSONObject().put("ok", true).put("id", id).toString()
        }.getOrElse { JSONObject().put("ok", false).put("error", it.message ?: "Could not add that download.").toString() }

        @JavascriptInterface
        fun pauseAllDirectDownloads(paused: Boolean): Boolean = runCatching {
            val action = if (paused) DirectDownloadService.ACTION_PAUSE_ALL else DirectDownloadService.ACTION_RESUME_ALL
            DirectDownloadService.start(this@MainActivity, action = action)
            true
        }.getOrDefault(false)

        @JavascriptInterface
        fun controlManagedDownload(id: String, action: String): Boolean = runCatching {
            require(id.matches(Regex("[A-Fa-f0-9-]{36}")))
            val serviceAction = when (action) {
                "pause" -> DirectDownloadService.ACTION_PAUSE
                "resume" -> DirectDownloadService.ACTION_RESUME
                "retry" -> DirectDownloadService.ACTION_RETRY
                "cancel" -> DirectDownloadService.ACTION_CANCEL
                "remove" -> DirectDownloadService.ACTION_REMOVE
                else -> error("Unknown download action.")
            }
            DirectDownloadService.start(this@MainActivity, id, serviceAction)
            true
        }.getOrDefault(false)

        @JavascriptInterface
        fun deleteSavedDownload(id: String): String = runCatching {
            val uri = libraryUri(id)
            val deleted = contentResolver.delete(uri, null, null) > 0
            JSONObject().put("cancelled", !deleted).put("fileMissing", !deleted).toString()
        }.getOrElse { JSONObject().put("cancelled", true).put("error", it.message ?: "Could not delete the file.").toString() }

        @JavascriptInterface
        fun saveDownload(downloadUrl: String, preferredName: String): String {
            return try {
                val uri = URL(downloadUrl)
                require(uri.protocol == "http" && uri.host == "127.0.0.1" && uri.port == 47631) { "Invalid local download link." }
                val ticket = uri.path.substringAfterLast('/')
                require(ticket.matches(Regex("[A-Za-z0-9-]{16,80}"))) { "Invalid download ticket." }
                val file = localApi.consumeTicket(ticket) ?: error("This download link has expired.")
                val name = cleanFilename(preferredName.ifBlank { file.name })
                val mime = mimeType(name)
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Sonic")
                    if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val savedUri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("Android could not create the destination file.")
                try {
                    contentResolver.openOutputStream(savedUri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                        ?: error("Android could not write the downloaded file.")
                    if (Build.VERSION.SDK_INT >= 29) {
                        contentResolver.update(savedUri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                    }
                    file.delete(); file.parentFile?.delete()
                    JSONObject().put("saved", true).put("filename", name).toString()
                } catch (error: Throwable) {
                    contentResolver.delete(savedUri, null, null)
                    throw error
                }
            } catch (error: Throwable) {
                JSONObject().put("saved", false).put("error", error.message ?: "The download could not be saved to this phone.").toString()
            }
        }
    }

    private fun cleanFilename(value: String): String = value
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .trim().take(180).ifBlank { "sonic-download" }

    private fun mimeType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp4", "m4v" -> "video/mp4"; "webm" -> "video/webm"; "mkv" -> "video/x-matroska"
        "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "opus" -> "audio/opus"
        else -> "application/octet-stream"
    }
}

