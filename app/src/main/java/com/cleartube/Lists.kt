package com.cleartube

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

// ---------------------------------------------------------------- Search

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchTab(model: AppModel) {
    var showFilters by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            // Compact 40 dp pill instead of the 56 dp Material text field.
            BasicTextField(
                value = model.query, onValueChange = { model.query = it }, singleLine = true,
                textStyle = TextStyle(fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(Palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); model.search() }),
                modifier = Modifier.weight(1f).height(40.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp)),
                decorationBox = { inner ->
                    Row(Modifier.fillMaxSize().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            if (model.query.isEmpty()) Text("Search YouTube", fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            inner()
                        }
                        if (model.query.isNotEmpty()) {
                            IconButton(
                                onClick = { model.clearSearch() },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(Icons.Filled.Close, "Clear", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                },
            )
            val active = model.filters.isNotEmpty() || model.language != SearchLanguage.ALL
            IconButton(onClick = { showFilters = !showFilters }) {
                Icon(Icons.Filled.FilterList, "Filters", tint = if (active) Palette.accent else MaterialTheme.colorScheme.onSurface)
            }
            IconButton(onClick = { focus.clearFocus(); model.search() }) { Icon(Icons.Filled.Search, "Search") }
        }
        if (showFilters) {
            Column(Modifier.fillMaxWidth().height(260.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                SearchFilters.groups.forEach { g ->
                    Text(g.title, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        g.options.forEach { o ->
                            val k = SearchFilters.key(g, o)
                            Chip(o.label, k in model.filters) { model.filters = SearchFilters.toggle(model.filters, g, o) }
                        }
                    }
                }
                Text("Language", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SearchLanguage.entries.forEach { l -> Chip(l.label, model.language == l) { model.language = l } }
                }
                Row {
                    TextButton(onClick = { model.filters = emptySet(); model.language = SearchLanguage.ALL }) { Text("Reset") }
                    TextButton(onClick = { showFilters = false; focus.clearFocus(); model.search() }) { Text("Apply") }
                }
            }
            HorizontalDivider()
        }
        Box(Modifier.weight(1f)) {
            when {
                model.results.isEmpty() && model.searching -> SmallSpinner()
                model.results.isEmpty() && model.searchError != null -> CenterNote(model.searchError!!)
                model.results.isEmpty() -> Unit
                else -> VideoList(model, model.results, model.searchListState, model.searching,
                    onEnd = { model.loadMoreSearch() }) { _, v -> model.open(v) }
            }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label, fontSize = 12.sp) },
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Palette.accent.copy(alpha = 0.2f)))
}

// ---------------------------------------------------------------- Shared list + row

@Composable
fun VideoList(
    model: AppModel,
    items: List<Video>,
    state: LazyListState,
    loading: Boolean,
    onEnd: () -> Unit,
    header: (@Composable () -> Unit)? = null,
    onClick: (Int, Video) -> Unit,
) {
    LaunchedEffect(state, items.size) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (items.isNotEmpty() && last >= items.size - 5) onEnd() }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
        if (header != null) item { header() }
        itemsIndexed(items, key = { i, v -> "${v.kind}:${v.id}:$i" }) { i, v ->
            ResultRow(model, v, highlighted = model.current?.id == v.id) { onClick(i, v) }
        }
        if (loading) item { SmallSpinner() }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ResultRow(
    model: AppModel,
    v: Video,
    highlighted: Boolean = false,
    extra: List<Pair<String, () -> Unit>> = emptyList(),
    onClick: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var pickFolder by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    Box {
        Row(
            Modifier.fillMaxWidth()
                .background(if (highlighted) Palette.accent.copy(alpha = 0.12f) else Color.Transparent)
                .combinedClickable(onClick = onClick, onLongClick = { menu = true })
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Thumb(v)
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text(v.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, lineHeight = 18.sp)
                val sub = buildList {
                    when (v.kind) {
                        ResultKind.CHANNEL -> add("Channel")
                        ResultKind.PLAYLIST -> { add("Playlist"); if (v.channel.isNotEmpty()) add(v.channel) }
                        ResultKind.SHORT -> { add("Short"); if (v.channel.isNotEmpty()) add(v.channel) }
                        ResultKind.VIDEO -> if (v.channel.isNotEmpty()) add(v.channel)
                    }
                    v.views?.let { add(formatViews(it)) }
                }.joinToString(" · ")
                Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (model.favorites.contains(v)) {
                Icon(Icons.Filled.Star, null, tint = Palette.accent, modifier = Modifier.size(16.dp))
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (model.favorites.contains(v)) {
                DropdownMenuItem(text = { Text("Remove from Favorites") }, onClick = { model.favorites.remove(v); menu = false })
            } else {
                DropdownMenuItem(text = { Text("Add to Favorites") }, onClick = {
                    menu = false
                    if (model.favorites.folders().isEmpty()) model.favorites.add(v, null) else pickFolder = true
                })
            }
            if (v.kind != ResultKind.CHANNEL && v.channelID != null) {
                DropdownMenuItem(text = { Text("Open Channel") }, onClick = { menu = false; model.openChannel(v) })
            }
            if (v.kind == ResultKind.VIDEO || v.kind == ResultKind.SHORT) {
                DropdownMenuItem(text = { Text("Download Audio") }, onClick = {
                    menu = false
                    model.downloads.start(v)
                    Toast.makeText(ctx, "Downloading audio", Toast.LENGTH_SHORT).show()
                })
            }
            extra.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; action() })
            }
        }
    }
    if (pickFolder) {
        FolderPickerDialog(model, "Add to Favorites", onDismiss = { pickFolder = false }) { f ->
            model.favorites.add(v, f); pickFolder = false
        }
    }
}

@Composable
private fun Thumb(v: Video) {
    if (v.kind == ResultKind.CHANNEL) {
        Box(Modifier.width(144.dp).height(81.dp), contentAlignment = Alignment.Center) {
            AsyncImage(model = v.thumbnail, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh))
        }
        return
    }
    Box(Modifier.width(144.dp).height(81.dp).clip(RoundedCornerShape(6.dp))
        .background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        AsyncImage(model = v.thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        val badge = when {
            v.kind == ResultKind.PLAYLIST -> "Playlist"
            v.duration != null -> formatDuration(v.duration)
            else -> null
        }
        if (badge != null) {
            Text(badge, color = Color.White, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(3.dp)).padding(horizontal = 4.dp))
        }
    }
}

fun formatDuration(s: Int): String {
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

fun formatViews(n: Long): String = when {
    n >= 1_000_000_000 -> "%.1fB views".format(n / 1e9)
    n >= 1_000_000 -> "%.1fM views".format(n / 1e6)
    n >= 1_000 -> "%.1fK views".format(n / 1e3)
    else -> "$n views"
}.replace(".0", "")

// ---------------------------------------------------------------- Channel / playlist page

@Composable
fun PageView(model: AppModel, page: OpenedPage) {
    val v = page.video
    val fav = model.favorites.contains(v)
    var pickFolder by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text(v.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                Text(if (v.kind == ResultKind.CHANNEL) "Channel" else "Playlist", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (v.kind == ResultKind.PLAYLIST) {
                Text("Autoplay", fontSize = 12.sp)
                Switch(checked = model.settings.autoplay, onCheckedChange = { model.settings.saveAutoplay(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Palette.accent),
                    modifier = Modifier.padding(horizontal = 6.dp))
            }
            IconButton(onClick = {
                when {
                    fav -> model.favorites.remove(v)
                    model.favorites.folders().isEmpty() -> model.favorites.add(v.copy(frameVideoID = v.frameVideoID ?: page.items.firstOrNull()?.id), null)
                    else -> pickFolder = true
                }
            }) {
                Icon(if (fav) Icons.Filled.Star else Icons.Outlined.StarBorder, "Favorite",
                    tint = if (fav) Palette.accent else MaterialTheme.colorScheme.onSurface)
            }
        }
        HorizontalDivider()
        Box(Modifier.weight(1f)) {
            when {
                page.items.isEmpty() && page.loading -> SmallSpinner()
                page.items.isEmpty() -> CenterNote(page.error ?: "Nothing here")
                else -> VideoList(model, page.items, page.listState, page.loading, onEnd = { model.loadPage(page) }) { i, item ->
                    if (item.kind == ResultKind.VIDEO || item.kind == ResultKind.SHORT) model.play(item, page, i, v.title)
                    else model.open(item)
                }
            }
        }
    }
    if (pickFolder) {
        FolderPickerDialog(model, "Add to Favorites", onDismiss = { pickFolder = false }) { f ->
            model.favorites.add(v.copy(frameVideoID = v.frameVideoID ?: page.items.firstOrNull()?.id), f)
            pickFolder = false
        }
    }
}

// ---------------------------------------------------------------- Comments

@Composable
fun CommentsTab(model: AppModel) {
    when {
        model.current == null -> CenterNote("Open a video to see its comments")
        model.commentsLoading && model.comments.isEmpty() -> SmallSpinner()
        model.comments.isEmpty() -> CenterNote(model.commentsError ?: "No comments")
        else -> LazyColumn(state = model.commentsListState, modifier = Modifier.fillMaxSize()) {
            items(model.comments) { c ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                    val meta = listOfNotNull(
                        c.author, c.date, if (c.likes > 0) "♥ ${c.likes}" else null, if (c.pinned) "Pinned" else null,
                    ).joinToString(" · ")
                    Text(meta, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(c.text, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
            }
        }
    }
}

// ---------------------------------------------------------------- Downloads

@Composable
fun DownloadsTab(model: AppModel) {
    val d = model.downloads
    Column(Modifier.fillMaxSize()) {
        Text(
            "Audio is saved to Music/ClearTube" +
                if (model.settings.driveConnected) " and uploaded to Drive › ${GoogleDrive.PATH_LABEL}" else " (connect Google Drive in Settings to upload)",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
        if (d.items.isEmpty()) { CenterNote("No downloads yet"); return@Column }
        LazyColumn(Modifier.fillMaxSize()) {
            items(d.items, key = { it.videoId }) { item ->
                val playable = item.status == "Done" && !item.uri.isNullOrEmpty()
                val highlighted = model.playingLocalAudio && model.current?.id == item.videoId
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (highlighted) Palette.accent.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable(enabled = playable) { model.playDownload(item) }
                        .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                        if (item.status == "Downloading") {
                            LinearProgressIndicator(progress = { item.progress }, color = Palette.accent,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                        }
                        val line = listOfNotNull(
                            if (item.status == "Downloading") "${(item.progress * 100).toInt()}%" else item.status,
                            item.drive,
                        ).joinToString(" · ")
                        Text(line, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (item.status == "Done" && model.settings.driveConnected &&
                        (item.drive == null || item.drive.startsWith("Upload failed"))) {
                        IconButton(onClick = { d.retryUpload(item) }) { Icon(Icons.Filled.CloudUpload, "Upload to Drive") }
                    }
                    if (item.status == "Done") {
                        IconButton(onClick = { d.share(item) }) { Icon(Icons.Filled.Share, "Share") }
                    }
                    if (item.status == "Done" || item.status == "Failed") {
                        IconButton(onClick = { d.remove(item) }) { Icon(Icons.Filled.Close, "Remove from list") }
                    }
                }
            }
        }
    }
}
