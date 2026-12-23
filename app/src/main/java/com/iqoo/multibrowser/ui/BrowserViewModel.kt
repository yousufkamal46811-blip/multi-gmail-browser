package com.iqoo.multibrowser.ui

import android.app.Application
import android.content.ComponentCallbacks2
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.iqoo.multibrowser.data.BackupManager
import com.iqoo.multibrowser.data.BookmarkItem
import com.iqoo.multibrowser.data.BrowserDatabase
import com.iqoo.multibrowser.data.BrowserProfile
import com.iqoo.multibrowser.data.CookieEntry
import com.iqoo.multibrowser.data.DEFAULT_GMAIL_URL
import com.iqoo.multibrowser.data.ExtensionSettings
import com.iqoo.multibrowser.data.UserscriptItem
import com.iqoo.multibrowser.engine.ProfileWebViewPool
import com.iqoo.multibrowser.engine.SessionIsolationManager
import com.iqoo.multibrowser.extensions.ExtensionManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class BrowserUiState(
    val isReady: Boolean = false,
    val activeProfileId: Long = 0L,
    val webViewGeneration: Int = 0,
    val currentUrl: String = DEFAULT_GMAIL_URL,
    val currentTitle: String = "Gmail",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isMultiProfileNative: Boolean = false,
    val isDocStartSupported: Boolean = false,
    val alivePoolIds: Set<Long> = emptySet(),
    val cleanUserAgent: String = "",
    val activePopupWebView: WebView? = null,
    val activePopupProfileLabel: String = "",
    val isLocked: Boolean = false,
    val currentCookies: List<CookieEntry> = emptyList(),
    val autoRefreshRemainingSec: Int = 0
)

class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    val database = BrowserDatabase(application)
    val isolationManager = SessionIsolationManager(database)
    val extensionManager = ExtensionManager()
    val webViewPool = ProfileWebViewPool(
        context = application,
        isolationManager = isolationManager,
        extensionManager = extensionManager,
        maxAliveCount = ProfileWebViewPool.MAX_ALIVE_WEBVIEWS
    )

    val profiles: StateFlow<List<BrowserProfile>> = database.profiles
    val bookmarks: StateFlow<List<BookmarkItem>> = database.bookmarks
    val userscripts: StateFlow<List<UserscriptItem>> = database.userscripts
    val settings: StateFlow<ExtensionSettings> = database.settings

    private val _uiState = MutableStateFlow(
        BrowserUiState(
            isMultiProfileNative = isolationManager.isMultiProfileSupported,
            isDocStartSupported = isolationManager.isDocumentStartScriptSupported,
            cleanUserAgent = webViewPool.getCleanMobileUserAgent()
        )
    )
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    var pendingFileChooserCallback: ValueCallback<Array<Uri>>? = null
    var onRequestFileChooserUi: ((Array<String>, Boolean) -> Unit)? = null

    private var autoRefreshJob: Job? = null

    init {
        webViewPool.callbacks = object : ProfileWebViewPool.Callbacks {
            override fun onPageStateChanged(
                profileId: Long,
                url: String,
                title: String,
                progress: Int,
                isLoading: Boolean,
                canGoBack: Boolean,
                canGoForward: Boolean
            ) {
                if (profileId == _uiState.value.activeProfileId) {
                    _uiState.value = _uiState.value.copy(
                        currentUrl = url,
                        currentTitle = title.ifBlank { url },
                        progress = progress,
                        isLoading = isLoading,
                        canGoBack = canGoBack,
                        canGoForward = canGoForward,
                        alivePoolIds = webViewPool.activePoolIds()
                    )
                }
                if (!isLoading && url.isNotBlank()) {
                    val scrollY = webViewPool.getCurrentScrollY(profileId)
                    viewModelScope.launch {
                        database.updateProfileNavigation(profileId, url, title, scrollY)
                    }
                }
            }

            override fun onEmailDetected(profileId: Long, email: String) {
                viewModelScope.launch {
                    database.updateDetectedEmailIfBlank(profileId, email)
                }
            }

            override fun onProfileEvicted(profileId: Long, url: String, title: String, scrollY: Int) {
                if (url.isNotBlank()) {
                    viewModelScope.launch {
                        database.updateProfileNavigation(profileId, url, title, scrollY)
                    }
                }
                _uiState.value = _uiState.value.copy(alivePoolIds = webViewPool.activePoolIds())
            }

            override fun onRendererRecovered(profileId: Long) {
                if (profileId == _uiState.value.activeProfileId) {
                    _uiState.value = _uiState.value.copy(
                        webViewGeneration = _uiState.value.webViewGeneration + 1,
                        alivePoolIds = webViewPool.activePoolIds()
                    )
                    emitMessage("Tab renderer recovered safely (session preserved)")
                } else {
                    _uiState.value = _uiState.value.copy(alivePoolIds = webViewPool.activePoolIds())
                }
            }

            override fun onRequestFileChooser(
                callback: ValueCallback<Array<Uri>>,
                mimeTypes: Array<String>,
                allowMultiple: Boolean
            ) {
                pendingFileChooserCallback?.onReceiveValue(null)
                pendingFileChooserCallback = callback
                onRequestFileChooserUi?.invoke(mimeTypes, allowMultiple)
            }

            override fun onOpenPopupWindow(profile: BrowserProfile, popupWebView: WebView) {
                _uiState.value = _uiState.value.copy(
                    activePopupWebView = popupWebView,
                    activePopupProfileLabel = "${profile.initials} ${profile.label}"
                )
            }

            override fun onClosePopupWindow(popupWebView: WebView) {
                closePopupWindow()
            }

            override fun onDownloadStarted(fileName: String) {
                emitMessage("Downloading $fileName…")
            }

            override fun onStatusMessage(message: String) {
                emitMessage(message)
            }
        }

        viewModelScope.launch {
            database.loadAll()
            val allProfiles = database.profiles.value
            val savedSettings = database.settings.value
            val initialProfile = allProfiles.firstOrNull { it.id == savedSettings.lastActiveProfileId }
                ?: allProfiles.first()

            webViewPool.updateExtensions(savedSettings, database.userscripts.value)
            if (!isolationManager.isMultiProfileSupported) {
                isolationManager.restoreFallbackCookies(initialProfile)
            }

            _uiState.value = _uiState.value.copy(
                isReady = true,
                activeProfileId = initialProfile.id,
                currentUrl = initialProfile.lastUrl,
                currentTitle = initialProfile.lastTitle,
                isLocked = savedSettings.appLockEnabled
            )
            restartAutoRefreshLoop(savedSettings.autoRefreshSeconds)
        }
    }

    fun getActiveProfile(): BrowserProfile? {
        val id = _uiState.value.activeProfileId
        return profiles.value.firstOrNull { it.id == id } ?: profiles.value.firstOrNull()
    }

    fun getActiveWebView(): WebView? {
        val profile = getActiveProfile() ?: return null
        val wv = webViewPool.getOrCreateWebView(profile)
        _uiState.value = _uiState.value.copy(alivePoolIds = webViewPool.activePoolIds())
        return wv
    }

    fun switchToProfile(target: BrowserProfile) {
        val current = getActiveProfile()
        if (current?.id == target.id) return

        viewModelScope.launch {
            if (current != null) {
                isolationManager.flushCookies(current)
                val url = webViewPool.getCurrentUrl(current.id) ?: current.lastUrl
                val title = webViewPool.getCurrentTitle(current.id) ?: current.lastTitle
                val scrollY = webViewPool.getCurrentScrollY(current.id)
                database.updateProfileNavigation(current.id, url, title, scrollY)

                if (!isolationManager.isMultiProfileSupported) {
                    isolationManager.snapshotFallbackCookies(current)
                }
            }

            if (!isolationManager.isMultiProfileSupported) {
                current?.let { webViewPool.evictAndDestroy(it.id) }
                isolationManager.restoreFallbackCookies(target)
            }

            database.updateSettings { it.copy(lastActiveProfileId = target.id) }
            closePopupWindow()

            val existingView = webViewPool.peekWebView(target.id)
            _uiState.value = _uiState.value.copy(
                activeProfileId = target.id,
                currentUrl = existingView?.url ?: target.lastUrl,
                currentTitle = existingView?.title ?: target.lastTitle,
                canGoBack = existingView?.canGoBack() ?: false,
                canGoForward = existingView?.canGoForward() ?: false,
                isLoading = false,
                progress = 100
            )
            emitMessage("Switched to ${target.initials} ${target.label}")
        }
    }

    fun navigate(input: String) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        val active = getActiveProfile() ?: return
        val resolvedUrl = resolveOmniboxInput(trimmed)
        val normalized = webViewPool.normalizeUrlForMode(resolvedUrl, active.desktopMode)
        webViewPool.loadUrlForProfile(active, normalized)
        _uiState.value = _uiState.value.copy(currentUrl = normalized, isLoading = true)
    }

    private fun resolveOmniboxInput(raw: String): String {
        if (raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true) ||
            raw.startsWith("about:", ignoreCase = true)
        ) {
            return raw
        }
        val looksLikeDomain = !raw.contains(' ') && raw.contains('.') && !raw.startsWith(".")
        return if (looksLikeDomain) {
            "https://$raw"
        } else {
            "https://www.google.com/search?q=${Uri.encode(raw)}"
        }
    }

    fun goBack(): Boolean {
        val popup = _uiState.value.activePopupWebView
        if (popup != null) {
            if (popup.canGoBack()) {
                popup.goBack()
            } else {
                closePopupWindow()
            }
            return true
        }
        val wv = getActiveProfile()?.let { webViewPool.peekWebView(it.id) } ?: return false
        if (wv.canGoBack()) {
            wv.goBack()
            return true
        }
        return false
    }

    fun goForward() {
        getActiveProfile()?.let { webViewPool.peekWebView(it.id)?.goForward() }
    }

    fun reload() {
        val active = getActiveProfile() ?: return
        val wv = webViewPool.peekWebView(active.id)
        if (wv != null) {
            if (active.desktopMode) {
                val url = wv.url ?: active.lastUrl.ifBlank { DEFAULT_GMAIL_URL }
                webViewPool.loadUrlForProfile(active, url)
            } else {
                wv.reload()
            }
        } else {
            getActiveWebView()?.reload()
        }
    }

    fun goHome() {
        navigate(DEFAULT_GMAIL_URL)
    }

    fun closePopupWindow() {
        val popup = _uiState.value.activePopupWebView ?: return
        getActiveProfile()?.let { isolationManager.flushCookies(it) }
        try {
            popup.stopLoading()
            popup.destroy()
        } catch (_: Throwable) {
        }
        _uiState.value = _uiState.value.copy(
            activePopupWebView = null,
            activePopupProfileLabel = ""
        )
    }

    fun createProfile(label: String, groupName: String, note: String, colorHex: String) {
        viewModelScope.launch {
            val created = database.createProfile(label, groupName, note, colorHex)
            switchToProfile(created)
            emitMessage("Created isolated profile ${created.initials} ${created.label}")
        }
    }

    fun bulkCreateProfiles(count: Int, groupName: String, prefix: String = "Gmail") {
        viewModelScope.launch {
            val created = database.bulkCreateProfiles(count, groupName, prefix)
            emitMessage("Created ${created.size} isolated profiles ($groupName)")
        }
    }

    fun updateProfile(profile: BrowserProfile) {
        viewModelScope.launch {
            database.updateProfile(profile)
            webViewPool.updateProfileMeta(profile)
            emitMessage("Updated ${profile.label}")
        }
    }

    fun togglePin(profile: BrowserProfile) {
        viewModelScope.launch {
            val next = profile.copy(isPinned = !profile.isPinned)
            database.updateProfile(next)
            emitMessage(if (next.isPinned) "Pinned ${next.label}" else "Unpinned ${next.label}")
        }
    }

    fun toggleDesktopModeForActive() {
        val profile = getActiveProfile() ?: return
        val nextMode = !profile.desktopMode
        val updated = profile.copy(desktopMode = nextMode)
        viewModelScope.launch {
            database.updateProfile(updated)
            webViewPool.updateProfileMeta(updated)
            emitMessage(if (nextMode) "Desktop Mode ON (1280px PC)" else "Mobile Mode ON")
        }
    }

    fun deleteProfile(profile: BrowserProfile) {
        viewModelScope.launch {
            val wasActive = profile.id == _uiState.value.activeProfileId
            webViewPool.evictAndDestroy(profile.id)
            isolationManager.deleteProfileContainer(profile)
            database.deleteProfile(profile.id)
            if (wasActive) {
                val fallback = database.profiles.value.firstOrNull()
                if (fallback != null) {
                    _uiState.value = _uiState.value.copy(
                        activeProfileId = fallback.id,
                        currentUrl = fallback.lastUrl,
                        currentTitle = fallback.lastTitle,
                        alivePoolIds = webViewPool.activePoolIds()
                    )
                    database.updateSettings { it.copy(lastActiveProfileId = fallback.id) }
                }
            }
            emitMessage("Deleted profile ${profile.label}")
        }
    }

    fun onTrimMemory(level: Int) {
        val shouldTrim = level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        if (shouldTrim) {
            webViewPool.trimBackgroundViews(keepProfileId = _uiState.value.activeProfileId)
            _uiState.value = _uiState.value.copy(alivePoolIds = webViewPool.activePoolIds())
        }
    }

    fun addCurrentPageBookmark() {
        val state = _uiState.value
        val active = getActiveProfile()
        viewModelScope.launch {
            database.addBookmark(state.currentTitle, state.currentUrl, active?.id)
            emitMessage("Bookmarked ${state.currentTitle.take(28)}")
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch {
            database.deleteBookmark(id)
        }
    }

    fun updateExtensionSettings(transform: (ExtensionSettings) -> ExtensionSettings) {
        viewModelScope.launch {
            database.updateSettings(transform)
            val updated = database.settings.value
            webViewPool.updateExtensions(updated, database.userscripts.value)
            restartAutoRefreshLoop(updated.autoRefreshSeconds)
            getActiveProfile()?.let { p ->
                webViewPool.peekWebView(p.id)?.let { wv ->
                    extensionManager.injectOnPageFinished(
                        webView = wv,
                        url = wv.url ?: "",
                        desktopMode = p.desktopMode,
                        settings = updated,
                        userscripts = database.userscripts.value
                    )
                }
            }
        }
    }

    fun saveUserscriptFromRaw(
        existingId: Long = 0L,
        rawCode: String,
        manualName: String? = null,
        manualMatch: String? = null,
        enabled: Boolean = true
    ) {
        val meta = extensionManager.parseUserscriptMetadata(rawCode)
        val item = UserscriptItem(
            id = existingId,
            name = manualName?.takeIf { it.isNotBlank() } ?: meta.name,
            matchPattern = manualMatch?.takeIf { it.isNotBlank() } ?: meta.matchPattern,
            description = meta.description,
            code = rawCode.trim(),
            enabled = enabled
        )
        viewModelScope.launch {
            database.saveUserscript(item)
            webViewPool.updateExtensions(database.settings.value, database.userscripts.value)
            emitMessage("Saved userscript: ${item.name}")
        }
    }

    fun toggleUserscript(script: UserscriptItem, enabled: Boolean) {
        viewModelScope.launch {
            database.toggleUserscript(script.id, enabled)
            webViewPool.updateExtensions(database.settings.value, database.userscripts.value)
            emitMessage("${script.name} ${if (enabled) "enabled" else "disabled"}")
        }
    }

    fun deleteUserscript(script: UserscriptItem) {
        viewModelScope.launch {
            database.deleteUserscript(script.id)
            webViewPool.updateExtensions(database.settings.value, database.userscripts.value)
            emitMessage("Deleted userscript: ${script.name}")
        }
    }

    fun refreshActiveCookies() {
        val profile = getActiveProfile() ?: return
        val url = _uiState.value.currentUrl.ifBlank { profile.lastUrl }
        val entries = isolationManager.readCookiesForUrl(profile, url)
        _uiState.value = _uiState.value.copy(currentCookies = entries)
    }

    fun exportActiveCookiesJson(): String {
        val profile = getActiveProfile() ?: return "{}"
        val url = _uiState.value.currentUrl.ifBlank { profile.lastUrl }
        return isolationManager.exportCookiesJson(profile, url)
    }

    fun importActiveCookiesJson(rawJson: String) {
        val profile = getActiveProfile() ?: return
        val url = _uiState.value.currentUrl.ifBlank { profile.lastUrl }
        try {
            val count = isolationManager.importCookiesJson(profile, url, rawJson)
            refreshActiveCookies()
            emitMessage("Imported $count cookies into ${profile.label}")
        } catch (e: Throwable) {
            emitMessage("Invalid cookie JSON: ${e.localizedMessage ?: "parse error"}")
        }
    }

    fun buildBackupJson(): String {
        return BackupManager.exportToJson(
            profiles = profiles.value,
            bookmarks = bookmarks.value,
            userscripts = userscripts.value,
            settings = settings.value
        )
    }

    fun importBackupJson(rawJson: String) {
        viewModelScope.launch {
            try {
                val payload = BackupManager.importFromJson(rawJson)
                database.restoreFromBackup(payload)
                webViewPool.updateExtensions(database.settings.value, database.userscripts.value)
                emitMessage("Restored ${payload.profiles.size} profiles & ${payload.userscripts.size} scripts")
            } catch (e: Throwable) {
                emitMessage("Backup import failed: ${e.localizedMessage ?: "invalid JSON"}")
            }
        }
    }

    fun unlockApp() {
        _uiState.value = _uiState.value.copy(isLocked = false)
    }

    fun onAppStop() {
        viewModelScope.launch {
            webViewPool.flushAllCookies()
            val active = getActiveProfile()
            if (active != null) {
                val url = webViewPool.getCurrentUrl(active.id) ?: active.lastUrl
                val title = webViewPool.getCurrentTitle(active.id) ?: active.lastTitle
                val scrollY = webViewPool.getCurrentScrollY(active.id)
                database.updateProfileNavigation(active.id, url, title, scrollY)
                if (!isolationManager.isMultiProfileSupported) {
                    isolationManager.snapshotFallbackCookies(active)
                }
            }
        }
    }

    fun handleFileChooserResult(uris: Array<Uri>?) {
        pendingFileChooserCallback?.onReceiveValue(uris)
        pendingFileChooserCallback = null
    }

    private fun restartAutoRefreshLoop(intervalSeconds: Int) {
        autoRefreshJob?.cancel()
        if (intervalSeconds <= 0) {
            _uiState.value = _uiState.value.copy(autoRefreshRemainingSec = 0)
            return
        }
        autoRefreshJob = viewModelScope.launch {
            var remaining = intervalSeconds
            while (isActive) {
                _uiState.value = _uiState.value.copy(autoRefreshRemainingSec = remaining)
                delay(1000L)
                remaining--
                if (remaining <= 0) {
                    reload()
                    remaining = intervalSeconds
                }
            }
        }
    }

    fun emitMessage(text: String) {
        _messages.tryEmit(text)
    }

    override fun onCleared() {
        super.onCleared()
        autoRefreshJob?.cancel()
        webViewPool.flushAllCookies()
        webViewPool.destroyAll()
    }
}
