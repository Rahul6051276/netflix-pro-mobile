package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AppPreferences
import com.example.data.local.SavedSourceEntity
import com.example.data.local.VideoDecoderMode
import com.example.data.model.SourceEngine
import com.example.data.remote.TmdbConfig
import com.example.ui.theme.NetflixBackground
import com.example.ui.theme.NetflixBlue
import com.example.ui.theme.NetflixDivider
import com.example.ui.theme.NetflixGold
import com.example.ui.theme.NetflixMatchGreen
import com.example.ui.theme.NetflixPurple
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixSurface
import com.example.ui.theme.NetflixSurfaceVariant
import com.example.ui.theme.NetflixTextMuted
import com.example.ui.theme.NetflixTextPrimary
import com.example.ui.theme.NetflixTextSecondary
import com.example.ui.viewmodel.SettingsUiState

@Composable
fun SettingsSourcesScreen(
    preferences: AppPreferences,
    settingsState: SettingsUiState,
    savedSources: List<SavedSourceEntity>,
    onBack: () -> Unit,
    onSaveGistUrl: (String) -> Unit,
    onResetGistUrl: () -> Unit,
    onSetGistEnabled: (Boolean) -> Unit,
    onSaveIndividualSource: (SavedSourceEntity) -> Unit,
    onToggleIndividualSource: (Long, Boolean) -> Unit,
    onDeleteIndividualSource: (Long) -> Unit,
    onSetFilterSoaps: (Boolean) -> Unit,
    onSetPreferHindi: (Boolean) -> Unit,
    onSetDecoderMode: (VideoDecoderMode) -> Unit = {},
    onSetHwTunneling: (Boolean) -> Unit = {},
    onClearCache: () -> Unit
) {
    BackHandler(onBack = onBack)

    var gistInput by remember(preferences.gistUrl) { mutableStateOf(preferences.gistUrl) }
    var dialogEngine by remember { mutableStateOf<SourceEngine?>(null) }
    var editingSource by remember { mutableStateOf<SavedSourceEntity?>(null) }

    LaunchedEffect(preferences.gistUrl) {
        gistInput = preferences.gistUrl
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NetflixBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = NetflixTextPrimary
                )
            }
            Text(
                text = "SOURCES & SETTINGS",
                style = MaterialTheme.typography.headlineLarge,
                color = NetflixTextPrimary,
                modifier = Modifier.weight(1f)
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Live Status Banner
            if (!settingsState.statusBanner.isNullOrBlank()) {
                item(key = "status_banner") {
                    Surface(
                        color = NetflixSurfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, NetflixMatchGreen.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = settingsState.statusBanner,
                            style = MaterialTheme.typography.bodySmall,
                            color = NetflixTextPrimary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // 1. Gist Remote Provider Configuration
            item(key = "gist_config_card") {
                Surface(
                    color = NetflixSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, NetflixDivider)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Gist Remote Providers",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = NetflixTextPrimary
                                )
                                Text(
                                    text = "Auto-loads Xtream, Stalker & Stremio from JSON",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NetflixTextSecondary
                                )
                            }
                            Switch(
                                checked = preferences.gistEnabled,
                                onCheckedChange = onSetGistEnabled,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = NetflixRed
                                ),
                                modifier = Modifier.testTag("gist_enabled_switch")
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = gistInput,
                            onValueChange = { gistInput = it },
                            label = { Text("Gist Raw JSON URL") },
                            singleLine = false,
                            maxLines = 3,
                            colors = netflixFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("gist_url_input")
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onSaveGistUrl(gistInput) },
                                enabled = !settingsState.isSyncingGist,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NetflixRed,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .testTag("save_gist_button")
                            ) {
                                if (settingsState.isSyncingGist) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else {
                                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save & Sync")
                            }

                            OutlinedButton(
                                onClick = onResetGistUrl,
                                border = BorderStroke(1.dp, NetflixDivider),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .height(46.dp)
                                    .testTag("reset_gist_button")
                            ) {
                                Icon(
                                    Icons.Default.Restore,
                                    contentDescription = "Reset default Gist URL",
                                    tint = NetflixTextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Default", color = NetflixTextSecondary)
                            }
                        }

                        // Synced provider counts from Gist
                        settingsState.gistBundle?.let { bundle ->
                            Spacer(modifier = Modifier.height(12.dp))
                            if (bundle.error != null) {
                                Text(
                                    text = "Gist Sync Notice: ${bundle.error}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NetflixGold
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CountChip("Xtream: ${bundle.xtreamAccounts.size}", NetflixBlue, Modifier.weight(1f))
                                    CountChip("Stalker: ${bundle.stalkerPortals.size}", NetflixPurple, Modifier.weight(1f))
                                    CountChip("Stremio: ${bundle.stremioAddons.size}", NetflixMatchGreen, Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // 2. Add Individual Source Buttons (Xtream, Stalker, Stremio)
            item(key = "add_individual_header") {
                Column {
                    Text(
                        text = "Individual Saved Sources",
                        style = MaterialTheme.typography.titleLarge,
                        color = NetflixTextPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Add your own Xtream IPTV, Stalker Portal, or Stremio Addon entries. Saved locally across restarts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NetflixTextSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AddEngineButton(
                            label = "Xtream",
                            accent = NetflixBlue,
                            onClick = {
                                editingSource = null
                                dialogEngine = SourceEngine.XTREAM
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_xtream_button")
                        )
                        AddEngineButton(
                            label = "Stalker",
                            accent = NetflixPurple,
                            onClick = {
                                editingSource = null
                                dialogEngine = SourceEngine.STALKER
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_stalker_button")
                        )
                        AddEngineButton(
                            label = "Stremio",
                            accent = NetflixMatchGreen,
                            onClick = {
                                editingSource = null
                                dialogEngine = SourceEngine.STREMIO
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_stremio_button")
                        )
                    }
                }
            }

            // Saved Individual Sources List
            if (savedSources.isEmpty()) {
                item(key = "no_individual_sources") {
                    Surface(
                        color = NetflixSurface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, NetflixDivider)
                    ) {
                        Text(
                            text = "No individual sources added yet. Tap + Xtream, + Stalker, or + Stremio above to add one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = NetflixTextMuted,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(savedSources, key = { "saved_src_${it.id}" }) { source ->
                    SavedSourceRow(
                        source = source,
                        onToggle = { enabled -> onToggleIndividualSource(source.id, enabled) },
                        onEdit = {
                            editingSource = source
                            dialogEngine = source.engine
                        },
                        onDelete = { onDeleteIndividualSource(source.id) }
                    )
                }
            }

            // 3. TMDB Key Status & Playback Preferences
            item(key = "app_preferences_card") {
                Surface(
                    color = NetflixSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, NetflixDivider)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Catalog & Playback Preferences",
                            style = MaterialTheme.typography.titleMedium,
                            color = NetflixTextPrimary
                        )

                        // TMDB API Key BuildConfig status (never editable in UI per secret guidelines)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(NetflixSurfaceVariant)
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "TMDB_API_KEY (BuildConfig / CI Secret)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = NetflixTextPrimary
                                )
                                Text(
                                    text = if (TmdbConfig.isConfigured) {
                                        "Configured via BuildConfig • Full TMDB catalog enabled"
                                    } else {
                                        "Empty • Running in Safe Fallback Mode via Gist & Saved Sources"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NetflixTextSecondary
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (TmdbConfig.isConfigured) NetflixMatchGreen else NetflixGold)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (TmdbConfig.isConfigured) "ACTIVE" else "FALLBACK",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.Black,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        PreferenceSwitchRow(
                            title = "Filter Daily Soaps & TV Serials (isSoapShow)",
                            subtitle = "Keeps Indian OTT web series clean by filtering out daily soaps",
                            checked = preferences.filterDailySoaps,
                            onCheckedChange = onSetFilterSoaps,
                            testTag = "filter_soaps_switch"
                        )

                        PreferenceSwitchRow(
                            title = "Prioritize Hindi / Dual / Multi Audio",
                            subtitle = "Auto-resolver selects Hindi Dubbed & Dual Audio streams first",
                            checked = preferences.preferHindiAudio,
                            onCheckedChange = onSetPreferHindi,
                            testTag = "prefer_hindi_switch"
                        )

                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(NetflixSurfaceVariant)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = "Video Decoder Mode (Permanent)",
                                style = MaterialTheme.typography.labelLarge,
                                color = NetflixTextPrimary
                            )
                            Text(
                                text = preferences.videoDecoderMode.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = NetflixTextSecondary
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                VideoDecoderMode.entries.forEach { mode ->
                                    val selected = preferences.videoDecoderMode == mode
                                    Surface(
                                        color = if (selected) NetflixRed else NetflixSurface,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(
                                            width = 1.dp,
                                            color = if (selected) NetflixRed else NetflixDivider
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { onSetDecoderMode(mode) }
                                            .testTag("settings_decoder_mode_${mode.name.lowercase()}")
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp)
                                        ) {
                                            Text(
                                                text = if (mode == VideoDecoderMode.AUTO) "Auto" else mode.shortLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        PreferenceSwitchRow(
                            title = "Hardware Video Tunneling (HW Tunnel)",
                            subtitle = "Stays permanently ON or OFF for all movies (active in HW and Auto modes)",
                            checked = preferences.hwTunnelingEnabled && preferences.videoDecoderMode != VideoDecoderMode.SW,
                            onCheckedChange = { enabled ->
                                onSetHwTunneling(enabled)
                                if (enabled && preferences.videoDecoderMode == VideoDecoderMode.SW) {
                                    onSetDecoderMode(VideoDecoderMode.HW)
                                }
                            },
                            testTag = "hw_tunnel_switch"
                        )

                        OutlinedButton(
                            onClick = onClearCache,
                            border = BorderStroke(1.dp, NetflixDivider),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("clear_cache_button")
                        ) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = null,
                                tint = NetflixTextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Clear TMDB Cache & Refresh Catalog", color = NetflixTextPrimary)
                        }
                    }
                }
            }
        }
    }

    // Add / Edit Individual Source Dialog
    dialogEngine?.let { engine ->
        SourceEditorDialog(
            engine = engine,
            existing = editingSource,
            onDismiss = {
                dialogEngine = null
                editingSource = null
            },
            onSave = { entity ->
                onSaveIndividualSource(entity)
                dialogEngine = null
                editingSource = null
            }
        )
    }
}

@Composable
private fun CountChip(text: String, accent: Color, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(accent.copy(alpha = 0.18f))
            .padding(vertical = 6.dp, horizontal = 6.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun AddEngineButton(
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = accent.copy(alpha = 0.2f),
            contentColor = NetflixTextPrimary
        ),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
        modifier = modifier.height(46.dp)
    ) {
        Icon(Icons.Default.Add, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = NetflixTextPrimary)
    }
}

@Composable
private fun SavedSourceRow(
    source: SavedSourceEntity,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val badgeColor = when (source.engine) {
        SourceEngine.XTREAM -> NetflixBlue
        SourceEngine.STALKER -> NetflixPurple
        SourceEngine.STREMIO -> NetflixMatchGreen
        SourceEngine.CLOUD -> NetflixGold
    }

    Surface(
        color = NetflixSurface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, NetflixDivider)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(badgeColor.copy(alpha = 0.2f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = source.engine.badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = source.label.ifBlank { source.engine.displayName },
                    style = MaterialTheme.typography.titleSmall,
                    color = NetflixTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = source.isEnabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = NetflixRed
                    )
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = source.url,
                style = MaterialTheme.typography.bodySmall,
                color = NetflixTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val metaLine = when (source.engine) {
                SourceEngine.XTREAM -> "User: ${source.username}"
                SourceEngine.STALKER -> buildString {
                    append("MAC: ${source.macAddress}")
                    if (source.deviceId.isNotBlank()) append("  •  Device ID: ${source.deviceId.take(16)}")
                    if (source.serialNumber.isNotBlank()) append("  •  SN: ${source.serialNumber}")
                }
                SourceEngine.STREMIO -> "Manifest Addon"
                SourceEngine.CLOUD -> "Cloud Endpoint"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = NetflixTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row {
                    IconButton(onClick = onEdit, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit source", tint = NetflixTextSecondary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete source", tint = NetflixRed, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, color = NetflixTextPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = NetflixTextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = NetflixRed
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun SourceEditorDialog(
    engine: SourceEngine,
    existing: SavedSourceEntity?,
    onDismiss: () -> Unit,
    onSave: (SavedSourceEntity) -> Unit
) {
    var label by remember { mutableStateOf(existing?.label ?: "") }
    var url by remember { mutableStateOf(existing?.url ?: "") }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var password by remember { mutableStateOf(existing?.password ?: "") }
    var macAddress by remember { mutableStateOf(existing?.macAddress ?: "") }
    var deviceId by remember { mutableStateOf(existing?.deviceId ?: "") }
    var deviceId2 by remember { mutableStateOf(existing?.deviceId2 ?: "") }
    var serialNumber by remember { mutableStateOf(existing?.serialNumber ?: "") }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NetflixSurface,
        title = {
            Text(
                text = if (existing == null) "Add ${engine.displayName}" else "Edit ${engine.displayName}",
                color = NetflixTextPrimary
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label (Optional)") },
                    placeholder = { Text("e.g. My ${engine.displayName}") },
                    singleLine = true,
                    colors = netflixFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("source_label_input")
                )

                val urlLabel = when (engine) {
                    SourceEngine.XTREAM -> "Base URL (http://host:port)"
                    SourceEngine.STALKER -> "Portal URL (http://portal/c/)"
                    SourceEngine.STREMIO -> "Addon Manifest URL (.../manifest.json)"
                    SourceEngine.CLOUD -> "Cloud Endpoint URL"
                }
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; validationError = null },
                    label = { Text(urlLabel) },
                    singleLine = true,
                    colors = netflixFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("source_url_input")
                )

                if (engine == SourceEngine.XTREAM) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it; validationError = null },
                        label = { Text("Username") },
                        singleLine = true,
                        colors = netflixFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("xtream_username_input")
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; validationError = null },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = netflixFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("xtream_password_input")
                    )
                }

                if (engine == SourceEngine.STALKER) {
                    OutlinedTextField(
                        value = macAddress,
                        onValueChange = { macAddress = it; validationError = null },
                        label = { Text("MAC Address (e.g. 00:1A:79:XX:XX:XX)") },
                        singleLine = true,
                        colors = netflixFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("stalker_mac_input")
                    )
                    OutlinedTextField(
                        value = deviceId,
                        onValueChange = { deviceId = it },
                        label = { Text("Device ID") },
                        placeholder = { Text("Optional STB Device ID") },
                        singleLine = true,
                        colors = netflixFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("stalker_device_id_input")
                    )
                    OutlinedTextField(
                        value = deviceId2,
                        onValueChange = { deviceId2 = it },
                        label = { Text("Device ID 2 (Optional)") },
                        singleLine = true,
                        colors = netflixFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("stalker_device_id2_input")
                    )
                    OutlinedTextField(
                        value = serialNumber,
                        onValueChange = { serialNumber = it },
                        label = { Text("Serial Number / SN (Optional)") },
                        singleLine = true,
                        colors = netflixFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("stalker_serial_input")
                    )
                }

                if (validationError != null) {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = NetflixRed
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanUrl = url.trim()
                    if (cleanUrl.isBlank()) {
                        validationError = "URL is required."
                        return@Button
                    }
                    if (engine == SourceEngine.XTREAM && (username.isBlank() || password.isBlank())) {
                        validationError = "Username and Password are required for Xtream."
                        return@Button
                    }
                    if (engine == SourceEngine.STALKER && macAddress.isBlank()) {
                        validationError = "MAC Address is required for Stalker Portal."
                        return@Button
                    }
                    val normalizedUrl = when {
                        engine == SourceEngine.XTREAM -> com.example.data.remote.XtreamClient.normalizeBaseUrl(cleanUrl)
                        engine == SourceEngine.STREMIO -> com.example.data.remote.StremioClient.normalizeManifestUrl(cleanUrl)
                        cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://") -> cleanUrl
                        else -> "http://$cleanUrl"
                    }
                    onSave(
                        SavedSourceEntity(
                            id = existing?.id ?: 0L,
                            engineType = engine.name,
                            label = label.trim().ifBlank { engine.displayName },
                            url = normalizedUrl,
                            username = username.trim(),
                            password = password.trim(),
                            macAddress = macAddress.trim().uppercase(),
                            deviceId = deviceId.trim(),
                            deviceId2 = deviceId2.trim(),
                            serialNumber = serialNumber.trim(),
                            isEnabled = existing?.isEnabled ?: true,
                            createdAt = existing?.createdAt ?: System.currentTimeMillis()
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = NetflixRed, contentColor = Color.White),
                modifier = Modifier.testTag("dialog_save_source_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = NetflixTextSecondary)
            }
        }
    )
}

@Composable
private fun netflixFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = NetflixSurfaceVariant,
    unfocusedContainerColor = NetflixBackground,
    focusedBorderColor = NetflixRed,
    unfocusedBorderColor = NetflixDivider,
    focusedTextColor = NetflixTextPrimary,
    unfocusedTextColor = NetflixTextPrimary,
    focusedLabelColor = NetflixRed,
    unfocusedLabelColor = NetflixTextSecondary,
    cursorColor = NetflixRed
)
