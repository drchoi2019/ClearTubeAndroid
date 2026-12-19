package com.cleartube

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Large on-disk cache for played video/audio (default 4 GB, LRU). It lives in files/, not cache/,
 * so Android does not trim it on its own; Settings › Clear cache empties it.
 */
@OptIn(UnstableApi::class)
object MediaCache {
    @Volatile private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(context.filesDir, "media_cache"),
            LeastRecentlyUsedCacheEvictor(AppSettings.videoCacheBytes(context)),
            StandaloneDatabaseProvider(context),
        ).also { cache = it }
    }

    /** visionOS stream URLs (what NewPipeExtractor 0.27 returns) want the visionOS user agent. */
    val userAgent: String by lazy { YoutubeParsingHelper.getVisionOsUserAgent(null) }

    fun httpFactory(): DefaultHttpDataSource.Factory = DefaultHttpDataSource.Factory()
        .setUserAgent(userAgent)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(20_000)
        .setReadTimeoutMs(30_000)

    fun dataSourceFactory(context: Context): CacheDataSource.Factory = CacheDataSource.Factory()
        .setCache(get(context))
        .setUpstreamDataSourceFactory(ResolvingDataSource.Factory(httpFactory(), ::youtubeRequest))
        .setCacheKeyFactory(ytKey)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    private val requestNumber = AtomicInteger(0)

    /**
     * Stream files (`videoplayback?…&itag=…`) are fetched the way NewPipe does for the visionOS client:
     * POST with a 2-byte body, normal Range header, and an increasing `rn` parameter.
     * HLS segment URLs (path style, no itag query) are left alone.
     */
    private fun youtubeRequest(spec: DataSpec): DataSpec {
        val uri = spec.uri
        if (uri.host?.endsWith("googlevideo.com") != true || uri.getQueryParameter("itag") == null) return spec
        return spec.buildUpon()
            .setUri(uri.buildUpon().appendQueryParameter("rn", requestNumber.incrementAndGet().toString()).build())
            .setHttpMethod(DataSpec.HTTP_METHOD_POST)
            .setHttpBody(byteArrayOf(0x78, 0))
            .build()
    }

    /**
     * googlevideo URLs carry signatures that change on every fetch. Key segments by the stable
     * parts (video hash `id`, `itag`, segment `sq`, `range`) so a replay hits the cache.
     */
    private val ytKey = CacheKeyFactory { spec ->
        spec.key ?: stableKey(spec.uri) ?: spec.uri.toString()
    }

    private fun stableKey(uri: Uri): String? {
        if (uri.host?.endsWith("googlevideo.com") != true || uri.host?.startsWith("manifest") == true) return null
        val params = HashMap<String, String>()
        val segs = uri.pathSegments
        val start = segs.indexOf("videoplayback")
        if (start >= 0) {
            var i = start + 1
            while (i + 1 < segs.size) { params[segs[i]] = segs[i + 1]; i += 2 }
        }
        for (name in uri.queryParameterNames) uri.getQueryParameter(name)?.let { params[name] = it }
        val id = params["id"] ?: return null
        val itag = params["itag"] ?: return null
        return "yt:$id:$itag:${params["sq"].orEmpty()}:${params["range"].orEmpty()}"
    }

    fun sizeBytes(context: Context): Long = runCatching { get(context).cacheSpace }.getOrDefault(0L)

    /** Removes everything cached (call with the player stopped). */
    fun clear(context: Context) {
        val c = get(context)
        for (key in c.keys.toList()) runCatching { c.removeResource(key) }
    }
}
