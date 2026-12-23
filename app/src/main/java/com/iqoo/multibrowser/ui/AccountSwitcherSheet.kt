package com.iqoo.multibrowser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqoo.multibrowser.data.AVATAR_COLORS
import com.iqoo.multibrowser.data.BrowserProfile
import com.iqoo.multibrowser.data.EDITABLE_GROUPS
import com.iqoo.multibrowser.data.ProfileGroup
import com.iqoo.multibrowser.ui.theme.AmberPin
import com.iqoo.multibrowser.ui.theme.EmeraldAccent
import com.iqoo.multibrowser.ui.theme.JetBrainsMono
import com.iqoo.multibrowser.ui.theme.parseHexColor
import kotlinx.coroutines.launch

@Composable
fun AccountSwitcherSheet(
    profiles: List<BrowserProfile>,
    activeProfileId: Long,
    alivePoolIds: Set<Long>,
    isMultiProfileNative: Boolean,
    onDismiss: () -> Unit,
    onSelectProfile: (BrowserProfile) -> Unit,
    onCreateProfile: (label: String, groupName: String, note: String, colorHex: String) -> Unit,
    onBulkCreate: (count: Int, groupName: String, prefix: String) -> Unit,
    onUpdateProfile: (BrowserProfile) -> Unit,
    onTogglePin: (BrowserProfile) -> Unit,
    onClearCacheKeepLogin: (BrowserProfile) -> Unit,
    onDeleteProfile: (BrowserProfile) -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf(ProfileGroup.ALL) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showBulkDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<BrowserProfile?>(null) }
    var deletingProfile by remember { mutableStateOf<BrowserProfile?>(null) }

    val filteredProfiles by remember(profiles, searchQuery, selectedGroup) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase()
            profiles.filter { profile ->
                val matchesGroup = when (selectedGroup) {
                    ProfileGroup.ALL -> true
                    ProfileGroup.PINNED -> profile.isPinned
                    else -> profile.groupName.equals(selectedGroup.filterValue, ignoreCase = true)
                }
                val matchesSearch = q.isEmpty() ||
                    profile.formattedIndex.contains(q) ||
                    profile.indexNumber.toString().contains(q) ||
                    profile.label.lowercase().contains(q) ||
                    profile.detectedEmail.lowercase().contains(q) ||
                    profile.note.lowercase().contains(q) ||
                    profile.groupName.lowercase().contains(q)
                matchesGroup && matchesSearch
            }
        }
    }

    // Position the list near the currently active profile when the sheet opens.
    LaunchedEffect(Unit) {
        val activeIndex = filteredProfiles.indexOfFirst { it.id == activeProfileId }
        if (activeIndex > 0) {
            listState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
        }
    }

    ScrollSafeBottomPanel(
        heightFraction = 0.92f,
        onDismiss = onDismiss
    ) {
        // Header & controls (fixed above the independently scrolling LazyColumn)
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
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Isolated Accounts (${profiles.size})",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isMultiProfileNative) {
                            "Native Multi-Profile API • ${alivePoolIds.size}/3 in RAM"
                        } else {
                            "SQLite Cookie Vault Fallback • ${alivePoolIds.size}/3 in RAM"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isMultiProfileNative) EmeraldAccent else AmberPin
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_switcher_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Instant Search
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_search_input"),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                placeholder = {
                    Text(
                        text = "Search #001, email, label or note…",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                }
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Add 1 / Bulk Create buttons (shortened label prevents truncation/ellipsis)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("add_single_profile_button"),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "+ নতুন প্রোফাইল",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                FilledTonalButton(
                    onClick = { showBulkDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("bulk_create_profile_button"),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "+ বাল্ক তৈরি",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Category Filter Chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(ProfileGroup.entries) { group ->
                    val count = when (group) {
                        ProfileGroup.ALL -> profiles.size
                        ProfileGroup.PINNED -> profiles.count { it.isPinned }
                        else -> profiles.count { it.groupName.equals(group.filterValue, true) }
                    }
                    FilterChip(
                        selected = selectedGroup == group,
                        onClick = { selectedGroup = group },
                        label = {
                            Text(
                                text = "${group.displayName} ($count)",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.testTag("filter_chip_${group.name.lowercase()}")
                    )
                }
            }

            // Compact quick-jump row when more than 15 profiles exist
            if (filteredProfiles.size > 15) {
                val jumpTargets = remember(filteredProfiles) {
                    val anchors = listOf(1, 25, 50, 75, 100)
                    anchors.filter { it <= filteredProfiles.size }
                }
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        Text(
                            text = "Jump:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 2.dp)
                        )
                    }
                    items(jumpTargets) { anchor ->
                        Surface(
                            onClick = {
                                val targetIdx = filteredProfiles.indexOfFirst { it.indexNumber >= anchor }
                                    .takeIf { it >= 0 }
                                    ?: (anchor - 1).coerceIn(0, (filteredProfiles.size - 1).coerceAtLeast(0))
                                scope.launch {
                                    listState.scrollToItem(targetIdx)
                                }
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("quick_jump_$anchor")
                        ) {
                            Text(
                                text = "#$anchor",
                                fontFamily = JetBrainsMono,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(top = 6.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
            )
        }

        // Independently scrollable Profiles List
        if (filteredProfiles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "No matching profiles found",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Try another keyword or tap বাল্ক তৈরি to add slots.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("profiles_lazy_column"),
                userScrollEnabled = true,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp)
            ) {
                items(filteredProfiles, key = { it.id }) { profile ->
                    ProfileRowCard(
                        profile = profile,
                        isActive = profile.id == activeProfileId,
                        isInRam = profile.id in alivePoolIds,
                        onSelect = {
                            onSelectProfile(profile)
                            onDismiss()
                        },
                        onTogglePin = { onTogglePin(profile) },
                        onEdit = { editingProfile = profile },
                        onClearCache = { onClearCacheKeepLogin(profile) },
                        onDelete = { deletingProfile = profile }
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        ProfileEditorDialog(
            title = "New Isolated Profile",
            initialLabel = "Gmail ${(profiles.maxOfOrNull { it.indexNumber }?.plus(1) ?: 1).toString().padStart(3, '0')}",
            initialEmail = "",
            initialNote = "",
            initialGroup = "Personal",
            initialColor = AVATAR_COLORS[profiles.size % AVATAR_COLORS.size],
            showEmailField = false,
            onDismiss = { showCreateDialog = false },
            onSave = { label, _, note, group, color ->
                onCreateProfile(label, group, note, color)
                showCreateDialog = false
                onDismiss()
            }
        )
    }

    editingProfile?.let { profile ->
        ProfileEditorDialog(
            title = "Edit ${profile.initials} Profile",
            initialLabel = profile.label,
            initialEmail = profile.detectedEmail,
            initialNote = profile.note,
            initialGroup = profile.groupName,
            initialColor = profile.avatarColorHex,
            showEmailField = true,
            onDismiss = { editingProfile = null },
            onSave = { label, email, note, group, color ->
                onUpdateProfile(
                    profile.copy(
                        label = label,
                        detectedEmail = email,
                        note = note,
                        groupName = group,
                        avatarColorHex = color
                    )
                )
                editingProfile = null
            }
        )
    }

    if (showBulkDialog) {
        BulkCreateDialog(
            nextStartNumber = (profiles.maxOfOrNull { it.indexNumber } ?: 0) + 1,
            onDismiss = { showBulkDialog = false },
            onCreate = { count, group, prefix ->
                onBulkCreate(count, group, prefix)
                showBulkDialog = false
            }
        )
    }

    deletingProfile?.let { profile ->
        AlertDialog(
            onDismissRequest = { deletingProfile = null },
            title = { Text("Delete ${profile.label}?") },
            text = {
                Text(
                    "This permanently removes ${profile.initials} and its isolated cookies/session container. Other profiles remain untouched."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProfile(profile)
                        deletingProfile = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingProfile = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ProfileRowCard(
    profile: BrowserProfile,
    isActive: Boolean,
    isInRam: Boolean,
    onSelect: () -> Unit,
    onTogglePin: () -> Unit,
    onEdit: () -> Unit,
    onClearCache: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val avatarColor = parseHexColor(profile.avatarColorHex)
    val borderColor = if (isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(
                width = if (isActive) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onSelect)
            .testTag("profile_card_${profile.id}"),
        color = if (isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(avatarColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = profile.initials,
                        color = Color.White,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
                if (isInRam) {
                    Box(
                        modifier = Modifier
                            .size(13.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(EmeraldAccent)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = profile.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (profile.isPinned) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = "Pinned",
                            tint = AmberPin,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    if (isActive) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Active profile",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Text(
                    text = profile.displaySubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MiniTagChip(text = profile.groupName, color = avatarColor)
                    if (isInRam) {
                        MiniTagChip(text = "0ms RAM", color = EmeraldAccent)
                    }
                    if (profile.note.isNotBlank() && profile.detectedEmail.isNotBlank()) {
                        Text(
                            text = profile.note,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            IconButton(
                onClick = onTogglePin,
                modifier = Modifier.testTag("pin_profile_${profile.id}")
            ) {
                Icon(
                    imageVector = if (profile.isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                    contentDescription = if (profile.isPinned) "Unpin profile" else "Pin profile",
                    tint = if (profile.isPinned) AmberPin else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("more_profile_${profile.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Profile options",
                        modifier = Modifier.size(20.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Edit Name / Email / Note") },
                        leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onEdit()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("ক্যাশ পরিষ্কার (লগইন অক্ষত রেখে)") },
                        leadingIcon = { Icon(Icons.Rounded.CleaningServices, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onClearCache()
                        }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Delete Profile",
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniTagChip(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun ProfileEditorDialog(
    title: String,
    initialLabel: String,
    initialEmail: String,
    initialNote: String,
    initialGroup: String,
    initialColor: String,
    showEmailField: Boolean,
    onDismiss: () -> Unit,
    onSave: (label: String, email: String, note: String, group: String, color: String) -> Unit
) {
    var label by remember { mutableStateOf(initialLabel) }
    var email by remember { mutableStateOf(initialEmail) }
    var note by remember { mutableStateOf(initialNote) }
    var group by remember { mutableStateOf(initialGroup) }
    var colorHex by remember { mutableStateOf(initialColor) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Profile Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (showEmailField) {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email (optional / auto-detected)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note / Tag") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Category Group", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(EDITABLE_GROUPS) { g ->
                        FilterChip(
                            selected = group == g,
                            onClick = { group = g },
                            label = { Text(g, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
                Text("Avatar Color", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AVATAR_COLORS) { hex ->
                        val selected = colorHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(parseHexColor(hex))
                                .border(
                                    width = if (selected) 3.dp else 0.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { colorHex = hex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(label, email, note, group, colorHex) }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun BulkCreateDialog(
    nextStartNumber: Int,
    onDismiss: () -> Unit,
    onCreate: (count: Int, group: String, prefix: String) -> Unit
) {
    var selectedCount by remember { mutableStateOf(10) }
    var selectedGroup by remember { mutableStateOf("Personal") }
    var prefix by remember { mutableStateOf("Gmail") }
    val presets = listOf(10, 25, 50, 100)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("একসাথে অনেক প্রোফাইল তৈরি করুন") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Creates numbered isolated session slots ($prefix ${nextStartNumber.toString().padStart(3, '0')} .. $prefix ${(nextStartNumber + selectedCount - 1).toString().padStart(3, '0')}).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = prefix,
                    onValueChange = { prefix = it.ifBlank { "Gmail" } },
                    label = { Text("Slot Prefix") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Quantity", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { count ->
                        val isSelected = selectedCount == count
                        if (isSelected) {
                            Button(
                                onClick = { selectedCount = count },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text("+$count", style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { selectedCount = count },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text("+$count", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                Text("Assign Group", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(EDITABLE_GROUPS) { g ->
                        FilterChip(
                            selected = selectedGroup == g,
                            onClick = { selectedGroup = g },
                            label = { Text(g, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(selectedCount, selectedGroup, prefix.trim()) },
                modifier = Modifier.testTag("confirm_bulk_create_button")
            ) {
                Text("Create $selectedCount Profiles")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
