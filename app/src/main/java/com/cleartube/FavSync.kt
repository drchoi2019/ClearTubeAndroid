package com.cleartube

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Favorites shared with the Mac app through one file in a private GitHub repository.
 * Last save wins: a local change always overwrites the remote file; a remote change
 * (new sha) replaces local favorites when nothing local is waiting to be pushed.
 * The first sync on this phone takes the remote file (after backing up the local one).
 */
class FavSync(private val context: Context, private val store: FavoritesStore) {
    companion object {
        const val REPO = "drchoi2019/apps-data"
        const val PATH = "cleartube/favorites.json"
        private const val API = "https://api.github.com/repos/$REPO/contents/$PATH"
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }

    class HttpError(val code: Int, msg: String) : Exception("GitHub $code: $msg")

    private val prefs = context.getSharedPreferences("favSync", Context.MODE_PRIVATE)

    val token: String? get() = prefs.getString("token", null)
    private var remoteSha: String?
        get() = prefs.getString("sha", null)
        set(v) { prefs.edit().putString("sha", v).apply() }
    private var dirty: Boolean
        get() = prefs.getBoolean("dirty", false)
        set(v) { prefs.edit().putBoolean("dirty", v).apply() }

    fun saveToken(t: String?) {
        prefs.edit().putString("token", t).remove("sha").remove("dirty").apply()
    }

    fun markDirty() { if (token != null) dirty = true }

    /** Pushes pending local changes, otherwise pulls a newer remote file. Returns a status line. */
    suspend fun sync(): String = withContext(Dispatchers.IO) {
        val t = token ?: return@withContext "Not connected"
        if (dirty && remoteSha != null) {
            push(t)
            return@withContext "Uploaded"
        }
        val remote = get(t)
        when {
            remote == null -> { push(t); "Uploaded" }
            remote.first == remoteSha -> "Up to date"
            else -> {
                if (remoteSha == null) backupLocal()
                withContext(Dispatchers.Main) { store.replaceAll(remote.second) }
                remoteSha = remote.first
                dirty = false
                "Downloaded"
            }
        }
    }

    /** Checks the token can write the repository. */
    suspend fun canPush(t: String): Boolean = withContext(Dispatchers.IO) {
        val o = JSONObject(call(t, Request.Builder().url("https://api.github.com/repos/$REPO")))
        o.optJSONObject("permissions")?.optBoolean("push") == true
    }

    private fun push(t: String) {
        val text = store.exportText()
        val sha = try {
            put(t, text, remoteSha)
        } catch (e: HttpError) {
            // Someone else saved since our last sync: last save wins, so overwrite.
            if (e.code != 409 && e.code != 422) throw e
            put(t, text, get(t)?.first)
        }
        remoteSha = sha
        dirty = false
    }

    private fun get(t: String): Pair<String, String>? = try {
        val o = JSONObject(call(t, Request.Builder().url("$API?ref=main")))
        o.getString("sha") to String(Base64.decode(o.optString("content"), Base64.DEFAULT))
    } catch (e: HttpError) {
        if (e.code == 404) null else throw e
    }

    private fun put(t: String, text: String, sha: String?): String {
        val body = JSONObject()
            .put("message", "Update favorites (Android)")
            .put("content", Base64.encodeToString(text.toByteArray(), Base64.NO_WRAP))
            .put("branch", "main")
        if (sha != null) body.put("sha", sha)
        val o = JSONObject(call(t, Request.Builder().url(API).put(body.toString().toRequestBody(JSON))))
        return o.getJSONObject("content").getString("sha")
    }

    private fun call(t: String, b: Request.Builder): String {
        val req = b.header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("Authorization", "Bearer $t")
            .header("Cache-Control", "no-cache")
            .build()
        Net.client.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = runCatching { JSONObject(text).optString("message") }.getOrNull().orEmpty()
                throw HttpError(r.code, msg.ifEmpty { text.take(200) })
            }
            return text
        }
    }

    private fun backupLocal() {
        val src = File(context.filesDir, "favorites.json")
        if (!src.exists()) return
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        runCatching { src.copyTo(File(context.filesDir, "favorites.backup-$stamp.json")) }
    }
}
