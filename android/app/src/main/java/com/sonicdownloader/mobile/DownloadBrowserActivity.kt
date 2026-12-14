package com.sonicdownloader.mobile

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.app.AlertDialog
import android.widget.ProgressBar
import org.json.JSONArray
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.net.Uri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class DownloadBrowserActivity : Activity() {
    private lateinit var browser: WebView
    private lateinit var address: EditText
    private lateinit var status: TextView
    private lateinit var star: Button
    private val saved by lazy { getSharedPreferences("browser-bookmarks", MODE_PRIVATE) }
    private val bookmarks by lazy { saved.getStringSet("pages", emptySet()).orEmpty().toMutableSet() }
    private val cyan = 0xff70ecff.toInt()
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(9, 14, 24))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left + dp(8), bars.top + dp(6), bars.right + dp(8), bars.bottom)
            insets
        }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        address = EditText(this).apply {
            hint = "Search or enter a URL"
            setSingleLine(true)
            setSelectAllOnFocus(true)
            textSize = 15f
            setTextColor(Color.WHITE)
            setHintTextColor(0xff9aaac1.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xff151e2d.toInt())
                cornerRadius = dp(12).toFloat()
            }
            setPadding(dp(12), 0, dp(8), 0)
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_GO) { navigate(text.toString()); true } else false
            }
        }
        bar.addView(address, LinearLayout.LayoutParams(0, dp(48), 1f))
        star = actionButton("☆", "Bookmark page") { toggleBookmark() }
        bar.addView(star)
        bar.addView(actionButton("GO") { navigate(address.text.toString()) })
        root.addView(bar)
        val actions = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        actions.addView(actionButton("‹", "Back") { onBackPressed() })
        actions.addView(actionButton("›", "Forward") { if (browser.canGoForward()) browser.goForward() })
        actions.addView(actionButton("↻", "Reload") { browser.reload() })
        actions.addView(actionButton("☰", "Bookmarks") { showBookmarks() })
        actions.addView(actionButton("Find downloads") { captureLinks() }, LinearLayout.LayoutParams(0, dp(52), 1f))
        root.addView(actions)
        status = TextView(this).apply {
            text = REVIEW_HINT
            setTextColor(0xffa4bad2.toInt())
            textSize = 12f
            setPadding(dp(6), 0, dp(6), dp(8))
        }
        root.addView(status)
        val loading = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        root.addView(loading, ViewGroup.LayoutParams.MATCH_PARENT, dp(3))
        browser = WebView(this).apply {
            // Pages without a background typically use black text.
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, progress: Int) {
                    loading.progress = progress
                    loading.visibility = if (progress < 100) View.VISIBLE else View.INVISIBLE
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    status.text = REVIEW_HINT
                }

                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                    if (url != null && isWeb(url)) {
                        if (!address.hasFocus()) address.setText(url)
                        updateStar(url)
                    }
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val link = request.url.toString()
                    if (isWeb(link)) return false
                    if (request.isForMainFrame && request.hasGesture() && isMagnet(link)) review(listOf(link))
                    return true
                }
            }
            setDownloadListener { url, _, disposition, mime, _ ->
                if (isWeb(url)) review(listOf(url), disposition, mime) else status.text = "This link cannot be queued."
            }
        }
        root.addView(browser, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        navigate(intent.getStringExtra(EXTRA_URL) ?: "https://www.google.com")
    }

    private fun actionButton(label: String, description: String = label, onClick: () -> Unit) = Button(this).apply {
        text = label
        contentDescription = description
        isAllCaps = false
        textSize = if (label.length == 1) 23f else 13f
        setTextColor(cyan)
        setPadding(0, 0, 0, 0)
        background = getDrawable(android.R.drawable.list_selector_background)
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setOnClickListener { onClick() }
    }

    private fun isWeb(raw: String): Boolean {
        if (raw.length !in 1..8192 || raw.any { it <= ' ' || it == '\\' }) return false
        val uri = Uri.parse(raw)
        return uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null
    }

    private fun isMagnet(url: String) = url.length <= 8192 && url.startsWith("magnet:?", true) &&
        url.contains("xt=urn:bt", true)

    private fun navigate(raw: String) {
        val value = raw.trim()
        if (value.isBlank()) return
        if (isMagnet(value)) { review(listOf(value)); return }
        val target = when {
            value.contains("://") -> value
            value.contains(' ') || !value.contains('.') -> "https://www.google.com/search?q=" + Uri.encode(value)
            else -> "https://$value"
        }
        if (!isWeb(target)) { status.text = "Enter a web address or a magnet link."; return }
        getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(address.windowToken, 0)
        address.setText(target)
        browser.requestFocus()
        browser.loadUrl(target)
    }

    private fun updateStar(url: String) {
        star.text = if (url in bookmarks) "★" else "☆"
        star.contentDescription = if (url in bookmarks) "Remove bookmark" else "Bookmark page"
    }

    private fun toggleBookmark() {
        val url = browser.url?.takeIf(::isWeb) ?: return
        if (bookmarks.remove(url)) status.text = "Bookmark removed."
        else {
            if (bookmarks.size >= 100) { status.text = "Remove a bookmark to save another page."; return }
            bookmarks.add(url)
            status.text = "Page saved. Tap ☰ for bookmarks."
        }
        saved.edit().putStringSet("pages", bookmarks.toSet()).apply()
        updateStar(url)
    }

    private fun showBookmarks() {
        val pages = bookmarks.sorted().toTypedArray()
        if (pages.isEmpty()) { status.text = "Tap ☆ to bookmark the current page."; return }
        AlertDialog.Builder(this).setTitle("Bookmarks")
            .setItems(pages) { _, i -> navigate(pages[i]) }.setNegativeButton("Close", null).show()
    }

    private fun captureLinks() {
        val script = """
            (() => {
              const links = new Set();
              const file = /\.(zip|7z|rar|tar|gz|apk|pdf|epub|docx?|xlsx?|mp3|m4a|flac|ogg|wav|mp4|mov|mkv|webm|torrent)(?:$|[?#])/i;
              for (const node of document.querySelectorAll('a[href],video,audio,source[src]')) {
                const url = node.href || node.currentSrc || node.src;
                if (!url || url.length > 8192) continue;
                if (/^magnet:\?/i.test(url) || (/^https?:/i.test(url) &&
                    (node.tagName !== 'A' || node.hasAttribute('download') || file.test(url) || /download/i.test(url)))) {
                  links.add(url.split('#')[0]);
                }
                if (links.size >= 100) break;
              }
              return Array.from(links);
            })()
        """
        browser.evaluateJavascript(script) { result ->
            if (isFinishing || isDestroyed) return@evaluateJavascript
            val list = runCatching { JSONArray(result) }.getOrNull()
            val links = if (list == null) emptyList() else (0 until minOf(100, list.length()))
                .map { list.optString(it) }.filter { isWeb(it) || isMagnet(it) }.distinct()
            if (links.isEmpty()) status.text = "No direct downloads found on this page."
            else review(links)
        }
    }

    private fun review(links: List<String>, disposition: String? = null, mime: String? = null) {
        val checked = BooleanArray(links.size) { links.size == 1 }
        fun torrent(url: String) = isMagnet(url) || Uri.parse(url).path?.endsWith(".torrent", true) == true ||
            mime.equals("application/x-bittorrent", true)
        val labels = links.map { url ->
            val uri = Uri.parse(url)
            // Android treats magnet URIs as opaque, so read the display name from the encoded query.
            val name = if (isMagnet(url)) Uri.Builder().encodedQuery(url.substringAfter('?')).build()
                .getQueryParameter("dn") ?: url.substringAfter("btih:").take(40)
                else URLUtil.guessFileName(url, disposition, mime)
            name.filterNot { it.isISOControl() }.take(100) + "\n" +
                (if (torrent(url)) "Torrent" else "File") + " · " + (uri.host ?: "Magnet")
        }.toTypedArray()
        val torrents = links.map(::torrent)
        val chooseFiles = CheckBox(this).apply {
            text = "Choose files in Torrent Manager"
            textSize = 14f
            setTextColor(cyan)
            minHeight = dp(48)
            isChecked = true
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(4))
            addView(TextView(context).apply {
                text = "Review downloads"
                setTextColor(Color.WHITE)
                textSize = 20f
                isAccessibilityHeading = true
            })
            if (torrents.any { it }) addView(chooseFiles)
        }
        val dialog = AlertDialog.Builder(this).setCustomTitle(header)
            .setMultiChoiceItems(labels, checked) { _, _, _ -> }
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Select all", null)
            .setPositiveButton("Queue") { _, _ ->
                val selected = links.filterIndexed { i, _ -> checked[i] }
                var queued = 0
                var openPicker = false
                selected.forEach { url ->
                    runCatching {
                        if (torrent(url)) {
                            TorrentDownloadService.enqueue(this, url, review = chooseFiles.isChecked)
                            if (chooseFiles.isChecked) openPicker = true
                        } else {
                            val name = URLUtil.guessFileName(url, disposition, mime)
                            val id = ManagedDownloadStore.add(this, url, name, 0)
                            DirectDownloadService.start(this, id)
                        }
                        queued++
                    }
                }
                status.text = "Queued $queued of " + selected.size + " downloads." +
                    if (queued < selected.size) " Check for duplicate or invalid links." else ""
                if (openPicker) {
                    if (queued < selected.size) android.widget.Toast.makeText(this, status.text, android.widget.Toast.LENGTH_LONG).show()
                    startActivity(Intent(this, MainActivity::class.java)
                        .setAction(SonicNotifications.VIEW).putExtra("screen", "torrent"))
                    finish()
                }
            }.show()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
            setColor(0xff111c30.toInt())
            cornerRadius = dp(18).toFloat()
        })
        val queue = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val all = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        fun sync() {
            val count = checked.count { it }
            chooseFiles.isEnabled = checked.indices.any { checked[it] && torrents[it] }
            chooseFiles.alpha = if (chooseFiles.isEnabled) 1f else 0.55f
            queue.text = "Queue ($count)"
            queue.isEnabled = count > 0
            all.text = if (count == checked.size) "Clear" else "Select all"
        }
        dialog.listView.setOnItemClickListener { parent, _, position, _ ->
            checked[position] = (parent as android.widget.ListView).isItemChecked(position)
            sync()
        }
        all.setOnClickListener {
            val select = !checked.all { it }
            checked.indices.forEach { i ->
                checked[i] = select
                dialog.listView.setItemChecked(i, select)
            }
            sync()
        }
        sync()
    }

    override fun onBackPressed() {
        if (::browser.isInitialized && browser.canGoBack()) browser.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::browser.isInitialized) browser.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "browser_url"
        private const val REVIEW_HINT = "Review links before adding them to your queues."
    }
}
