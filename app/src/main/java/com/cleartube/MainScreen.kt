package com.cleartube

import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.delay

@Composable
fun MainScreen(model: AppModel, fullscreen: Boolean, onRotate: (landscape: Boolean) -> Unit) {
    var showSettings by remember { mutableStateOf(false) }
    val bg = MaterialTheme.colorScheme.background

    if (fullscreen) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            PlayerSurface(model, Modifier.fillMaxSize(), fullscreen = true, onRotate = onRotate)
        }
        return
    }

    Column(Modifier.fillMaxSize().background(bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        TopBar(model, onSettings = { showSettings = true })
        // While the keyboard is up, hide the player so the search field keeps its room (playback continues).
        val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (model.current != null && !imeVisible) {
            PlayerSurface(
                model,
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black),
                fullscreen = false,
                onRotate = onRotate,
            )
            VideoInfo(model)
        }
        PrimaryTabRow(selectedTabIndex = model.tab.ordinal, containerColor = bg) {
            AppTab.entries.forEach { t ->
                // Content overload: no built-in 16 dp text padding, so labels fit on narrow phones.
                Tab(selected = model.tab == t, onClick = { model.tab = t },
                    selectedContentColor = Palette.accent,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
                    Column(Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(t.icon, null, modifier = Modifier.size(20.dp))
                        Text(t.label, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        // Every tab's list state lives in the model, so switching tabs or opening a video never resets a list.
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (model.tab) {
                AppTab.SEARCH -> SearchTab(model)
                AppTab.FAVORITES -> FavoritesTab(model)
                AppTab.DOWNLOADS -> DownloadsTab(model)
                AppTab.COMMENTS -> CommentsTab(model)
            }
            model.pages[model.tab]?.lastOrNull()?.let { page ->
                Box(Modifier.fillMaxSize().background(bg)) { PageView(model, page) }
            }
        }
    }

    if (showSettings) SettingsDialog(model) { showSettings = false }
    val ctx = LocalContext.current
    val upd = model.update
    if (upd != null && !showSettings) {
        AlertDialog(
            onDismissRequest = { model.update = null },
            title = { Text("Update available") },
            text = { Text(model.updateError ?: if (model.updating) "Downloading…" else "Version ${upd.code} is available. Install it now?") },
            confirmButton = {
                TextButton(enabled = !model.updating, onClick = { model.installUpdate(ctx) }) { Text("Install") }
            },
            dismissButton = { TextButton(onClick = { model.update = null }) { Text("Later") } },
        )
    }
}

@Composable
private fun TopBar(model: AppModel, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Text(
                "ClearTube",
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                modifier = Modifier
                    .clickable { model.goHome() }
                    .padding(vertical = 8.dp),
            )
        }
        SleepButton(model)
        IconButton(onClick = { model.settings.saveDark(!model.settings.dark) }) {
            Icon(if (model.settings.dark) Icons.Filled.LightMode else Icons.Filled.DarkMode, "Theme")
        }
        IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Settings") }
    }
}

@Composable
private fun SleepButton(model: AppModel) {
    var open by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val sleep = model.sleep
    LaunchedEffect(sleep) {
        while (sleep is SleepTimer.Minutes) { now = System.currentTimeMillis(); delay(15_000) }
    }
    Box {
        Row(Modifier.clickable { open = true }.padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val active = sleep != null
            Icon(Icons.Filled.Timer, "Sleep timer",
                tint = if (active) Palette.accent else MaterialTheme.colorScheme.onSurface)
            when (sleep) {
                is SleepTimer.Minutes -> Text(" ${((sleep.endsAt - now) / 60_000 + 1).coerceAtLeast(1)}m",
                    color = Palette.accent, fontSize = 13.sp)
                SleepTimer.EndOfVideo -> Text(" End", color = Palette.accent, fontSize = 13.sp)
                null -> {}
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Off") }, onClick = { model.cancelSleep(); open = false })
            listOf(15, 30, 60, 90).forEach { m ->
                DropdownMenuItem(text = { Text("$m minutes") }, onClick = { model.setSleep(m); open = false })
            }
            DropdownMenuItem(text = { Text("End of video") }, onClick = { model.setSleep(null); open = false })
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerSurface(model: AppModel, modifier: Modifier, fullscreen: Boolean, onRotate: (landscape: Boolean) -> Unit) {
    // Thumbnail shown by PlayerView when there is no video track (Audio mode).
    val ctx = LocalContext.current
    var artwork by remember { mutableStateOf<android.graphics.drawable.Drawable?>(null) }
    val thumb = model.current?.thumbnail
    LaunchedEffect(thumb) {
        artwork = thumb?.let { ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(it).build()).drawable }
    }
    var gestureBadge by remember { mutableStateOf<String?>(null) }
    var gestureBadgeTrigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(gestureBadgeTrigger) {
        if (gestureBadgeTrigger == 0) return@LaunchedEffect
        delay(1000)
        gestureBadge = null
    }
    val currentOnRotate by rememberUpdatedState(onRotate)
    val isFullscreen by rememberUpdatedState(fullscreen)
    val showBadge by rememberUpdatedState { text: String ->
        gestureBadge = text
        gestureBadgeTrigger += 1
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    player = model.uiPlayer
                    keepScreenOn = true
                    setShowNextButton(true)
                    setShowPreviousButton(true)
                    setShowRewindButton(false)
                    setShowFastForwardButton(false)
                    setShowSubtitleButton(true)
                    artworkDisplayMode = PlayerView.ARTWORK_DISPLAY_MODE_FIT
                    resizeMode = model.videoScale.resizeMode
                    fun zone(x: Float): Int {
                        val w = width.toFloat()
                        if (w <= 0f) return 0
                        val edge = w * (model.settings.sideZonePercent / 100f)
                        return when {
                            x < edge -> -1
                            x > w - edge -> 1
                            else -> 0
                        }
                    }
                    val detector = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
                        override fun onDown(e: MotionEvent): Boolean = true

                        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                            val z = zone(e.x)
                            val audioMode = model.settings.audioOnly || model.playingLocalAudio
                            if (!model.player.playWhenReady && !audioMode && z != 0) {
                                val forward = z > 0
                                model.stepFrame(forward)
                                showBadge(if (forward) "+1f" else "-1f")
                            } else {
                                val playing = model.togglePlayPause()
                                if (playing) hideController() else showController()
                            }
                            return true
                        }

                        override fun onDoubleTap(e: MotionEvent): Boolean {
                            val z = zone(e.x)
                            if (z != 0) {
                                val sec = model.settings.seekStep * z
                                model.seekBy(sec)
                                showBadge(if (sec > 0) "+${sec}s" else "${sec}s")
                                return true
                            }
                            if (model.settings.audioOnly || model.playingLocalAudio) return false
                            showBadge(model.cycleVideoScale().label)
                            return true
                        }

                        // Long press or swipe up: portrait ↔ landscape fullscreen. Swipe down also leaves fullscreen.
                        fun canRotate() = !model.settings.audioOnly && !model.playingLocalAudio

                        override fun onLongPress(e: MotionEvent) {
                            if (canRotate()) currentOnRotate(!isFullscreen)
                        }

                        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                            val start = e1 ?: return false
                            val dy = e2.y - start.y
                            val dx = e2.x - start.x
                            if (!canRotate() || kotlin.math.abs(dy) < height * 0.15f || kotlin.math.abs(dy) < kotlin.math.abs(dx) * 1.5f) return false
                            when {
                                dy < 0 -> currentOnRotate(!isFullscreen)
                                isFullscreen -> currentOnRotate(false)
                                else -> return false
                            }
                            return true
                        }
                    })
                    setOnTouchListener { _, event ->
                        detector.onTouchEvent(event)
                        true
                    }
                }
            },
            update = {
                it.player = model.uiPlayer
                it.defaultArtwork = artwork
                it.resizeMode = model.videoScale.resizeMode
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        gestureBadge?.let { label ->
            Text(
                text = label,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 16.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        if (model.loadingVideo) CircularProgressIndicator(color = Palette.accent)
        model.playError?.let {
            Text("Cannot play: $it", color = Color.White, modifier = Modifier.padding(16.dp))
        }
    }
}

@Composable
private fun VideoInfo(model: AppModel) {
    val v = model.current ?: return
    val ctx = LocalContext.current
    var pickFolder by remember { mutableStateOf(false) }
    val fav = model.favorites.contains(v)
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp)) {
        Text(v.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontSize = 15.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(v.channel, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = v.channelID != null) { model.openChannel(v) }
                        .padding(vertical = 4.dp))
                model.queueTitle?.let {
                    Text("Playlist: $it", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = {
                when {
                    fav -> model.favorites.remove(v)
                    model.favorites.folders().isEmpty() -> model.favorites.add(v, null)
                    else -> pickFolder = true
                }
            }) {
                Icon(if (fav) Icons.Filled.Star else Icons.Outlined.StarBorder, "Favorite",
                    tint = if (fav) Palette.accent else MaterialTheme.colorScheme.onSurface)
            }
            IconButton(onClick = { model.toggleAudioOnly() }) {
                Icon(if (model.settings.audioOnly) Icons.Filled.Headphones else Icons.Filled.Videocam,
                    if (model.settings.audioOnly) "Audio mode (tap for Video)" else "Video mode (tap for Audio)",
                    tint = if (model.settings.audioOnly) Palette.accent else MaterialTheme.colorScheme.onSurface)
            }
            IconButton(onClick = {
                model.downloads.start(v)
                Toast.makeText(ctx, "Downloading audio", Toast.LENGTH_SHORT).show()
            }) { Icon(Icons.Filled.Download, "Download audio") }
            Spacer(Modifier.width(4.dp))
        }
    }
    if (pickFolder) {
        FolderPickerDialog(model, "Add to Favorites", onDismiss = { pickFolder = false }) { folder ->
            model.favorites.add(v, folder)
            pickFolder = false
        }
    }
}

@Composable
fun CenterNote(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SmallSpinner() {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(24.dp), color = Palette.accent, strokeWidth = 2.dp)
    }
}

