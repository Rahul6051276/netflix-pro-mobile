package com.netflixpro.tv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.netflixpro.tv.data.local.AppPreferences
import com.netflixpro.tv.data.local.SavedSourceEntity
import com.netflixpro.tv.data.local.VideoDecoderMode
import com.netflixpro.tv.data.model.GistProviderBundle
import com.netflixpro.tv.data.model.SourceEngine
import com.netflixpro.tv.ui.components.TvActionButton
import com.netflixpro.tv.ui.components.TvFilterChip
import com.netflixpro.tv.ui.components.TvIcons
import com.netflixpro.tv.ui.components.engineBadgeColor
import com.netflixpro.tv.ui.theme.TvColors

@Composable
fun TvSettingsScreen(
    preferences: AppPreferences,
    gistBundle: GistProviderBundle?,
    isSyncingGist: Boolean,
    savedSources: List<SavedSourceEntity>,
    storageSummary: String = "",
    onSaveGistUrl: (String) -> Unit,
    onResetGistUrl: () -> Unit,
    onSyncGist: () -> Unit,
    onToggleGistEnabled: (Boolean) -> Unit,
    onTogglePreferHindi: (Boolean) -> Unit,
    onToggleFilterSoaps: (Boolean) -> Unit,
    onSetDecoderMode: (VideoDecoderMode) -> Unit = {},
    onToggleHwTunneling: (Boolean) -> Unit = {},
    onSaveSource: (SavedSourceEntity) -> Unit,
    onToggleSourceEnabled: (Long, Boolean) -> Unit,
    onDeleteSource: (Long) -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier
) {
    var gistUrlDraft by remember(preferences.gistUrl) { mutableStateOf(preferences.gistUrl) }
    var editingSource by remember { mutableStateOf<SavedSourceEntity?>(null) }
    var dialogEngine by remember { mutableStateOf<SourceEngine?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 34.dp, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .testTag("tv_settings_screen")
    ) {
        item(key = "settings_header") {
            Column {
                Text(
                    text = "TV SETTINGS & SOURCES",
                    style = MaterialTheme.typography.displayMedium,
                    color = Color.White
                )
                Text(
                    text = "Manage Gist JSON provider sync, Xtream IPTV, Stalker MAC Portals (with Device ID), and Stremio addons.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TvColors.TextSecondary
                )
            }
        }

        // Gist Sync Card
        item(key = "gist_card") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = TvColors.Surface,
                border = BorderStroke(1.dp, TvColors.SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(20.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Gist Raw JSON Providers",
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White
                            )
                            val summary = when {
                                isSyncingGist -> "Syncing active Gist providers…"
                                gistBundle == null -> "Not synced yet"
                                gistBundle.error != null -> "Sync error: ${gistBundle.error}"
                                else -> "Synced: ${gistBundle.xtreamAccounts.size} Xtream • ${gistBundle.stalkerPortals.size} Stalker • ${gistBundle.stremioAddons.size} Stremio"
                            }
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (gistBundle?.error != null) Color(0xFFFF6B6B) else TvColors.MatchGreen
                            )
                        }
                    }

                    OutlinedTextField(
                        value = gistUrlDraft,
                        onValueChange = { gistUrlDraft = it },
                        singleLine = true,
                        label = { Text("Gist Raw JSON URL") },
                        colors = tvTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tv_gist_url_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvActionButton(
                            text = "Save & Sync",
                            icon = TvIcons.Save,
                            isPrimary = true,
                            enabled = !isSyncingGist,
                            onClick = { onSaveGistUrl(gistUrlDraft) },
                            testTagName = "tv_save_gist_button"
                        )
                        TvActionButton(
                            text = if (isSyncingGist) "Syncing…" else "Sync Now",
                            icon = Icons.Rounded.Refresh,
                            isPrimary = false,
                            enabled = !isSyncingGist,
                            onClick = onSyncGist,
                            testTagName = "tv_sync_gist_button"
                        )
                        TvActionButton(
                            text = "Reset Default",
                            icon = TvIcons.Restore,
                            isPrimary = false,
                            enabled = !isSyncingGist,
                            onClick = onResetGistUrl,
                            testTagName = "tv_reset_gist_button"
                        )
                    }
                }
            }
        }

        // Playback & Storage Toggles
        item(key = "playback_toggles") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = TvColors.Surface,
                border = BorderStroke(1.dp, TvColors.SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(20.dp)
                ) {
                    Text(
                        text = "Playback, Hindi Priority & Memory",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White
                    )
                    TvToggleRow(
                        title = "Enable Gist Provider Sync",
                        subtitle = "Automatically resolve Xtream, Stalker, and Stremio links from Gist JSON",
                        checked = preferences.gistEnabled,
                        onCheckedChange = onToggleGistEnabled,
                        tag = "tv_toggle_gist"
                    )
                    TvToggleRow(
                        title = "Prioritize Hindi / Hindi Dubbed Streams",
                        subtitle = "Rank Hindi audio & Hindi Dubbed streams first for Bollywood, Hollywood & South movies",
                        checked = preferences.preferHindiAudio,
                        onCheckedChange = onTogglePreferHindi,
                        tag = "tv_toggle_hindi"
                    )
                    TvToggleRow(
                        title = "Filter Daily TV Soaps",
                        subtitle = "Keep OTT Web Series rows focused on scripted series rather than daily serials",
                        checked = preferences.filterDailySoaps,
                        onCheckedChange = onToggleFilterSoaps,
                        tag = "tv_toggle_soaps"
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        Text(
                            text = "Video Decoder Mode (Permanent)",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        Text(
                            text = preferences.videoDecoderMode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = TvColors.TextSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            VideoDecoderMode.entries.forEach { mode ->
                                TvFilterChip(
                                    label = mode.title,
                                    selected = preferences.videoDecoderMode == mode,
                                    onClick = { onSetDecoderMode(mode) },
                                    testTagName = "tv_settings_decoder_${mode.name.lowercase()}"
                                )
                            }
                        }
                    }
                    TvToggleRow(
                        title = "Hardware Video Tunneling (HW Tunnel)",
                        subtitle = "Stays permanently ON or OFF for all movies (active in HW and Auto modes)",
                        checked = preferences.hwTunnelingEnabled && preferences.videoDecoderMode != VideoDecoderMode.SW,
                        onCheckedChange = { enabled ->
                            onToggleHwTunneling(enabled)
                            if (enabled && preferences.videoDecoderMode == VideoDecoderMode.SW) {
                                onSetDecoderMode(VideoDecoderMode.HW)
                            }
                        },
                        tag = "tv_toggle_hw_tunnel"
                    )
                    Spacer(Modifier.height(4.dp))
                    if (storageSummary.isNotBlank()) {
                        Text(
                            text = storageSummary,
                            style = MaterialTheme.typography.labelLarge,
                            color = TvColors.MatchGreen
                        )
                    }
                    TvActionButton(
                        text = "Clear Memory & Storage Cache",
                        icon = TvIcons.CleaningServices,
                        isPrimary = false,
                        onClick = onClearCache,
                        testTagName = "tv_clear_cache_button"
                    )
                }
            }
        }

        // Manual Individual Sources
        item(key = "manual_sources_header") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Individual Manual Sources",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvActionButton(
                        text = "Add Xtream IPTV",
                        icon = Icons.Rounded.Add,
                        isPrimary = true,
                        onClick = {
                            editingSource = null
                            dialogEngine = SourceEngine.XTREAM
                        },
                        testTagName = "tv_add_xtream_button"
                    )
                    TvActionButton(
                        text = "Add Stalker Portal",
                        icon = Icons.Rounded.Add,
                        isPrimary = false,
                        onClick = {
                            editingSource = null
                            dialogEngine = SourceEngine.STALKER
                        },
                        testTagName = "tv_add_stalker_button"
                    )
                    TvActionButton(
                        text = "Add Stremio Addon",
                        icon = Icons.Rounded.Add,
                        isPrimary = false,
                        onClick = {
                            editingSource = null
                            dialogEngine = SourceEngine.STREMIO
                        },
                        testTagName = "tv_add_stremio_button"
                    )
                }
            }
        }

        if (savedSources.isEmpty()) {
            item(key = "empty_manual") {
                Text(
                    text = "No manual sources saved yet. Add your own Xtream IPTV, Stalker MAC Portal, or Stremio Addon above.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TvColors.TextMuted
                )
            }
        } else {
            items(savedSources, key = { it.id }) { source ->
                TvSavedSourceRow(
                    source = source,
                    onToggle = { onToggleSourceEnabled(source.id, !source.isEnabled) },
                    onEdit = {
                        editingSource = source
                        dialogEngine = source.engine
                    },
                    onDelete = { onDeleteSource(source.id) }
                )
            }
        }
    }

    val activeEngine = dialogEngine
    if (activeEngine != null) {
        TvSourceEditorDialog(
            engine = activeEngine,
            existing = editingSource,
            onDismiss = {
                dialogEngine = null
                editingSource = null
            },
            onSave = { entity ->
                onSaveSource(entity)
                dialogEngine = null
                editingSource = null
            }
        )
    }
}

@Composable
private fun TvToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Surface(
        onClick = { onCheckedChange(!checked) },
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        color = if (isFocused) TvColors.SurfaceElevated else Color(0xFF16161A),
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else 1.dp,
            color = if (isFocused) Color.White else TvColors.SubtleBorder.copy(alpha = 0.6f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TvColors.TextSecondary
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = TvColors.NetflixRed,
                    uncheckedTrackColor = TvColors.SubtleBorder
                )
            )
        }
    }
}

@Composable
private fun TvSavedSourceRow(
    source: SavedSourceEntity,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = TvColors.Surface,
        border = BorderStroke(1.dp, TvColors.SubtleBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(engineBadgeColor(source.engine).copy(alpha = 0.22f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = source.engine.badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = engineBadgeColor(source.engine)
                        )
                    }
                    Text(
                        text = source.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(4.dp))
                val detail = when (source.engine) {
                    SourceEngine.XTREAM -> "${source.url} • User: ${source.username}"
                    SourceEngine.STALKER -> buildString {
                        append("${source.url} • MAC: ${source.macAddress}")
                        if (source.deviceId.isNotBlank()) append(" • DevID: ${source.deviceId.take(12)}…")
                    }
                    else -> source.url
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TvColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvActionButton(
                    text = if (source.isEnabled) "Active" else "Paused",
                    isPrimary = source.isEnabled,
                    onClick = onToggle,
                    testTagName = "tv_source_toggle_${source.id}"
                )
                TvActionButton(
                    text = "Edit",
                    icon = Icons.Rounded.Edit,
                    onClick = onEdit,
                    testTagName = "tv_source_edit_${source.id}"
                )
                TvActionButton(
                    text = "Delete",
                    icon = Icons.Rounded.Delete,
                    onClick = onDelete,
                    testTagName = "tv_source_delete_${source.id}"
                )
            }
        }
    }
}

@Composable
private fun TvSourceEditorDialog(
    engine: SourceEngine,
    existing: SavedSourceEntity?,
    onDismiss: () -> Unit,
    onSave: (SavedSourceEntity) -> Unit
) {
    var label by remember { mutableStateOf(existing?.label ?: engine.displayName) }
    var url by remember { mutableStateOf(existing?.url ?: "") }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var password by remember { mutableStateOf(existing?.password ?: "") }
    var mac by remember { mutableStateOf(existing?.macAddress ?: "") }
    var deviceId by remember { mutableStateOf(existing?.deviceId ?: "") }
    var deviceId2 by remember { mutableStateOf(existing?.deviceId2 ?: "") }
    var serial by remember { mutableStateOf(existing?.serialNumber ?: "") }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = TvColors.SurfaceModal,
            border = BorderStroke(1.5.dp, TvColors.SubtleBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "${if (existing == null) "Add" else "Edit"} ${engine.displayName}",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label") },
                    singleLine = true,
                    colors = tvTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = {
                        Text(
                            when (engine) {
                                SourceEngine.XTREAM -> "Server Base URL (http://host:port)"
                                SourceEngine.STALKER -> "Portal URL (http://host/c)"
                                else -> "Stremio Manifest URL (https://…/manifest.json)"
                            }
                        )
                    },
                    singleLine = true,
                    colors = tvTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                if (engine == SourceEngine.XTREAM) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username") },
                        singleLine = true,
                        colors = tvTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        colors = tvTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (engine == SourceEngine.STALKER) {
                    OutlinedTextField(
                        value = mac,
                        onValueChange = { mac = it },
                        label = { Text("MAC Address (00:1A:79:XX:XX:XX)") },
                        singleLine = true,
                        colors = tvTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = deviceId,
                        onValueChange = { deviceId = it },
                        label = { Text("Device ID (Optional)") },
                        singleLine = true,
                        colors = tvTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = deviceId2,
                        onValueChange = { deviceId2 = it },
                        label = { Text("Device ID 2 (Optional)") },
                        singleLine = true,
                        colors = tvTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = serial,
                        onValueChange = { serial = it },
                        label = { Text("Serial Number (Optional)") },
                        singleLine = true,
                        colors = tvTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TvActionButton(
                        text = "Save Source",
                        icon = TvIcons.Save,
                        isPrimary = true,
                        enabled = url.isNotBlank(),
                        onClick = {
                            val cleanUrl = url.trim()
                            val normalizedUrl = when (engine) {
                                SourceEngine.STREMIO -> com.netflixpro.tv.data.remote.StremioClient.normalizeManifestUrl(cleanUrl)
                                else -> cleanUrl
                            }
                            onSave(
                                SavedSourceEntity(
                                    id = existing?.id ?: 0L,
                                    engineType = engine.name,
                                    label = label.ifBlank { engine.displayName },
                                    url = normalizedUrl,
                                    username = username.trim(),
                                    password = password.trim(),
                                    macAddress = mac.trim().uppercase(),
                                    deviceId = deviceId.trim(),
                                    deviceId2 = deviceId2.trim(),
                                    serialNumber = serial.trim(),
                                    isEnabled = existing?.isEnabled ?: true
                                )
                            )
                        }
                    )
                    TvActionButton(
                        text = "Cancel",
                        isPrimary = false,
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

@Composable
private fun tvTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Color.White,
    unfocusedBorderColor = TvColors.SubtleBorder,
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedLabelColor = TvColors.NetflixRed,
    unfocusedLabelColor = TvColors.TextSecondary,
    focusedContainerColor = Color(0xFF121216),
    unfocusedContainerColor = Color(0xFF121216),
    cursorColor = TvColors.NetflixRed
)
