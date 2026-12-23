package com.iqoo.multibrowser.engine

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.iqoo.multibrowser.data.BrowserDatabase
import com.iqoo.multibrowser.data.BrowserProfile
import com.iqoo.multibrowser.data.CookieEntry
import com.iqoo.multibrowser.data.GOOGLE_COOKIE_DOMAINS
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class SessionIsolationManager(
    private val database: BrowserDatabase
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    val isMultiProfileSupported: Boolean by lazy {
        try {
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        } catch (_: Throwable) {
            false
        }
    }

    val isDocumentStartScriptSupported: Boolean by lazy {
        try {
            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        } catch (_: Throwable) {
            false
        }
    }

    private fun runOnMainSyncSafe(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                block()
            } catch (_: Throwable) {
            }
        } else {
            mainHandler.post {
                try {
                    block()
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun getOrCreateNativeProfile(profile: BrowserProfile): Profile? {
        if (!isMultiProfileSupported) return null
        return try {
            ProfileStore.getInstance().getOrCreateProfile(profile.profileKey)
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Binds the WebView immediately to its dedicated isolated profile container.
     * MUST be called on the main thread BEFORE any loadUrl call.
     */
    fun bindProfileToWebView(webView: WebView, profile: BrowserProfile) {
        if (isMultiProfileSupported) {
            try {
                ProfileStore.getInstance().getOrCreateProfile(profile.profileKey)
                WebViewCompat.setProfile(webView, profile.profileKey)
            } catch (_: Throwable) {
                // Gracefully continue using fallback Cookie Vault if device WebView rejects call.
            }
        }
        try {
            val cookieManager = getCookieManager(profile)
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(webView, true)
        } catch (_: Throwable) {
        }
    }

    fun getCookieManager(profile: BrowserProfile): CookieManager {
        if (isMultiProfileSupported) {
            val native = getOrCreateNativeProfile(profile)
            if (native != null) {
                return try {
                    native.cookieManager
                } catch (_: Throwable) {
                    CookieManager.getInstance()
                }
            }
        }
        return CookieManager.getInstance()
    }

    fun flushCookies(profile: BrowserProfile) {
        runOnMainSyncSafe {
            try {
                getCookieManager(profile).flush()
            } catch (_: Throwable) {
            }
        }
    }

    fun flushAllActive() {
        runOnMainSyncSafe {
            try {
                CookieManager.getInstance().flush()
            } catch (_: Throwable) {
            }
        }
    }

    suspend fun snapshotFallbackCookies(profile: BrowserProfile) {
        if (isMultiProfileSupported) return
        val cm = try {
            CookieManager.getInstance()
        } catch (_: Throwable) {
            return
        }
        GOOGLE_COOKIE_DOMAINS.forEach { domain ->
            val header = try {
                cm.getCookie(domain)
            } catch (_: Throwable) {
                null
            }
            if (!header.isNullOrBlank()) {
                database.saveCookieBackup(profile.id, domain, header)
            }
        }
        try {
            cm.flush()
        } catch (_: Throwable) {
        }
    }

    suspend fun restoreFallbackCookies(profile: BrowserProfile) {
        if (isMultiProfileSupported) return
        val cm = try {
            CookieManager.getInstance()
        } catch (_: Throwable) {
            return
        }
        val cleared = CompletableDeferred<Unit>()
        withContext(Dispatchers.Main) {
            try {
                cm.removeAllCookies {
                    cleared.complete(Unit)
                }
            } catch (_: Throwable) {
                cleared.complete(Unit)
            }
        }
        cleared.await()

        val backups = database.getCookieBackups(profile.id)
        withContext(Dispatchers.Main) {
            backups.forEach { backup ->
                val pairs = backup.cookieHeader.split(";")
                pairs.forEach { rawPair ->
                    val trimmed = rawPair.trim()
                    if (trimmed.isNotEmpty()) {
                        try {
                            cm.setCookie(backup.domain, trimmed)
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
            try {
                cm.flush()
            } catch (_: Throwable) {
            }
        }
    }

    fun deleteProfileContainer(profile: BrowserProfile): Boolean {
        if (!isMultiProfileSupported) return true
        return try {
            ProfileStore.getInstance().deleteProfile(profile.profileKey)
        } catch (_: Throwable) {
            false
        }
    }

    fun readCookiesForUrl(profile: BrowserProfile, url: String): List<CookieEntry> {
        val cm = try {
            getCookieManager(profile)
        } catch (_: Throwable) {
            return emptyList()
        }
        val normalizedUrl = if (url.startsWith("http://") || url.startsWith("https://")) {
            url
        } else {
            "https://$url"
        }
        val host = Uri.parse(normalizedUrl).host ?: return emptyList()
        val header = try {
            cm.getCookie(normalizedUrl)
        } catch (_: Throwable) {
            null
        } ?: return emptyList()

        return header.split(";")
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val name = part.substring(0, idx).trim()
                val value = part.substring(idx + 1).trim()
                CookieEntry(name = name, value = value, domain = host)
            }
    }

    fun exportCookiesJson(profile: BrowserProfile, url: String): String {
        val entries = readCookiesForUrl(profile, url)
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("name", entry.name)
                    put("value", entry.value)
                    put("domain", entry.domain)
                }
            )
        }
        return JSONObject().apply {
            put("profile", profile.label)
            put("profileKey", profile.profileKey)
            put("url", url)
            put("exportedAt", System.currentTimeMillis())
            put("cookies", array)
        }.toString(2)
    }

    fun importCookiesJson(profile: BrowserProfile, fallbackUrl: String, jsonText: String): Int {
        val cm = getCookieManager(profile)
        val trimmed = jsonText.trim()
        val array: JSONArray = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            val obj = JSONObject(trimmed)
            obj.optJSONArray("cookies") ?: JSONArray()
        }

        val fallbackHost = Uri.parse(
            if (fallbackUrl.startsWith("http")) fallbackUrl else "https://$fallbackUrl"
        ).host ?: "google.com"

        var imported = 0
        for (i in 0 until array.length()) {
            val o = array.getJSONObject(i)
            val name = o.optString("name").trim()
            val value = o.optString("value").trim()
            val rawDomain = o.optString("domain", fallbackHost).trim().ifBlank { fallbackHost }
            if (name.isNotEmpty()) {
                val targetUrl = if (rawDomain.startsWith("http")) {
                    rawDomain
                } else {
                    "https://${rawDomain.removePrefix(".")}"
                }
                val cookieAttr = buildString {
                    append("$name=$value")
                    append("; Path=${o.optString("path", "/")}")
                    if (o.optBoolean("secure", true)) append("; Secure")
                }
                try {
                    cm.setCookie(targetUrl, cookieAttr)
                    imported++
                } catch (_: Throwable) {
                }
            }
        }
        flushCookies(profile)
        return imported
    }
}
