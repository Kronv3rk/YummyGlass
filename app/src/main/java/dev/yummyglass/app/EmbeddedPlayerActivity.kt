package dev.yummyglass.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import java.io.ByteArrayInputStream

class EmbeddedPlayerActivity : ComponentActivity() {
    private var player: WebView? = null
    private lateinit var container: FrameLayout
    private lateinit var status: TextView
    private lateinit var session: EmbeddedSession
    private lateinit var fullscreen: EmbeddedFullscreen
    private var nextSources = emptySet<String>()
    private var nextButton: Button? = null

    companion object {
        private const val EXTRA_URL = "player_url"
        private const val EXTRA_URLS = "player_urls"
        private const val EXTRA_LABELS = "player_labels"
        private const val EXTRA_EPISODE = "player_episode"
        private const val EXTRA_NEXT_INDEXES = "player_next_indexes"
        internal const val RESULT_NEXT_FROM = "player_next_from"

        @androidx.annotation.VisibleForTesting
        internal var testPageLoader: ((WebView) -> Unit)? = null

        internal fun createIntent(context: Context, url: String, sources: List<VideoSource>,
            episode: String, nextFrom: Set<String>): Intent? {
            if (!BuildConfig.EMBEDDED_PLAYBACK) return null
            val safe = embeddedPlayerUrl(url) ?: return null
            val choices = (sources.mapNotNull { source ->
                val link = embeddedPlayerUrl(source.embedUrl) ?: return@mapNotNull null
                val label = listOfNotNull(source.dubbing, source.provider).joinToString(" · ").ifBlank { "Источник" }
                link to label
            }.distinctBy { it.first }.take(100) + (safe to "Источник")).distinctBy { it.first }
            return Intent(context, EmbeddedPlayerActivity::class.java).putExtra(EXTRA_URL, safe)
                .putStringArrayListExtra(EXTRA_URLS, ArrayList(choices.map { it.first }))
                .putStringArrayListExtra(EXTRA_LABELS, ArrayList(choices.map { it.second }))
                .putExtra(EXTRA_EPISODE, episode.take(100))
                .putIntegerArrayListExtra(EXTRA_NEXT_INDEXES, ArrayList(choices.indices.filter { choices[it].first in nextFrom }))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.EMBEDDED_PLAYBACK) { finish(); return }
        val url = embeddedPlayerUrl(intent.getStringExtra(EXTRA_URL)) ?: run { finish(); return }
        val urls = intent.getStringArrayListExtra(EXTRA_URLS).orEmpty()
        val labels = intent.getStringArrayListExtra(EXTRA_LABELS).orEmpty()
        val choices = if (urls.size == labels.size && urls.size <= 101) urls.zip(labels)
            .mapNotNull { (link, label) -> embeddedPlayerUrl(link)?.let { it to label.take(200) } }
            .distinctBy { it.first } else emptyList()
        session = EmbeddedSession(restoredEmbeddedUrl(url, choices.map { it.first }, savedInstanceState?.getString(EXTRA_URL)))
        val episode = intent.getStringExtra(EXTRA_EPISODE)?.takeIf { it.isNotBlank() && it.length <= 100 }
        if (episode != null && choices.isNotEmpty()) {
            val allowed = choices.map { it.first }.toSet()
            nextSources = intent.getIntegerArrayListExtra(EXTRA_NEXT_INDEXES).orEmpty().take(101)
                .mapNotNull { urls.getOrNull(it)?.let(::embeddedPlayerUrl) }.filter { it in allowed }.toSet()
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!fullscreen.close()) finish()
            }
        })
        val root = FrameLayout(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(column) { view, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        fullscreen = EmbeddedFullscreen(window, root, column)
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun action(label: String, click: () -> Unit) = Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { click() }
        }
        listOf(action("Назад") { finish() }, action("Повторить") { load(session.url) })
            .forEach { bar.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        if (nextSources.isNotEmpty()) {
            val button = action("Следующая серия") {
                if (session.url in nextSources) {
                    setResult(RESULT_OK, Intent().putExtra(RESULT_NEXT_FROM, session.url))
                    finish()
                }
            }
            nextButton = button
            bar.addView(button, LinearLayout.LayoutParams(0, -2, 1f))
        }
        status = TextView(this).apply { setTextColor(Color.WHITE) }
        episode?.let { number -> column.addView(TextView(this).apply { text = getString(R.string.embedded_player_episode, number); setTextColor(Color.WHITE) }) }
        column.addView(bar)
        if (choices.size > 1 && choices.any { it.first == url }) {
            val selector = Spinner(this).apply {
                contentDescription = "Озвучка и источник"
                adapter = ArrayAdapter(this@EmbeddedPlayerActivity, android.R.layout.simple_spinner_dropdown_item, choices.map { it.second })
                setSelection(choices.indexOfFirst { it.first == session.url }.coerceAtLeast(0))
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                    override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                        val selected = choices[position].first
                        if (selected != session.url) load(selected)
                    }
                }
            }
            column.addView(selector)
        }
        column.addView(status)
        container = FrameLayout(this)
        column.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(column)
        setContentView(root)
        load(session.url)
    }

    private fun renderStatus() {
        status.text = when (val state = session.state) {
            EmbeddedLoadState.Loading -> "Загрузка плеера…"
            EmbeddedLoadState.Ready -> ""
            is EmbeddedLoadState.Failed -> state.message
        }
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
        nextButton?.isEnabled = session.url in nextSources
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun load(url: String) {
        val requestId = session.begin(url)
        disposePlayer()
        renderStatus()
        val web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.safeBrowsingEnabled = true
            settings.setSupportMultipleWindows(false)
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.mediaPlaybackRequiresUserGesture = true
            setDownloadListener { _, _, _, _, _ -> Unit }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !embeddedNavigationAllowed(request.url.toString(), request.isForMainFrame)

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val scheme = request.url.scheme?.lowercase()
                    if (scheme == "https" && safePublicHttpsUrl(request.url.toString()) != null) return null
                    if (scheme == "data" || scheme == "blob" || scheme == "about") return null
                    return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }

                override fun onPageFinished(view: WebView, pageUrl: String) {
                    if (player !== view || session.state != EmbeddedLoadState.Loading) return
                    if (java.net.URI(session.url).host.equals("kodikplayer.com", ignoreCase = true)) {
                        view.evaluateJavascript(
                            """Boolean(document.body && document.body.innerText.trim().replace(/\s+/g, ' ') === 'Извините, но данной страницы не существует')"""
                        ) { missing ->
                            if (player === view && session.state == EmbeddedLoadState.Loading) {
                                val changed = if (missing == "true") {
                                    session.failed(requestId, "Плеер источника недоступен. Выберите другую озвучку или повторите попытку.")
                                } else session.loaded(requestId)
                                if (changed) renderStatus()
                            }
                        }
                    } else if (session.loaded(requestId)) renderStatus()
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (player === view && request.isForMainFrame &&
                        session.failed(requestId, "Не удалось загрузить плеер источника.")) renderStatus()
                }

                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (player === view && request.isForMainFrame &&
                        session.failed(requestId, getString(R.string.embedded_player_http_error, response.statusCode))) renderStatus()
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (player === view) {
                        session.failed(requestId, "Работа плеера прервана. Нажмите «Повторить».")
                        disposePlayer(rendererGone = true)
                        renderStatus()
                    }
                    return true
                }
            }
            val instance = this
            webChromeClient = EmbeddedPlayerChrome(fullscreen) { player === instance }
        }
        player = web
        container.addView(web, FrameLayout.LayoutParams(-1, -1))
        val fixture = if (BuildConfig.DEBUG) testPageLoader else null
        if (fixture != null) fixture(web) else web.loadUrl(session.url)
    }

    private fun disposePlayer(rendererGone: Boolean = false) {
        if (::fullscreen.isInitialized) fullscreen.close(notify = !rendererGone)
        val web = player ?: return
        player = null
        if (!rendererGone) web.stopLoading()
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        player?.invalidate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::session.isInitialized) outState.putString(EXTRA_URL, session.url)
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        player?.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        player?.onResume()
    }

    override fun onDestroy() {
        disposePlayer()
        super.onDestroy()
    }
}
