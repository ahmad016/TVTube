package com.ahmad016.tvtube

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.webkit.*
import android.widget.FrameLayout
import android.widget.ProgressBar
import kotlin.math.roundToInt
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

class MainActivity : Activity() {
    private lateinit var page: WebView
    private lateinit var spinner: ProgressBar
    private var foreground = false
    private lateinit var updater: AppUpdater
    private val scriptWorker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var lastBack = -2000L
    private val origin = "https://www.youtube.com"

    private fun trusted(url: Uri) = url.scheme == "https" && url.host == "www.youtube.com" &&
        (url.port == -1 || url.port == 443)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        immerse()
        val debug = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        WebView.setWebContentsDebuggingEnabled(debug)
        page = WebView(this)
        spinner = ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(Color.WHITE)
            visibility = View.GONE
        }
        val size = (56 * resources.displayMetrics.density).roundToInt()
        setContentView(FrameLayout(this).apply {
            addView(page)
            addView(spinner, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        })
        page.addJavascriptInterface(object {
            @JavascriptInterface
            fun setLoading(loading: Boolean) {
                runOnUiThread {
                    spinner.visibility = if (foreground && loading) View.VISIBLE else View.GONE
                    if (debug) Log.d("TVTube", "Loading spinner visible=${spinner.visibility == View.VISIBLE}")
                }
            }
        }, "TVTubeBridge")
        page.setBackgroundColor(Color.BLACK)
        page.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            allowFileAccess = false
            allowContentAccess = false
            // Use the real WebView engine version. A Cobalt engine token negotiates
            // a player configuration this Chromium runtime cannot play.
            val chrome = Regex("Chrome/[0-9.]+").find(userAgentString)?.value ?: "Chrome/143.0"
            userAgentString = "Mozilla/5.0 (SMART-TV; Linux; Android 11; NVIDIA SHIELD Android TV) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) $chrome TV Safari/537.36"
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(page, true)
        updater = AppUpdater(this)
        val store = ScriptStore(applicationContext)
        val initial = store.current()
        val early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        val playerState = assets.open("player-state.js").bufferedReader().use { it.readText() }
        if (early) WebViewCompat.addDocumentStartJavaScript(page, playerState, setOf(origin))
        var registration: androidx.webkit.ScriptHandler? = null
        var script = ""
        fun register(active: AdScript) {
            script = if (debug) active.body.replace("const debug = false;", "const debug = true;") else active.body
            registration?.remove()
            if (early) registration = WebViewCompat.addDocumentStartJavaScript(page, script, setOf(origin))
            Log.d("TVTube", "adstrip ${active.source} v${active.version} registered (documentStart=$early)")
        }
        register(initial)
        var scheduled = false
        page.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                if (!early && trusted(Uri.parse(url))) view.evaluateJavascript(playerState, null)
                if (!scheduled && trusted(Uri.parse(url))) {
                    scheduled = true
                    view.postDelayed({ updater.check() }, 5000)
                }
            }
            @Deprecated("Legacy WebView")
            override fun shouldOverrideUrlLoading(view: WebView, url: String) = !trusted(Uri.parse(url))
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.isForMainFrame && !trusted(request.url)
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                spinner.visibility = View.GONE
                if (!early && trusted(Uri.parse(url))) {
                    view.evaluateJavascript(script, null)
                    view.evaluateJavascript(playerState, null)
                }
            }
        }
        page.webChromeClient = object : WebChromeClient() {
            private val poster = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            override fun getDefaultVideoPoster(): Bitmap = poster

            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                if (debug && message.message().startsWith("[adstrip]")) Log.d("TVTube", message.message())
                return super.onConsoleMessage(message)
            }
        }
        page.requestFocus()
        page.loadUrl("$origin/tv")
        scriptWorker.execute {
            try {
                val fresh = store.refresh(initial) ?: return@execute
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) {
                        register(fresh)
                        // Paused playback still owns the screen. TV routes can use a hash.
                        page.evaluateJavascript("""
                            (() => {
                              if (/watch|shorts|live_stream/i.test(location.pathname + location.hash)) return true;
                              return Array.from(document.querySelectorAll('video')).some(v =>
                                !v.paused || (v.currentSrc && v.getBoundingClientRect().height > 0));
                            })()
                        """.trimIndent()) { player ->
                            if (!isDestroyed && !isFinishing && player == "false") page.reload()
                        }
                    }
                }
            } catch (e: Exception) { Log.d("TVTube", "Ad script refresh: ${e.message}") }
        }
    }

    // Follow actual media state, including video elements replaced by SPA navigation.
    private val checkPlayback = object : Runnable {
        override fun run() {
            page.evaluateJavascript("Array.from(document.querySelectorAll('video')).some(v => !v.paused && !v.ended)") {
                page.keepScreenOn = it == "true" && !isFinishing
            }
            page.postDelayed(this, 1500)
        }
    }
    override fun onResume() { super.onResume(); foreground = true; page.onResume(); page.post(checkPlayback) }
    override fun onPause() {
        foreground = false
        spinner.visibility = View.GONE
        page.removeCallbacks(checkPlayback)
        page.keepScreenOn = false
        page.onPause()
        super.onPause()
    }
    private fun immerse() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }
    override fun onWindowFocusChanged(focused: Boolean) {
        super.onWindowFocusChanged(focused)
        if (focused) immerse()
    }
    @Deprecated("TV remote back key")
    override fun onBackPressed() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBack < 700) { finish(); return }
        lastBack = now
        page.evaluateJavascript("""
            /^\/tv\/?$/.test(location.pathname) && ['', '#', '#/', '#/home'].includes(location.hash)
              && !Array.from(document.querySelectorAll('[role="dialog"]')).some(el => el.getClientRects().length)
        """.trimIndent()) { root ->
            if (!isFinishing) {
                if (root == "true") finish()
                else for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
                    page.dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_ESCAPE))
            }
        }
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Chromium translates the transport keys for the TV page.
        return when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_STOP,
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> page.dispatchKeyEvent(event)
            else -> super.dispatchKeyEvent(event)
        }
    }
    @Deprecated("Unknown-app sources settings result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == AppUpdater.SETTINGS) updater.settingsReturned()
    }
    override fun onDestroy() {
        updater.close()
        scriptWorker.shutdownNow()
        (page.parent as? android.view.ViewGroup)?.removeView(page)
        page.destroy()
        super.onDestroy()
    }
}
