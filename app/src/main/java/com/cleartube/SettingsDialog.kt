package com.cleartube

import android.app.Activity
import android.text.format.Formatter
import androidx.activity.result.IntentSenderRequest
import com.google.android.gms.auth.api.identity.Identity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.LocalTextStyle
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsDialog(model: AppModel, onDismiss: () -> Unit) {
    val s = model.settings
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sizes by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }

    LaunchedEffect(refresh) { sizes = model.cacheSizes() }

    var hasToken by remember { mutableStateOf(model.favSync.token != null) }
    var tokenInput by remember { mutableStateOf("") }
    var checkingToken by remember { mutableStateOf(false) }
    var syncMsg by remember { mutableStateOf<String?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateMsg by remember { mutableStateOf<String?>(null) }

    var driveMessage by remember { mutableStateOf<String?>(null) }
    // Google's consent screen; on approval Drive uploads start working.
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val token = runCatching {
            Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(res.data).accessToken
        }.getOrNull()
        if (res.resultCode == Activity.RESULT_OK && !token.isNullOrEmpty()) {
            s.saveDriveConnected(true); driveMessage = null
        } else {
            driveMessage = "Not connected"
        }
    }
    fun connectDrive() {
        driveMessage = "Connecting…"
        Identity.getAuthorizationClient(ctx).authorize(GoogleDrive.request())
            .addOnSuccessListener { r ->
                val pending = r.pendingIntent
                if (r.hasResolution() && pending != null) {
                    consent.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else if (!r.accessToken.isNullOrEmpty()) {
                    s.saveDriveConnected(true); driveMessage = null
                } else driveMessage = "Not connected"
            }
            .addOnFailureListener { driveMessage = "Failed: ${it.message}" }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Section("Playback")
                Text("Double-tap seek step", fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(3, 5, 10, 15, 30).forEach { sec ->
                        FilterChip(selected = s.seekStep == sec, onClick = { s.saveSeekStep(sec) },
                            label = { Text("${sec}s", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Palette.accent.copy(alpha = 0.2f)))
                    }
                }
                Text("Left / right gesture zone width", fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 20, 25, 30, 35).forEach { pct ->
                        FilterChip(selected = s.sideZonePercent == pct, onClick = { s.saveSideZonePercent(pct) },
                            label = { Text("${pct}%", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Palette.accent.copy(alpha = 0.2f)))
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Section("SponsorBlock")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Skip segments automatically", modifier = Modifier.weight(1f))
                    Switch(checked = s.sponsorBlock, onCheckedChange = { s.saveSponsorBlock(it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = Palette.accent))
                }
                Check("Sponsor", s.skipSponsor, s.sponsorBlock) { s.saveSkipSponsor(it) }
                Check("Self-promotion", s.skipSelfPromo, s.sponsorBlock) { s.saveSkipSelfPromo(it) }
                Check("Interaction reminder", s.skipInteraction, s.sponsorBlock) { s.saveSkipInteraction(it) }

                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Section("Audio downloads")
                Text("Saved to Music/ClearTube on the phone and uploaded to Google Drive › ${GoogleDrive.PATH_LABEL}.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(driveMessage ?: if (s.driveConnected) "Google Drive: connected" else "Google Drive: not connected",
                    fontWeight = FontWeight.Medium, modifier = Modifier.padding(vertical = 4.dp))
                if (s.driveConnected) {
                    SmallButton(onClick = { s.saveDriveConnected(false) }) { Text("Disconnect") }
                } else {
                    SmallButton(onClick = { connectDrive() }) { Text("Connect Google Drive") }
                }

                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Section("Favorites sync")
                Text("Shared with the Mac app through the public GitHub repository ${FavSync.REPO}. " +
                    "Downloading needs nothing. To upload changes made on this phone, paste the shared GitHub token " +
                    "of my apps (fine-grained, all repositories, Contents: Read and write). The last save wins.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(syncMsg ?: model.favSyncStatus ?: if (hasToken) "Upload: on" else "Upload: off (download only)",
                    fontWeight = FontWeight.Medium, modifier = Modifier.padding(vertical = 4.dp))
                if (hasToken) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallButton(onClick = { syncMsg = null; model.syncFavorites() }) { Text("Sync Now") }
                        SmallButton(onClick = { model.favSync.saveToken(null); hasToken = false; syncMsg = null }) { Text("Remove Token") }
                    }
                } else {
                    SmallButton(onClick = { syncMsg = null; model.syncFavorites() }) { Text("Sync Now") }
                    OutlinedTextField(value = tokenInput, onValueChange = { tokenInput = it }, singleLine = true,
                        placeholder = { Text("github_pat_…") }, visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                    SmallButton(enabled = tokenInput.isNotBlank() && !checkingToken, onClick = {
                        val t = tokenInput.trim()
                        checkingToken = true
                        scope.launch {
                            syncMsg = runCatching {
                                if (model.favSync.canPush(t)) {
                                    model.favSync.saveToken(t); hasToken = true; tokenInput = ""
                                    model.syncFavorites(); null
                                } else "This token cannot write to the repository."
                            }.getOrElse { "Failed: ${it.message}" }
                            checkingToken = false
                        }
                    }) { Text(if (checkingToken) "Checking…" else "Save Token") }
                }

                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Section("Updates")
                Text("Version ${Updater.installedName(ctx)}. Checks GitHub once a day.", fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val upd = model.update
                if (upd != null) {
                    Text(model.updateError ?: if (model.updating) "Downloading…" else "Version ${upd.code} is available",
                        fontWeight = FontWeight.Medium, modifier = Modifier.padding(vertical = 4.dp))
                    SmallButton(enabled = !model.updating, onClick = { model.installUpdate(ctx) }) { Text("Install Update") }
                } else {
                    updateMsg?.let { Text(it, fontWeight = FontWeight.Medium, modifier = Modifier.padding(vertical = 4.dp)) }
                    SmallButton(enabled = !checkingUpdate, onClick = {
                        checkingUpdate = true
                        scope.launch { updateMsg = model.checkForUpdate(); checkingUpdate = false }
                    }) { Text(if (checkingUpdate) "Checking…" else "Check for Updates") }
                }

                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Section("Cache")
                Text("Video cache size (applies after restarting the app)", fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 4, 8, 16).forEach { gb ->
                        FilterChip(selected = s.videoCacheGB == gb, onClick = { s.saveVideoCacheGB(gb) },
                            label = { Text("$gb GB", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Palette.accent.copy(alpha = 0.2f)))
                    }
                }
                val (video, images) = sizes ?: (null to null)
                Text("Videos: ${video?.let { Formatter.formatFileSize(ctx, it) } ?: "…"}   " +
                    "Thumbnails: ${images?.let { Formatter.formatFileSize(ctx, it) } ?: "…"} " +
                    "(max ${Formatter.formatFileSize(ctx, ClearTubeApp.IMAGE_CACHE_BYTES)})",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
                SmallButton(enabled = !clearing, onClick = { confirmClear = true }) {
                    Text(if (clearing) "Clearing…" else "Clear Cache")
                }
                Text("Downloads and favorites are not affected.", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear Cache?") },
            text = { Text("Cached videos and thumbnails will be deleted. They are downloaded again when needed.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    clearing = true
                    scope.launch {
                        model.clearCache()
                        clearing = false
                        refresh++
                    }
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

/** Outlined button with 2/3-size text and tight padding, so labels stay on one line. */
@Composable
private fun SmallButton(onClick: () -> Unit, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
        modifier = Modifier.heightIn(min = 30.dp)) {
        ProvideTextStyle(LocalTextStyle.current.copy(fontSize = 9.sp)) { content() }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, fontWeight = FontWeight.SemiBold, color = Palette.accent, modifier = Modifier.padding(bottom = 4.dp))
}

@Composable
private fun Check(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange, enabled = enabled,
            colors = CheckboxDefaults.colors(checkedColor = Palette.accent))
        Text(label)
    }
}
