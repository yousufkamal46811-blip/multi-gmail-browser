package com.iqoo.multibrowser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iqoo.multibrowser.data.BrowserProfile
import com.iqoo.multibrowser.data.CookieEntry
import com.iqoo.multibrowser.data.ExtensionSettings
import com.iqoo.multibrowser.data.UserscriptItem
import com.iqoo.multibrowser.ui.theme.JetBrainsMono

@Composable
fun ExtensionsSheet(
    activeProfile: BrowserProfile?,
    currentUrl: String,
    settings: ExtensionSettings,
    cookies: List<CookieEntry>,
    userscripts: List<UserscriptItem>,
    onDismiss: () -> Unit,
    onUpdateSettings: ((ExtensionSettings) -> ExtensionSettings) -> Unit,
    onRefreshCookies: () -> Unit,
    onExportCookiesJson: () -> String,
    onImportCookiesJson: (String) -> Unit,
    onSaveUserscript: (id: Long, rawCode: String, manualName: String?, manualMatch: String?, enabled: Boolean) -> Unit,
    onToggleUserscript: (UserscriptItem, Boolean) -> Unit,
    onDeleteUserscript: (UserscriptItem) -> Unit,
    onNotify: (String) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Extensions", "Cookies", "Userscripts")

    LaunchedEffect(selectedTab, currentUrl, activeProfile?.id) {
        if (selectedTab == 1) onRefreshCookies()
    }

    ScrollSafeBottomPanel(
        heightFraction = 0.90f,
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Extension,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Extensions & Userscripts", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = activeProfile?.let { "${it.initials} ${it.label}" } ?: "Active Profile",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close")
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            TabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { idx, title ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(title, style = MaterialTheme.typography.labelLarge) },
                        modifier = Modifier.testTag("ext_tab_${title.lowercase()}")
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        when (selectedTab) {
            0 -> BuiltInExtensionsTab(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                settings = settings,
                onUpdateSettings = onUpdateSettings
            )
            1 -> CookieVaultTab(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                activeProfile = activeProfile,
                currentUrl = currentUrl,
                cookies = cookies,
                onRefresh = onRefreshCookies,
                onExportJson = onExportCookiesJson,
                onImportJson = onImportCookiesJson,
                onNotify = onNotify
            )
            2 -> UserscriptsTab(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                userscripts = userscripts,
                onSave = onSaveUserscript,
                onToggle = onToggleUserscript,
                onDelete = onDeleteUserscript
            )
        }
    }
}

@Composable
private fun BuiltInExtensionsTab(
    modifier: Modifier = Modifier,
    settings: ExtensionSettings,
    onUpdateSettings: ((ExtensionSettings) -> ExtensionSettings) -> Unit
) {
    val intervals = listOf(0 to "Off", 15 to "15s", 30 to "30s", 60 to "60s", 120 to "2m", 300 to "5m")

    LazyColumn(
        modifier = modifier,
        userScrollEnabled = true,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp)
    ) {
        item {
            ExtensionToggleCard(
                icon = Icons.Rounded.Block,
                title = "Ad & Popup Blocker",
                subtitle = "Blocks common ad/tracker domains in shouldInterceptRequest while keeping Google Auth intact.",
                checked = settings.adBlockerEnabled,
                onCheckedChange = { enabled -> onUpdateSettings { it.copy(adBlockerEnabled = enabled) } },
                testTag = "toggle_ad_blocker"
            )
        }
        item {
            ExtensionToggleCard(
                icon = Icons.Rounded.DarkMode,
                title = "Smart Dark Reader",
                subtitle = "Injects crisp inverted dark CSS while preserving photos, avatars, and videos.",
                checked = settings.darkReaderEnabled,
                onCheckedChange = { enabled -> onUpdateSettings { it.copy(darkReaderEnabled = enabled) } },
                testTag = "toggle_dark_reader"
            )
        }
        item {
            ExtensionToggleCard(
                icon = Icons.Rounded.SelectAll,
                title = "Unlock Copy & Selection",
                subtitle = "Re-enables text selection, copy, paste, and long-press menus on restricted pages.",
                checked = settings.unlockCopyEnabled,
                onCheckedChange = { enabled -> onUpdateSettings { it.copy(unlockCopyEnabled = enabled) } },
                testTag = "toggle_unlock_copy"
            )
        }
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("Auto Refresh Timer", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Automatically reload the active tab at a fixed interval.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(intervals) { (sec, label) ->
                            FilterChip(
                                selected = settings.autoRefreshSeconds == sec,
                                onClick = { onUpdateSettings { it.copy(autoRefreshSeconds = sec) } },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtensionToggleCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}

@Composable
private fun CookieVaultTab(
    modifier: Modifier = Modifier,
    activeProfile: BrowserProfile?,
    currentUrl: String,
    cookies: List<CookieEntry>,
    onRefresh: () -> Unit,
    onExportJson: () -> String,
    onImportJson: (String) -> Unit,
    onNotify: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }

    Column(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val json = onExportJson()
                        clipboard.setText(AnnotatedString(json))
                        onNotify("Copied ${cookies.size} cookies as JSON")
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("export_cookies_button"),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Copy JSON", style = MaterialTheme.typography.labelLarge)
                }
                FilledTonalButton(
                    onClick = { showImportDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("import_cookies_button"),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Import JSON", style = MaterialTheme.typography.labelLarge)
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh cookies")
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${cookies.size} cookies for ${activeProfile?.label ?: "profile"} • $currentUrl",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
        }

        if (cookies.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Rounded.Cookie, contentDescription = null, modifier = Modifier.size(36.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("No cookies stored for this domain yet.")
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                userScrollEnabled = true,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp)
            ) {
                items(cookies, key = { "${it.domain}_${it.name}" }) { cookie ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cookie.name,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = cookie.value,
                                    fontFamily = JetBrainsMono,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString("${cookie.name}=${cookie.value}"))
                                    onNotify("Copied ${cookie.name}")
                                }
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy cookie", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Cookies JSON") },
            text = {
                OutlinedTextField(
                    value = importText,
                    onValueChange = { importText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    placeholder = {
                        Text("[{\"name\":\"SID\",\"value\":\"...\",\"domain\":\"google.com\"}]")
                    },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onImportJson(importText)
                        importText = ""
                        showImportDialog = false
                    }
                ) {
                    Text("Import into Profile")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun UserscriptsTab(
    modifier: Modifier = Modifier,
    userscripts: List<UserscriptItem>,
    onSave: (id: Long, rawCode: String, manualName: String?, manualMatch: String?, enabled: Boolean) -> Unit,
    onToggle: (UserscriptItem, Boolean) -> Unit,
    onDelete: (UserscriptItem) -> Unit
) {
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<UserscriptItem?>(null) }

    Column(modifier = modifier) {
        Button(
            onClick = {
                editing = null
                showEditor = true
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("add_userscript_button"),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Add / Paste Userscript (.user.js)")
        }

        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            userScrollEnabled = true,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp)
        ) {
            items(userscripts, key = { it.id }) { script ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Code,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(script.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "@match ${script.matchPattern}",
                                    fontFamily = JetBrainsMono,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = script.enabled,
                                onCheckedChange = { onToggle(script, it) }
                            )
                        }
                        if (script.description.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = script.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 6.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    editing = script
                                    showEditor = true
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text("Edit Code")
                            }
                            TextButton(
                                onClick = { onDelete(script) }
                            ) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        val current = editing
        var name by remember(current) { mutableStateOf(current?.name ?: "") }
        var match by remember(current) { mutableStateOf(current?.matchPattern ?: "*://*/*") }
        var code by remember(current) {
            mutableStateOf(
                current?.code ?: """
                // ==UserScript==
                // @name         My Custom Script
                // @match        https://mail.google.com/*
                // @description  Custom tweak for active profile
                // ==/UserScript==
                console.log('Userscript active on', location.href);
                """.trimIndent()
            )
        }

        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text(if (current == null) "New Userscript (.user.js)" else "Edit Userscript") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Script Name (auto-parsed if blank)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = match,
                        onValueChange = { match = it },
                        label = { Text("@match URL pattern") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        label = { Text("JavaScript Code") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSave(current?.id ?: 0L, code, name.ifBlank { null }, match.ifBlank { null }, current?.enabled ?: true)
                        showEditor = false
                    }
                ) {
                    Text("Save Script")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditor = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
