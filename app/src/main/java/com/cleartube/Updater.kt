package com.cleartube

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Self-update from GitHub Releases. CI publishes tag "v<versionCode>" with one .apk asset,
 * signed with the same key as local builds, so it installs over the current app.
 */
object Updater {
    const val REPO = "drchoi2019/ClearTubeAndroid"
    private const val CHECK_EVERY_MS = 24 * 60 * 60 * 1000L

    data class Release(val code: Long, val apkUrl: String)

    fun installedCode(context: Context): Long =
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

    fun installedName(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    /** True once a day; marks the check as done. */
    fun autoCheckDue(context: Context): Boolean {
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("lastUpdateCheck", 0) < CHECK_EVERY_MS) return false
        prefs.edit().putLong("lastUpdateCheck", now).apply()
        return true
    }

    /** The latest release if it is newer than the installed app, else null. */
    suspend fun newer(context: Context): Release? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        val o = Net.client.newCall(req).execute().use { r ->
            if (r.code == 404) return@withContext null
            if (!r.isSuccessful) error("GitHub ${r.code}")
            JSONObject(r.body!!.string())
        }
        val code = o.optString("tag_name").removePrefix("v").toLongOrNull() ?: return@withContext null
        val assets = o.optJSONArray("assets") ?: return@withContext null
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk") } ?: return@withContext null
        if (code > installedCode(context)) Release(code, apk.getString("browser_download_url")) else null
    }

    suspend fun download(context: Context, release: Release): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "ClearTube-${release.code}.apk")
        Net.client.newCall(Request.Builder().url(release.apkUrl).build()).execute().use { r ->
            if (!r.isSuccessful) error("Download failed (${r.code})")
            file.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
        }
        file
    }

    /** Opens the system installer. Returns false if the user must first allow installs from this app. */
    fun install(context: Context, file: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return true
    }
}
