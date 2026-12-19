package com.cleartube

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.MultiInfoItemsCollector
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeChannelInfoItemExtractor
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeMixOrPlaylistLockupInfoItemExtractor
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubePlaylistInfoItemExtractor
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamInfoItemExtractor
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamInfoItemLockupExtractor
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.MediaFormat
import java.security.MessageDigest

enum class ResultKind { VIDEO, SHORT, PLAYLIST, CHANNEL }

/** A search/list result. `id` is the video id, playlist id or channel id (UC… or @handle). */
data class Video(
    val id: String,
    val kind: ResultKind,
    val title: String,
    val channel: String = "",
    val channelID: String? = null,
    val duration: Int? = null,
    val views: Long? = null,
    val frameVideoID: String? = null,
    val avatar: String? = null,
) {
    /** YouTube's auto-generated frame, never the uploader's custom thumbnail. */
    val thumbnail: String?
        get() = when (kind) {
            ResultKind.VIDEO, ResultKind.SHORT -> frame(id)
            ResultKind.PLAYLIST -> frameVideoID?.let(::frame)
            ResultKind.CHANNEL -> avatar
        }

    val url: String
        get() = when (kind) {
            ResultKind.VIDEO, ResultKind.SHORT -> "https://www.youtube.com/watch?v=$id"
            ResultKind.PLAYLIST -> "https://www.youtube.com/playlist?list=$id"
            ResultKind.CHANNEL -> YouTube.channelUrl(id)
        }

    companion object {
        fun frame(videoId: String) = "https://i.ytimg.com/vi/$videoId/mq2.jpg"
    }
}

class ResultPage(val items: List<Video>, val next: Any?)

class Comment(val author: String, val text: String, val likes: Int, val date: String?, val pinned: Boolean)

class Segment(val start: Double, val end: Double)

/** What the player needs for one video, fetched right before playback (stream URLs expire). */
class Resolved(
    val info: StreamInfo,
    val fetchedAt: Long = System.currentTimeMillis(),
) {
    val hls: String? get() = info.hlsUrl?.takeIf { it.isNotEmpty() }
    val isFresh get() = System.currentTimeMillis() - fetchedAt < 60 * 60 * 1000L

    /** Best muxed progressive stream, used only when there is no HLS manifest. */
    val progressive: String?
        get() = info.videoStreams
            .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && !it.isVideoOnly }
            .maxByOrNull { it.height }?.content

    /** Video-only stream up to 1080p for playback; H.264 mp4 first, then the rest. */
    val videoOnly: org.schabi.newpipe.extractor.stream.VideoStream?
        get() = info.videoOnlyStreams
            .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.height in 1..1080 }
            .sortedWith(compareByDescending<org.schabi.newpipe.extractor.stream.VideoStream> { it.height }
                .thenByDescending { it.format == MediaFormat.MPEG_4 }
                .thenByDescending { it.fps })
            .firstOrNull()

    /** Original-language m4a audio, highest bitrate (downloaded as-is). */
    val m4a: AudioStream?
        get() = info.audioStreams
            .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.format == MediaFormat.M4A }
            .sortedWith(compareByDescending<AudioStream> {
                it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL
            }.thenByDescending { it.averageBitrate })
            .firstOrNull()
}

object YouTube {
    private val service get() = ServiceList.YouTube

    fun channelUrl(id: String) =
        if (id.startsWith("@")) "https://www.youtube.com/$id" else "https://www.youtube.com/channel/$id"

    fun channelIdFromUrl(url: String?): String? {
        if (url == null) return null
        Regex("/channel/([\\w-]+)").find(url)?.let { return it.groupValues[1] }
        Regex("/(@[^/?#]+)").find(url)?.let { return it.groupValues[1] }
        return null
    }

    private fun videoIdFromUrl(url: String): String? =
        Regex("(?:v=|/shorts/|youtu\\.be/)([\\w-]{11})").find(url)?.groupValues?.get(1)

    private fun playlistIdFromUrl(url: String): String? =
        Regex("list=([\\w-]+)").find(url)?.groupValues?.get(1)

    private fun videoIdFromThumb(url: String?): String? =
        url?.let { Regex("/vi(?:_webp)?/([\\w-]{11})/").find(it)?.groupValues?.get(1) }

    fun toVideo(item: InfoItem, channelName: String? = null, channelId: String? = null): Video? = when (item) {
        is StreamInfoItem -> videoIdFromUrl(item.url)?.let { id ->
            Video(
                id = id,
                kind = if (item.isShortFormContent || item.url.contains("/shorts/")) ResultKind.SHORT else ResultKind.VIDEO,
                title = item.name,
                channel = item.uploaderName?.takeIf { it.isNotEmpty() } ?: channelName.orEmpty(),
                channelID = channelIdFromUrl(item.uploaderUrl) ?: channelId,
                duration = item.duration.takeIf { it > 0 }?.toInt(),
                views = item.viewCount.takeIf { it >= 0 },
            )
        }
        is PlaylistInfoItem -> playlistIdFromUrl(item.url)?.let { id ->
            Video(
                id = id, kind = ResultKind.PLAYLIST, title = item.name,
                channel = item.uploaderName.orEmpty(), channelID = channelIdFromUrl(item.uploaderUrl),
                frameVideoID = item.thumbnails.firstNotNullOfOrNull { videoIdFromThumb(it.url) },
            )
        }
        is ChannelInfoItem -> channelIdFromUrl(item.url)?.let { id ->
            Video(
                id = id, kind = ResultKind.CHANNEL, title = item.name, channel = item.name, channelID = id,
                avatar = item.thumbnails.maxByOrNull { it.width }?.url?.let(::fixUrl),
            )
        }
        else -> null
    }

    private fun fixUrl(u: String) = if (u.startsWith("//")) "https:$u" else u

    // ---------------------------------------------------------------- Top in Korea

    /** Top-viewed videos in Korea (KR kiosk/charts, falling back to KR popular search). */
    suspend fun topKorea(): List<Video> = withContext(Dispatchers.IO) {
        val kr = ContentCountry("KR")
        val loc = Localization("ko", "KR")
        val found = ArrayList<Video>()

        runCatching {
            val kiosks = service.kioskList
            val defaultId = kiosks.defaultKioskId
            val ids = buildList {
                if (defaultId != null) add(defaultId)
                addAll(kiosks.availableKiosks.filter { it != defaultId })
            }
            for (id in ids) {
                val items = runCatching {
                    val ext = kiosks.getExtractorById(id, null)
                    ext.forceContentCountry(kr)
                    ext.forceLocalization(loc)
                    ext.fetchPage()
                    ext.initialPage.items.mapNotNull { toVideo(it) }
                }.getOrDefault(emptyList())
                found += items
                if (id == defaultId && found.size >= 15) break
                if (found.size >= 40) break
            }
        }

        if (found.isEmpty()) {
            val sp = SearchFilters.params(setOf("Type|Videos", "Upload date|This week", "Prioritize|Popularity"))
            val page = search("한국", sp, "KR")
            found += page.items.filter { it.kind == ResultKind.VIDEO || it.kind == ResultKind.SHORT }
        }

        found.distinctBy { it.id }
            .sortedByDescending { it.views ?: -1L }
    }

    // ---------------------------------------------------------------- Search

    /**
     * Search with YouTube's own `sp` filter code. NewPipeExtractor only sends fixed codes for
     * all/videos/channels/playlists, so the request is built here and parsed with its item extractors.
     */
    suspend fun search(query: String, sp: String?, region: String?, continuation: String? = null): ResultPage =
        withContext(Dispatchers.IO) {
            val loc = NewPipe.getPreferredLocalization()
            val country = region?.let { ContentCountry(it) } ?: NewPipe.getPreferredContentCountry()
            val builder = YoutubeParsingHelper.prepareDesktopJsonBuilder(loc, country)
            if (continuation != null) {
                builder.value("continuation", continuation)
            } else {
                builder.value("query", query)
                if (sp != null) builder.value("params", sp)
            }
            val body = JsonWriter.string(builder.done()).toByteArray()
            val json = YoutubeParsingHelper.getJsonPostResponse("search", body, loc)

            val sections: JsonArray = if (continuation == null) {
                json.getObject("contents").getObject("twoColumnSearchResultsRenderer")
                    .getObject("primaryContents").getObject("sectionListRenderer").getArray("contents")
            } else {
                json.getArray("onResponseReceivedCommands").getObject(0)
                    .getObject("appendContinuationItemsAction").getArray("continuationItems")
            }

            val out = ArrayList<Video>()
            var next: String? = null
            val collector = MultiInfoItemsCollector(service.serviceId)
            val parser = service.getTimeAgoParser(loc)
            for (s in sections) {
                val section = s as? JsonObject ?: continue
                if (section.has("itemSectionRenderer")) {
                    for (c in section.getObject("itemSectionRenderer").getArray("contents")) {
                        val item = c as? JsonObject ?: continue
                        collectItem(item, collector, parser, out)
                    }
                } else if (section.has("continuationItemRenderer")) {
                    next = section.getObject("continuationItemRenderer").getObject("continuationEndpoint")
                        .getObject("continuationCommand").getString("token")
                }
            }
            ResultPage(out.distinctBy { it.kind to it.id }, next)
        }

    private fun collectItem(
        item: JsonObject,
        collector: MultiInfoItemsCollector,
        parser: org.schabi.newpipe.extractor.localization.TimeAgoParser,
        out: MutableList<Video>,
    ) {
        fun commit(e: org.schabi.newpipe.extractor.InfoItemExtractor) {
            collector.reset()
            collector.commit(e)
            collector.getItems().firstOrNull()?.let(::toVideo)?.let(out::add)
        }
        when {
            item.has("videoRenderer") -> commit(YoutubeStreamInfoItemExtractor(item.getObject("videoRenderer"), parser))
            item.has("channelRenderer") -> commit(YoutubeChannelInfoItemExtractor(item.getObject("channelRenderer")))
            item.has("playlistRenderer") -> commit(YoutubePlaylistInfoItemExtractor(item.getObject("playlistRenderer")))
            item.has("lockupViewModel") -> {
                val lockup = item.getObject("lockupViewModel")
                when (lockup.getString("contentType")) {
                    "LOCKUP_CONTENT_TYPE_PLAYLIST", "LOCKUP_CONTENT_TYPE_PODCAST" ->
                        commit(YoutubeMixOrPlaylistLockupInfoItemExtractor(lockup))
                    "LOCKUP_CONTENT_TYPE_VIDEO" -> commit(YoutubeStreamInfoItemLockupExtractor(lockup, parser))
                }
            }
            else -> findShorts(item, out, 0)   // shorts shelves / Shorts filter results
        }
    }

    /** Shorts come as shortsLockupViewModel or reelItemRenderer, possibly nested in shelves. */
    private fun findShorts(obj: JsonObject, out: MutableList<Video>, depth: Int) {
        if (depth > 8) return
        for ((k, v) in obj) {
            when {
                k == "shortsLockupViewModel" && v is JsonObject -> {
                    val id = v.getObject("onTap").getObject("innertubeCommand").getObject("reelWatchEndpoint")
                        .getString("videoId")
                    val title = v.getObject("overlayMetadata").getObject("primaryText").getString("content")
                        ?: v.getString("accessibilityText")
                    if (id != null && title != null) out += Video(id, ResultKind.SHORT, title)
                }
                k == "reelItemRenderer" && v is JsonObject -> {
                    val id = v.getString("videoId")
                    val title = v.getObject("headline").getString("simpleText")
                    if (id != null && title != null) out += Video(id, ResultKind.SHORT, title)
                }
                v is JsonObject -> findShorts(v, out, depth + 1)
                v is JsonArray -> v.forEach { if (it is JsonObject) findShorts(it, out, depth + 1) }
            }
        }
    }

    // ---------------------------------------------------------------- Channel / playlist

    suspend fun channel(id: String, next: Any?): ResultPage = withContext(Dispatchers.IO) {
        if (next is ChannelPage) {
            val more = ChannelTabInfo.getMoreItems(service, next.tab, next.page)
            return@withContext ResultPage(more.items.mapNotNull { toVideo(it, next.name, id) },
                more.nextPage?.let { ChannelPage(next.tab, it, next.name) })
        }
        val info = ChannelInfo.getInfo(service, channelUrl(id))
        val tab: ListLinkHandler = info.tabs.firstOrNull { ChannelTabs.VIDEOS in it.contentFilters }
            ?: return@withContext ResultPage(emptyList(), null)
        val tabInfo = ChannelTabInfo.getInfo(service, tab)
        ResultPage(tabInfo.relatedItems.mapNotNull { toVideo(it, info.name, id) },
            tabInfo.nextPage?.let { ChannelPage(tab, it, info.name) })
    }

    private class ChannelPage(val tab: ListLinkHandler, val page: Page, val name: String)

    suspend fun playlist(id: String, next: Any?): ResultPage = withContext(Dispatchers.IO) {
        val url = "https://www.youtube.com/playlist?list=$id"
        if (next is Page) {
            val more = PlaylistInfo.getMoreItems(service, url, next)
            return@withContext ResultPage(more.items.mapNotNull { toVideo(it) }, more.nextPage)
        }
        val info = PlaylistInfo.getInfo(service, url)
        ResultPage(info.relatedItems.mapNotNull { toVideo(it) }, info.nextPage)
    }

    // ---------------------------------------------------------------- Playback, comments, SponsorBlock

    suspend fun resolve(videoId: String): Resolved = withContext(Dispatchers.IO) {
        Resolved(StreamInfo.getInfo(service, "https://www.youtube.com/watch?v=$videoId"))
    }

    suspend fun comments(videoId: String): List<Comment> = withContext(Dispatchers.IO) {
        val info = CommentsInfo.getInfo(service, "https://www.youtube.com/watch?v=$videoId")
        info.relatedItems.map {
            Comment(it.uploaderName.orEmpty(), it.commentText?.content.orEmpty().let(::stripHtml),
                it.likeCount, it.textualUploadDate, it.isPinned)
        }
    }

    private fun stripHtml(s: String): String =
        android.text.Html.fromHtml(s, android.text.Html.FROM_HTML_MODE_COMPACT).toString().trim()

    /** Hash prefix lookup keeps the watched video private. */
    suspend fun sponsorSegments(videoId: String, categories: List<String>): List<Segment> =
        withContext(Dispatchers.IO) {
            if (categories.isEmpty()) return@withContext emptyList()
            val hash = MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray())
                .joinToString("") { "%02x".format(it) }.take(4)
            val cats = categories.joinToString(",") { "\"$it\"" }
            val url = okhttp3.HttpUrl.Builder().scheme("https").host("sponsor.ajay.app")
                .addPathSegments("api/skipSegments/$hash").addQueryParameter("categories", "[$cats]").build()
            val text = runCatching {
                Net.client.newCall(okhttp3.Request.Builder().url(url).build()).execute().use {
                    if (it.isSuccessful) it.body?.string() else null
                }
            }.getOrNull() ?: return@withContext emptyList()
            val arr = JsonParser.array().from(text)
            arr.filterIsInstance<JsonObject>().firstOrNull { it.getString("videoID") == videoId }
                ?.getArray("segments")?.filterIsInstance<JsonObject>()
                ?.mapNotNull { s ->
                    val seg = s.getArray("segment")
                    if (seg.size < 2) null else Segment(seg.getDouble(0), seg.getDouble(1))
                }
                ?.sortedBy { it.start }
                ?: emptyList()
        }
}
