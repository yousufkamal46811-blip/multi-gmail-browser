package com.iqoo.multibrowser.engine

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ScriptHandler
import com.iqoo.multibrowser.data.BrowserProfile
import com.iqoo.multibrowser.data.DEFAULT_GMAIL_URL
import com.iqoo.multibrowser.data.ExtensionSettings
import com.iqoo.multibrowser.data.UserscriptItem
import com.iqoo.multibrowser.extensions.ExtensionManager
import org.json.JSONObject

class ProfileWebViewPool(
    private val context: Context,
    private val isolationManager: SessionIsolationManager,
    private val extensionManager: ExtensionManager,
    private val maxAliveCount: Int = MAX_ALIVE_WEBVIEWS
) {
    interface Callbacks {
        fun onPageStateChanged(
            profileId: Long,
            url: String,
            title: String,
            progress: Int,
            isLoading: Boolean,
            canGoBack: Boolean,
            canGoForward: Boolean
        )
        fun onEmailDetected(profileId: Long, email: String)
        fun onProfileEvicted(profileId: Long, url: String, title: String, scrollY: Int)
        fun onRendererRecovered(profileId: Long)
        fun onRequestFileChooser(
            callback: ValueCallback<Array<Uri>>,
            mimeTypes: Array<String>,
            allowMultiple: Boolean
        )
        fun onOpenPopupWindow(profile: BrowserProfile, popupWebView: WebView)
        fun onClosePopupWindow(popupWebView: WebView)
        fun onDownloadStarted(fileName: String)
        fun onStatusMessage(message: String)
    }

    var callbacks: Callbacks? = null
    private var currentSettings = ExtensionSettings()
    private var currentUserscripts = emptyList<UserscriptItem>()

    private val lruMap = object : LinkedHashMap<Long, WebView>(maxAliveCount + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, WebView>?): Boolean = false
    }
    private val profileById = mutableMapOf<Long, BrowserProfile>()
    private val scriptHandlersByProfile = mutableMapOf<Long, MutableList<ScriptHandler>>()

    private val cachedMobileUa: String by lazy { buildCleanMobileUserAgent() }

    fun getCleanMobileUserAgent(): String = cachedMobileUa

    fun getDesktopUserAgent(): String = DESKTOP_USER_AGENT

    fun activePoolIds(): Set<Long> = lruMap.keys.toSet()

    fun updateExtensions(settings: ExtensionSettings, userscripts: List<UserscriptItem>) {
        currentSettings = settings
        currentUserscripts = userscripts
        lruMap.forEach { (id, webView) ->
            val profile = profileById[id]
            if (profile != null) {
                reapplyDocumentStartScripts(webView, id, profile.desktopMode)
            }
        }
    }

    fun getOrCreateWebView(profile: BrowserProfile): WebView {
        profileById[profile.id] = profile
        val existing = lruMap[profile.id]
        if (existing != null) {
            return existing
        }

        // Strict LRU RAM cap (default 2 live WebViews) before instantiating another.
        while (lruMap.size >= maxAliveCount) {
            val eldestEntry = lruMap.entries.firstOrNull() ?: break
            evictEntry(eldestEntry.key, eldestEntry.value)
        }

        val webView = createConfiguredWebView(profile, isPopup = false)
        lruMap[profile.id] = webView
        val startUrl = profile.lastUrl.ifBlank { DEFAULT_GMAIL_URL }
        loadUrlWithMode(webView, startUrl, profile.desktopMode)
        return webView
    }

    fun peekWebView(profileId: Long): WebView? = lruMap[profileId]

    fun loadUrlForProfile(profile: BrowserProfile, rawUrl: String) {
        profileById[profile.id] = profile
        val wv = getOrCreateWebView(profile)
        loadUrlWithMode(wv, rawUrl, profile.desktopMode)
    }

    fun updateProfileMeta(profile: BrowserProfile) {
        val previous = profileById[profile.id]
        profileById[profile.id] = profile
        val wv = lruMap[profile.id] ?: return
        if (previous?.desktopMode != profile.desktopMode) {
            applyDesktopModeAndReload(wv, profile)
        }
    }

    fun normalizeUrlForMode(rawUrl: String, desktopMode: Boolean): String {
        if (!desktopMode) return rawUrl
        val lower = rawUrl.lowercase()
        return when {
            lower.contains("one.google.com/about") -> "https://one.google.com/home"
            lower.contains("mail.google.com/mail/mu") -> "https://mail.google.com/mail/u/0/#inbox"
            else -> rawUrl
        }
    }

    private fun loadUrlWithMode(webView: WebView, rawUrl: String, desktopMode: Boolean) {
        val targetUrl = normalizeUrlForMode(rawUrl, desktopMode)
        try {
            if (desktopMode) {
                webView.loadUrl(targetUrl, DESKTOP_CLIENT_HINT_HEADERS)
            } else {
                webView.loadUrl(targetUrl)
            }
        } catch (_: Throwable) {
        }
    }

    private fun applyDesktopModeAndReload(webView: WebView, profile: BrowserProfile) {
        applyModeSettings(webView, profile.desktopMode)
        reapplyDocumentStartScripts(webView, profile.id, profile.desktopMode)
        extensionManager.injectDesktopHintsFallback(webView, profile.desktopMode)
        val currentUrl = webView.url ?: profile.lastUrl.ifBlank { DEFAULT_GMAIL_URL }
        if (profile.desktopMode) {
            loadUrlWithMode(webView, currentUrl, desktopMode = true)
        } else {
            try {
                webView.reload()
            } catch (_: Throwable) {
            }
        }
    }

    private fun applyModeSettings(webView: WebView, desktopMode: Boolean) {
        try {
            webView.settings.apply {
                if (desktopMode) {
                    userAgentString = DESKTOP_USER_AGENT
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                    textZoom = 100
                } else {
                    userAgentString = cachedMobileUa
                    useWideViewPort = false
                    loadWithOverviewMode = false
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                    textZoom = 100
                }
            }
            webView.setInitialScale(0)
        } catch (_: Throwable) {
        }
    }

    /**
     * Trims all inactive background WebViews immediately during Android memory pressure,
     * preserving every profile's cookies and WebStorage untouched.
     */
    fun trimBackgroundViews(keepProfileId: Long?) {
        val toEvict = lruMap.entries
            .filter { it.key != keepProfileId }
            .map { it.key to it.value }
        toEvict.forEach { (id, wv) ->
            evictEntry(id, wv)
        }
    }

    fun evictAndDestroy(profileId: Long) {
        val wv = lruMap[profileId] ?: return
        evictEntry(profileId, wv)
    }

    fun destroyAll() {
        val copy = lruMap.entries.toList()
        copy.forEach { (id, wv) ->
            evictEntry(id, wv)
        }
        lruMap.clear()
        profileById.clear()
        scriptHandlersByProfile.clear()
    }

    fun flushAllCookies() {
        profileById.values.forEach { isolationManager.flushCookies(it) }
        isolationManager.flushAllActive()
    }

    fun getCurrentUrl(profileId: Long): String? = lruMap[profileId]?.url

    fun getCurrentScrollY(profileId: Long): Int = try {
        lruMap[profileId]?.scrollY ?: 0
    } catch (_: Throwable) {
        0
    }

    fun getCurrentTitle(profileId: Long): String? = try {
        lruMap[profileId]?.title
    } catch (_: Throwable) {
        null
    }

    private fun evictEntry(profileId: Long, webView: WebView) {
        val profile = profileById[profileId]
        val url = try { webView.url } catch (_: Throwable) { null } ?: profile?.lastUrl ?: ""
        val title = try { webView.title } catch (_: Throwable) { null } ?: profile?.lastTitle ?: ""
        val scrollY = try { webView.scrollY } catch (_: Throwable) { 0 }

        if (profile != null) {
            isolationManager.flushCookies(profile)
        }
        callbacks?.onProfileEvicted(profileId, url, title, scrollY)

        scriptHandlersByProfile.remove(profileId)?.forEach { handler ->
            try {
                handler.remove()
            } catch (_: Throwable) {
            }
        }
        try {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.removeAllViews()
            webView.destroy()
        } catch (_: Throwable) {
        }
        lruMap.remove(profileId)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(profile: BrowserProfile, isPopup: Boolean): WebView {
        val webView = WebView(context)
        // CRITICAL: Bind isolated profile BEFORE any loadUrl call!
        isolationManager.bindProfileToWebView(webView, profile)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            allowFileAccess = true
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        applyModeSettings(webView, profile.desktopMode)

        webView.isFocusable = true
        webView.isFocusableInTouchMode = true

        reapplyDocumentStartScripts(webView, profile.id, profile.desktopMode, trackHandlers = !isPopup)

        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            startDownload(profile, url, userAgent, contentDisposition, mimetype)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onRenderProcessGone(
                view: WebView,
                detail: RenderProcessGoneDetail
            ): Boolean {
                // ALWAYS return true so a crashed/OOM Chromium renderer never kills the host app.
                val activeProfile = profileById[profile.id] ?: profile
                isolationManager.flushCookies(activeProfile)

                if (!isPopup) {
                    val lastUrl = activeProfile.lastUrl
                    val lastTitle = activeProfile.lastTitle
                    callbacks?.onProfileEvicted(profile.id, lastUrl, lastTitle, 0)
                    scriptHandlersByProfile.remove(profile.id)?.forEach { h ->
                        try { h.remove() } catch (_: Throwable) {}
                    }
                    lruMap.remove(profile.id)
                }

                try {
                    (view.parent as? ViewGroup)?.removeView(view)
                    view.destroy()
                } catch (_: Throwable) {
                }

                if (isPopup) {
                    callbacks?.onClosePopupWindow(view)
                } else {
                    callbacks?.onRendererRecovered(profile.id)
                }
                return true
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url ?: return null
                if (currentSettings.adBlockerEnabled && extensionManager.shouldBlockHost(url)) {
                    return extensionManager.emptyBlockedResponse()
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase() ?: return false
                if (scheme != "http" && scheme != "https" && scheme != "about" && scheme != "data" && scheme != "blob") {
                    return true
                }
                val latestProfile = profileById[profile.id] ?: profile
                if (latestProfile.desktopMode && request.isForMainFrame && view != null) {
                    val raw = uri.toString()
                    val normalized = normalizeUrlForMode(raw, desktopMode = true)
                    if (normalized != raw) {
                        view.loadUrl(normalized, DESKTOP_CLIENT_HINT_HEADERS)
                        return true
                    }
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                val latestProfile = profileById[profile.id] ?: profile
                if (view != null && latestProfile.desktopMode) {
                    extensionManager.injectDesktopHintsFallback(view, desktopMode = true)
                }
                if (!isPopup && view != null) {
                    callbacks?.onPageStateChanged(
                        profileId = profile.id,
                        url = url ?: "",
                        title = view.title ?: "",
                        progress = view.progress,
                        isLoading = true,
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward()
                    )
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val safeUrl = url ?: ""
                val latestProfile = profileById[profile.id] ?: profile
                isolationManager.flushCookies(latestProfile)

                if (view != null) {
                    extensionManager.injectOnPageFinished(
                        webView = view,
                        url = safeUrl,
                        desktopMode = latestProfile.desktopMode,
                        settings = currentSettings,
                        userscripts = currentUserscripts
                    )

                    if (!isPopup) {
                        callbacks?.onPageStateChanged(
                            profileId = profile.id,
                            url = safeUrl,
                            title = view.title ?: "",
                            progress = 100,
                            isLoading = false,
                            canGoBack = view.canGoBack(),
                            canGoForward = view.canGoForward()
                        )
                        if (latestProfile.scrollY > 0 && safeUrl == latestProfile.lastUrl) {
                            view.postDelayed({
                                try { view.scrollTo(0, latestProfile.scrollY) } catch (_: Throwable) {}
                            }, 200L)
                        }
                        if (currentSettings.autoDetectEmail &&
                            latestProfile.detectedEmail.isBlank() &&
                            isGoogleAccountPage(safeUrl)
                        ) {
                            detectEmailSafely(view, profile.id)
                        }
                    }
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (!isPopup && view != null) {
                    callbacks?.onPageStateChanged(
                        profileId = profile.id,
                        url = view.url ?: "",
                        title = view.title ?: "",
                        progress = newProgress,
                        isLoading = newProgress < 100,
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward()
                    )
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                if (!isPopup && view != null) {
                    callbacks?.onPageStateChanged(
                        profileId = profile.id,
                        url = view.url ?: "",
                        title = title ?: "",
                        progress = view.progress,
                        isLoading = view.progress < 100,
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward()
                    )
                    if (currentSettings.autoDetectEmail && !title.isNullOrBlank()) {
                        extractGmailFromText(title)?.let { email ->
                            callbacks?.onEmailDetected(profile.id, email)
                        }
                    }
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                return try {
                    val activeProfile = profileById[profile.id] ?: profile
                    val popupWebView = createConfiguredWebView(activeProfile, isPopup = true)
                    callbacks?.onOpenPopupWindow(activeProfile, popupWebView)
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    transport.webView = popupWebView
                    resultMsg.sendToTarget()
                    true
                } catch (_: Throwable) {
                    false
                }
            }

            override fun onCloseWindow(window: WebView?) {
                if (window != null) {
                    isolationManager.flushCookies(profileById[profile.id] ?: profile)
                    callbacks?.onClosePopupWindow(window)
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                val cb = filePathCallback ?: return false
                val acceptTypes = fileChooserParams?.acceptTypes
                    ?.filter { it.isNotBlank() }
                    ?.toTypedArray()
                    ?.ifEmpty { arrayOf("*/*") }
                    ?: arrayOf("*/*")
                val allowMultiple = fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                callbacks?.onRequestFileChooser(cb, acceptTypes, allowMultiple)
                return true
            }
        }

        return webView
    }

    private fun reapplyDocumentStartScripts(
        webView: WebView,
        profileId: Long,
        desktopMode: Boolean,
        trackHandlers: Boolean = true
    ) {
        if (!isolationManager.isDocumentStartScriptSupported) return
        if (trackHandlers) {
            scriptHandlersByProfile.remove(profileId)?.forEach { handler ->
                try {
                    handler.remove()
                } catch (_: Throwable) {
                }
            }
        }
        val newHandlers = extensionManager.installDocumentStartScripts(
            webView = webView,
            desktopMode = desktopMode,
            settings = currentSettings,
            userscripts = currentUserscripts
        )
        if (trackHandlers) {
            scriptHandlersByProfile[profileId] = newHandlers.toMutableList()
        }
    }

    private fun startDownload(
        profile: BrowserProfile,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimetype: String
    ) {
        try {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimetype)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fileName)
                setDescription("Downloading from ${profile.label}")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                addRequestHeader("User-Agent", userAgent)
                val cookie = try {
                    isolationManager.getCookieManager(profile).getCookie(url)
                } catch (_: Throwable) {
                    try { CookieManager.getInstance().getCookie(url) } catch (_: Throwable) { null }
                }
                if (!cookie.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookie)
                }
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            callbacks?.onDownloadStarted(fileName)
        } catch (e: Throwable) {
            callbacks?.onStatusMessage("Download failed: ${e.localizedMessage ?: "unknown error"}")
        }
    }

    private fun isGoogleAccountPage(url: String): Boolean {
        return url.contains("mail.google.com", ignoreCase = true) ||
            url.contains("myaccount.google.com", ignoreCase = true)
    }

    private fun detectEmailSafely(webView: WebView, profileId: Long) {
        val js = """
            (function() {
              try {
                const emailRegex = /[a-zA-Z0-9._%+\-]+@gmail\.com/i;
                const titleMatch = (document.title || '').match(emailRegex);
                if (titleMatch) return titleMatch[0];
                const meta = document.querySelector('meta[name="description"], meta[property="og:title"]');
                if (meta && meta.content) {
                  const m = meta.content.match(emailRegex);
                  if (m) return m[0];
                }
                const labels = document.querySelectorAll('[aria-label*="@gmail.com"], [data-email*="@gmail.com"]');
                for (let i = 0; i < Math.min(labels.length, 20); i++) {
                  const attr = (labels[i].getAttribute('data-email') || labels[i].getAttribute('aria-label') || '');
                  const m = attr.match(emailRegex);
                  if (m) return m[0];
                }
                return '';
              } catch (e) {
                return '';
              }
            })();
        """.trimIndent()

        try {
            webView.evaluateJavascript(js) { rawResult ->
                val decoded = try {
                    if (rawResult.isNullOrBlank() || rawResult == "null") ""
                    else JSONObject("{\"v\":$rawResult}").optString("v", "")
                } catch (_: Throwable) {
                    rawResult?.trim('"') ?: ""
                }
                extractGmailFromText(decoded)?.let { email ->
                    callbacks?.onEmailDetected(profileId, email)
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun extractGmailFromText(text: String): String? {
        val match = GMAIL_REGEX.find(text) ?: return null
        return match.value.lowercase()
    }

    private fun buildCleanMobileUserAgent(): String {
        val raw = try {
            WebSettings.getDefaultUserAgent(context)
        } catch (_: Throwable) {
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }
        return raw
            .replace("; wv", "")
            .replace(";wv", "")
            .replace(Regex("Version/\\d+\\.\\d+\\s*"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    companion object {
        const val MAX_ALIVE_WEBVIEWS = 2
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        val DESKTOP_CLIENT_HINT_HEADERS = mapOf(
            "Sec-CH-UA-Mobile" to "?0",
            "Sec-CH-UA-Platform" to "\"Windows\""
        )
        private val GMAIL_REGEX = Regex("[a-zA-Z0-9._%+\\-]+@gmail\\.com", RegexOption.IGNORE_CASE)
    }
}
