package io.roadie.carui

import android.app.Application
import android.webkit.CookieManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.roadie.auth.DeviceCodePrompt
import io.roadie.auth.DeviceCodeStartResult
import io.roadie.auth.DeviceTokenPollResult
import io.roadie.auth.GoogleAccountSession
import io.roadie.auth.UserPlaylist
import io.roadie.auth.YouTubeOAuthClient
import io.roadie.data.BookmarkEntity
import io.roadie.data.RoadieDatabase
import io.roadie.data.SubscriptionEntity
import io.roadie.data.SubscriptionImporter
import io.roadie.data.WatchHistoryEntity
import io.roadie.innertube.DeArrowClient
import io.roadie.innertube.InnerTubeClient
import io.roadie.innertube.NewPipeStreamResolver
import io.roadie.innertube.ResolvedStream
import io.roadie.innertube.SponsorBlockClient
import io.roadie.innertube.SponsorSegment
import io.roadie.innertube.StreamResult
import io.roadie.innertube.VideoItem
import io.roadie.innertube.WebStreamExtractor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CarTab { HOME, SEARCH, SUBSCRIPTIONS, SAVED, HISTORY }

enum class VideoQualityPreset(
    val label: String,
    val maxWidth: Int?,
    val maxHeight: Int?
) {
    AUTO("Auto", null, null),
    P1080("1080p", 1920, 1080),
    P720("720p", 1280, 720),
    P480("480p", 854, 480),
    P360("360p", 640, 360)
}

data class CategoryChip(val label: String, val query: String?)

val DefaultCarCategories = listOf(
    CategoryChip("For You", null),
    CategoryChip("Night Drive", "night drive music 4k"),
    CategoryChip("Music", "top music live mix"),
    CategoryChip("Podcasts", "podcast interview"),
    CategoryChip("Tech", "car tech review"),
    CategoryChip("عربي", "اغاني عربية")
)

private val SpeedSteps = listOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)

data class RoadieUiState(
    val activeTab: CarTab = CarTab.HOME,
    val selectedCategory: String = "For You",
    val homeVideos: List<VideoItem> = emptyList(),
    val searchResults: List<VideoItem> = emptyList(),
    val historyVideos: List<VideoItem> = emptyList(),
    val bookmarkedVideos: List<VideoItem> = emptyList(),
    val bookmarkedIds: Set<String> = emptySet(),
    val queue: List<VideoItem> = emptyList(),
    val subscribedChannels: Set<String> = emptySet(),
    val searchQuery: String = "",
    val showKeyboard: Boolean = false,
    val showSettings: Boolean = false,
    val loadingFeed: Boolean = false,
    val loadingStream: Boolean = false,
    val currentStream: ResolvedStream? = null,
    val deArrowTitle: String? = null,
    val resumePositionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val videoQuality: VideoQualityPreset = VideoQualityPreset.AUTO,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    val isFullscreen: Boolean = false,
    val isParkedMode: Boolean = true,
    val isHardwareDrivingRestricted: Boolean = false,
    val audioOnlyMode: Boolean = false,
    val hotspotSaverMode: Boolean = false,
    val deArrowEnabled: Boolean = true,
    val companionServerUrl: String? = null,
    val googleAccount: GoogleAccountSession? = null,
    val webSignedIn: Boolean = false,
    val oauthClientId: String = "",
    val oauthClientSecret: String = "",
    val deviceCodePrompt: DeviceCodePrompt? = null,
    val authStatusMessage: String? = null,
    val userPlaylists: List<UserPlaylist> = emptyList(),
    val selectedPlaylistId: String? = null,
    val selectedPlaylistTitle: String? = null,
    val playlistVideos: List<VideoItem> = emptyList(),
    val loadingLibrary: Boolean = false,
    val statusNotice: String? = null,
    val errorMessage: String? = null
)

class RoadieViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val client = InnerTubeClient()
    private val sponsorBlock = SponsorBlockClient()
    private val deArrow = DeArrowClient()
    private val oauthClient = YouTubeOAuthClient(application)
    private val dao = RoadieDatabase.get(application).dao()
    private var authPollJob: Job? = null

    private val _state = MutableStateFlow(
        RoadieUiState(
            googleAccount = oauthClient.getSavedSession(),
            webSignedIn = hasYouTubeSessionCookies(),
            oauthClientId = oauthClient.getClientId(),
            oauthClientSecret = oauthClient.getClientSecret()
        )
    )
    val state: StateFlow<RoadieUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            NewPipeStreamResolver.warmUp()
        }
        loadHome()
        if (_state.value.googleAccount != null) {
            syncGoogleLibrary()
        }
        viewModelScope.launch {
            dao.observeHistory().collect { entries ->
                _state.update { it.copy(historyVideos = entries.map(WatchHistoryEntity::toVideoItem)) }
            }
        }
        viewModelScope.launch {
            dao.observeSubscriptions().collect { subs ->
                _state.update { it.copy(subscribedChannels = subs.map { s -> s.channelName }.toSet()) }
            }
        }
        viewModelScope.launch {
            dao.observeBookmarks().collect { entries ->
                _state.update {
                    it.copy(
                        bookmarkedVideos = entries.map(BookmarkEntity::toVideoItem),
                        bookmarkedIds = entries.map { b -> b.videoId }.toSet()
                    )
                }
            }
        }
    }

    fun selectTab(tab: CarTab) {
        _state.update {
            it.copy(
                activeTab = tab,
                currentStream = null,
                isFullscreen = false,
                showKeyboard = tab == CarTab.SEARCH && it.searchResults.isEmpty()
            )
        }
    }

    fun selectCategory(chip: CategoryChip) {
        _state.update { it.copy(selectedCategory = chip.label) }
        if (chip.query == null) {
            loadHome()
        } else {
            viewModelScope.launch {
                _state.update { it.copy(loadingFeed = true, errorMessage = null) }
                val items = client.search(chip.query)
                _state.update {
                    it.copy(
                        homeVideos = items,
                        loadingFeed = false,
                        errorMessage = if (items.isEmpty()) "Could not load ${chip.label}." else null
                    )
                }
            }
        }
    }

    fun updateQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun setKeyboardVisible(visible: Boolean) {
        _state.update { it.copy(showKeyboard = visible) }
    }

    fun toggleParkedMode() {
        _state.update { state ->
            if (state.isHardwareDrivingRestricted) {
                state.copy(isParkedMode = false)
            } else {
                state.copy(isParkedMode = !state.isParkedMode)
            }
        }
    }

    fun setDrivingRestricted(restricted: Boolean) {
        _state.update {
            it.copy(
                isHardwareDrivingRestricted = restricted,
                isParkedMode = if (restricted) false else true
            )
        }
    }

    fun toggleFullscreen() {
        _state.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    fun cyclePlaybackSpeed() {
        _state.update { state ->
            val idx = SpeedSteps.indexOf(state.playbackSpeed)
            val next = SpeedSteps[(idx + 1) % SpeedSteps.size]
            state.copy(playbackSpeed = next)
        }
    }

    fun savePlaybackProgress(videoId: String, positionMs: Long) {
        if (positionMs < 1000L) return
        viewModelScope.launch {
            dao.updatePosition(videoId, positionMs, System.currentTimeMillis())
        }
    }

    fun toggleSubscription(channel: String) {
        if (channel.isBlank()) return
        viewModelScope.launch {
            if (_state.value.subscribedChannels.contains(channel)) {
                dao.unsubscribe(channel)
            } else {
                dao.subscribe(SubscriptionEntity(channelName = channel, subscribedAtMs = System.currentTimeMillis()))
            }
        }
    }

    private val failedClients = mutableSetOf<String>()
    private var failedVideoId: String? = null

    fun reportPlaybackError(message: String) {
        _state.update { it.copy(errorMessage = message) }
    }

    fun fallbackNextClient(errorDetail: String) {
        val current = _state.value.currentStream ?: return
        if (failedVideoId != current.videoId) {
            failedVideoId = current.videoId
            failedClients.clear()
        }
        if (current.clientName.isNotBlank()) {
            failedClients.add(current.clientName)
        }
        viewModelScope.launch {
            when (val res = client.resolveStream(current.videoId, skipClientNames = failedClients.toSet())) {
                is StreamResult.Success -> _state.update {
                    it.copy(currentStream = res.stream, errorMessage = null)
                }
                is StreamResult.Error -> {
                    val webFallback = if ("WEB_EXTRACTOR" !in failedClients) {
                        WebStreamExtractor.extractNativeStream(getApplication(), current.videoId)
                    } else null
                    if (webFallback != null) {
                        _state.update {
                            it.copy(
                                currentStream = webFallback.copy(
                                    title = if (webFallback.title == "YouTube Video") current.title else webFallback.title,
                                    channel = webFallback.channel.ifBlank { current.channel },
                                    relatedVideos = current.relatedVideos
                                ),
                                errorMessage = null
                            )
                        }
                    } else {
                        _state.update { it.copy(errorMessage = "$errorDetail (${res.reason})") }
                    }
                }
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun clearStatusNotice() {
        _state.update { it.copy(statusNotice = null) }
    }

    fun setSettingsVisible(visible: Boolean) {
        _state.update { it.copy(showSettings = visible) }
    }

    fun toggleAudioOnlyMode() {
        _state.update { it.copy(audioOnlyMode = !it.audioOnlyMode) }
    }

    fun toggleHotspotSaverMode() {
        _state.update {
            val next = !it.hotspotSaverMode
            it.copy(
                hotspotSaverMode = next,
                videoQuality = if (next) VideoQualityPreset.P480 else VideoQualityPreset.AUTO,
                statusNotice = if (next) "Hotspot Saver: capped to 480p" else "Hotspot Saver off"
            )
        }
    }

    fun cycleVideoQuality() {
        _state.update { state ->
            val presets = VideoQualityPreset.entries
            val next = presets[(state.videoQuality.ordinal + 1) % presets.size]
            state.copy(
                videoQuality = next,
                hotspotSaverMode = next == VideoQualityPreset.P480 || next == VideoQualityPreset.P360,
                statusNotice = "Quality: ${next.label}"
            )
        }
    }

    fun toggleBookmark(video: VideoItem) {
        if (video.id.isBlank()) return
        viewModelScope.launch {
            if (_state.value.bookmarkedIds.contains(video.id)) {
                dao.deleteBookmark(video.id)
                _state.update { it.copy(statusNotice = "Removed from Saved") }
            } else {
                dao.upsertBookmark(
                    BookmarkEntity(
                        videoId = video.id,
                        title = video.title,
                        channel = video.channel,
                        durationText = video.durationText,
                        viewCountText = video.viewCountText,
                        thumbnailUrl = video.thumbnailUrl,
                        savedAtMs = System.currentTimeMillis()
                    )
                )
                _state.update { it.copy(statusNotice = "Saved locally") }
            }
        }
    }

    fun toggleCurrentBookmark() {
        val stream = _state.value.currentStream ?: return
        toggleBookmark(
            VideoItem(
                id = stream.videoId,
                title = _state.value.deArrowTitle ?: stream.title,
                channel = stream.channel,
                thumbnailUrl = stream.thumbnailUrl
            )
        )
    }

    fun toggleDeArrow() {
        _state.update { it.copy(deArrowEnabled = !it.deArrowEnabled) }
    }

    fun setCompanionServerUrl(url: String?) {
        _state.update { it.copy(companionServerUrl = url) }
    }

    fun enqueueNext(video: VideoItem) {
        _state.update { state ->
            val filtered = state.queue.filterNot { it.id == video.id }
            state.copy(
                queue = listOf(video) + filtered,
                statusNotice = "Playing next: ${video.title}"
            )
        }
    }

    fun enqueueEnd(video: VideoItem) {
        _state.update { state ->
            if (state.queue.any { it.id == video.id }) return@update state
            state.copy(
                queue = state.queue + video,
                statusNotice = "Added to queue: ${video.title}"
            )
        }
    }

    fun removeFromQueue(videoId: String) {
        _state.update { state ->
            state.copy(queue = state.queue.filterNot { it.id == videoId })
        }
    }

    fun clearQueue() {
        _state.update { it.copy(queue = emptyList()) }
    }

    fun playNextFromQueue() {
        val next = _state.value.queue.firstOrNull() ?: return
        _state.update { it.copy(queue = it.queue.drop(1)) }
        openVideo(next)
    }

    fun importSubscriptions(rawContent: String) {
        val channels = SubscriptionImporter.parseChannelNames(rawContent)
        if (channels.isEmpty()) {
            _state.update { it.copy(errorMessage = "No channels found. Select a YouTube Takeout CSV or NewPipe JSON file.") }
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            dao.subscribeAll(channels.map { SubscriptionEntity(channelName = it, subscribedAtMs = now) })
            _state.update { it.copy(statusNotice = "Imported ${channels.size} subscriptions") }
        }
    }

    fun exportSubscriptionsJson(): String =
        SubscriptionImporter.exportToJson(_state.value.subscribedChannels)

    fun queueOrPlayVideoId(videoId: String, autoPlayIfIdle: Boolean = true) {
        if (videoId.isBlank()) return
        viewModelScope.launch {
            val existing = _state.value.homeVideos.firstOrNull { it.id == videoId }
                ?: _state.value.searchResults.firstOrNull { it.id == videoId }
            if (existing != null) {
                if (autoPlayIfIdle && _state.value.currentStream == null) {
                    openVideo(existing)
                } else {
                    enqueueEnd(existing)
                }
                return@launch
            }
            when (val result = client.resolveStream(videoId)) {
                is StreamResult.Success -> {
                    val item = VideoItem(
                        id = result.stream.videoId,
                        title = result.stream.title,
                        channel = result.stream.channel,
                        thumbnailUrl = result.stream.thumbnailUrl
                    )
                    if (autoPlayIfIdle && _state.value.currentStream == null) {
                        openVideo(item)
                    } else {
                        enqueueEnd(item)
                    }
                }
                is StreamResult.Error -> _state.update { it.copy(errorMessage = result.reason) }
            }
        }
    }

    fun loadHome() {
        viewModelScope.launch {
            _state.update { it.copy(loadingFeed = true, errorMessage = null) }
            val items = client.fetchHomeFeed()
            _state.update {
                it.copy(
                    homeVideos = items,
                    loadingFeed = false,
                    errorMessage = if (items.isEmpty()) "Could not load feed. Check network connection." else null
                )
            }
        }
    }

    fun submitSearch() {
        val query = _state.value.searchQuery.trim()
        if (query.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(loadingFeed = true, showKeyboard = false, errorMessage = null) }
            val results = client.search(query)
            _state.update {
                it.copy(
                    searchResults = results,
                    loadingFeed = false,
                    errorMessage = if (results.isEmpty()) "No videos found for \"$query\"." else null
                )
            }
        }
    }

    fun openVideo(video: VideoItem) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loadingStream = true,
                    showKeyboard = false,
                    sponsorSegments = emptyList(),
                    deArrowTitle = null,
                    resumePositionMs = 0L,
                    errorMessage = null
                )
            }
            launch {
                val segments = sponsorBlock.fetchSegments(video.id)
                _state.update { state ->
                    if (state.currentStream?.videoId == video.id || state.loadingStream) {
                        state.copy(sponsorSegments = segments)
                    } else {
                        state
                    }
                }
            }
            if (_state.value.deArrowEnabled) {
                launch {
                    val cleanTitle = deArrow.fetchCleanTitle(video.id)
                    if (cleanTitle != null) {
                        _state.update { state ->
                            if (state.currentStream?.videoId == video.id || state.loadingStream) {
                                state.copy(deArrowTitle = cleanTitle)
                            } else {
                                state
                            }
                        }
                    }
                }
            }
            val savedPos = dao.getLastPosition(video.id) ?: 0L
            when (val result = client.resolveStream(video.id)) {
                is StreamResult.Success -> {
                    val finalStream = if (result.stream.useWebFallback) {
                        val extracted = WebStreamExtractor.extractNativeStream(getApplication(), video.id)
                        if (extracted != null) {
                            extracted.copy(
                                title = if (extracted.title == "YouTube Video") result.stream.title else extracted.title,
                                channel = extracted.channel.ifBlank { result.stream.channel },
                                relatedVideos = result.stream.relatedVideos
                            )
                        } else {
                            result.stream
                        }
                    } else {
                        result.stream
                    }
                    dao.upsertHistory(
                        WatchHistoryEntity(
                            videoId = video.id,
                            title = finalStream.title,
                            channel = finalStream.channel,
                            durationText = video.durationText,
                            viewCountText = video.viewCountText,
                            thumbnailUrl = finalStream.thumbnailUrl.ifBlank { video.thumbnailUrl },
                            watchedAtMs = System.currentTimeMillis(),
                            lastPositionMs = savedPos
                        )
                    )
                    _state.update {
                        it.copy(
                            currentStream = finalStream,
                            resumePositionMs = savedPos,
                            loadingStream = false
                        )
                    }
                    if (finalStream.relatedVideos.isEmpty()) {
                        launch {
                            val related = client.fetchRelated(video.id, finalStream.title, finalStream.channel)
                            if (related.isNotEmpty()) {
                                _state.update { state ->
                                    val cur = state.currentStream
                                    if (cur != null && cur.videoId == video.id) {
                                        state.copy(currentStream = cur.copy(relatedVideos = related))
                                    } else {
                                        state
                                    }
                                }
                            }
                        }
                    }
                }
                is StreamResult.Error -> {
                    val extracted = WebStreamExtractor.extractNativeStream(getApplication(), video.id)
                    if (extracted != null) {
                        val finalStream = extracted.copy(
                            title = if (extracted.title == "YouTube Video") video.title else extracted.title,
                            channel = extracted.channel.ifBlank { video.channel }
                        )
                        dao.upsertHistory(
                            WatchHistoryEntity(
                                videoId = video.id,
                                title = finalStream.title,
                                channel = finalStream.channel,
                                durationText = video.durationText,
                                viewCountText = video.viewCountText,
                                thumbnailUrl = finalStream.thumbnailUrl.ifBlank { video.thumbnailUrl },
                                watchedAtMs = System.currentTimeMillis(),
                                lastPositionMs = savedPos
                            )
                        )
                        _state.update {
                            it.copy(
                                currentStream = finalStream,
                                resumePositionMs = savedPos,
                                loadingStream = false
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(loadingStream = false, errorMessage = result.reason)
                        }
                    }
                }
            }
        }
    }

    fun closeWatch() {
        _state.update {
            it.copy(
                currentStream = null,
                deArrowTitle = null,
                isFullscreen = false,
                sponsorSegments = emptyList(),
                resumePositionMs = 0L
            )
        }
    }

    fun hasYouTubeSessionCookies(): Boolean {
        val cookies = runCatching {
            CookieManager.getInstance().getCookie("https://www.youtube.com").orEmpty()
        }.getOrDefault("")
        return cookies.contains("SAPISID=") || cookies.contains("SID=") || cookies.contains("__Secure-3PSID=")
    }

    fun refreshWebSignInState() {
        val signedIn = hasYouTubeSessionCookies()
        _state.update {
            it.copy(
                webSignedIn = signedIn,
                statusNotice = if (signedIn) "Signed in to YouTube" else it.statusNotice
            )
        }
        if (signedIn) {
            loadHome()
        }
    }

    fun signOutWeb() {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
        _state.update { it.copy(webSignedIn = false, statusNotice = "Signed out") }
    }

    fun saveOAuthCredentials(clientId: String, clientSecret: String) {
        oauthClient.saveOAuthCredentials(clientId, clientSecret)
        _state.update {
            it.copy(
                oauthClientId = clientId.trim(),
                oauthClientSecret = clientSecret.trim(),
                authStatusMessage = "OAuth credentials saved"
            )
        }
    }

    fun startGoogleSignIn() {
        authPollJob?.cancel()
        authPollJob = viewModelScope.launch {
            _state.update { it.copy(authStatusMessage = "Requesting Google sign-in code...", errorMessage = null) }
            when (val res = oauthClient.startDeviceCodeFlow()) {
                is DeviceCodeStartResult.Error -> {
                    _state.update { it.copy(deviceCodePrompt = null, authStatusMessage = res.message) }
                }
                is DeviceCodeStartResult.Ready -> {
                    val prompt = res.prompt
                    _state.update {
                        it.copy(
                            deviceCodePrompt = prompt,
                            authStatusMessage = "Waiting for approval on your phone..."
                        )
                    }
                    var intervalMs = prompt.intervalSeconds * 1000L
                    val deadlineMs = System.currentTimeMillis() + (prompt.expiresInSeconds * 1000L)
                    while (System.currentTimeMillis() < deadlineMs) {
                        delay(intervalMs)
                        when (val poll = oauthClient.pollForToken(prompt.deviceCode)) {
                            is DeviceTokenPollResult.Pending -> Unit
                            is DeviceTokenPollResult.SlowDown -> intervalMs += 3000L
                            is DeviceTokenPollResult.Error -> {
                                _state.update { it.copy(deviceCodePrompt = null, authStatusMessage = poll.message) }
                                return@launch
                            }
                            is DeviceTokenPollResult.SignedIn -> {
                                _state.update {
                                    it.copy(
                                        googleAccount = poll.session,
                                        deviceCodePrompt = null,
                                        authStatusMessage = null,
                                        statusNotice = "Signed in as ${poll.session.email.ifBlank { poll.session.displayName }}"
                                    )
                                }
                                syncGoogleLibrary()
                                return@launch
                            }
                        }
                    }
                    _state.update {
                        it.copy(deviceCodePrompt = null, authStatusMessage = "Sign-in code expired. Try again.")
                    }
                }
            }
        }
    }

    fun cancelGoogleSignIn() {
        authPollJob?.cancel()
        authPollJob = null
        _state.update { it.copy(deviceCodePrompt = null, authStatusMessage = null) }
    }

    fun signOutGoogle() {
        authPollJob?.cancel()
        authPollJob = null
        oauthClient.clearSession()
        _state.update {
            it.copy(
                googleAccount = null,
                deviceCodePrompt = null,
                authStatusMessage = null,
                userPlaylists = emptyList(),
                selectedPlaylistId = null,
                selectedPlaylistTitle = null,
                playlistVideos = emptyList(),
                statusNotice = "Signed out"
            )
        }
    }

    fun syncGoogleLibrary() {
        if (_state.value.googleAccount == null) return
        viewModelScope.launch {
            _state.update { it.copy(loadingLibrary = true) }
            val playlists = oauthClient.fetchUserPlaylists()
            val subs = oauthClient.fetchUserSubscriptions()
            if (subs.isNotEmpty()) {
                val now = System.currentTimeMillis()
                dao.subscribeAll(subs.map { SubscriptionEntity(channelName = it, subscribedAtMs = now) })
            }
            _state.update {
                it.copy(
                    userPlaylists = playlists,
                    loadingLibrary = false,
                    statusNotice = if (playlists.isNotEmpty() || subs.isNotEmpty()) {
                        "Synced ${playlists.size} playlists & ${subs.size} subscriptions"
                    } else {
                        it.statusNotice
                    }
                )
            }
        }
    }

    fun openPlaylist(playlist: UserPlaylist) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loadingLibrary = true,
                    selectedPlaylistId = playlist.id,
                    selectedPlaylistTitle = playlist.title
                )
            }
            val videos = oauthClient.fetchPlaylistVideos(playlist.id)
            _state.update {
                it.copy(
                    playlistVideos = videos,
                    loadingLibrary = false
                )
            }
        }
    }

    fun clearSelectedPlaylist() {
        _state.update {
            it.copy(
                selectedPlaylistId = null,
                selectedPlaylistTitle = null,
                playlistVideos = emptyList()
            )
        }
    }
}
