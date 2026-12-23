package com.iqoo.multibrowser.data

import org.json.JSONArray
import org.json.JSONObject

data class BackupPayload(
    val profiles: List<BrowserProfile>,
    val bookmarks: List<BookmarkItem>,
    val userscripts: List<UserscriptItem>,
    val settings: ExtensionSettings?
)

object BackupManager {

    private const val FORMAT_VERSION = 1

    fun exportToJson(
        profiles: List<BrowserProfile>,
        bookmarks: List<BookmarkItem>,
        userscripts: List<UserscriptItem>,
        settings: ExtensionSettings
    ): String {
        val root = JSONObject().apply {
            put("app", "MultiProfile Browser")
            put("formatVersion", FORMAT_VERSION)
            put("exportedAt", System.currentTimeMillis())

            put("profiles", JSONArray().apply {
                profiles.forEach { p ->
                    put(JSONObject().apply {
                        put("indexNumber", p.indexNumber)
                        put("label", p.label)
                        put("detectedEmail", p.detectedEmail)
                        put("note", p.note)
                        put("groupName", p.groupName)
                        put("avatarColorHex", p.avatarColorHex)
                        put("isPinned", p.isPinned)
                        put("desktopMode", p.desktopMode)
                        put("lastUrl", p.lastUrl)
                        put("lastTitle", p.lastTitle)
                        put("scrollY", p.scrollY)
                        put("lastUsedAt", p.lastUsedAt)
                        put("createdAt", p.createdAt)
                    })
                }
            })

            put("bookmarks", JSONArray().apply {
                bookmarks.forEach { b ->
                    put(JSONObject().apply {
                        put("title", b.title)
                        put("url", b.url)
                        if (b.profileId != null) put("profileId", b.profileId)
                        put("createdAt", b.createdAt)
                    })
                }
            })

            put("userscripts", JSONArray().apply {
                userscripts.forEach { s ->
                    put(JSONObject().apply {
                        put("name", s.name)
                        put("matchPattern", s.matchPattern)
                        put("description", s.description)
                        put("code", s.code)
                        put("enabled", s.enabled)
                        put("createdAt", s.createdAt)
                    })
                }
            })

            put("settings", JSONObject().apply {
                put("adBlockerEnabled", settings.adBlockerEnabled)
                put("darkReaderEnabled", settings.darkReaderEnabled)
                put("unlockCopyEnabled", settings.unlockCopyEnabled)
                put("autoRefreshSeconds", settings.autoRefreshSeconds)
                put("appLockEnabled", settings.appLockEnabled)
                put("defaultDesktopMode", settings.defaultDesktopMode)
                put("autoDetectEmail", settings.autoDetectEmail)
            })
        }
        return root.toString(2)
    }

    fun importFromJson(rawJson: String): BackupPayload {
        val root = JSONObject(rawJson)
        val profiles = mutableListOf<BrowserProfile>()
        val profilesArr = root.optJSONArray("profiles") ?: JSONArray()
        for (i in 0 until profilesArr.length()) {
            val o = profilesArr.getJSONObject(i)
            profiles.add(
                BrowserProfile(
                    id = 0L,
                    indexNumber = o.optInt("indexNumber", i + 1),
                    label = o.optString("label", "Gmail ${(i + 1).toString().padStart(3, '0')}"),
                    detectedEmail = o.optString("detectedEmail", ""),
                    note = o.optString("note", ""),
                    groupName = o.optString("groupName", "Personal"),
                    avatarColorHex = o.optString("avatarColorHex", AVATAR_COLORS[i % AVATAR_COLORS.size]),
                    isPinned = o.optBoolean("isPinned", false),
                    desktopMode = o.optBoolean("desktopMode", false),
                    lastUrl = o.optString("lastUrl", DEFAULT_GMAIL_URL),
                    lastTitle = o.optString("lastTitle", "Gmail"),
                    scrollY = o.optInt("scrollY", 0),
                    lastUsedAt = o.optLong("lastUsedAt", System.currentTimeMillis()),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }

        val bookmarks = mutableListOf<BookmarkItem>()
        val bookmarksArr = root.optJSONArray("bookmarks") ?: JSONArray()
        for (i in 0 until bookmarksArr.length()) {
            val o = bookmarksArr.getJSONObject(i)
            bookmarks.add(
                BookmarkItem(
                    id = 0L,
                    title = o.optString("title", "Bookmark"),
                    url = o.optString("url", DEFAULT_GMAIL_URL),
                    profileId = if (o.has("profileId") && !o.isNull("profileId")) o.optLong("profileId") else null,
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }

        val userscripts = mutableListOf<UserscriptItem>()
        val scriptsArr = root.optJSONArray("userscripts") ?: JSONArray()
        for (i in 0 until scriptsArr.length()) {
            val o = scriptsArr.getJSONObject(i)
            userscripts.add(
                UserscriptItem(
                    id = 0L,
                    name = o.optString("name", "Imported Script ${i + 1}"),
                    matchPattern = o.optString("matchPattern", "*://*/*"),
                    description = o.optString("description", ""),
                    code = o.optString("code", ""),
                    enabled = o.optBoolean("enabled", true),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }

        val settingsObj = root.optJSONObject("settings")
        val settings = settingsObj?.let { s ->
            ExtensionSettings(
                adBlockerEnabled = s.optBoolean("adBlockerEnabled", true),
                darkReaderEnabled = s.optBoolean("darkReaderEnabled", false),
                unlockCopyEnabled = s.optBoolean("unlockCopyEnabled", true),
                autoRefreshSeconds = s.optInt("autoRefreshSeconds", 0),
                appLockEnabled = s.optBoolean("appLockEnabled", false),
                defaultDesktopMode = s.optBoolean("defaultDesktopMode", false),
                autoDetectEmail = s.optBoolean("autoDetectEmail", true)
            )
        }

        return BackupPayload(
            profiles = profiles,
            bookmarks = bookmarks,
            userscripts = userscripts,
            settings = settings
        )
    }
}
