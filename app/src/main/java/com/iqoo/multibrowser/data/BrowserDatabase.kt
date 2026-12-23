package com.iqoo.multibrowser.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class BrowserDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    private val lock = Any()

    private val _profiles = MutableStateFlow<List<BrowserProfile>>(emptyList())
    val profiles: StateFlow<List<BrowserProfile>> = _profiles.asStateFlow()

    private val _bookmarks = MutableStateFlow<List<BookmarkItem>>(emptyList())
    val bookmarks: StateFlow<List<BookmarkItem>> = _bookmarks.asStateFlow()

    private val _userscripts = MutableStateFlow<List<UserscriptItem>>(emptyList())
    val userscripts: StateFlow<List<UserscriptItem>> = _userscripts.asStateFlow()

    private val _settings = MutableStateFlow(ExtensionSettings())
    val settings: StateFlow<ExtensionSettings> = _settings.asStateFlow()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PROFILES (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                index_number INTEGER NOT NULL,
                label TEXT NOT NULL,
                detected_email TEXT NOT NULL DEFAULT '',
                note TEXT NOT NULL DEFAULT '',
                group_name TEXT NOT NULL DEFAULT 'Personal',
                avatar_color TEXT NOT NULL DEFAULT '#1E6BFF',
                is_pinned INTEGER NOT NULL DEFAULT 0,
                desktop_mode INTEGER NOT NULL DEFAULT 0,
                last_url TEXT NOT NULL,
                last_title TEXT NOT NULL DEFAULT '',
                scroll_y INTEGER NOT NULL DEFAULT 0,
                last_used_at INTEGER NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_BOOKMARKS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                url TEXT NOT NULL,
                profile_id INTEGER,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_COOKIE_VAULT (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                profile_id INTEGER NOT NULL,
                domain TEXT NOT NULL,
                cookie_header TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(profile_id, domain) ON CONFLICT REPLACE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_USERSCRIPTS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                match_pattern TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                code TEXT NOT NULL,
                enabled INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SETTINGS (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """.trimIndent()
        )
        seedInitialData(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future migrations go here cleanly without dropping existing user sessions.
    }

    private fun seedInitialData(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        val starters = listOf(
            Triple(1, "Gmail 001", "Personal"),
            Triple(2, "Gmail 002", "Buyer"),
            Triple(3, "Gmail 003", "Work")
        )
        var firstId = 0L
        starters.forEachIndexed { idx, (num, label, group) ->
            val cv = ContentValues().apply {
                put("index_number", num)
                put("label", label)
                put("detected_email", "")
                put("note", if (idx == 0) "Primary isolated Google session" else "")
                put("group_name", group)
                put("avatar_color", AVATAR_COLORS[idx % AVATAR_COLORS.size])
                put("is_pinned", if (idx == 0) 1 else 0)
                put("desktop_mode", 0)
                put("last_url", DEFAULT_GMAIL_URL)
                put("last_title", "Gmail")
                put("scroll_y", 0)
                put("last_used_at", now - (idx * 1000L))
                put("created_at", now)
            }
            val id = db.insert(TABLE_PROFILES, null, cv)
            if (idx == 0) firstId = id
        }

        val defaultBookmarks = listOf(
            "Gmail Inbox" to DEFAULT_GMAIL_URL,
            "Google Sign-In" to DEFAULT_LOGIN_URL,
            "Google Account" to DEFAULT_MYACCOUNT_URL,
            "Google Drive" to DEFAULT_DRIVE_URL
        )
        defaultBookmarks.forEach { (title, url) ->
            val cv = ContentValues().apply {
                put("title", title)
                put("url", url)
                put("created_at", now)
            }
            db.insert(TABLE_BOOKMARKS, null, cv)
        }

        val sampleScript = """
            // ==UserScript==
            // @name         Hide Cookie Banners
            // @match        *://*/*
            // @description  Gently hides common floating cookie consent overlays
            // ==/UserScript==
            (function() {
              const s = document.createElement('style');
              s.textContent = '[id*="cookie-banner"],[class*="cookie-banner"],[class*="consent-banner"]{display:none !important;}';
              document.documentElement.appendChild(s);
            })();
        """.trimIndent()
        val scriptCv = ContentValues().apply {
            put("name", "Hide Cookie Banners")
            put("match_pattern", "*://*/*")
            put("description", "Gently hides common floating cookie consent overlays")
            put("code", sampleScript)
            put("enabled", 0)
            put("created_at", now)
        }
        db.insert(TABLE_USERSCRIPTS, null, scriptCv)

        putSettingRaw(db, KEY_LAST_ACTIVE_PROFILE, firstId.toString())
        putSettingRaw(db, KEY_AD_BLOCKER, "true")
        putSettingRaw(db, KEY_UNLOCK_COPY, "true")
        putSettingRaw(db, KEY_AUTO_DETECT_EMAIL, "true")
    }

    suspend fun loadAll() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = readableDatabase
            _profiles.value = readProfilesInternal(db)
            _bookmarks.value = readBookmarksInternal(db)
            _userscripts.value = readUserscriptsInternal(db)
            _settings.value = readSettingsInternal(db)
        }
    }

    private fun readProfilesInternal(db: SQLiteDatabase): List<BrowserProfile> {
        val list = mutableListOf<BrowserProfile>()
        db.rawQuery(
            "SELECT * FROM $TABLE_PROFILES ORDER BY is_pinned DESC, index_number ASC, id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    BrowserProfile(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        indexNumber = c.getInt(c.getColumnIndexOrThrow("index_number")),
                        label = c.getString(c.getColumnIndexOrThrow("label")),
                        detectedEmail = c.getString(c.getColumnIndexOrThrow("detected_email")),
                        note = c.getString(c.getColumnIndexOrThrow("note")),
                        groupName = c.getString(c.getColumnIndexOrThrow("group_name")),
                        avatarColorHex = c.getString(c.getColumnIndexOrThrow("avatar_color")),
                        isPinned = c.getInt(c.getColumnIndexOrThrow("is_pinned")) == 1,
                        desktopMode = c.getInt(c.getColumnIndexOrThrow("desktop_mode")) == 1,
                        lastUrl = c.getString(c.getColumnIndexOrThrow("last_url")),
                        lastTitle = c.getString(c.getColumnIndexOrThrow("last_title")),
                        scrollY = c.getInt(c.getColumnIndexOrThrow("scroll_y")),
                        lastUsedAt = c.getLong(c.getColumnIndexOrThrow("last_used_at")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return list
    }

    private fun readBookmarksInternal(db: SQLiteDatabase): List<BookmarkItem> {
        val list = mutableListOf<BookmarkItem>()
        db.rawQuery("SELECT * FROM $TABLE_BOOKMARKS ORDER BY created_at DESC", null).use { c ->
            while (c.moveToNext()) {
                val pIdx = c.getColumnIndexOrThrow("profile_id")
                list.add(
                    BookmarkItem(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        title = c.getString(c.getColumnIndexOrThrow("title")),
                        url = c.getString(c.getColumnIndexOrThrow("url")),
                        profileId = if (c.isNull(pIdx)) null else c.getLong(pIdx),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return list
    }

    private fun readUserscriptsInternal(db: SQLiteDatabase): List<UserscriptItem> {
        val list = mutableListOf<UserscriptItem>()
        db.rawQuery("SELECT * FROM $TABLE_USERSCRIPTS ORDER BY created_at DESC", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    UserscriptItem(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        matchPattern = c.getString(c.getColumnIndexOrThrow("match_pattern")),
                        description = c.getString(c.getColumnIndexOrThrow("description")),
                        code = c.getString(c.getColumnIndexOrThrow("code")),
                        enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) == 1,
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return list
    }

    private fun readSettingsInternal(db: SQLiteDatabase): ExtensionSettings {
        val map = mutableMapOf<String, String>()
        db.rawQuery("SELECT key, value FROM $TABLE_SETTINGS", null).use { c ->
            while (c.moveToNext()) {
                map[c.getString(0)] = c.getString(1)
            }
        }
        return ExtensionSettings(
            adBlockerEnabled = map[KEY_AD_BLOCKER]?.toBooleanStrictOrNull() ?: true,
            darkReaderEnabled = map[KEY_DARK_READER]?.toBooleanStrictOrNull() ?: false,
            unlockCopyEnabled = map[KEY_UNLOCK_COPY]?.toBooleanStrictOrNull() ?: true,
            autoRefreshSeconds = map[KEY_AUTO_REFRESH]?.toIntOrNull() ?: 0,
            appLockEnabled = map[KEY_APP_LOCK]?.toBooleanStrictOrNull() ?: false,
            defaultDesktopMode = map[KEY_DEFAULT_DESKTOP]?.toBooleanStrictOrNull() ?: false,
            autoDetectEmail = map[KEY_AUTO_DETECT_EMAIL]?.toBooleanStrictOrNull() ?: true,
            lastActiveProfileId = map[KEY_LAST_ACTIVE_PROFILE]?.toLongOrNull() ?: 0L
        )
    }

    private fun putSettingRaw(db: SQLiteDatabase, key: String, value: String) {
        val cv = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        db.insertWithOnConflict(TABLE_SETTINGS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    suspend fun createProfile(
        label: String? = null,
        groupName: String = "Personal",
        note: String = "",
        avatarColorHex: String? = null
    ): BrowserProfile = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = writableDatabase
            val nextNum = getNextIndexNumber(db)
            val now = System.currentTimeMillis()
            val resolvedLabel = label?.takeIf { it.isNotBlank() }
                ?: "Gmail ${nextNum.toString().padStart(3, '0')}"
            val color = avatarColorHex ?: AVATAR_COLORS[(nextNum - 1) % AVATAR_COLORS.size]
            val desktopDefault = _settings.value.defaultDesktopMode
            val cv = ContentValues().apply {
                put("index_number", nextNum)
                put("label", resolvedLabel)
                put("detected_email", "")
                put("note", note)
                put("group_name", groupName)
                put("avatar_color", color)
                put("is_pinned", 0)
                put("desktop_mode", if (desktopDefault) 1 else 0)
                put("last_url", DEFAULT_LOGIN_URL)
                put("last_title", "Google Sign-In")
                put("scroll_y", 0)
                put("last_used_at", now)
                put("created_at", now)
            }
            val id = db.insert(TABLE_PROFILES, null, cv)
            val all = readProfilesInternal(db)
            _profiles.value = all
            all.first { it.id == id }
        }
    }

    suspend fun bulkCreateProfiles(
        count: Int,
        groupName: String = "Personal",
        prefix: String = "Gmail"
    ): List<BrowserProfile> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val safeCount = count.coerceIn(1, 200)
            val db = writableDatabase
            val createdIds = mutableListOf<Long>()
            val startNum = getNextIndexNumber(db)
            val now = System.currentTimeMillis()
            val desktopDefault = _settings.value.defaultDesktopMode

            db.beginTransaction()
            try {
                for (i in 0 until safeCount) {
                    val num = startNum + i
                    val padded = num.toString().padStart(3, '0')
                    val cv = ContentValues().apply {
                        put("index_number", num)
                        put("label", "$prefix $padded")
                        put("detected_email", "")
                        put("note", "")
                        put("group_name", groupName)
                        put("avatar_color", AVATAR_COLORS[(num - 1) % AVATAR_COLORS.size])
                        put("is_pinned", 0)
                        put("desktop_mode", if (desktopDefault) 1 else 0)
                        put("last_url", DEFAULT_LOGIN_URL)
                        put("last_title", "Google Sign-In")
                        put("scroll_y", 0)
                        put("last_used_at", now + i)
                        put("created_at", now)
                    }
                    createdIds.add(db.insert(TABLE_PROFILES, null, cv))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }

            val all = readProfilesInternal(db)
            _profiles.value = all
            all.filter { it.id in createdIds }
        }
    }

    private fun getNextIndexNumber(db: SQLiteDatabase): Int {
        db.rawQuery("SELECT MAX(index_number) FROM $TABLE_PROFILES", null).use { c ->
            return if (c.moveToFirst() && !c.isNull(0)) c.getInt(0) + 1 else 1
        }
    }

    suspend fun updateProfile(profile: BrowserProfile) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = writableDatabase
            val cv = ContentValues().apply {
                put("label", profile.label.trim().ifBlank { "Gmail ${profile.formattedIndex}" })
                put("detected_email", profile.detectedEmail.trim())
                put("note", profile.note.trim())
                put("group_name", profile.groupName)
                put("avatar_color", profile.avatarColorHex)
                put("is_pinned", if (profile.isPinned) 1 else 0)
                put("desktop_mode", if (profile.desktopMode) 1 else 0)
                put("last_url", profile.lastUrl)
                put("last_title", profile.lastTitle)
                put("scroll_y", profile.scrollY)
                put("last_used_at", profile.lastUsedAt)
            }
            db.update(TABLE_PROFILES, cv, "id = ?", arrayOf(profile.id.toString()))
            _profiles.value = readProfilesInternal(db)
        }
    }

    suspend fun updateProfileNavigation(
        profileId: Long,
        url: String,
        title: String,
        scrollY: Int
    ) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = writableDatabase
            val cv = ContentValues().apply {
                put("last_url", url)
                put("last_title", title)
                put("scroll_y", scrollY)
                put("last_used_at", System.currentTimeMillis())
            }
            db.update(TABLE_PROFILES, cv, "id = ?", arrayOf(profileId.toString()))
            _profiles.value = readProfilesInternal(db)
        }
    }

    suspend fun updateDetectedEmailIfBlank(profileId: Long, email: String) =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val db = writableDatabase
                db.rawQuery(
                    "SELECT detected_email FROM $TABLE_PROFILES WHERE id = ?",
                    arrayOf(profileId.toString())
                ).use { c ->
                    if (c.moveToFirst()) {
                        val existing = c.getString(0)
                        if (existing.isNullOrBlank()) {
                            val cv = ContentValues().apply { put("detected_email", email.trim()) }
                            db.update(TABLE_PROFILES, cv, "id = ?", arrayOf(profileId.toString()))
                            _profiles.value = readProfilesInternal(db)
                        }
                    }
                }
            }
        }

    suspend fun deleteProfile(profileId: Long) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = writableDatabase
            db.delete(TABLE_COOKIE_VAULT, "profile_id = ?", arrayOf(profileId.toString()))
            db.delete(TABLE_PROFILES, "id = ?", arrayOf(profileId.toString()))
            val remaining = readProfilesInternal(db)
            if (remaining.isEmpty()) {
                seedInitialData(db)
                _profiles.value = readProfilesInternal(db)
            } else {
                _profiles.value = remaining
            }
        }
    }

    suspend fun saveCookieBackup(profileId: Long, domain: String, cookieHeader: String) =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val db = writableDatabase
                val cv = ContentValues().apply {
                    put("profile_id", profileId)
                    put("domain", domain)
                    put("cookie_header", cookieHeader)
                    put("updated_at", System.currentTimeMillis())
                }
                db.insertWithOnConflict(
                    TABLE_COOKIE_VAULT,
                    null,
                    cv,
                    SQLiteDatabase.CONFLICT_REPLACE
                )
            }
        }

    suspend fun getCookieBackups(profileId: Long): List<CookieBackupRecord> =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val list = mutableListOf<CookieBackupRecord>()
                readableDatabase.rawQuery(
                    "SELECT * FROM $TABLE_COOKIE_VAULT WHERE profile_id = ?",
                    arrayOf(profileId.toString())
                ).use { c ->
                    while (c.moveToNext()) {
                        list.add(
                            CookieBackupRecord(
                                id = c.getLong(c.getColumnIndexOrThrow("id")),
                                profileId = c.getLong(c.getColumnIndexOrThrow("profile_id")),
                                domain = c.getString(c.getColumnIndexOrThrow("domain")),
                                cookieHeader = c.getString(c.getColumnIndexOrThrow("cookie_header")),
                                updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                            )
                        )
                    }
                }
                list
            }
        }

    suspend fun addBookmark(title: String, url: String, profileId: Long?) =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val db = writableDatabase
                val cv = ContentValues().apply {
                    put("title", title.ifBlank { url })
                    put("url", url)
                    if (profileId != null) put("profile_id", profileId) else putNull("profile_id")
                    put("created_at", System.currentTimeMillis())
                }
                db.insert(TABLE_BOOKMARKS, null, cv)
                _bookmarks.value = readBookmarksInternal(db)
            }
        }

    suspend fun deleteBookmark(id: Long) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = writableDatabase
            db.delete(TABLE_BOOKMARKS, "id = ?", arrayOf(id.toString()))
            _bookmarks.value = readBookmarksInternal(db)
        }
    }

    suspend fun saveUserscript(script: UserscriptItem) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = writableDatabase
            val cv = ContentValues().apply {
                put("name", script.name.ifBlank { "Custom Script" })
                put("match_pattern", script.matchPattern.ifBlank { "*://*/*" })
                put("description", script.description)
                put("code", script.code)
                put("enabled", if (script.enabled) 1 else 0)
                put("created_at", script.createdAt)
            }
            if (script.id <= 0L) {
                db.insert(TABLE_USERSCRIPTS, null, cv)
            } else {
                db.update(TABLE_USERSCRIPTS, cv, "id = ?", arrayOf(script.id.toString()))
            }
            _userscripts.value = readUserscriptsInternal(db)
        }
    }

    suspend fun toggleUserscript(id: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = writableDatabase
            val cv = ContentValues().apply { put("enabled", if (enabled) 1 else 0) }
            db.update(TABLE_USERSCRIPTS, cv, "id = ?", arrayOf(id.toString()))
            _userscripts.value = readUserscriptsInternal(db)
        }
    }

    suspend fun deleteUserscript(id: Long) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = writableDatabase
            db.delete(TABLE_USERSCRIPTS, "id = ?", arrayOf(id.toString()))
            _userscripts.value = readUserscriptsInternal(db)
        }
    }

    suspend fun updateSettings(transform: (ExtensionSettings) -> ExtensionSettings) =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val next = transform(_settings.value)
                val db = writableDatabase
                db.beginTransaction()
                try {
                    putSettingRaw(db, KEY_AD_BLOCKER, next.adBlockerEnabled.toString())
                    putSettingRaw(db, KEY_DARK_READER, next.darkReaderEnabled.toString())
                    putSettingRaw(db, KEY_UNLOCK_COPY, next.unlockCopyEnabled.toString())
                    putSettingRaw(db, KEY_AUTO_REFRESH, next.autoRefreshSeconds.toString())
                    putSettingRaw(db, KEY_APP_LOCK, next.appLockEnabled.toString())
                    putSettingRaw(db, KEY_DEFAULT_DESKTOP, next.defaultDesktopMode.toString())
                    putSettingRaw(db, KEY_AUTO_DETECT_EMAIL, next.autoDetectEmail.toString())
                    putSettingRaw(db, KEY_LAST_ACTIVE_PROFILE, next.lastActiveProfileId.toString())
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                _settings.value = next
            }
        }

    suspend fun restoreFromBackup(payload: BackupPayload) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                // Upsert profiles without destroying existing cookies by preserving IDs if matching
                // or appending new slots safely.
                payload.profiles.forEach { p ->
                    val cv = ContentValues().apply {
                        put("index_number", p.indexNumber)
                        put("label", p.label)
                        put("detected_email", p.detectedEmail)
                        put("note", p.note)
                        put("group_name", p.groupName)
                        put("avatar_color", p.avatarColorHex)
                        put("is_pinned", if (p.isPinned) 1 else 0)
                        put("desktop_mode", if (p.desktopMode) 1 else 0)
                        put("last_url", p.lastUrl)
                        put("last_title", p.lastTitle)
                        put("scroll_y", p.scrollY)
                        put("last_used_at", p.lastUsedAt)
                        put("created_at", p.createdAt)
                    }
                    val updated = db.update(TABLE_PROFILES, cv, "index_number = ?", arrayOf(p.indexNumber.toString()))
                    if (updated == 0) {
                        db.insert(TABLE_PROFILES, null, cv)
                    }
                }
                if (payload.bookmarks.isNotEmpty()) {
                    db.delete(TABLE_BOOKMARKS, null, null)
                    payload.bookmarks.forEach { b ->
                        val cv = ContentValues().apply {
                            put("title", b.title)
                            put("url", b.url)
                            if (b.profileId != null) put("profile_id", b.profileId) else putNull("profile_id")
                            put("created_at", b.createdAt)
                        }
                        db.insert(TABLE_BOOKMARKS, null, cv)
                    }
                }
                if (payload.userscripts.isNotEmpty()) {
                    payload.userscripts.forEach { s ->
                        val cv = ContentValues().apply {
                            put("name", s.name)
                            put("match_pattern", s.matchPattern)
                            put("description", s.description)
                            put("code", s.code)
                            put("enabled", if (s.enabled) 1 else 0)
                            put("created_at", s.createdAt)
                        }
                        val updated = db.update(TABLE_USERSCRIPTS, cv, "name = ?", arrayOf(s.name))
                        if (updated == 0) {
                            db.insert(TABLE_USERSCRIPTS, null, cv)
                        }
                    }
                }
                payload.settings?.let { s ->
                    putSettingRaw(db, KEY_AD_BLOCKER, s.adBlockerEnabled.toString())
                    putSettingRaw(db, KEY_DARK_READER, s.darkReaderEnabled.toString())
                    putSettingRaw(db, KEY_UNLOCK_COPY, s.unlockCopyEnabled.toString())
                    putSettingRaw(db, KEY_AUTO_REFRESH, s.autoRefreshSeconds.toString())
                    putSettingRaw(db, KEY_APP_LOCK, s.appLockEnabled.toString())
                    putSettingRaw(db, KEY_DEFAULT_DESKTOP, s.defaultDesktopMode.toString())
                    putSettingRaw(db, KEY_AUTO_DETECT_EMAIL, s.autoDetectEmail.toString())
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            _profiles.value = readProfilesInternal(db)
            _bookmarks.value = readBookmarksInternal(db)
            _userscripts.value = readUserscriptsInternal(db)
            _settings.value = readSettingsInternal(db)
        }
    }

    companion object {
        private const val DB_NAME = "multi_profile_browser.db"
        private const val DB_VERSION = 1

        private const val TABLE_PROFILES = "profiles"
        private const val TABLE_BOOKMARKS = "bookmarks"
        private const val TABLE_COOKIE_VAULT = "cookie_vault"
        private const val TABLE_USERSCRIPTS = "userscripts"
        private const val TABLE_SETTINGS = "settings"

        private const val KEY_AD_BLOCKER = "ext_ad_blocker"
        private const val KEY_DARK_READER = "ext_dark_reader"
        private const val KEY_UNLOCK_COPY = "ext_unlock_copy"
        private const val KEY_AUTO_REFRESH = "ext_auto_refresh"
        private const val KEY_APP_LOCK = "sec_app_lock"
        private const val KEY_DEFAULT_DESKTOP = "pref_default_desktop"
        private const val KEY_AUTO_DETECT_EMAIL = "pref_auto_detect_email"
        private const val KEY_LAST_ACTIVE_PROFILE = "last_active_profile_id"
    }
}
