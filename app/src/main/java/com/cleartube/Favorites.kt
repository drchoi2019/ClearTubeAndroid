package com.cleartube

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * A favorite (video, short, playlist or channel) or a folder. Same JSON as the Mac app's `FavItem`
 * (`{"app":"ClearTube","version":1,"items":[...]}`), so the two apps can exchange files.
 */
data class FavItem(
    val id: String = UUID.randomUUID().toString().uppercase(),
    val kind: String,                  // folder, video, short, playlist, channel
    val title: String,
    val ytID: String? = null,
    val channel: String? = null,
    val channelID: String? = null,
    val duration: Int? = null,
    val frameVideoID: String? = null,
    val avatar: String? = null,
    val children: List<FavItem>? = null,
    val added: Date = Date(),
) {
    val isFolder get() = kind == "folder"

    val video: Video?
        get() {
            val k = when (kind) {
                "video" -> ResultKind.VIDEO
                "short" -> ResultKind.SHORT
                "playlist" -> ResultKind.PLAYLIST
                "channel" -> ResultKind.CHANNEL
                else -> return null
            }
            return Video(ytID ?: return null, k, title, channel.orEmpty(), channelID, duration, null, frameVideoID, avatar)
        }

    fun matches(v: Video) = !isFolder && ytID == v.id && kind == kindOf(v)

    val leafCount: Int get() = if (isFolder) children.orEmpty().sumOf { it.leafCount } else 1

    companion object {
        fun folder(title: String) = FavItem(kind = "folder", title = title, children = emptyList())

        fun kindOf(v: Video) = when (v.kind) {
            ResultKind.VIDEO -> "video"
            ResultKind.SHORT -> "short"
            ResultKind.PLAYLIST -> "playlist"
            ResultKind.CHANNEL -> "channel"
        }

        fun of(v: Video) = FavItem(
            kind = kindOf(v), title = v.title, ytID = v.id, channel = v.channel, channelID = v.channelID,
            duration = v.duration, frameVideoID = v.frameVideoID, avatar = v.avatar,
        )
    }
}

/** Unlimited favorites in a folder tree, saved to files/favorites.json. */
class FavoritesStore(context: Context) {
    private val file = File(context.filesDir, "favorites.json")
    var root by mutableStateOf<List<FavItem>>(emptyList())
        private set

    init {
        runCatching { if (file.exists()) root = normalize(decode(file.readText())) }
    }

    // MARK: Queries

    fun contains(v: Video) = first(root) { it.matches(v) } != null

    /** Folders as (id, "Parent / Child") for menus. */
    fun folders(): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        fun walk(items: List<FavItem>, prefix: String) {
            for (i in items) if (i.isFolder) {
                val path = if (prefix.isEmpty()) i.title else "$prefix / ${i.title}"
                out += i.id to path
                walk(i.children.orEmpty(), path)
            }
        }
        walk(root, "")
        return out
    }

    fun children(folderId: String?): List<FavItem> =
        if (folderId == null) root else first(root) { it.id == folderId }?.children.orEmpty()

    // MARK: Changes

    fun add(v: Video, folderId: String?) {
        if (contains(v)) return
        insert(FavItem.of(v), folderId)
    }

    fun remove(v: Video) = update { removeWhere(it) { i -> i.matches(v) } }

    fun newFolder(title: String, parentId: String?) = insert(FavItem.folder(title), parentId)

    fun rename(id: String, title: String) = update { map(it, id) { i -> i.copy(title = title) } }

    fun delete(id: String) = update { removeWhere(it) { i -> i.id == id } }

    /** Moves an item into a folder (null = top level). A folder cannot move into itself. */
    fun move(id: String, toFolderId: String?) {
        val item = first(root) { it.id == id } ?: return
        if (toFolderId != null && (toFolderId == id || first(item.children.orEmpty()) { it.id == toFolderId } != null)) return
        update { removeWhere(it) { i -> i.id == id } }
        insert(item, toFolderId)
    }

    private fun insert(item: FavItem, folderId: String?) = update { list ->
        if (folderId == null) list + item
        else map(list, folderId) { f -> f.copy(children = f.children.orEmpty() + item) }
    }

    /** Called after every local change (sync uploads it). */
    var onChange: (() -> Unit)? = null

    private fun update(change: (List<FavItem>) -> List<FavItem>) {
        root = normalize(change(root))
        save()
        onChange?.invoke()
    }

    /** Replaces everything with a file from sync; does not call [onChange]. */
    fun replaceAll(text: String) {
        root = normalize(decode(text))
        save()
    }

    private fun save() {
        runCatching {
            val tmp = File(file.parentFile, "favorites.json.tmp")
            tmp.writeText(encode(root))
            tmp.renameTo(file)
        }
    }

    // MARK: Import / export

    fun exportText(): String = encode(root)

    /** Merges a file: folders with the same name are merged, duplicates skipped. Returns how many were added. */
    fun importText(text: String): Int {
        val incoming = decode(text)
        var added = 0
        fun merge(src: List<FavItem>, into: List<FavItem>): List<FavItem> {
            val list = into.toMutableList()
            for (item in src) {
                if (item.isFolder) {
                    val idx = list.indexOfFirst { it.isFolder && it.title == item.title }
                    if (idx >= 0) list[idx] = list[idx].copy(children = merge(item.children.orEmpty(), list[idx].children.orEmpty()))
                    else { list += item; added += item.leafCount }
                } else if (first(root) { it.kind == item.kind && it.ytID == item.ytID } == null &&
                    list.none { it.kind == item.kind && it.ytID == item.ytID }) {
                    list += item; added++
                }
            }
            return list
        }
        update { merge(incoming, it) }
        return added
    }

    companion object {
        private fun first(items: List<FavItem>, pred: (FavItem) -> Boolean): FavItem? {
            for (i in items) {
                if (pred(i)) return i
                if (i.isFolder) first(i.children.orEmpty(), pred)?.let { return it }
            }
            return null
        }

        private fun removeWhere(items: List<FavItem>, pred: (FavItem) -> Boolean): List<FavItem> =
            items.filterNot(pred).map { if (it.isFolder) it.copy(children = removeWhere(it.children.orEmpty(), pred)) else it }

        private fun map(items: List<FavItem>, id: String, f: (FavItem) -> FavItem): List<FavItem> =
            items.map {
                when {
                    it.id == id -> f(it)
                    it.isFolder -> it.copy(children = map(it.children.orEmpty(), id, f))
                    else -> it
                }
            }

        /** Folders always first; otherwise the stored order is kept. */
        private fun normalize(items: List<FavItem>): List<FavItem> =
            items.map { if (it.isFolder) it.copy(children = normalize(it.children.orEmpty())) else it }
                .sortedBy { if (it.isFolder) 0 else 1 }

        // Swift's JSONEncoder .iso8601: "2026-12-18T09:56:00Z"
        private fun fmt() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

        private fun parseDate(s: String?): Date {
            if (s == null) return Date()
            for (p in listOf("yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ssXXX")) {
                runCatching {
                    return SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)!!
                }
            }
            return Date()
        }

        fun decode(text: String): List<FavItem> {
            val obj = JSONObject(text)
            return parseItems(obj.getJSONArray("items"))
        }

        private fun parseItems(arr: JSONArray): List<FavItem> = (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            val kind = o.optString("kind").ifEmpty { return@mapNotNull null }
            FavItem(
                id = o.optString("id").ifEmpty { UUID.randomUUID().toString().uppercase() },
                kind = kind,
                title = o.optString("title"),
                ytID = o.str("ytID"),
                channel = o.str("channel"),
                channelID = o.str("channelID"),
                duration = if (o.has("duration") && !o.isNull("duration")) o.optInt("duration") else null,
                frameVideoID = o.str("frameVideoID"),
                avatar = o.str("avatar"),
                children = o.optJSONArray("children")?.let(::parseItems) ?: if (kind == "folder") emptyList() else null,
                added = parseDate(o.str("added")),
            )
        }

        private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) optString(k) else null

        /** Pretty-printed, keys sorted, nil values left out — like the Mac app's encoder. */
        fun encode(items: List<FavItem>): String {
            val sb = StringBuilder("{\n  \"app\" : \"ClearTube\",\n  \"items\" : ")
            writeList(sb, items, "  ", fmt())
            sb.append(",\n  \"version\" : 1\n}")
            return sb.toString()
        }

        private fun q(s: String) = JSONObject.quote(s)

        private fun writeList(sb: StringBuilder, list: List<FavItem>, ind: String, f: SimpleDateFormat) {
            if (list.isEmpty()) { sb.append("[\n\n").append(ind).append("]"); return }
            sb.append("[\n")
            list.forEachIndexed { n, i ->
                writeItem(sb, i, "$ind  ", f)
                sb.append(if (n < list.size - 1) ",\n" else "\n")
            }
            sb.append(ind).append("]")
        }

        private fun writeItem(sb: StringBuilder, i: FavItem, ind: String, f: SimpleDateFormat) {
            val fields = sortedMapOf<String, String>()
            fields["added"] = q(f.format(i.added))
            i.avatar?.let { fields["avatar"] = q(it) }
            i.channel?.let { fields["channel"] = q(it) }
            i.channelID?.let { fields["channelID"] = q(it) }
            i.duration?.let { fields["duration"] = it.toString() }
            i.frameVideoID?.let { fields["frameVideoID"] = q(it) }
            fields["id"] = q(i.id)
            fields["kind"] = q(i.kind)
            fields["title"] = q(i.title)
            i.ytID?.let { fields["ytID"] = q(it) }
            if (i.children != null) fields["children"] = ""
            sb.append(ind).append("{\n")
            val keys = fields.keys.toList()
            keys.forEachIndexed { n, k ->
                sb.append(ind).append("  ").append(q(k)).append(" : ")
                if (k == "children") writeList(sb, i.children.orEmpty(), "$ind  ", f) else sb.append(fields[k])
                sb.append(if (n < keys.size - 1) ",\n" else "\n")
            }
            sb.append(ind).append("}")
        }
    }
}
