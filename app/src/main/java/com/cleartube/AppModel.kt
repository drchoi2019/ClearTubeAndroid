package com.cleartube

import android.app.Application
import androidx.media3.session.SessionToken
import androidx.media3.session.MediaController
import android.content.ComponentName
import androidx.annotation.OptIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab(val label: String, val icon: ImageVector) {
    SEARCH("Search", Icons.Filled.Search),
    FAVORITES("Favorites", Icons.Filled.Star),
    DOWNLOADS("Downloads", Icons.Filled.Download),
    COMMENTS("Comments", Icons.AutoMirrored.Filled.Comment),
}

/** A channel or playlist page opened on top of a tab's list. Back returns to the list as it was. */
class OpenedPage(val video: Video) {
    val items = mutableStateListOf<Video>()
    var next: Any? = null
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var started = false
    val listState = LazyListState()
}

sealed class SleepTimer {
    data class Minutes(val minutes: Int, val endsAt: Long) : SleepTimer()
    data object EndOfVideo : SleepTimer()
}

@OptIn(UnstableApi::class)
enum class VideoScale(val resizeMode: Int, val label: String) {
    FIT(AspectRatioFrameLayout.RESIZE_MODE_FIT, "Fit"),
    CROP(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, "Crop"),
    STRETCH(AspectRatioFrameLayout.RESIZE_MODE_FILL, "Stretch");

    fun next(): VideoScale = entries[(ordinal + 1) % entries.size]
}

@OptIn(UnstableApi::class)
class AppModel(app: Application) : AndroidViewModel(app) {
    val settings = AppSettings(app)
    val favorites = FavoritesStore(app)
    val favSync = FavSync(app, favorites)
    /** Last favorites sync result for Settings. */
    var favSyncStatus by mutableStateOf<String?>(null)
    private var favPushJob: Job? = null
    /** A newer release found by the update check; shows the update dialog. */
    var update by mutableStateOf<Updater.Release?>(null)
    var updating by mutableStateOf(false)
    val downloads = AudioDownloads(app, settings)

    var tab by mutableStateOf(AppTab.FAVORITES)

    // Search
    var query by mutableStateOf("")
    var filters by mutableStateOf<Set<String>>(emptySet())
    var language by mutableStateOf(SearchLanguage.ALL)
    val results = mutableStateListOf<Video>()
    private var searchNext: String? = null
    private var searchedQuery = ""
    var searching by mutableStateOf(false)
    var searchError by mutableStateOf<String?>(null)
    val searchListState = LazyListState()

    // Opened channel / playlist pages, per tab
    val pages = mutableStateMapOf<AppTab, List<OpenedPage>>()

    // Favorites: folder path (ids)
    var favPath by mutableStateOf<List<String>>(emptyList())
    val favListState = LazyListState()

    // Playback
    var current by mutableStateOf<Video?>(null)
        private set
    var playTrigger by mutableIntStateOf(0)
        private set
    var videoScale by mutableStateOf(VideoScale.FIT)
        private set
    var loadingVideo by mutableStateOf(false)
        private set
    var playError by mutableStateOf<String?>(null)
        private set
    /** Queue when a video was opened from a playlist page (for Autoplay). */
    private var queue: List<Video> = emptyList()
    private var queueIndex = -1
    var queueTitle by mutableStateOf<String?>(null)
        private set
    var playingLocalAudio by mutableStateOf(false)
        private set
    private var downloadQueue: List<DownloadItem> = emptyList()
    private val prefetched = HashMap<String, Resolved>()
    private var resolved: Resolved? = null
    private var triedFallback = false
    private var segments: List<Segment> = emptyList()
    private val skipped = HashSet<Int>()
    private var playJob: Job? = null

    // Comments
    val comments = mutableStateListOf<Comment>()
    var commentsLoading by mutableStateOf(false)
        private set
    var commentsError by mutableStateOf<String?>(null)
        private set
    val commentsListState = LazyListState()

    // Sleep timer
    var sleep by mutableStateOf<SleepTimer?>(null)
        private set
    private var sleepJob: Job? = null

    private val dataSource = MediaCache.dataSourceFactory(app)

    val player: ExoPlayer = PlayerHolder.get(app)

    /** Player exposed to PlayerView so prev/next buttons work for both Downloads and online Playlists. */
    val uiPlayer: Player = object : ForwardingPlayer(player) {
        override fun hasPreviousMediaItem(): Boolean =
            if (playingLocalAudio) super.hasPreviousMediaItem()
            else queueIndex > 0

        override fun hasNextMediaItem(): Boolean =
            if (playingLocalAudio) super.hasNextMediaItem()
            else queueIndex >= 0 && queueIndex + 1 < queue.size

        override fun getAvailableCommands(): Player.Commands {
            val base = super.getAvailableCommands()
            if (playingLocalAudio || queueIndex < 0) return base
            val b = base.buildUpon()
            if (queueIndex > 0) {
                b.add(COMMAND_SEEK_TO_PREVIOUS)
                b.add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            }
            if (queueIndex + 1 < queue.size) {
                b.add(COMMAND_SEEK_TO_NEXT)
                b.add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            }
            return b.build()
        }

        override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)

        override fun seekToPrevious() {
            if (!playingLocalAudio && queueIndex > 0) {
                queueIndex -= 1
                start(queue[queueIndex])
            } else {
                super.seekToPrevious()
            }
        }

        override fun seekToPreviousMediaItem() {
            if (!playingLocalAudio && queueIndex > 0) {
                queueIndex -= 1
                start(queue[queueIndex])
            } else {
                super.seekToPreviousMediaItem()
            }
        }

        override fun seekToNext() {
            if (!playingLocalAudio && queueIndex >= 0 && queueIndex + 1 < queue.size) {
                queueIndex += 1
                start(queue[queueIndex])
            } else {
                super.seekToNext()
            }
        }

        override fun seekToNextMediaItem() {
            if (!playingLocalAudio && queueIndex >= 0 && queueIndex + 1 < queue.size) {
                queueIndex += 1
                start(queue[queueIndex])
            } else {
                super.seekToNextMediaItem()
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) onEnded()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (!playingLocalAudio || mediaItem == null) return
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && sleep is SleepTimer.EndOfVideo) {
                player.pause()
                cancelSleep()
            }
            downloadQueue.firstOrNull { it.videoId == mediaItem.mediaId }?.let { d ->
                current = Video(d.videoId, ResultKind.VIDEO, d.title, "Downloaded")
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // Separate video+audio streams first; on failure fall back to HLS once.
            val r = resolved
            val hls = r?.hls
            if (!triedFallback && hls != null) {
                triedFallback = true
                val pos = player.currentPosition
                player.setMediaSource(HlsMediaSource.Factory(dataSource).createMediaSource(item(hls)), pos)
                player.prepare()
            } else {
                playError = "${error.errorCodeName} ${error.cause?.message.orEmpty()}".trim()
            }
        }
    }

    init {
        player.addListener(playerListener)
        viewModelScope.launch { sponsorLoop() }
        favorites.onChange = {
            favSync.markDirty()
            favPushJob?.cancel()
            favPushJob = viewModelScope.launch { delay(2000); syncFavorites() }
        }
        viewModelScope.launch {
            if (Updater.autoCheckDue(getApplication())) runCatching { update = Updater.newer(getApplication()) }
        }
    }

    // ---------------------------------------------------------------- Favorites sync / updates

    /** Called on app start and whenever the app comes to the foreground. */
    fun syncFavorites() {
        viewModelScope.launch {
            favSyncStatus = runCatching { favSync.sync() }.getOrElse { "Sync failed: ${it.message}" }
        }
    }

    /** Manual check from Settings. Returns a status line; sets [update] when one exists. */
    suspend fun checkForUpdate(): String = runCatching {
        update = Updater.newer(getApplication())
        if (update == null) "Up to date" else "Version ${update!!.code} is available"
    }.getOrElse { "Check failed: ${it.message}" }

    fun installUpdate(context: android.content.Context) {
        val r = update ?: return
        if (updating) return
        updating = true
        viewModelScope.launch {
            runCatching {
                val file = Updater.download(getApplication(), r)
                if (Updater.install(context, file)) update = null
            }.onFailure { updateError = it.message ?: "Update failed" }
            updating = false
        }
    }

    var updateError by mutableStateOf<String?>(null)

    /**
     * Connecting a controller adds the session to PlaybackService, which then posts the media
     * notification (also shown on the lock screen) while something is loaded.
     */
    private val sessionController = MediaController.Builder(
        app, SessionToken(app, ComponentName(app, PlaybackService::class.java)),
    ).buildAsync()

    override fun onCleared() {
        MediaController.releaseFuture(sessionController)
        player.removeListener(playerListener)
    }

    fun goHome() {
        // A true start screen: stop playback and drop the player area entirely.
        playJob?.cancel()
        player.stop()
        player.clearMediaItems()
        current = null
        queue = emptyList(); queueIndex = -1; queueTitle = null
        downloadQueue = emptyList()
        playingLocalAudio = false
        resolved = null
        segments = emptyList()
        skipped.clear()
        loadingVideo = false
        playError = null
        comments.clear()
        commentsLoading = false
        commentsError = null
        pages.clear()
        favPath = emptyList()
        tab = AppTab.FAVORITES
    }

    // ---------------------------------------------------------------- Search

    fun clearSearch() {
        query = ""
        results.clear()
        searchNext = null
        searchedQuery = ""
        searchError = null
        pages[AppTab.SEARCH] = emptyList()
    }

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        searchedQuery = q
        results.clear()
        searchNext = null
        searchError = null
        pages[AppTab.SEARCH] = emptyList()
        searchListState.requestScrollToItem(0)
        viewModelScope.launch { loadSearch(first = true) }
    }

    fun loadMoreSearch() {
        if (searching || searchNext == null) return
        viewModelScope.launch { loadSearch(first = false) }
    }

    private suspend fun loadSearch(first: Boolean) {
        searching = true
        try {
            val lang = language
            var token = if (first) null else searchNext
            var added = 0
            // Keep going a little when the language filter hides most of a page.
            for (attempt in 0 until 3) {
                val page = YouTube.search(searchedQuery, SearchFilters.params(filters), lang.region, token)
                val fresh = page.items.filter { lang.matches(it) && results.none { r -> r.kind == it.kind && r.id == it.id } }
                results += fresh
                added += fresh.size
                token = page.next as String?
                if (added >= 10 || token == null) break
            }
            searchNext = token
            if (first && results.isEmpty()) searchError = "No results"
        } catch (e: Throwable) {
            searchError = e.message ?: e.javaClass.simpleName
        } finally {
            searching = false
        }
    }

    // ---------------------------------------------------------------- Channel / playlist pages

    fun open(v: Video) {
        when (v.kind) {
            ResultKind.VIDEO, ResultKind.SHORT -> play(v, null, -1, null)
            ResultKind.CHANNEL, ResultKind.PLAYLIST -> {
                val page = OpenedPage(v)
                pages[tab] = pages[tab].orEmpty() + page
                loadPage(page)
            }
        }
    }

    fun openChannel(v: Video) {
        val id = v.channelID ?: return
        open(Video(id, ResultKind.CHANNEL, v.channel, v.channel, id))
    }

    fun back(): Boolean {
        val stack = pages[tab].orEmpty()
        if (stack.isNotEmpty()) { pages[tab] = stack.dropLast(1); return true }
        if (tab == AppTab.FAVORITES && favPath.isNotEmpty()) { favPath = favPath.dropLast(1); return true }
        return false
    }

    fun loadPage(page: OpenedPage) {
        if (page.loading || (page.started && page.next == null)) return
        page.started = true
        page.loading = true
        viewModelScope.launch {
            try {
                val r = if (page.video.kind == ResultKind.CHANNEL) YouTube.channel(page.video.id, page.next)
                else YouTube.playlist(page.video.id, page.next)
                page.items += r.items.filter { n -> page.items.none { it.id == n.id } }
                page.next = r.next
            } catch (e: Throwable) {
                page.error = e.message ?: e.javaClass.simpleName
                page.next = null
            } finally {
                page.loading = false
            }
        }
    }

    // ---------------------------------------------------------------- Playback

    /** Plays a video the user tapped. `fromPage` is set when it was opened from a playlist page. */
    fun play(v: Video, fromPage: OpenedPage?, index: Int, title: String?) {
        if (fromPage != null && fromPage.video.kind == ResultKind.PLAYLIST) {
            queue = fromPage.items.toList(); queueIndex = index; queueTitle = title
        } else {
            queue = emptyList(); queueIndex = -1; queueTitle = null
        }
        start(v)
    }

    /** Plays a downloaded local audio file and queues the rest of the completed downloads continuously. */
    fun playDownload(item: DownloadItem) {
        val playable = downloads.items.filter { it.status == "Done" && !it.uri.isNullOrEmpty() }
        val idx = playable.indexOfFirst { it.videoId == item.videoId }
        if (idx < 0) return
        playJob?.cancel()
        queue = emptyList()
        queueIndex = -1
        downloadQueue = playable
        playingLocalAudio = true
        queueTitle = "Downloads"
        resolved = null
        triedFallback = true
        segments = emptyList()
        skipped.clear()
        comments.clear()
        commentsLoading = false
        commentsError = null
        current = Video(item.videoId, ResultKind.VIDEO, item.title, "Downloaded")
        playTrigger += 1
        playError = null
        loadingVideo = false

        val localFactory = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(getApplication<Application>()))
        val sources = playable.map { d ->
            val mediaItem = MediaItem.Builder()
                .setMediaId(d.videoId)
                .setUri(d.uri!!)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(d.title).setArtist("Downloaded").build())
                .build()
            localFactory.createMediaSource(mediaItem)
        }
        player.setSeekParameters(SeekParameters.DEFAULT)
        player.setMediaSources(sources, idx, 0L)
        player.prepare()
        player.playWhenReady = true
        PlaybackService.ensureStarted(getApplication())
    }

    private fun start(v: Video) {
        playJob?.cancel()
        playingLocalAudio = false
        downloadQueue = emptyList()
        current = v
        playTrigger += 1
        playError = null
        loadingVideo = true
        triedFallback = false
        segments = emptyList()
        skipped.clear()
        player.setSeekParameters(SeekParameters.DEFAULT)
        player.stop()
        player.clearMediaItems()
        loadComments(v)
        playJob = viewModelScope.launch {
            try {
                val r = prefetched.remove(v.id)?.takeIf { it.isFresh } ?: YouTube.resolve(v.id)
                resolved = r
                setSource(r, 0)
                player.playWhenReady = true
                PlaybackService.ensureStarted(getApplication())
                launch { segments = YouTube.sponsorSegments(v.id, settings.sponsorCategories) }
                prefetchNext()
            } catch (e: Throwable) {
                playError = e.message ?: e.javaClass.simpleName
            } finally {
                loadingVideo = false
            }
        }
    }

    private fun item(url: String) = MediaItem.Builder().setUri(url)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(current?.title).build()).build()

    /**
     * Like NewPipe: the video-only stream (≤1080p) and the m4a audio stream played together;
     * Audio mode plays only the m4a. HLS / muxed progressive only when those are missing.
     */
    private fun setSource(r: Resolved, position: Long) {
        val progressive = ProgressiveMediaSource.Factory(dataSource)
        val audio = r.m4a?.content
        val video = r.videoOnly?.content
        val source: MediaSource = when {
            settings.audioOnly && audio != null -> progressive.createMediaSource(item(audio))
            video != null && audio != null -> MergingMediaSource(
                progressive.createMediaSource(item(video)), progressive.createMediaSource(item(audio)))
            r.hls != null -> { triedFallback = true; HlsMediaSource.Factory(dataSource).createMediaSource(item(r.hls!!)) }
            r.progressive != null -> progressive.createMediaSource(item(r.progressive!!))
            else -> error("No playable stream")
        }
        player.setMediaSource(source, position)
        player.prepare()
    }

    /** Cycles video resize mode: Fit -> Crop -> Stretch. */
    fun cycleVideoScale(): VideoScale {
        videoScale = videoScale.next()
        return videoScale
    }

    /** Toggles play/pause. Returns true if playback is now active. */
    fun togglePlayPause(): Boolean {
        return if (player.playWhenReady) {
            player.pause()
            false
        } else {
            player.setSeekParameters(SeekParameters.DEFAULT)
            player.play()
            PlaybackService.ensureStarted(getApplication())
            true
        }
    }

    /** Seeks forward or backward by `seconds`. */
    fun seekBy(seconds: Int) {
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        val target = (player.currentPosition + seconds * 1000L).coerceIn(0L, duration)
        player.setSeekParameters(SeekParameters.DEFAULT)
        player.seekTo(target)
    }

    /** Steps forward or backward by one video frame while paused. */
    fun stepFrame(forward: Boolean) {
        val fps = player.videoFormat?.frameRate?.takeIf { it > 0f } ?: 30f
        val frameMs = (1000f / fps).toLong().coerceAtLeast(16L)
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        val target = (player.currentPosition + if (forward) frameMs else -frameMs).coerceIn(0L, duration)
        player.setSeekParameters(SeekParameters.EXACT)
        player.seekTo(target)
    }

    /** Audio / Video mode; switching keeps the position and play state. */
    fun toggleAudioOnly() {
        settings.saveAudioOnly(!settings.audioOnly)
        val r = resolved ?: return
        if (current == null) return
        val pos = player.currentPosition
        triedFallback = false
        runCatching { setSource(r, pos) }.onFailure { playError = it.message }
    }

    /** With Autoplay on in a playlist, the next video's streams are fetched ahead. */
    private fun prefetchNext() {
        if (!settings.autoplay || queueIndex < 0) return
        val next = queue.getOrNull(queueIndex + 1) ?: return
        if (prefetched[next.id]?.isFresh == true) return
        viewModelScope.launch {
            runCatching { YouTube.resolve(next.id) }.getOrNull()?.let { prefetched[next.id] = it }
        }
    }

    private fun onEnded() {
        if (sleep is SleepTimer.EndOfVideo) { cancelSleep(); return }
        if (!settings.autoplay || queueIndex < 0) return
        val next = queue.getOrNull(queueIndex + 1) ?: return
        queueIndex += 1
        start(next)
    }

    fun pause() = player.pause()

    /** SponsorBlock: each segment is skipped once. */
    private suspend fun sponsorLoop() {
        while (true) {
            delay(500)
            if (!player.isPlaying || segments.isEmpty()) continue
            val pos = player.currentPosition / 1000.0
            segments.forEachIndexed { i, s ->
                if (i !in skipped && pos >= s.start && pos < s.end - 0.5) {
                    skipped += i
                    player.seekTo((s.end * 1000).toLong())
                }
            }
        }
    }

    // ---------------------------------------------------------------- Comments

    private fun loadComments(v: Video) {
        comments.clear()
        commentsError = null
        commentsLoading = true
        viewModelScope.launch {
            try {
                val list = YouTube.comments(v.id)
                if (current?.id == v.id) {
                    comments += list
                    commentsListState.requestScrollToItem(0)
                }
            } catch (e: Throwable) {
                if (current?.id == v.id) commentsError = e.message ?: "Comments unavailable"
            } finally {
                if (current?.id == v.id) commentsLoading = false
            }
        }
    }

    // ---------------------------------------------------------------- Sleep timer

    fun setSleep(minutes: Int?) {
        sleepJob?.cancel()
        if (minutes == null) { sleep = SleepTimer.EndOfVideo; return }
        sleep = SleepTimer.Minutes(minutes, System.currentTimeMillis() + minutes * 60_000L)
        sleepJob = viewModelScope.launch {
            delay(minutes * 60_000L)
            player.pause()
            sleep = null
        }
    }

    fun cancelSleep() {
        sleepJob?.cancel()
        sleep = null
    }

    // ---------------------------------------------------------------- Cache

    suspend fun cacheSizes(): Pair<Long, Long> = withContext(Dispatchers.IO) {
        val app = getApplication<Application>()
        MediaCache.sizeBytes(app) to (app.imageLoader.diskCache?.size ?: 0L)
    }

    @kotlin.OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun clearCache() {
        val app = getApplication<Application>()
        val pos = player.currentPosition
        val hadMedia = player.mediaItemCount > 0
        player.stop()
        withContext(Dispatchers.IO) {
            MediaCache.clear(app)
            app.imageLoader.diskCache?.clear()
        }
        app.imageLoader.memoryCache?.clear()
        prefetched.clear()
        if (hadMedia) { player.seekTo(pos); player.prepare() }
    }
}
