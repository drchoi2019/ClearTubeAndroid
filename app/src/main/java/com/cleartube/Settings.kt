package com.cleartube

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Small settings in SharedPreferences, mirrored into Compose state. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var dark by mutableStateOf(prefs.getBoolean("dark", false))
        private set
    var autoplay by mutableStateOf(prefs.getBoolean("autoplay", false))
        private set
    /** Audio mode: play only the m4a stream (no video). */
    var audioOnly by mutableStateOf(prefs.getBoolean("audioOnly", false))
        private set
    var sponsorBlock by mutableStateOf(prefs.getBoolean("sponsorBlockEnabled", true))
        private set
    var skipSponsor by mutableStateOf(prefs.getBoolean("skipSponsor", true))
        private set
    var skipSelfPromo by mutableStateOf(prefs.getBoolean("skipSelfPromo", true))
        private set
    var skipInteraction by mutableStateOf(prefs.getBoolean("skipInteraction", true))
        private set
    /** Video cache size in GB; applied on next launch. */
    var videoCacheGB by mutableStateOf(prefs.getInt("videoCacheGB", 4))
        private set
    /** Double-tap seek step in seconds. */
    var seekStep by mutableStateOf(prefs.getInt("seekStep", 10))
        private set
    /** Left/right player gesture zone width as a percentage (each side). */
    var sideZonePercent by mutableStateOf(prefs.getInt("sideZonePercent", 25))
        private set
    /** Google Drive authorized: every audio download is also uploaded to Drive › _음악 › ClearTube. */
    var driveConnected by mutableStateOf(prefs.getBoolean("driveConnected", false))
        private set

    fun saveDark(v: Boolean) { dark = v; prefs.edit().putBoolean("dark", v).apply() }
    fun saveAutoplay(v: Boolean) { autoplay = v; prefs.edit().putBoolean("autoplay", v).apply() }
    fun saveAudioOnly(v: Boolean) { audioOnly = v; prefs.edit().putBoolean("audioOnly", v).apply() }
    fun saveSponsorBlock(v: Boolean) { sponsorBlock = v; prefs.edit().putBoolean("sponsorBlockEnabled", v).apply() }
    fun saveSkipSponsor(v: Boolean) { skipSponsor = v; prefs.edit().putBoolean("skipSponsor", v).apply() }
    fun saveSkipSelfPromo(v: Boolean) { skipSelfPromo = v; prefs.edit().putBoolean("skipSelfPromo", v).apply() }
    fun saveSkipInteraction(v: Boolean) { skipInteraction = v; prefs.edit().putBoolean("skipInteraction", v).apply() }
    fun saveVideoCacheGB(v: Int) { videoCacheGB = v; prefs.edit().putInt("videoCacheGB", v).apply() }
    fun saveSeekStep(v: Int) { seekStep = v; prefs.edit().putInt("seekStep", v).apply() }
    fun saveSideZonePercent(v: Int) { sideZonePercent = v; prefs.edit().putInt("sideZonePercent", v).apply() }
    fun saveDriveConnected(v: Boolean) {
        driveConnected = v
        prefs.edit().putBoolean("driveConnected", v).remove(GoogleDrive.FOLDER_KEY).apply()
    }

    val sponsorCategories: List<String>
        get() = if (!sponsorBlock) emptyList() else buildList {
            if (skipSponsor) add("sponsor")
            if (skipSelfPromo) add("selfpromo")
            if (skipInteraction) add("interaction")
        }

    companion object {
        /** Read before the cache is built (cache size is fixed for the process). */
        fun videoCacheBytes(context: Context): Long =
            context.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("videoCacheGB", 4) * 1024L * 1024 * 1024
    }
}
