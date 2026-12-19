package com.cleartube

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun FavoritesTab(model: AppModel) {
    val store = model.favorites
    val ctx = LocalContext.current
    val folderId = model.favPath.lastOrNull()
    val items = store.children(folderId)
    var newFolder by remember { mutableStateOf(false) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val msg = runCatching {
            val text = ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            "Imported ${store.importText(text)} favorites"
        }.getOrElse { "Import failed: ${it.message}" }
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val msg = runCatching {
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(store.exportText().toByteArray()) }
            "Favorites exported"
        }.getOrElse { "Export failed: ${it.message}" }
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (folderId != null) {
                IconButton(onClick = { model.favPath = model.favPath.dropLast(1) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            }
            val path = model.favPath.mapNotNull { id -> store.folders().firstOrNull { it.first == id }?.second?.substringAfterLast(" / ") }
            Text(if (path.isEmpty()) "Favorites" else path.joinToString(" / "), fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = if (folderId == null) 12.dp else 0.dp))
            IconButton(onClick = { newFolder = true }) { Icon(Icons.Filled.CreateNewFolder, "New Folder") }
            IconButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                Icon(Icons.Filled.FileDownload, "Import Favorites")
            }
            IconButton(onClick = { exporter.launch("ClearTube Favorites.json") }) { Icon(Icons.Filled.FileUpload, "Export Favorites") }
        }
        HorizontalDivider()
        if (items.isEmpty()) {
            CenterNote(if (folderId == null) "Long-press a video, playlist or channel to add it" else "Empty folder")
        } else {
            LazyColumn(state = model.favListState, modifier = Modifier.fillMaxSize()) {
                items(items, key = { it.id }) { item -> FavRow(model, item) }
            }
        }
    }

    if (newFolder) {
        TextInputDialog("New Folder", "", onDismiss = { newFolder = false }) {
            store.newFolder(it, folderId); newFolder = false
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavRow(model: AppModel, item: FavItem) {
    val store = model.favorites
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var move by remember { mutableStateOf(false) }

    Box {
        if (item.isFolder) {
            Row(Modifier.fillMaxWidth()
                .combinedClickable(onClick = { model.favPath = model.favPath + item.id }, onLongClick = { menu = true })
                .padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Folder, null, tint = Palette.accent)
                Text(item.title, modifier = Modifier.weight(1f).padding(start = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${item.leafCount}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            val v = item.video ?: return@Box
            ResultRow(model, v, highlighted = model.current?.id == v.id,
                extra = listOf("Move to…" to { move = true })) { model.open(v) }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (item.isFolder) DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; rename = true })
            DropdownMenuItem(text = { Text("Move to…") }, onClick = { menu = false; move = true })
            DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; store.delete(item.id) })
        }
    }
    if (rename) {
        TextInputDialog("Rename Folder", item.title, onDismiss = { rename = false }) { store.rename(item.id, it); rename = false }
    }
    if (move) {
        FolderPickerDialog(model, "Move to", exclude = item.id, onDismiss = { move = false }) { store.move(item.id, it); move = false }
    }
}

/** Picks a favorites folder; null = top level. */
@Composable
fun FolderPickerDialog(model: AppModel, title: String, exclude: String? = null, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    val folders = model.favorites.folders().filter { exclude == null || it.first != exclude }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item { PickRow("Top level") { onPick(null) } }
                items(folders, key = { it.first }) { (id, path) -> PickRow(path) { onPick(id) } }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PickRow(label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Folder, null, tint = Palette.accent)
        Text(label, modifier = Modifier.padding(start = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun TextInputDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { if (text.isNotBlank()) onDone(text.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
