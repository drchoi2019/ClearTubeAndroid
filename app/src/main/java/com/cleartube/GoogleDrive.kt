package com.cleartube

import android.content.Context
import android.net.Uri
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Uploads finished audio to Google Drive › _음악 › ClearTube.
 * Full `drive` scope is needed to find the existing "_음악" folder (drive.file only sees files the app made).
 * Needs an Android OAuth client (package com.cleartube + debug keystore SHA-1) in the owner's Cloud project.
 */
object GoogleDrive {
    const val SCOPE_DRIVE = "https://www.googleapis.com/auth/drive"
    const val PARENT_NAME = "_음악"
    const val FOLDER_NAME = "ClearTube"
    const val PATH_LABEL = "$PARENT_NAME/$FOLDER_NAME"
    private const val FOLDER_MIME = "application/vnd.google-apps.folder"
    /** v2: the v1 cache could point at a duplicate "_음악" made before the NFD fix. */
    const val FOLDER_KEY = "driveFolderId2"
    private val JSON = "application/json; charset=UTF-8".toMediaType()

    class NeedsConsentException : Exception("Connect Google Drive in Settings")

    fun request(): AuthorizationRequest =
        AuthorizationRequest.Builder().setRequestedScopes(listOf(Scope(SCOPE_DRIVE))).build()

    /** Access token without UI; throws NeedsConsentException when the user has to approve first. */
    suspend fun token(context: Context): String = suspendCancellableCoroutine { cont ->
        Identity.getAuthorizationClient(context.applicationContext).authorize(request())
            .addOnSuccessListener { r ->
                val t = r.accessToken
                when {
                    r.hasResolution() -> cont.resumeWithException(NeedsConsentException())
                    t.isNullOrEmpty() -> cont.resumeWithException(Exception("No access token"))
                    else -> cont.resume(t)
                }
            }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    /** Uploads one file (resumable upload, streamed from the content uri). */
    suspend fun upload(context: Context, uri: Uri, name: String, size: Long, mime: String = "audio/mp4") =
        withContext(Dispatchers.IO) {
            val token = token(context)
            val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            val folder = prefs.getString(FOLDER_KEY, null)?.takeIf { exists(token, it) }
                ?: targetFolder(token).also { prefs.edit().putString(FOLDER_KEY, it).apply() }

            val meta = JSONObject().put("name", name).put("parents", JSONArray().put(folder)).toString()
            val start = Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id")
                .header("Authorization", "Bearer $token")
                .header("X-Upload-Content-Type", mime)
                .header("X-Upload-Content-Length", size.toString())
                .post(meta.toRequestBody(JSON))
                .build()
            val session = Net.client.newCall(start).execute().use { r ->
                if (!r.isSuccessful) error("Drive ${r.code}: ${r.body?.string()?.take(200)}")
                r.header("Location") ?: error("Drive gave no upload URL")
            }

            val body = object : RequestBody() {
                override fun contentType(): MediaType = mime.toMediaType()
                override fun contentLength() = size
                override fun writeTo(sink: BufferedSink) {
                    context.contentResolver.openInputStream(uri)!!.source().use { sink.writeAll(it) }
                }
            }
            val put = Request.Builder().url(session).header("Authorization", "Bearer $token").put(body).build()
            Net.client.newBuilder().writeTimeout(10, java.util.concurrent.TimeUnit.MINUTES).build()
                .newCall(put).execute().use { r ->
                    if (!r.isSuccessful) error("Drive ${r.code}: ${r.body?.string()?.take(200)}")
                }
        }

    /** _음악 (anywhere in My Drive; created at the top if missing) › ClearTube (created if missing). */
    private fun targetFolder(token: String): String {
        val parent = findFolder(token, PARENT_NAME, null) ?: createFolder(token, PARENT_NAME, null)
        return findFolder(token, FOLDER_NAME, parent) ?: createFolder(token, FOLDER_NAME, parent)
    }

    /**
     * Names made on a Mac are stored decomposed (NFD: "_음악" as separate jamo), names typed on Android are NFC.
     * They look the same but differ, so both forms are searched; the oldest folder wins (the owner's original).
     */
    private fun findFolder(token: String, name: String, parent: String?): String? {
        val forms = setOf(Normalizer.normalize(name, Normalizer.Form.NFC), Normalizer.normalize(name, Normalizer.Form.NFD))
        val names = forms.joinToString(" or ") { "name = '${it.replace("'", "\\'")}'" }
        var q = "($names) and mimeType = '$FOLDER_MIME' and trashed = false"
        if (parent != null) q += " and '$parent' in parents"
        val url = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("fields", "files(id,name)")
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("orderBy", "createdTime")
            .addQueryParameter("pageSize", "10")
            .build()
        val text = call(Request.Builder().url(url).header("Authorization", "Bearer $token").build())
        val files = JSONObject(text).optJSONArray("files") ?: return null
        return if (files.length() > 0) files.getJSONObject(0).getString("id") else null
    }

    private fun createFolder(token: String, name: String, parent: String?): String {
        val meta = JSONObject().put("name", name).put("mimeType", FOLDER_MIME)
        if (parent != null) meta.put("parents", JSONArray().put(parent))
        val text = call(Request.Builder().url("https://www.googleapis.com/drive/v3/files?fields=id")
            .header("Authorization", "Bearer $token").post(meta.toString().toRequestBody(JSON)).build())
        return JSONObject(text).getString("id")
    }

    private fun exists(token: String, id: String): Boolean = runCatching {
        val text = call(Request.Builder().url("https://www.googleapis.com/drive/v3/files/$id?fields=trashed")
            .header("Authorization", "Bearer $token").build())
        !JSONObject(text).optBoolean("trashed")
    }.getOrDefault(false)

    private fun call(req: Request): String = Net.client.newCall(req).execute().use { r ->
        val text = r.body?.string().orEmpty()
        if (!r.isSuccessful) error("Drive ${r.code}: ${text.take(200)}")
        text
    }
}
