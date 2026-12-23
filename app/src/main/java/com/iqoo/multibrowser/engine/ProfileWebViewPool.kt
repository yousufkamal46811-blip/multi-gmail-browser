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
import com.iqoo.multibrowser.data.ExtensionSettings
import com.iqoo.multibrowser.data.UserscriptItem
import com.iqoo.multibrowser.extensions.ExtensionManager
import org.json.JSONObject

class ProfileWebViewPool(
    private val context: Context,
    private val isolationManager: SessionIsolationManager,
    private val extensionManager: ExtensionManager,
    private val maxAliveCount: Int = 3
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
    private val cachedDesktopUa: String by lazy { buildDesktopUserAgent() }

    fun getCleanMobileUserAgent(): String = cachedMobileUa

    fun activePoolIds(): Set<Long> = lruMap.keys.toSet()

    fun updateExtensions(settings: ExtensionSettings, userscripts: List<UserscriptItem>) {
        currentSettings = settings
        currentUserscripts = userscripts
        lruMap.forEach { (id, webView) ->
            val profile = profileById[id]
            if (profile != null) {
                reapplyDocumentStartScripts(webView, id)
            }
        }
    }

    fun getOrCreateWebView(profile: BrowserProfile): WebView {
        profileById[profile.id] = profile
        val existing = lruMap[profile.id]
        if (existing != null) {
            applyDesktopModeSetting(existing, profile.desktopMode)
            return existing
        }

        // Enforce strict LRU RAM cap before creating a new instance.
        while (lruMap.size >= maxAliveCount) {
            val eldestEntry = lruMap.entries.firstOrNull() ?: break
            evictEntry(eldestEntry.key, eldestEntry.value)
        }

        val webView = createConfiguredWebView(profile, isPopup = false)
        lruMap[profile.id] = webView
        webView.loadUrl(profile.lastUrl.ifBlank { "https://mail.google.com/mail/mu/" })
        return webView
    }

    fun peekWebView(profileId: Long): WebView? = lruMap[profileId]

    fun updateProfileMeta(profile: BrowserProfile) {
        profileById[profile.id] = profile
        lruMap[profile.id]?.let { wv ->
            applyDesktopModeSetting(wv, profile.desktopMode)
        }
    }

    fun clearCacheKeepingLogin(profile: BrowserProfile) {
        val wv = lruMap[profile.id]
        if (wv != null) {
            wv.clearCache(true)
            isolationManager.flushCookies(profile)
        }
        callbacks?.onStatusMessage("Cleared cache for ${profile.label} (login session preserved)")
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

    fun getCurrentScrollY(profileId: Long): Int = lruMap[profileId]?.scrollY ?: 0

    fun getCurrentTitle(profileId: Long): String? = lruMap[profileId]?.title

    private fun evictEntry(profileId: Long, webView: WebView) {
        val profile = profileById[profileId]
        val url = webView.url ?: profile?.lastUrl ?: ""
        val title = webView.title ?: profile?.lastTitle ?: ""
        val scrollY = webView.scrollY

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
        (webView.parent as? ViewGroup)?.removeView(webView)
        try {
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
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = profile.desktopMode
            loadWithOverviewMode = profile.desktopMode
            userAgentString = if (profile.desktopMode) cachedDesktopUa else cachedMobileUa
        }

        webView.isFocusable = true
        webView.isFocusableInTouchMode = true

        if (!isPopup) {
            reapplyDocumentStartScripts(webView, profile.id)
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            startDownload(profile, url, userAgent, contentDisposition, mimetype)
        }

        webView.webViewClient = object : WebViewClient() {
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
                return when (scheme) {
                    "http", "https", "about", "data", "blob" -> false
                    else -> {
                        // Keep Google auth & web flows inside the isolated WebView.
                        true
                    }
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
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
                isolationManager.flushCookies(profile)

                if (view != null) {
                    extensionManager.injectOnPageFinished(
                        webView = view,
                        url = safeUrl,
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
                        val latestProfile = profileById[profile.id] ?: profile
                        if (latestProfile.scrollY > 0 && safeUrl == latestProfile.lastUrl) {
                            view.postDelayed({ view.scrollTo(0, latestProfile.scrollY) }, 200L)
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
                val activeProfile = profileById[profile.id] ?: profile
                val popupWebView = createConfiguredWebView(activeProfile, isPopup = true)
                callbacks?.onOpenPopupWindow(activeProfile, popupWebView)
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                transport.webView = popupWebView
                resultMsg.sendToTarget()
                return true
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

    private fun reapplyDocumentStartScripts(webView: WebView, profileId: Long) {
        if (!isolationManager.isDocumentStartScriptSupported) return
        scriptHandlersByProfile.remove(profileId)?.forEach { handler ->
            try {
                handler.remove()
            } catch (_: Throwable) {
            }
        }
        val newHandlers = extensionManager.installDocumentStartScripts(
            webView = webView,
            settings = currentSettings,
            userscripts = currentUserscripts
        )
        scriptHandlersByProfile[profileId] = newHandlers.toMutableList()
    }

    private fun applyDesktopModeSetting(webView: WebView, desktopMode: Boolean) {
        val targetUa = if (desktopMode) cachedDesktopUa else cachedMobileUa
        if (webView.settings.userAgentString != targetUa) {
            webView.settings.userAgentString = targetUa
            webView.settings.useWideViewPort = desktopMode
            webView.settings.loadWithOverviewMode = desktopMode
            webView.reload()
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
                    CookieManager.getInstance().getCookie(url)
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

    /**
     * Gentle email auto-detection: ONLY inspects document title, meta description,
     * and visible aria-label metadata. Never reads input fields or passwords.
     */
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

    private fun buildDesktopUserAgent(): String {
        val chromeVersion = Regex("Chrome/([\\d.]+)").find(cachedMobileUa)?.groupValues?.get(1)
            ?: "131.0.0.0"
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVersion Safari/537.36"
    }

    companion object {
        private val GMAIL_REGEX = Regex("[a-zA-Z0-9._%+\\-]+@gmail\\.com", RegexOption.IGNORE_CASE)
    }
}
