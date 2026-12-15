package io.roadie.app

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import io.roadie.data.RoadieDatabase
import io.roadie.data.WatchHistoryEntity
import io.roadie.innertube.InnerTubeClient
import io.roadie.innertube.SponsorBlockClient
import io.roadie.innertube.SponsorSegment
import io.roadie.innertube.StreamResult
import io.roadie.innertube.VideoItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Media3 MediaLibraryService enabling:
 * - Background audio & Bluetooth steering-wheel controls
 * - Android Auto car-screen folder browsing (Home, Subscriptions, History), search, and audio playback
 */
class RoadiePlaybackService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val innerTube = InnerTubeClient()
    private val sponsorBlock = SponsorBlockClient()
    private val resolvedCache = java.util.concurrent.ConcurrentHashMap<String, io.roadie.innertube.ResolvedStream>()
    private val sponsorCache = java.util.concurrent.ConcurrentHashMap<String, List<SponsorSegment>>()
    private val fallbackAttempted = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val failedClients = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()
    @OptIn(UnstableApi::class)
    private var httpFactory: OkHttpDataSource.Factory? = null
    private var exoPlayer: ExoPlayer? = null
    private var tickerJob: Job? = null

    private val libraryCallback = object : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId("root")
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("Roadie")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                        .build()
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            if (parentId == "root") {
                val folders = listOf(
                    folderItem("home", "Home"),
                    folderItem("subscriptions", "Subscriptions"),
                    folderItem("saved", "Saved"),
                    folderItem("history", "History"),
                    folderItem("cat_night_drive", "Night Drive"),
                    folderItem("cat_music", "Music"),
                    folderItem("cat_podcasts", "Podcasts")
                ).paginate(page, pageSize)
                return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(folders), params))
            }

            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch {
                val dao = RoadieDatabase.get(applicationContext).dao()
                val items = when (parentId) {
                    "saved" -> runCatching {
                        dao.observeBookmarks().first().map { it.toVideoItem().toMediaItem() }
                    }.getOrDefault(emptyList())
                    "history" -> runCatching {
                        dao.observeHistory().first().map { it.toVideoItem().toMediaItem() }
                    }.getOrDefault(emptyList())
                    "subscriptions" -> runCatching {
                        val remote = innerTube.fetchSubscriptionsFeed()
                        if (remote.isNotEmpty()) {
                            remote.map { it.toMediaItem() }
                        } else {
                            val subs = dao.observeSubscriptions().first().map { it.channelName }.toSet()
                            val hist = dao.observeHistory().first().map { it.toVideoItem() }
                            hist.filter { subs.contains(it.channel) }.map { it.toMediaItem() }
                        }
                    }.getOrDefault(emptyList())
                    "cat_night_drive" -> runCatching { innerTube.search("night drive music 4k") }
                        .getOrDefault(emptyList()).map { it.toMediaItem() }
                    "cat_music" -> runCatching { innerTube.search("top music live mix") }
                        .getOrDefault(emptyList()).map { it.toMediaItem() }
                    "cat_podcasts" -> runCatching { innerTube.search("podcast interview") }
                        .getOrDefault(emptyList()).map { it.toMediaItem() }
                    else -> runCatching { innerTube.fetchHomeFeed() }
                        .getOrDefault(emptyList())
                        .map { it.toMediaItem() }
                }
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(items.paginate(page, pageSize)), params))
            }
            return future
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            resolvedCache[mediaId]?.let { cached ->
                val item = buildPlayableItem(
                    MediaItem.Builder().setMediaId(mediaId).build(),
                    cached,
                    preferAudioOnly = true
                )
                return Futures.immediateFuture(LibraryResult.ofItem(item, null))
            }
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch {
                val dao = RoadieDatabase.get(applicationContext).dao()
                val hist = runCatching { dao.observeHistory().first().firstOrNull { it.videoId == mediaId } }.getOrNull()
                if (hist != null) {
                    future.set(LibraryResult.ofItem(hist.toVideoItem().toMediaItem(), null))
                } else {
                    val saved = runCatching { dao.observeBookmarks().first().firstOrNull { it.videoId == mediaId } }.getOrNull()
                    if (saved != null) {
                        future.set(LibraryResult.ofItem(saved.toVideoItem().toMediaItem(), null))
                    } else {
                        future.set(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))
                    }
                }
            }
            return future
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            val future = SettableFuture.create<LibraryResult<Void>>()
            serviceScope.launch {
                val results = runCatching { innerTube.search(query) }.getOrDefault(emptyList())
                session.notifySearchResultChanged(browser, query, results.size, params)
                future.set(LibraryResult.ofVoid())
            }
            return future
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch {
                val items = runCatching { innerTube.search(query) }
                    .getOrDefault(emptyList())
                    .map { it.toMediaItem() }
                    .paginate(page, pageSize)
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> = resolveMediaItemsFuture(mediaItems)

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch {
                val resolved = resolveMediaItemsList(mediaItems)
                val safeIndex = if (startIndex in resolved.indices) startIndex else 0
                val firstId = resolved.getOrNull(safeIndex)?.mediaId
                val resumeMs = if (startPositionMs <= 0L && !firstId.isNullOrBlank()) {
                    val saved = runCatching {
                        RoadieDatabase.get(applicationContext).dao().getLastPosition(firstId)
                    }.getOrNull() ?: 0L
                    if (saved > 5000L) saved else startPositionMs
                } else {
                    startPositionMs
                }
                future.set(MediaSession.MediaItemsWithStartPosition(resolved, safeIndex, resumeMs))
            }
            return future
        }

        private fun resolveMediaItemsFuture(
            mediaItems: List<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val future = SettableFuture.create<MutableList<MediaItem>>()
            serviceScope.launch {
                future.set(resolveMediaItemsList(mediaItems))
            }
            return future
        }

        private suspend fun resolveMediaItemsList(
            mediaItems: List<MediaItem>
        ): MutableList<MediaItem> = mediaItems.map { item ->
            val requestedUri = item.requestMetadata.mediaUri
            if (item.localConfiguration != null) {
                item
            } else if (requestedUri != null) {
                val mime = item.requestMetadata.extras?.getString("mimeType")
                item.buildUpon()
                    .setUri(requestedUri)
                    .apply { if (!mime.isNullOrBlank()) setMimeType(mime) }
                    .build()
            } else {
                when (val res = innerTube.resolveStream(item.mediaId)) {
                    is StreamResult.Success -> {
                        val stream = res.stream
                        resolvedCache[stream.videoId] = stream
                        fallbackAttempted.remove(stream.videoId)
                        serviceScope.launch {
                            sponsorCache[stream.videoId] = sponsorBlock.fetchSegments(stream.videoId)
                        }
                        serviceScope.launch {
                            val dao = RoadieDatabase.get(applicationContext).dao()
                            val saved = dao.getLastPosition(stream.videoId) ?: 0L
                            dao.upsertHistory(
                                WatchHistoryEntity(
                                    videoId = stream.videoId,
                                    title = stream.title,
                                    channel = stream.channel,
                                    thumbnailUrl = stream.thumbnailUrl,
                                    durationText = "",
                                    viewCountText = "",
                                    watchedAtMs = System.currentTimeMillis(),
                                    lastPositionMs = saved
                                )
                            )
                        }
                        buildPlayableItem(item, stream, preferAudioOnly = true)
                    }
                    is StreamResult.Error -> {
                        Log.e("RoadiePlayback", "resolveStream failed for ${item.mediaId}: ${res.reason}")
                        item
                    }
                }
            }
        }.toMutableList()
    }

    @OptIn(UnstableApi::class)
    private fun buildPlayableItem(
        base: MediaItem,
        stream: io.roadie.innertube.ResolvedStream,
        preferAudioOnly: Boolean
    ): MediaItem {
        httpFactory?.setUserAgent(stream.userAgent)
        val useAudio = preferAudioOnly && !stream.audioUrl.isNullOrBlank()
        val uri = if (useAudio) stream.audioUrl!! else stream.streamUrl
        val mime = when {
            useAudio -> MimeTypes.AUDIO_MP4
            stream.isHls -> MimeTypes.APPLICATION_M3U8
            else -> null
        }
        return base.buildUpon()
            .setUri(uri)
            .apply { if (mime != null) setMimeType(mime) }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(stream.title)
                    .setArtist(stream.channel)
                    .setArtworkUri(Uri.parse(stream.thumbnailUrl))
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build()
            )
            .build()
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val factory = OkHttpDataSource.Factory(io.roadie.innertube.InnerTubeHttp.client)
        httpFactory = factory

        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        exoPlayer = player

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val id = mediaItem?.mediaId?.takeIf { it.isNotBlank() } ?: return
                if (player.mediaItemCount <= 1) {
                    val title = mediaItem.mediaMetadata.title?.toString().orEmpty()
                    val channel = mediaItem.mediaMetadata.artist?.toString().orEmpty()
                    serviceScope.launch {
                        val related = innerTube.fetchRelated(id, title, channel).take(2)
                        val resolvedQueue = related.mapNotNull { vid ->
                            when (val res = innerTube.resolveStream(vid.id)) {
                                is StreamResult.Success -> {
                                    resolvedCache[res.stream.videoId] = res.stream
                                    buildPlayableItem(vid.toMediaItem(), res.stream, preferAudioOnly = true)
                                }
                                is StreamResult.Error -> null
                            }
                        }
                        if (resolvedQueue.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                if (player.currentMediaItem?.mediaId == id && player.mediaItemCount <= 1) {
                                    player.addMediaItems(resolvedQueue)
                                }
                            }
                        }
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                tickerJob?.cancel()
                if (!isPlaying) return
                tickerJob = serviceScope.launch {
                    var tick = 0
                    while (isActive) {
                        delay(500L)
                        val (mediaId, pos, playing) = withContext(Dispatchers.Main) {
                            Triple(player.currentMediaItem?.mediaId, player.currentPosition, player.isPlaying)
                        }
                        if (!playing || mediaId.isNullOrBlank()) continue
                        val segments = sponsorCache[mediaId].orEmpty()
                        val hit = segments.firstOrNull { pos in it.startMs until (it.endMs - 400L) }
                        if (hit != null) {
                            withContext(Dispatchers.Main) {
                                player.seekTo(hit.endMs)
                            }
                        }
                        if (++tick % 10 == 0 && pos > 1000L) {
                            RoadieDatabase.get(applicationContext).dao()
                                .updatePosition(mediaId, pos, System.currentTimeMillis())
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val current = player.currentMediaItem ?: return
                val id = current.mediaId
                val cached = resolvedCache[id]
                Log.e("RoadiePlayback", "ExoPlayer error for $id (${error.errorCodeName}): ${error.message}", error)
                if (cached != null && !cached.audioUrl.isNullOrBlank() && fallbackAttempted.add(id)) {
                    val fallbackItem = buildPlayableItem(current, cached, preferAudioOnly = false)
                    player.setMediaItem(fallbackItem)
                    player.prepare()
                    player.play()
                    return
                }
                val failed = failedClients.getOrPut(id) { java.util.Collections.synchronizedSet(mutableSetOf()) }
                if (cached != null && cached.clientName.isNotBlank()) {
                    failed.add(cached.clientName)
                }
                if (failed.size < 5) {
                    serviceScope.launch {
                        when (val res = innerTube.resolveStream(id, skipClientNames = failed.toSet())) {
                            is StreamResult.Success -> {
                                val stream = res.stream
                                resolvedCache[id] = stream
                                withContext(Dispatchers.Main) {
                                    if (player.currentMediaItem?.mediaId == id) {
                                        val nextItem = buildPlayableItem(current, stream, preferAudioOnly = true)
                                        player.setMediaItem(nextItem)
                                        player.prepare()
                                        player.play()
                                    }
                                }
                            }
                            is StreamResult.Error -> {
                                Log.e("RoadiePlayback", "Fallback resolveStream failed for $id: ${res.reason}")
                            }
                        }
                    }
                }
            }
        })

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, libraryCallback).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onDestroy() {
        tickerJob?.cancel()
        mediaLibrarySession?.run {
            player.release()
            release()
            mediaLibrarySession = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun List<MediaItem>.paginate(page: Int, pageSize: Int): List<MediaItem> {
        if (pageSize <= 0 || page < 0) return this
        val from = page.toLong() * pageSize.toLong()
        if (from >= size) return emptyList()
        val to = minOf(size.toLong(), from + pageSize.toLong()).toInt()
        return subList(from.toInt(), to)
    }

    private fun folderItem(id: String, title: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .build()
            )
            .build()

    private fun VideoItem.toMediaItem(): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(channel)
                    .setArtworkUri(Uri.parse(thumbnailUrl))
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build()
            )
            .build()
}
