package com.iqoo.multibrowser.extensions

import android.net.Uri
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import com.iqoo.multibrowser.data.ExtensionSettings
import com.iqoo.multibrowser.data.UserscriptItem
import java.io.ByteArrayInputStream

data class ParsedUserscriptMeta(
    val name: String,
    val matchPattern: String,
    val description: String
)

class ExtensionManager {

    private val blockedHosts = setOf(
        "doubleclick.net",
        "googleadservices.com",
        "googlesyndication.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "adnxs.com",
        "adsrvr.org",
        "taboola.com",
        "outbrain.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "criteo.com",
        "criteo.net",
        "pubmatic.com",
        "rubiconproject.com",
        "quantserve.com",
        "scorecardresearch.com",
        "advertising.com",
        "zedo.com",
        "media.net",
        "mgid.com",
        "revcontent.com",
        "adform.net",
        "smartadserver.com",
        "amazon-adsystem.com",
        "exoclick.com",
        "juicyads.com",
        "trafficjunky.net",
        "clickadu.com"
    )

    fun shouldBlockHost(uri: Uri): Boolean {
        val host = uri.host?.lowercase() ?: return false
        // Never interfere with core Google Auth, Gmail, Drive, or YouTube assets.
        if (host == "accounts.google.com" ||
            host == "mail.google.com" ||
            host == "myaccount.google.com" ||
            host == "drive.google.com" ||
            host.endsWith(".gstatic.com") ||
            host.endsWith(".googleapis.com")
        ) {
            return false
        }
        return blockedHosts.any { blocked ->
            host == blocked || host.endsWith(".$blocked")
        }
    }

    fun emptyBlockedResponse(): WebResourceResponse {
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    fun parseUserscriptMetadata(rawCode: String): ParsedUserscriptMeta {
        var name = "Custom Script"
        var match = "*://*/*"
        var description = ""
        rawCode.lineSequence().take(40).forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("// @name") -> {
                    val v = trimmed.removePrefix("// @name").trim()
                    if (v.isNotEmpty()) name = v
                }
                trimmed.startsWith("// @match") -> {
                    val v = trimmed.removePrefix("// @match").trim()
                    if (v.isNotEmpty()) match = v
                }
                trimmed.startsWith("// @description") -> {
                    val v = trimmed.removePrefix("// @description").trim()
                    if (v.isNotEmpty()) description = v
                }
            }
        }
        return ParsedUserscriptMeta(name, match, description)
    }

    fun matchesUrl(pattern: String, url: String): Boolean {
        val trimmed = pattern.trim()
        if (trimmed.isEmpty() || trimmed == "*" || trimmed == "*://*/*" || trimmed == "<all_urls>") {
            return true
        }
        val escaped = buildString {
            append('^')
            trimmed.forEach { ch ->
                when (ch) {
                    '*' -> append(".*")
                    '.', '?', '+', '^', '$', '(', ')', '[', ']', '{', '}', '|', '\\' -> {
                        append('\\')
                        append(ch)
                    }
                    else -> append(ch)
                }
            }
            append('$')
        }
        return try {
            Regex(escaped, RegexOption.IGNORE_CASE).containsMatchIn(url)
        } catch (_: Throwable) {
            url.contains(trimmed.replace("*", ""), ignoreCase = true)
        }
    }

    fun installDocumentStartScripts(
        webView: WebView,
        settings: ExtensionSettings,
        userscripts: List<UserscriptItem>
    ): List<ScriptHandler> {
        val handlers = mutableListOf<ScriptHandler>()
        val origins = setOf("*")

        if (settings.unlockCopyEnabled) {
            safeAddStartScript(webView, UNLOCK_COPY_JS, origins)?.let(handlers::add)
        }
        if (settings.darkReaderEnabled) {
            safeAddStartScript(webView, DARK_READER_JS, origins)?.let(handlers::add)
        }
        userscripts.filter { it.enabled && it.code.isNotBlank() }.forEach { script ->
            val wrapped = wrapUserscriptForMatch(script.matchPattern, script.code)
            safeAddStartScript(webView, wrapped, origins)?.let(handlers::add)
        }
        return handlers
    }

    private fun safeAddStartScript(
        webView: WebView,
        script: String,
        allowedOrigins: Set<String>
    ): ScriptHandler? {
        return try {
            WebViewCompat.addDocumentStartJavaScript(webView, script, allowedOrigins)
        } catch (_: Throwable) {
            null
        }
    }

    fun injectOnPageFinished(
        webView: WebView,
        url: String,
        settings: ExtensionSettings,
        userscripts: List<UserscriptItem>
    ) {
        if (url.isBlank() || url.startsWith("about:") || url.startsWith("data:")) return

        if (settings.darkReaderEnabled) {
            webView.evaluateJavascript(DARK_READER_JS, null)
        } else {
            webView.evaluateJavascript(REMOVE_DARK_READER_JS, null)
        }

        if (settings.unlockCopyEnabled) {
            webView.evaluateJavascript(UNLOCK_COPY_JS, null)
        }

        userscripts
            .filter { it.enabled && it.code.isNotBlank() && matchesUrl(it.matchPattern, url) }
            .forEach { script ->
                webView.evaluateJavascript(wrapSafeExecution(script.code), null)
            }
    }

    private fun wrapUserscriptForMatch(pattern: String, code: String): String {
        val safePattern = pattern.replace("\\", "\\\\").replace("'", "\\'")
        return """
            (function() {
              try {
                const pat = '$safePattern';
                const href = location.href || '';
                if (pat && pat !== '*' && pat !== '*://*/*' && pat !== '<all_urls>') {
                  const rx = new RegExp('^' + pat.replace(/[.+?^{}()|[\]\\]/g, '\\$&').replace(/\*/g, '.*') + '$', 'i');
                  if (!rx.test(href)) return;
                }
                ${wrapSafeExecution(code)}
              } catch (e) {}
            })();
        """.trimIndent()
    }

    private fun wrapSafeExecution(code: String): String {
        return """
            (function() {
              try {
                $code
              } catch (e) {
                console.warn('MultiProfile Userscript error:', e);
              }
            })();
        """.trimIndent()
    }

    companion object {
        const val DARK_READER_JS = """
            (function() {
              try {
                const id = '__mpb_dark_reader__';
                if (document.getElementById(id)) return;
                const style = document.createElement('style');
                style.id = id;
                style.textContent = `
                  html { filter: invert(0.92) hue-rotate(180deg) !important; background: #0f172a !important; }
                  img, video, picture, canvas, iframe, [style*="background-image"] {
                    filter: invert(1) hue-rotate(180deg) !important;
                  }
                `;
                (document.head || document.documentElement).appendChild(style);
              } catch (e) {}
            })();
        """

        const val REMOVE_DARK_READER_JS = """
            (function() {
              try {
                const el = document.getElementById('__mpb_dark_reader__');
                if (el) el.remove();
              } catch (e) {}
            })();
        """

        const val UNLOCK_COPY_JS = """
            (function() {
              try {
                const id = '__mpb_unlock_copy__';
                if (!document.getElementById(id)) {
                  const style = document.createElement('style');
                  style.id = id;
                  style.textContent = '*, *::before, *::after { -webkit-user-select: text !important; user-select: text !important; }';
                  (document.head || document.documentElement).appendChild(style);
                }
                ['copy', 'cut', 'paste', 'contextmenu', 'selectstart'].forEach(function(evt) {
                  document.addEventListener(evt, function(e) { e.stopPropagation(); }, true);
                });
              } catch (e) {}
            })();
        """
    }
}
