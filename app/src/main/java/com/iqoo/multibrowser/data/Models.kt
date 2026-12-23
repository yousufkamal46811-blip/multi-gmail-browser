package com.iqoo.multibrowser.data

enum class ProfileGroup(val displayName: String, val filterValue: String?) {
    ALL("সব (All)", null),
    PINNED("Pinned ⭐", "__PINNED__"),
    PERSONAL("Personal", "Personal"),
    BUYER("Buyer", "Buyer"),
    WORK("Work", "Work"),
    CUSTOM("Custom", "Custom")
}

val EDITABLE_GROUPS = listOf("Personal", "Buyer", "Work", "Custom")

val AVATAR_COLORS = listOf(
    "#1E6BFF", // Electric Cobalt
    "#0EA5E9", // Sky Cyan
    "#10B981", // Emerald
    "#8B5CF6", // Violet
    "#F59E0B", // Amber
    "#EF4444", // Coral Red
    "#EC4899", // Rose
    "#14B8A6", // Teal
    "#6366F1", // Indigo
    "#F97316", // Orange
    "#84CC16", // Lime
    "#06B6D4"  // Turquoise
)

data class BrowserProfile(
    val id: Long,
    val indexNumber: Int,
    val label: String,
    val detectedEmail: String = "",
    val note: String = "",
    val groupName: String = "Personal",
    val avatarColorHex: String = AVATAR_COLORS.first(),
    val isPinned: Boolean = false,
    val desktopMode: Boolean = false,
    val lastUrl: String = DEFAULT_GMAIL_URL,
    val lastTitle: String = "Gmail",
    val scrollY: Int = 0,
    val lastUsedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
) {
    val profileKey: String
        get() = "acct_$id"

    val formattedIndex: String
        get() = indexNumber.toString().padStart(3, '0')

    val displaySubtitle: String
        get() = when {
            detectedEmail.isNotBlank() -> detectedEmail
            note.isNotBlank() -> note
            else -> groupName
        }

    val initials: String
        get() = "#$formattedIndex"
}

data class BookmarkItem(
    val id: Long,
    val title: String,
    val url: String,
    val profileId: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

data class UserscriptItem(
    val id: Long,
    val name: String,
    val matchPattern: String,
    val description: String = "",
    val code: String,
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

data class CookieBackupRecord(
    val id: Long,
    val profileId: Long,
    val domain: String,
    val cookieHeader: String,
    val updatedAt: Long
)

data class CookieEntry(
    val name: String,
    val value: String,
    val domain: String
)

data class ExtensionSettings(
    val adBlockerEnabled: Boolean = true,
    val darkReaderEnabled: Boolean = false,
    val unlockCopyEnabled: Boolean = true,
    val autoRefreshSeconds: Int = 0,
    val appLockEnabled: Boolean = false,
    val defaultDesktopMode: Boolean = false,
    val autoDetectEmail: Boolean = true,
    val lastActiveProfileId: Long = 0L
)

data class QuickLaunchItem(
    val label: String,
    val url: String
)

const val DEFAULT_GMAIL_URL = "https://mail.google.com/mail/u/0/"
const val DEFAULT_LOGIN_URL = "https://accounts.google.com/ServiceLogin"
const val DEFAULT_GOOGLE_ONE_URL = "https://one.google.com/home"
const val DEFAULT_FAMILY_URL = "https://myaccount.google.com/family/details"
const val DEFAULT_SUBS_URL = "https://myaccount.google.com/payments-and-subscriptions"
const val DEFAULT_MYACCOUNT_URL = "https://myaccount.google.com/"
const val DEFAULT_DRIVE_URL = "https://drive.google.com/"
const val DEFAULT_YOUTUBE_URL = "https://m.youtube.com/"

val DEFAULT_QUICK_LAUNCHES = listOf(
    QuickLaunchItem("Login", DEFAULT_LOGIN_URL),
    QuickLaunchItem("Gmail", DEFAULT_GMAIL_URL),
    QuickLaunchItem("Google One", DEFAULT_GOOGLE_ONE_URL),
    QuickLaunchItem("Family", DEFAULT_FAMILY_URL),
    QuickLaunchItem("Subs", DEFAULT_SUBS_URL)
)

val GOOGLE_COOKIE_DOMAINS = listOf(
    "https://google.com",
    "https://.google.com",
    "https://accounts.google.com",
    "https://mail.google.com",
    "https://youtube.com",
    "https://myaccount.google.com"
)
