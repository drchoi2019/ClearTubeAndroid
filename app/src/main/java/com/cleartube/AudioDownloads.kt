package com.cleartube

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class DownloadItem(
    val videoId: String,
    val title: String,
    val status: String,          // Queued / Downloading / Done / Failed
    val progress: Float = 0f,
    val uri: String? = null,     // MediaStore uri (Music/ClearTube)
    val drive: String? = null,   // Drive upload status line
)

/**
 * Audio-only downloads: the original m4a stream, saved as-is to Music/ClearTube.
 * When Google Drive is connected (Settings), the file is also uploaded to Drive › _음악 › ClearTube.
 */
class AudioDownloads(private val context: Context, private val settings: AppSettings) {
    val items = mutableStateListOf<DownloadItem>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val file = File(context.filesDir, "downloads.json")

    init {
        runCatching {
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                items += DownloadItem(o.getString("videoId"), o.getString("title"),
                    o.getString("status").let { if (it == "Done") it else "Failed" }, 1f,
                    o.optString("uri").ifEmpty { null }, o.optString("drive").ifEmpty { null })
            }
        }
    }

    fun start(v: Video) {
        if (items.any { it.videoId == v.id && (it.status == "Downloading" || it.status == "Queued") }) return
        items.removeAll { it.videoId == v.id }
        items.add(0, DownloadItem(v.id, v.title, "Queued"))
        scope.launch {
            try {
                val resolved = YouTube.resolve(v.id)
                val audio = resolved.m4a ?: error("No m4a audio stream")
                val name = safeName(v.title) + ".m4a"
                val total = audio.itagItem?.contentLength?.takeIf { it > 0 }
                var size = 0L
                val uri = withContext(Dispatchers.IO) {
                    saveToMusic(name) { out ->
                        var last = -1f
                        size = downloadChunked(audio.content, total, out) { p ->
                            if (p - last >= 0.01f) { last = p; set(v.id) { it.copy(status = "Downloading", progress = p) } }
                        }
                    }
                }
                set(v.id) { it.copy(status = "Done", progress = 1f, uri = uri.toString()) }
                save()
                if (settings.driveConnected) uploadToDrive(v.id, uri, name, size)
            } catch (e: Throwable) {
                set(v.id) { it.copy(status = "Failed", drive = e.message) }
            }
            save()
        }
    }

    /** Upload again after a failure (or after connecting Drive later). */
    fun retryUpload(item: DownloadItem) {
        val uri = Uri.parse(item.uri ?: return)
        scope.launch {
            val (name, size) = withContext(Dispatchers.IO) { nameAndSize(uri) }
            uploadToDrive(item.videoId, uri, name ?: (safeName(item.title) + ".m4a"), size)
            save()
        }
    }

    private suspend fun uploadToDrive(id: String, uri: Uri, name: String, size: Long) {
        set(id) { it.copy(drive = "Uploading to Drive…") }
        val line = try {
            GoogleDrive.upload(context, uri, name, size)
            "Uploaded to Drive › ${GoogleDrive.PATH_LABEL}"
        } catch (e: Throwable) {
            "Upload failed: ${e.message}"
        }
        set(id) { it.copy(drive = line) }
    }

    private fun nameAndSize(uri: Uri): Pair<String?, Long> {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE),
            null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) to c.getLong(1)
        }
        return null to 0L
    }

    private fun DownloadItem.copy(
        status: String = this.status, progress: Float = this.progress,
        uri: String? = this.uri, drive: String? = this.drive,
    ) = DownloadItem(videoId, title, status, progress, uri, drive)

    private fun set(id: String, change: (DownloadItem) -> DownloadItem) {
        scope.launch(Dispatchers.Main.immediate) {
            val i = items.indexOfFirst { it.videoId == id }
            if (i >= 0) items[i] = change(items[i])
        }
    }

    fun remove(item: DownloadItem) {
        items.remove(item)
        save()
    }

    private fun save() {
        val arr = JSONArray()
        items.filter { it.status == "Done" || it.status == "Failed" }.forEach {
            arr.put(JSONObject().put("videoId", it.videoId).put("title", it.title).put("status", it.status)
                .put("uri", it.uri ?: "").put("drive", it.drive ?: ""))
        }
        runCatching { file.writeText(arr.toString()) }
    }

    /** Share sheet (e.g. "Save to Drive") for a finished file. */
    fun share(item: DownloadItem) {
        val uri = Uri.parse(item.uri ?: return)
        val send = Intent(Intent.ACTION_SEND).setType("audio/mp4").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, item.title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun safeName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ").trim().take(120).ifEmpty { "audio" }

    private fun saveToMusic(name: String, write: (java.io.OutputStream) -> Unit): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/ClearTube")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: error("Cannot create file in Music/ClearTube")
        try {
            resolver.openOutputStream(uri)!!.use(write)
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /**
     * googlevideo throttles one long request; fetch in 4 MB pieces with the `range` parameter
     * (the way NewPipe and yt-dlp do).
     */
    private fun downloadChunked(url: String, total: Long?, out: java.io.OutputStream, progress: (Float) -> Unit): Long {
        val chunk = 4L * 1024 * 1024
        var pos = 0L
        val buf = ByteArray(64 * 1024)
        while (true) {
            val end = pos + chunk - 1
            val req = okhttp3.Request.Builder()
                .url("$url&range=$pos-$end")
                .header("User-Agent", MediaCache.userAgent)
                .build()
            var got = 0L
            Net.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val input = resp.body!!.byteStream()
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    got += n
                    if (total != null) progress(((pos + got).toFloat() / total).coerceIn(0f, 1f))
                }
            }
            pos += got
            if (got < chunk || (total != null && pos >= total)) break
        }
        if (pos == 0L) error("Empty download")
        return pos
    }
}
