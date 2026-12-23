package com.iqoo.multibrowser.ui

import android.content.Intent
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iqoo.multibrowser.data.BrowserProfile
import com.iqoo.multibrowser.data.DEFAULT_QUICK_LAUNCHES
import com.iqoo.multibrowser.ui.theme.AmberPin
import com.iqoo.multibrowser.ui.theme.EmeraldAccent
import com.iqoo.multibrowser.ui.theme.JetBrainsMono
import com.iqoo.multibrowser.ui.theme.parseHexColor

@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    canUseBiometric: Boolean,
    onRequestUnlock: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val userscripts by viewModel.userscripts.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showAccountSwitcher by remember { mutableStateOf(false) }
    var showExtensionsSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    val activeProfile = profiles.firstOrNull { it.id == uiState.activeProfileId } ?: profiles.firstOrNull()
    val activeExtCount = remember(settings, userscripts) {
        (if (settings.adBlockerEnabled) 1 else 0) +
            (if (settings.darkReaderEnabled) 1 else 0) +
            (if (settings.unlockCopyEnabled) 1 else 0) +
            userscripts.count { it.enabled }
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    if (uiState.isLocked) {
        AppLockScreen(onUnlock = onRequestUnlock)
        return
    }

    val context = LocalContext.current

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            BrowserTopChrome(
                activeProfile = activeProfile,
                currentUrl = uiState.currentUrl,
                isLoading = uiState.isLoading,
                progress = uiState.progress,
                isMultiProfileNative = uiState.isMultiProfileNative,
                activeExtensionCount = activeExtCount,
                autoRefreshRemainingSec = uiState.autoRefreshRemainingSec,
                overflowExpanded = showOverflowMenu,
                onOverflowExpandedChange = { showOverflowMenu = it },
                onOpenSwitcher = { showAccountSwitcher = true },
                onNavigate = { viewModel.navigate(it) },
                onOpenExtensions = { showExtensionsSheet = true },
                onToggleDesktopMode = { viewModel.toggleDesktopModeForActive() },
                onBookmarkPage = { viewModel.addCurrentPageBookmark() },
                onShareUrl = {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, uiState.currentUrl)
                        putExtra(Intent.EXTRA_SUBJECT, uiState.currentTitle)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "Share URL"))
                },
                onOpenSettings = { showSettingsSheet = true }
            )
        },
        bottomBar = {
            BrowserBottomBar(
                canGoBack = uiState.canGoBack,
                canGoForward = uiState.canGoForward,
                profileCount = profiles.size,
                activeProfileColorHex = activeProfile?.avatarColorHex ?: "#1E6BFF",
                onBack = { viewModel.goBack() },
                onForward = { viewModel.goForward() },
                onHome = { viewModel.goHome() },
                onOpenSwitcher = { showAccountSwitcher = true },
                onReload = { viewModel.reload() }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (!uiState.isReady || activeProfile == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Preparing isolated browser profiles…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // Keying by profile.id + webViewGeneration cleanly swaps or recovers isolated WebView containers.
                key(activeProfile.id, uiState.webViewGeneration) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            FrameLayout(ctx).apply {
                                val wv = viewModel.getActiveWebView()
                                if (wv != null) {
                                    (wv.parent as? ViewGroup)?.removeView(wv)
                                    addView(
                                        wv,
                                        FrameLayout.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                    )
                                }
                            }
                        },
                        update = { container ->
                            val wv = viewModel.getActiveWebView() ?: return@AndroidView
                            if (wv.parent !== container) {
                                (wv.parent as? ViewGroup)?.removeView(wv)
                                container.removeAllViews()
                                container.addView(
                                    wv,
                                    FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                )
                            }
                        }
                    )
                }
            }
        }
    }

    // OAuth / 2FA Popup Window Overlay (strictly bound to the exact same profile container)
    uiState.activePopupWebView?.let { popupWebView ->
        Dialog(
            onDismissRequest = { viewModel.closePopupWindow() },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 26.dp),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = EmeraldAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Secure Auth Popup",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Same isolated session: ${uiState.activePopupProfileLabel}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { viewModel.closePopupWindow() },
                            modifier = Modifier.testTag("close_popup_button")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close popup window")
                        }
                    }
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        factory = { ctx ->
                            FrameLayout(ctx).apply {
                                (popupWebView.parent as? ViewGroup)?.removeView(popupWebView)
                                addView(
                                    popupWebView,
                                    FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                )
                            }
                        }
                    )
                }
            }
        }
    }

    if (showAccountSwitcher) {
        AccountSwitcherSheet(
            profiles = profiles,
            activeProfileId = uiState.activeProfileId,
            alivePoolIds = uiState.alivePoolIds,
            isMultiProfileNative = uiState.isMultiProfileNative,
            onDismiss = { showAccountSwitcher = false },
            onSelectProfile = { viewModel.switchToProfile(it) },
            onCreateProfile = { label, group, note, color ->
                viewModel.createProfile(label, group, note, color)
            },
            onBulkCreate = { count, group, prefix ->
                viewModel.bulkCreateProfiles(count, group, prefix)
            },
            onUpdateProfile = { viewModel.updateProfile(it) },
            onTogglePin = { viewModel.togglePin(it) },
            onDeleteProfile = { viewModel.deleteProfile(it) }
        )
    }

    if (showExtensionsSheet) {
        ExtensionsSheet(
            activeProfile = activeProfile,
            currentUrl = uiState.currentUrl,
            settings = settings,
            cookies = uiState.currentCookies,
            userscripts = userscripts,
            onDismiss = { showExtensionsSheet = false },
            onUpdateSettings = { viewModel.updateExtensionSettings(it) },
            onRefreshCookies = { viewModel.refreshActiveCookies() },
            onExportCookiesJson = { viewModel.exportActiveCookiesJson() },
            onImportCookiesJson = { viewModel.importActiveCookiesJson(it) },
            onSaveUserscript = { id, code, name, match, enabled ->
                viewModel.saveUserscriptFromRaw(id, code, name, match, enabled)
            },
            onToggleUserscript = { script, enabled ->
                viewModel.toggleUserscript(script, enabled)
            },
            onDeleteUserscript = { viewModel.deleteUserscript(it) },
            onNotify = { viewModel.emitMessage(it) }
        )
    }

    if (showSettingsSheet) {
        SettingsSheet(
            settings = settings,
            bookmarks = bookmarks,
            isMultiProfileNative = uiState.isMultiProfileNative,
            isDocStartSupported = uiState.isDocStartSupported,
            alivePoolCount = uiState.alivePoolIds.size,
            cleanUserAgent = uiState.cleanUserAgent,
            canUseBiometric = canUseBiometric,
            onDismiss = { showSettingsSheet = false },
            onUpdateSettings = { viewModel.updateExtensionSettings(it) },
            onExportBackup = onExportBackup,
            onImportBackup = onImportBackup,
            onOpenBookmark = { bm -> viewModel.navigate(bm.url) },
            onDeleteBookmark = { id -> viewModel.deleteBookmark(id) }
        )
    }
}

@Composable
private fun BrowserTopChrome(
    activeProfile: BrowserProfile?,
    currentUrl: String,
    isLoading: Boolean,
    progress: Int,
    isMultiProfileNative: Boolean,
    activeExtensionCount: Int,
    autoRefreshRemainingSec: Int,
    overflowExpanded: Boolean,
    onOverflowExpandedChange: (Boolean) -> Unit,
    onOpenSwitcher: () -> Unit,
    onNavigate: (String) -> Unit,
    onOpenExtensions: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onBookmarkPage: () -> Unit,
    onShareUrl: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    var urlInput by remember { mutableStateOf(currentUrl) }
    var isFocused by remember { mutableStateOf(false) }

    LaunchedEffect(currentUrl, isFocused) {
        if (!isFocused) {
            urlInput = currentUrl
        }
    }

    val isHttps = currentUrl.startsWith("https://", ignoreCase = true)
    val avatarColor = parseHexColor(activeProfile?.avatarColorHex ?: "#1E6BFF")

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
        ) {
            // Row 1: Profile Pill + Smart Omnibox + Extension + Overflow
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Colored Profile Avatar Pill
                Surface(
                    onClick = onOpenSwitcher,
                    shape = RoundedCornerShape(14.dp),
                    color = avatarColor.copy(alpha = 0.14f),
                    modifier = Modifier
                        .height(48.dp)
                        .border(1.dp, avatarColor.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                        .testTag("top_profile_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(avatarColor),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = activeProfile?.formattedIndex ?: "001",
                                color = Color.White,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.padding(end = 2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (isMultiProfileNative) EmeraldAccent else AmberPin)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = (activeProfile?.detectedEmail?.substringBefore('@')
                                        ?.takeIf { it.isNotBlank() }
                                        ?: activeProfile?.label
                                        ?: "Gmail 001").take(11),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Smart URL / Search Omnibox
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isHttps) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = if (isHttps) "Secure HTTPS" else "Insecure connection",
                            tint = if (isHttps) EmeraldAccent else AmberPin,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (urlInput.isEmpty()) {
                                Text(
                                    text = "Search or enter URL…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            BasicTextField(
                                value = urlInput,
                                onValueChange = { urlInput = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontFamily = if (isFocused) JetBrainsMono else MaterialTheme.typography.bodyMedium.fontFamily
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Go
                                ),
                                keyboardActions = KeyboardActions(
                                    onGo = {
                                        onNavigate(urlInput)
                                        focusManager.clearFocus()
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { isFocused = it.isFocused }
                                    .testTag("omnibox_input")
                            )
                        }
                        if (isFocused && urlInput.isNotEmpty()) {
                            IconButton(
                                onClick = { urlInput = "" },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear URL",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else if (autoRefreshRemainingSec > 0) {
                            Text(
                                text = "${autoRefreshRemainingSec}s",
                                fontFamily = JetBrainsMono,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Extension Button
                IconButton(
                    onClick = onOpenExtensions,
                    modifier = Modifier.testTag("open_extensions_button")
                ) {
                    if (activeExtensionCount > 0) {
                        BadgedBox(
                            badge = {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = Color.White
                                ) {
                                    Text(activeExtensionCount.toString(), fontSize = 9.sp)
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Extension,
                                contentDescription = "Extensions & Userscripts"
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Extension,
                            contentDescription = "Extensions & Userscripts"
                        )
                    }
                }

                // Overflow Menu
                Box {
                    IconButton(
                        onClick = { onOverflowExpandedChange(true) },
                        modifier = Modifier.testTag("overflow_menu_button")
                    ) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "More options")
                    }
                    DropdownMenu(
                        expanded = overflowExpanded,
                        onDismissRequest = { onOverflowExpandedChange(false) }
                    ) {
                        val isDesktop = activeProfile?.desktopMode == true
                        DropdownMenuItem(
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Desktop Mode")
                                    if (isDesktop) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(EmeraldAccent.copy(alpha = 0.16f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "ON",
                                                color = EmeraldAccent,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.DesktopWindows,
                                    contentDescription = null,
                                    tint = if (isDesktop) EmeraldAccent else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            trailingIcon = if (isDesktop) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Desktop Mode active",
                                        tint = EmeraldAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else null,
                            onClick = {
                                onOverflowExpandedChange(false)
                                onToggleDesktopMode()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Bookmark Page") },
                            leadingIcon = { Icon(Icons.Rounded.BookmarkAdd, contentDescription = null) },
                            onClick = {
                                onOverflowExpandedChange(false)
                                onBookmarkPage()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Share URL") },
                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                            onClick = {
                                onOverflowExpandedChange(false)
                                onShareUrl()
                            }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Settings, Backup & Bookmarks") },
                            leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                            onClick = {
                                onOverflowExpandedChange(false)
                                onOpenSettings()
                            }
                        )
                    }
                }
            }

            // Row 2: Quick-Launch Chips
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(DEFAULT_QUICK_LAUNCHES) { item ->
                    Surface(
                        onClick = { onNavigate(item.url) },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("quick_launch_${item.label.lowercase().replace(" ", "_")}")
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Slim Loading Progress Bar
            AnimatedVisibility(
                visible = isLoading && progress in 1..99,
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(180))
            ) {
                LinearProgressIndicator(
                    progress = { (progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                )
            }
            if (!isLoading || progress >= 100) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                    thickness = 0.8.dp
                )
            }
        }
    }
}

@Composable
private fun BrowserBottomBar(
    canGoBack: Boolean,
    canGoForward: Boolean,
    profileCount: Int,
    activeProfileColorHex: String,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onHome: () -> Unit,
    onOpenSwitcher: () -> Unit,
    onReload: () -> Unit
) {
    val accentColor = parseHexColor(activeProfileColorHex)

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                thickness = 0.8.dp
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    enabled = canGoBack,
                    modifier = Modifier.testTag("nav_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back"
                    )
                }
                IconButton(
                    onClick = onForward,
                    enabled = canGoForward,
                    modifier = Modifier.testTag("nav_forward_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = "Forward"
                    )
                }
                IconButton(
                    onClick = onHome,
                    modifier = Modifier.testTag("nav_home_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = "Gmail Home"
                    )
                }
                // Chrome-style square tab/profile switcher badge
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenSwitcher)
                        .testTag("nav_switcher_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .border(2.dp, accentColor, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (profileCount > 99) "99+" else profileCount.toString(),
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (profileCount > 99) 9.sp else 11.sp,
                            color = accentColor
                        )
                    }
                }
                IconButton(
                    onClick = onReload,
                    modifier = Modifier.testTag("nav_reload_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh"
                    )
                }
            }
        }
    }
}

@Composable
private fun AppLockScreen(onUnlock: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Fingerprint,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(46.dp)
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "MultiProfile Browser Locked",
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Verify with fingerprint or screen lock to open your isolated Gmail sessions.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(28.dp))
            Button(
                onClick = onUnlock,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
                modifier = Modifier.testTag("unlock_app_button")
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Unlock Browser", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
