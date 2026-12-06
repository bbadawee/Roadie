package io.roadie.carui

import android.annotation.SuppressLint
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import io.roadie.app.CarCompanionServer
import io.roadie.auth.UserPlaylist
import io.roadie.innertube.ResolvedStream
import io.roadie.innertube.SponsorSegment
import io.roadie.innertube.VideoChapter
import io.roadie.innertube.VideoItem
import io.roadie.keyboard.CarTouchKeyboard
import kotlinx.coroutines.delay
import kotlin.math.abs

private val AvatarPalette = listOf(
    Color(0xFFEF4444),
    Color(0xFF3B82F6),
    Color(0xFF10B981),
    Color(0xFFF59E0B),
    Color(0xFF8B5CF6),
    Color(0xFFEC4899)
)

/** Rotary knob & D-pad focus modifier with visible YouTube-style white focus ring. */
private fun Modifier.carFocusable(
    shape: Shape = RoundedCornerShape(10.dp),
    onClick: () -> Unit
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    this
        .clip(shape)
        .onFocusChanged { focused = it.isFocused }
        .focusable()
        .onKeyEvent { event ->
            if (event.type == KeyEventType.KeyUp &&
                (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter)
            ) {
                onClick()
                true
            } else {
                false
            }
        }
        .then(
            if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier
        )
        .clickable(onClick = onClick)
}

@SuppressLint("UnusedBoxWithConstraintsScope")
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun RoadieApp(
    viewModel: RoadieViewModel = viewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    var player by remember { mutableStateOf<Player?>(null) }
    var sponsorNotice by remember { mutableStateOf<String?>(null) }
    var showWebLoginDialog by remember { mutableStateOf(false) }

    val companionServer = remember(viewModel) {
        CarCompanionServer { videoId ->
            viewModel.queueOrPlayVideoId(videoId, autoPlayIfIdle = true)
        }
    }

    val importSubsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val raw = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (raw != null) {
            viewModel.importSubscriptions(raw)
        }
    }

    val exportSubsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                it.write(viewModel.exportSubscriptionsJson())
            }
        }
    }

    val httpFactory = remember { OkHttpDataSource.Factory(io.roadie.innertube.InnerTubeHttp.client) }

    DisposableEffect(context) {
        val uxMonitor = CarUxMonitor(context) { restricted ->
            viewModel.setDrivingRestricted(restricted)
        }
        uxMonitor.start()

        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val localPlayer = ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player = localPlayer

        onDispose {
            uxMonitor.stop()
            companionServer.stop()
            localPlayer.release()
            player = null
        }
    }

    DisposableEffect(player) {
        val activePlayer = player
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    viewModel.playNextFromQueue()
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val httpCode = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                val cur = viewModel.state.value.currentStream
                android.util.Log.e("RoadieDebug", "onPlayerError client=${cur?.clientName} hls=${cur?.isHls} code=${error.errorCodeName} http=$httpCode msg=${error.message}")
                val detail = if (httpCode != null) {
                    "Playback error (${error.errorCodeName}, HTTP $httpCode)"
                } else {
                    "Playback error (${error.errorCodeName})"
                }
                viewModel.fallbackNextClient(detail)
            }
        }
        activePlayer?.addListener(listener)
        onDispose { activePlayer?.removeListener(listener) }
    }

    LaunchedEffect(state.videoQuality, player) {
        val activePlayer = player ?: return@LaunchedEffect
        val maxW = state.videoQuality.maxWidth
        val maxH = state.videoQuality.maxHeight
        val params = activePlayer.trackSelectionParameters.buildUpon()
            .apply {
                if (maxW != null && maxH != null) {
                    setMaxVideoSize(maxW, maxH)
                } else {
                    clearVideoSizeConstraints()
                }
            }
            .build()
        activePlayer.trackSelectionParameters = params
    }

    LaunchedEffect(state.currentStream?.videoId, state.currentStream?.streamUrl, state.isParkedMode, state.audioOnlyMode, player) {
        val activePlayer = player ?: return@LaunchedEffect
        val stream = state.currentStream ?: return@LaunchedEffect
        if (stream.useWebFallback) {
            activePlayer.stop()
            activePlayer.clearMediaItems()
            return@LaunchedEffect
        }
        httpFactory.setUserAgent(stream.userAgent)
        val useAudioOnly = state.audioOnlyMode && !stream.audioUrl.isNullOrBlank()
        val targetUri = if (useAudioOnly) stream.audioUrl!! else stream.streamUrl
        val mime = when {
            useAudioOnly -> androidx.media3.common.MimeTypes.AUDIO_MP4
            stream.isHls -> androidx.media3.common.MimeTypes.APPLICATION_M3U8
            else -> null
        }
        val resumePos = maxOf(
            if (activePlayer.currentMediaItem?.mediaId == stream.videoId) activePlayer.currentPosition else 0L,
            state.resumePositionMs
        )
        val item = MediaItem.Builder()
            .setUri(targetUri)
            .apply { if (mime != null) setMimeType(mime) }
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder()
                    .setMediaUri(Uri.parse(targetUri))
                    .setExtras(Bundle().apply { if (mime != null) putString("mimeType", mime) })
                    .build()
            )
            .setMediaId(stream.videoId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(state.deArrowTitle ?: stream.title)
                    .setArtist(stream.channel)
                    .setArtworkUri(Uri.parse(stream.thumbnailUrl))
                    .build()
            )
            .build()
        activePlayer.setMediaItem(item)
        activePlayer.prepare()
        if (resumePos > 5000L) {
            activePlayer.seekTo(resumePos)
        }
        activePlayer.setPlaybackSpeed(state.playbackSpeed)
        activePlayer.play()
    }

    LaunchedEffect(state.playbackSpeed, player) {
        player?.setPlaybackSpeed(state.playbackSpeed)
    }

    LaunchedEffect(state.statusNotice) {
        if (state.statusNotice != null) {
            delay(2800L)
            viewModel.clearStatusNotice()
        }
    }

    // SponsorBlock segment auto-skip + Resume position persistence loop
    LaunchedEffect(state.currentStream?.videoId, player, state.sponsorSegments) {
        val activePlayer = player ?: return@LaunchedEffect
        val stream = state.currentStream ?: return@LaunchedEffect
        val segments: List<SponsorSegment> = state.sponsorSegments
        var tick = 0
        while (true) {
            if (activePlayer.isPlaying) {
                val pos = activePlayer.currentPosition
                val hit = segments.firstOrNull { pos in it.startMs until (it.endMs - 400L) }
                if (hit != null) {
                    activePlayer.seekTo(hit.endMs)
                    sponsorNotice = "Skipped ${hit.category}"
                }
                if (++tick % 6 == 0) {
                    viewModel.savePlaybackProgress(stream.videoId, pos)
                }
            }
            delay(500L)
        }
    }

    LaunchedEffect(sponsorNotice) {
        if (sponsorNotice != null) {
            delay(2500L)
            sponsorNotice = null
        }
    }

    RoadieTheme {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(CarColors.Background)
        ) {
            val metrics = CarViewportMetrics(maxWidth.value, maxHeight.value)
            val baseDensity = LocalDensity.current
            val scaledDensity = remember(baseDensity, metrics.contentScale) {
                Density(
                    density = baseDensity.density * metrics.contentScale,
                    fontScale = baseDensity.fontScale
                )
            }

            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                val inFullscreen = state.isFullscreen && state.currentStream != null
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.systemBars)
                ) {
                    if (!inFullscreen) {
                        YouTubeTopBar(
                            searchQuery = state.searchQuery,
                            isWatchOpen = state.currentStream != null,
                            isParkedMode = state.isParkedMode,
                            audioOnlyMode = state.audioOnlyMode,
                            companionActive = state.companionServerUrl != null,
                            onBackFromWatch = viewModel::closeWatch,
                            onOpenSearch = {
                                viewModel.selectTab(CarTab.SEARCH)
                                viewModel.setKeyboardVisible(true)
                            },
                            onToggleParkedMode = viewModel::toggleParkedMode,
                            onOpenSettings = { viewModel.setSettingsVisible(true) },
                            onRefresh = viewModel::loadHome
                        )
                    }

                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (!inFullscreen) {
                            YouTubeMiniRail(
                                activeTab = state.activeTab,
                                onSelectTab = viewModel::selectTab
                            )
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            AnimatedContent(
                                targetState = state.currentStream,
                                transitionSpec = { fadeIn() togetherWith fadeOut() },
                                label = "youtube_watch_transition"
                            ) { stream ->
                                if (stream != null) {
                                    val subscribed = state.subscribedChannels.contains(stream.channel)
                                    val bookmarked = state.bookmarkedIds.contains(stream.videoId)
                                    YouTubeWatchView(
                                        stream = stream,
                                        displayTitle = state.deArrowTitle ?: stream.title,
                                        isDeArrowActive = state.deArrowTitle != null,
                                        player = player,
                                        wideMode = metrics.useWideWatchLayout,
                                        isUltrawide = metrics.isUltrawide,
                                        isFullscreen = state.isFullscreen,
                                        isParkedMode = state.isParkedMode,
                                        audioOnlyMode = state.audioOnlyMode,
                                        playbackSpeed = state.playbackSpeed,
                                        videoQualityLabel = state.videoQuality.label,
                                        isSubscribed = subscribed,
                                        isBookmarked = bookmarked,
                                        queue = state.queue,
                                        onToggleAudioOnly = viewModel::toggleAudioOnlyMode,
                                        onCycleSpeed = viewModel::cyclePlaybackSpeed,
                                        onCycleQuality = viewModel::cycleVideoQuality,
                                        onToggleBookmark = viewModel::toggleCurrentBookmark,
                                        onToggleSubscribe = { viewModel.toggleSubscription(stream.channel) },
                                        onToggleFullscreen = viewModel::toggleFullscreen,
                                        onSeekTo = { ms -> player?.seekTo(ms) },
                                        onSelectRelated = viewModel::openVideo,
                                        onEnqueueNext = viewModel::enqueueNext,
                                        onEnqueueEnd = viewModel::enqueueEnd,
                                        onRemoveQueueItem = viewModel::removeFromQueue,
                                        onClearQueue = viewModel::clearQueue
                                    )
                                } else {
                                    YouTubeBrowseView(
                                        state = state,
                                        columns = metrics.browseColumns,
                                        onSelectCategory = viewModel::selectCategory,
                                        onOpenVideo = viewModel::openVideo,
                                        onEnqueueEnd = viewModel::enqueueEnd,
                                        onOpenPlaylist = viewModel::openPlaylist,
                                        onClearPlaylist = viewModel::clearSelectedPlaylist
                                    )
                                }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = state.showKeyboard,
                                enter = slideInVertically { it } + fadeIn(),
                                exit = slideOutVertically { it } + fadeOut(),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                            ) {
                                CarTouchKeyboard(
                                    text = state.searchQuery,
                                    onTextChange = viewModel::updateQuery,
                                    onSubmit = viewModel::submitSearch,
                                    onClose = { viewModel.setKeyboardVisible(false) }
                                )
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = sponsorNotice != null || state.statusNotice != null,
                                enter = fadeIn(),
                                exit = fadeOut(),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(20.dp)
                            ) {
                                Surface(
                                    color = Color(0xCC212121),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = sponsorNotice ?: state.statusNotice ?: "",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            if (showWebLoginDialog) {
                                GoogleWebLoginOverlay(
                                    onSignedIn = {
                                        viewModel.refreshWebSignInState()
                                        showWebLoginDialog = false
                                    },
                                    onDismiss = {
                                        viewModel.refreshWebSignInState()
                                        showWebLoginDialog = false
                                    }
                                )
                            }

                            if (state.showSettings) {
                                CarSettingsOverlay(
                                    state = state,
                                    onDismiss = { viewModel.setSettingsVisible(false) },
                                    onToggleAudioOnly = viewModel::toggleAudioOnlyMode,
                                    onToggleHotspotSaver = viewModel::toggleHotspotSaverMode,
                                    onToggleDeArrow = viewModel::toggleDeArrow,
                                    onToggleCompanion = {
                                        if (state.companionServerUrl == null) {
                                            viewModel.setCompanionServerUrl(companionServer.start())
                                        } else {
                                            companionServer.stop()
                                            viewModel.setCompanionServerUrl(null)
                                        }
                                    },
                                    onImportSubs = {
                                        importSubsLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "application/json", "*/*"))
                                    },
                                    onExportSubs = {
                                        exportSubsLauncher.launch("roadie-subscriptions.json")
                                    },
                                    onSaveOAuthCredentials = viewModel::saveOAuthCredentials,
                                    onStartGoogleSignIn = viewModel::startGoogleSignIn,
                                    onStartWebSignIn = {
                                        viewModel.setSettingsVisible(false)
                                        showWebLoginDialog = true
                                    },
                                    onSignOutWeb = viewModel::signOutWeb,
                                    onCancelGoogleSignIn = viewModel::cancelGoogleSignIn,
                                    onSignOutGoogle = viewModel::signOutGoogle,
                                    onSyncGoogleLibrary = viewModel::syncGoogleLibrary
                                )
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = state.errorMessage != null && (state.currentStream != null || state.homeVideos.isNotEmpty() || state.searchResults.isNotEmpty()),
                                enter = fadeIn(),
                                exit = fadeOut(),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 8.dp)
                            ) {
                                Surface(
                                    color = CarColors.SurfaceElevated,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(state.errorMessage ?: "", color = CarColors.TextPrimary, fontSize = 14.sp)
                                        Spacer(Modifier.width(12.dp))
                                        IconButton(onClick = viewModel::clearError, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = CarColors.TextPrimary)
                                        }
                                    }
                                }
                            }

                            if (state.loadingStream) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.55f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = CarColors.Accent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YouTubeTopBar(
    searchQuery: String,
    isWatchOpen: Boolean,
    isParkedMode: Boolean,
    audioOnlyMode: Boolean,
    companionActive: Boolean,
    onBackFromWatch: () -> Unit,
    onOpenSearch: () -> Unit,
    onToggleParkedMode: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isWatchOpen) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .carFocusable(CircleShape, onBackFromWatch),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CarColors.TextPrimary)
                }
                Spacer(Modifier.width(6.dp))
            }

            Box(
                modifier = Modifier
                    .width(30.dp)
                    .height(21.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(CarColors.Accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(7.dp))
            Text(
                text = "Roadie",
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp
            )

            Spacer(Modifier.width(24.dp))

            Surface(
                color = Color(0xFF121212),
                shape = CircleShape,
                border = BorderStroke(1.dp, Color(0xFF303030)),
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .carFocusable(CircleShape, onOpenSearch)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = searchQuery.ifEmpty { "Search" },
                        color = if (searchQuery.isEmpty()) CarColors.TextSecondary else CarColors.TextPrimary,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 18.dp, end = 8.dp)
                    )
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .fillMaxHeight()
                            .background(Color(0xFF222222)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.Search, contentDescription = "Search", tint = CarColors.TextPrimary, modifier = Modifier.size(20.dp))
                    }
                }
            }

            Spacer(Modifier.width(10.dp))

            Surface(
                color = Color(0xFF222222),
                shape = CircleShape,
                modifier = Modifier
                    .size(40.dp)
                    .carFocusable(CircleShape, onOpenSearch)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Keyboard, contentDescription = "Keyboard", tint = CarColors.TextPrimary, modifier = Modifier.size(19.dp))
                }
            }

            Spacer(Modifier.width(12.dp))

            Surface(
                color = if (isParkedMode) Color(0xFF272727) else CarColors.Accent.copy(alpha = 0.2f),
                shape = CircleShape,
                modifier = Modifier
                    .height(36.dp)
                    .carFocusable(CircleShape, onToggleParkedMode)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isParkedMode) Icons.Default.LocalParking else Icons.Default.DirectionsCar,
                        contentDescription = null,
                        tint = if (isParkedMode) CarColors.TextPrimary else CarColors.Accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isParkedMode) "Parked" else "Drive",
                        color = CarColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .carFocusable(CircleShape, onOpenSettings),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (companionActive) Icons.Default.Wifi else Icons.Default.Settings,
                    contentDescription = "Settings",
                    tint = if (companionActive || audioOnlyMode) CarColors.Accent else CarColors.TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(2.dp))
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .carFocusable(CircleShape, onRefresh),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = CarColors.TextPrimary, modifier = Modifier.size(20.dp))
            }
        }
        HorizontalDivider(color = Color(0xFF272727), thickness = 1.dp)
    }
}

@Composable
private fun YouTubeMiniRail(
    activeTab: CarTab,
    onSelectTab: (CarTab) -> Unit
) {
    Column(
        modifier = Modifier
            .width(72.dp)
            .fillMaxHeight()
            .background(CarColors.Background)
            .padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        MiniRailButton(
            icon = if (activeTab == CarTab.HOME) Icons.Default.Home else Icons.Outlined.Home,
            label = "Home",
            selected = activeTab == CarTab.HOME,
            onClick = { onSelectTab(CarTab.HOME) }
        )
        Spacer(Modifier.height(6.dp))
        MiniRailButton(
            icon = if (activeTab == CarTab.SEARCH) Icons.Default.Search else Icons.Outlined.Search,
            label = "Search",
            selected = activeTab == CarTab.SEARCH,
            onClick = { onSelectTab(CarTab.SEARCH) }
        )
        Spacer(Modifier.height(6.dp))
        MiniRailButton(
            icon = if (activeTab == CarTab.SUBSCRIPTIONS) Icons.Default.Subscriptions else Icons.Outlined.Subscriptions,
            label = "Subs",
            selected = activeTab == CarTab.SUBSCRIPTIONS,
            onClick = { onSelectTab(CarTab.SUBSCRIPTIONS) }
        )
        Spacer(Modifier.height(6.dp))
        MiniRailButton(
            icon = if (activeTab == CarTab.SAVED) Icons.Default.Bookmark else Icons.Outlined.BookmarkBorder,
            label = "Saved",
            selected = activeTab == CarTab.SAVED,
            onClick = { onSelectTab(CarTab.SAVED) }
        )
        Spacer(Modifier.height(6.dp))
        MiniRailButton(
            icon = if (activeTab == CarTab.HISTORY) Icons.Default.History else Icons.Outlined.History,
            label = "History",
            selected = activeTab == CarTab.HISTORY,
            onClick = { onSelectTab(CarTab.HISTORY) }
        )
    }
}

@Composable
private fun MiniRailButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(64.dp)
            .background(if (selected) Color(0xFF272727) else Color.Transparent, RoundedCornerShape(10.dp))
            .carFocusable(RoundedCornerShape(10.dp), onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun YouTubeBrowseView(
    state: RoadieUiState,
    columns: Int,
    onSelectCategory: (CategoryChip) -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onEnqueueEnd: (VideoItem) -> Unit,
    onOpenPlaylist: (UserPlaylist) -> Unit,
    onClearPlaylist: () -> Unit
) {
    val videos = when (state.activeTab) {
        CarTab.HOME -> state.homeVideos
        CarTab.SEARCH -> state.searchResults
        CarTab.SAVED -> if (state.selectedPlaylistId != null) state.playlistVideos else state.bookmarkedVideos
        CarTab.HISTORY -> state.historyVideos
        CarTab.SUBSCRIPTIONS -> state.homeVideos.filter { state.subscribedChannels.contains(it.channel) }
            .ifEmpty { state.historyVideos.filter { state.subscribedChannels.contains(it.channel) } }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        if (state.activeTab == CarTab.HOME) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                items(DefaultCarCategories, key = { it.label }) { chip ->
                    val selected = state.selectedCategory == chip.label
                    Surface(
                        color = if (selected) Color(0xFFF1F1F1) else Color(0xFF272727),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .height(34.dp)
                            .carFocusable(RoundedCornerShape(8.dp)) { onSelectCategory(chip) }
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = chip.label,
                                color = if (selected) Color(0xFF0F0F0F) else Color(0xFFF1F1F1),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        } else if (state.activeTab == CarTab.SAVED && (state.userPlaylists.isNotEmpty() || state.selectedPlaylistId != null)) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                item(key = "all_saved") {
                    val selected = state.selectedPlaylistId == null
                    Surface(
                        color = if (selected) Color(0xFFF1F1F1) else Color(0xFF272727),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .height(34.dp)
                            .carFocusable(RoundedCornerShape(8.dp), onClearPlaylist)
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Saved (${state.bookmarkedVideos.size})",
                                color = if (selected) Color(0xFF0F0F0F) else Color(0xFFF1F1F1),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
                items(state.userPlaylists, key = { it.id }) { playlist ->
                    val selected = state.selectedPlaylistId == playlist.id
                    Surface(
                        color = if (selected) Color(0xFFF1F1F1) else Color(0xFF272727),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .height(34.dp)
                            .carFocusable(RoundedCornerShape(8.dp)) { onOpenPlaylist(playlist) }
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${playlist.title} (${playlist.itemCount})",
                                color = if (selected) Color(0xFF0F0F0F) else Color(0xFFF1F1F1),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        } else {
            Spacer(Modifier.height(12.dp))
        }

        when {
            state.loadingFeed || (state.activeTab == CarTab.SAVED && state.loadingLibrary) -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CarColors.Accent)
                }
            }
            videos.isEmpty() -> {
                val emptyText = when (state.activeTab) {
                    CarTab.SAVED -> "No saved videos yet. Tap Save on any Watch page."
                    CarTab.HISTORY -> "Your local watch history is empty."
                    CarTab.SUBSCRIPTIONS -> "Subscribe to channels on any Watch page to see them here."
                    else -> state.errorMessage ?: "No videos available."
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(emptyText, color = CarColors.TextSecondary, fontSize = 16.sp)
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(videos, key = { it.id }) { video ->
                        YouTubeVideoTile(
                            video = video,
                            onClick = { onOpenVideo(video) },
                            onEnqueue = { onEnqueueEnd(video) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YouTubeVideoTile(
    video: VideoItem,
    onClick: () -> Unit,
    onEnqueue: () -> Unit
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed || focused) 1.02f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "yt_tile_scale"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp &&
                    (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter)
                ) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .then(
                    if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(12.dp)) else Modifier
                )
                .background(CarColors.Surface)
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(video.thumbnailUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (video.isLive) {
                Surface(
                    color = Color(0xCCFF0000),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "LIVE",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            } else if (video.durationText.isNotEmpty()) {
                Surface(
                    color = Color(0xCC000000),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                ) {
                    Text(
                        text = video.durationText,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            ChannelAvatar(name = video.channel, size = 34)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    color = CarColors.TextPrimary,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = listOf(video.channel, video.viewCountText)
                        .filter { it.isNotBlank() }
                        .joinToString(" • "),
                    color = CarColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .carFocusable(CircleShape, onEnqueue),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                    contentDescription = "Add to queue",
                    tint = CarColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ChannelAvatar(name: String, size: Int) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
    val color = AvatarPalette[abs(name.hashCode()) % AvatarPalette.size]
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(color),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            color = Color.White,
            fontSize = (size * 0.44f).sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun YouTubeWatchView(
    stream: ResolvedStream,
    displayTitle: String,
    isDeArrowActive: Boolean,
    player: Player?,
    wideMode: Boolean,
    isUltrawide: Boolean,
    isFullscreen: Boolean,
    isParkedMode: Boolean,
    audioOnlyMode: Boolean,
    playbackSpeed: Float,
    videoQualityLabel: String,
    isSubscribed: Boolean,
    isBookmarked: Boolean,
    queue: List<VideoItem>,
    onToggleAudioOnly: () -> Unit,
    onCycleSpeed: () -> Unit,
    onCycleQuality: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleSubscribe: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSelectRelated: (VideoItem) -> Unit,
    onEnqueueNext: (VideoItem) -> Unit,
    onEnqueueEnd: (VideoItem) -> Unit,
    onRemoveQueueItem: (String) -> Unit,
    onClearQueue: () -> Unit
) {
    val context = LocalContext.current
    val showVideoSurface = !audioOnlyMode

    val playerColumn: @Composable (Modifier) -> Unit = { mod ->
        Column(modifier = mod) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(if (isFullscreen) 0.dp else 12.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (showVideoSurface && stream.useWebFallback) {
                    AndroidView(
                        factory = { ctx ->
                            android.webkit.WebView(ctx).apply {
                                setBackgroundColor(android.graphics.Color.BLACK)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.mediaPlaybackRequiresUserGesture = false
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                                    androidx.webkit.WebViewCompat.addDocumentStartJavaScript(
                                        this,
                                        io.roadie.innertube.WebStreamExtractor.AD_AND_PLAYER_HOOK_JS,
                                        setOf("https://m.youtube.com", "https://www.youtube.com")
                                    )
                                }
                                webChromeClient = android.webkit.WebChromeClient()
                                webViewClient = object : android.webkit.WebViewClient() {
                                    override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        view?.evaluateJavascript(
                                            """
                                            (function(){
                                              var style = document.getElementById('roadie-clean-style');
                                              if (!style) {
                                                style = document.createElement('style');
                                                style.id = 'roadie-clean-style';
                                                style.textContent = 'ytm-mobile-topbar-renderer,header,ytm-single-column-watch-next-results-renderer,.related-chips-slot-wrapper,ytm-engagement-panel-section-list-renderer{display:none!important;} #player-container-id,.player-container{position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;z-index:9999!important;background:#000!important;} video{width:100vw!important;height:100vh!important;object-fit:contain!important;}';
                                                document.head.appendChild(style);
                                              }
                                              var tries = 0;
                                              var t = setInterval(function(){
                                                var v = document.querySelector('video');
                                                if (v) { v.muted = false; v.play().catch(function(){}); }
                                                var unmute = document.querySelector('.ytp-unmute, button[aria-label*="Unmute" i]');
                                                if (unmute) { unmute.click(); }
                                                if (++tries >= 10) clearInterval(t);
                                              }, 500);
                                            })();
                                            """.trimIndent(),
                                            null
                                        )
                                    }
                                }
                                loadFallbackUrl(this, stream.streamUrl)
                            }
                        },
                        update = { webView ->
                            if (webView.tag != stream.streamUrl) {
                                loadFallbackUrl(webView, stream.streamUrl)
                            }
                            webView.evaluateJavascript(
                                "(function(){var v=document.querySelector('video');if(v){v.playbackRate=$playbackSpeed;}})();",
                                null
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (showVideoSurface) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                this.player = player
                                useController = true
                                setFullscreenButtonClickListener { onToggleFullscreen() }
                            }
                        },
                        update = {
                            it.player = player
                            it.setFullscreenButtonClickListener { onToggleFullscreen() }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(stream.thumbnailUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = displayTitle,
                        contentScale = ContentScale.Crop,
                        alpha = 0.25f,
                        modifier = Modifier.fillMaxSize()
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = if (audioOnlyMode) Icons.Default.Headphones else Icons.Default.DirectionsCar,
                            contentDescription = null,
                            tint = CarColors.Accent,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (audioOnlyMode && isParkedMode) "Audio-only stream" else "Audio-only while driving",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Surface(
                    color = Color(0x88000000),
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(38.dp)
                        .carFocusable(CircleShape, onToggleFullscreen)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = if (isFullscreen) "Exit fullscreen" else "Fullscreen",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            if (!isFullscreen) {
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = displayTitle,
                        color = CarColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (isDeArrowActive) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = Color(0xFF272727),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "DeArrow",
                                color = Color(0xFF60A5FA),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                if (stream.chapters.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(stream.chapters, key = { it.startMs }) { chapter: VideoChapter ->
                            Surface(
                                color = Color(0xFF222222),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .height(30.dp)
                                    .carFocusable(RoundedCornerShape(8.dp)) { onSeekTo(chapter.startMs) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = chapter.timestampLabel,
                                        color = CarColors.Accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = chapter.title,
                                        color = CarColors.TextPrimary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ChannelAvatar(name = stream.channel, size = 32)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stream.channel,
                        color = CarColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = if (audioOnlyMode) CarColors.Accent.copy(alpha = 0.25f) else Color(0xFF272727),
                        shape = CircleShape,
                        modifier = Modifier
                            .height(34.dp)
                            .carFocusable(CircleShape, onToggleAudioOnly)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Headphones,
                                contentDescription = "Audio only",
                                tint = if (audioOnlyMode) CarColors.Accent else Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Audio",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = Color(0xFF272727),
                        shape = CircleShape,
                        modifier = Modifier
                            .height(34.dp)
                            .carFocusable(CircleShape, onCycleQuality)
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = videoQualityLabel,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = if (isBookmarked) CarColors.Accent.copy(alpha = 0.25f) else Color(0xFF272727),
                        shape = CircleShape,
                        modifier = Modifier
                            .height(34.dp)
                            .carFocusable(CircleShape, onToggleBookmark)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Default.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "Save",
                                tint = if (isBookmarked) CarColors.Accent else Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (isBookmarked) "Saved" else "Save",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = Color(0xFF272727),
                        shape = CircleShape,
                        modifier = Modifier
                            .height(34.dp)
                            .carFocusable(CircleShape, onCycleSpeed)
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val speedLabel = if (playbackSpeed == 1.0f || playbackSpeed == 2.0f) {
                                "${playbackSpeed.toInt()}x"
                            } else {
                                "${playbackSpeed}x"
                            }
                            Text(
                                text = speedLabel,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = if (isSubscribed) Color(0xFF272727) else Color(0xFFF1F1F1),
                        shape = CircleShape,
                        modifier = Modifier
                            .height(34.dp)
                            .carFocusable(CircleShape, onToggleSubscribe)
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isSubscribed) "Subscribed" else "Subscribe",
                                color = if (isSubscribed) Color.White else Color(0xFF0F0F0F),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }

    val upNextColumn: @Composable (Modifier) -> Unit = { mod ->
        LazyColumn(
            modifier = mod,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            if (queue.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Queue (${queue.size})",
                            color = CarColors.Accent,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Clear",
                            color = CarColors.TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .carFocusable(RoundedCornerShape(6.dp), onClearQueue)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                items(queue, key = { "q_${it.id}" }) { queued ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF1A1A1A), RoundedCornerShape(8.dp))
                            .carFocusable(RoundedCornerShape(8.dp)) {
                                onRemoveQueueItem(queued.id)
                                onSelectRelated(queued)
                            }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = queued.title,
                                color = CarColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(queued.channel, color = CarColors.TextSecondary, fontSize = 11.sp, maxLines = 1)
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .carFocusable(CircleShape) { onRemoveQueueItem(queued.id) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Remove", tint = CarColors.TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Up next",
                    color = CarColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = if (queue.isNotEmpty()) 6.dp else 0.dp, bottom = 2.dp)
                )
            }
            items(stream.relatedVideos, key = { it.id }) { related ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .carFocusable(RoundedCornerShape(8.dp)) { onSelectRelated(related) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .width(146.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CarColors.Surface)
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(related.thumbnailUrl)
                                .crossfade(true)
                                .build(),
                            contentDescription = related.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (related.durationText.isNotEmpty()) {
                            Surface(
                                color = Color(0xCC000000),
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                            ) {
                                Text(
                                    text = related.durationText,
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = related.title,
                            color = CarColors.TextPrimary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(related.channel, color = CarColors.TextSecondary, fontSize = 12.sp, maxLines = 1)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            Text(
                                text = "Play next",
                                color = Color(0xFF93C5FD),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .carFocusable(RoundedCornerShape(4.dp)) { onEnqueueNext(related) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                            Text(
                                text = "+Queue",
                                color = CarColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .carFocusable(RoundedCornerShape(4.dp)) { onEnqueueEnd(related) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (isFullscreen) {
        playerColumn(Modifier.fillMaxSize())
    } else if (wideMode) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            playerColumn(Modifier.weight(if (isUltrawide) 1.45f else 1.75f).fillMaxHeight())
            upNextColumn(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            playerColumn(Modifier.fillMaxWidth().weight(1.2f))
            upNextColumn(Modifier.fillMaxWidth().weight(1f))
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GoogleWebLoginOverlay(
    onSignedIn: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.8f)),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = Color(0xFF181818),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color(0xFF303030)),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.88f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Sign in to YouTube",
                        color = CarColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .carFocusable(CircleShape, onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = CarColors.TextPrimary)
                    }
                }
                HorizontalDivider(color = Color(0xFF2B2B2B))
                AndroidView(
                    factory = { ctx ->
                        android.webkit.WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : android.webkit.WebViewClient() {
                                override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    val cm = android.webkit.CookieManager.getInstance()
                                    cm.flush()
                                    val cookies = cm.getCookie("https://www.youtube.com").orEmpty()
                                    if ((cookies.contains("SAPISID=") || cookies.contains("SID=")) &&
                                        url?.contains("youtube.com") == true
                                    ) {
                                        onSignedIn()
                                    }
                                }
                            }
                            loadUrl("https://accounts.google.com/ServiceLogin?service=youtube&continue=https://m.youtube.com/")
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

private fun loadFallbackUrl(webView: android.webkit.WebView, url: String) {
    webView.tag = url
    webView.loadUrl(url)
}

@Composable
private fun CarSettingsOverlay(
    state: RoadieUiState,
    onDismiss: () -> Unit,
    onToggleAudioOnly: () -> Unit,
    onToggleHotspotSaver: () -> Unit,
    onToggleDeArrow: () -> Unit,
    onToggleCompanion: () -> Unit,
    onImportSubs: () -> Unit,
    onExportSubs: () -> Unit,
    onSaveOAuthCredentials: (String, String) -> Unit,
    onStartGoogleSignIn: () -> Unit,
    onStartWebSignIn: () -> Unit,
    onSignOutWeb: () -> Unit,
    onCancelGoogleSignIn: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onSyncGoogleLibrary: () -> Unit
) {
    var clientIdInput by remember(state.oauthClientId) { mutableStateOf(state.oauthClientId) }
    var clientSecretInput by remember(state.oauthClientSecret) { mutableStateOf(state.oauthClientSecret) }
    var showClientConfig by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = Color(0xFF181818),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color(0xFF303030)),
            modifier = Modifier
                .width(560.dp)
                .padding(vertical = 20.dp)
                .clickable(enabled = false, onClick = {})
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Roadie Car Settings",
                        color = CarColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .carFocusable(CircleShape, onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = CarColors.TextPrimary)
                    }
                }
                HorizontalDivider(color = Color(0xFF2B2B2B))

                // Google Account & YouTube Library (OAuth TV Device-Code Flow — works with or without GMS)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF222222), RoundedCornerShape(10.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Google Account & YouTube Library",
                        color = CarColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    when {
                        state.googleAccount != null -> {
                            val label = state.googleAccount.displayName
                                .ifBlank { state.googleAccount.email }
                                .ifBlank { "Google Account Connected" }
                            Text(
                                text = "Signed in: $label (${state.userPlaylists.size} playlists)",
                                color = CarColors.TextSecondary,
                                fontSize = 12.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    color = CarColors.Accent,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .carFocusable(RoundedCornerShape(8.dp), onSyncGoogleLibrary)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text("Sync Library & Playlists", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                Surface(
                                    color = Color(0xFF333333),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .height(38.dp)
                                        .carFocusable(RoundedCornerShape(8.dp), onSignOutGoogle)
                                ) {
                                    Box(modifier = Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                                        Text("Sign Out", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                        state.deviceCodePrompt != null -> {
                            Text(
                                text = "On your phone, open ${state.deviceCodePrompt.verificationUrl} and enter:",
                                color = CarColors.TextSecondary,
                                fontSize = 12.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = state.deviceCodePrompt.userCode,
                                    color = Color.White,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 3.sp
                                )
                                Surface(
                                    color = Color(0xFF333333),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .height(36.dp)
                                        .carFocusable(RoundedCornerShape(8.dp), onCancelGoogleSignIn)
                                ) {
                                    Box(modifier = Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                                        Text("Cancel", color = Color.White, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        else -> {
                            Text(
                                text = state.authStatusMessage
                                    ?: if (state.webSignedIn) {
                                        "Signed in via YouTube Web session (helps prevent bot checks)."
                                    } else {
                                        "Sign in with Google to prevent bot checks—no Play Services or API key needed."
                                    },
                                color = CarColors.TextSecondary,
                                fontSize = 12.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    color = CarColors.Accent,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .carFocusable(
                                            RoundedCornerShape(8.dp),
                                            if (state.webSignedIn) onSignOutWeb else onStartWebSignIn
                                        )
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (state.webSignedIn) "Sign Out (Web)" else "Sign in with Google",
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                Surface(
                                    color = Color(0xFF333333),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .height(38.dp)
                                        .carFocusable(RoundedCornerShape(8.dp)) { showClientConfig = !showClientConfig }
                                ) {
                                    Box(modifier = Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                                        Text("OAuth TV", color = Color.White, fontSize = 12.sp)
                                    }
                                }
                            }
                            if (showClientConfig) {
                                OutlinedTextField(
                                    value = clientIdInput,
                                    onValueChange = { clientIdInput = it },
                                    label = { Text("Google OAuth TV Client ID", fontSize = 11.sp) },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedBorderColor = CarColors.Accent,
                                        unfocusedBorderColor = Color(0xFF444444),
                                        focusedLabelColor = CarColors.TextSecondary,
                                        unfocusedLabelColor = CarColors.TextSecondary
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = clientSecretInput,
                                    onValueChange = { clientSecretInput = it },
                                    label = { Text("Client Secret (if required)", fontSize = 11.sp) },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedBorderColor = CarColors.Accent,
                                        unfocusedBorderColor = Color(0xFF444444),
                                        focusedLabelColor = CarColors.TextSecondary,
                                        unfocusedLabelColor = CarColors.TextSecondary
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Surface(
                                    color = Color(0xFF2E2E2E),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(36.dp)
                                        .carFocusable(RoundedCornerShape(8.dp)) {
                                            onSaveOAuthCredentials(clientIdInput, clientSecretInput)
                                            showClientConfig = false
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text("Save OAuth Credentials", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsToggleRow(
                    title = "Audio-Only Mode",
                    subtitle = "Stream audio-only even while parked",
                    enabled = state.audioOnlyMode,
                    onClick = onToggleAudioOnly
                )
                SettingsToggleRow(
                    title = "Hotspot Data Saver (480p)",
                    subtitle = "Cap video resolution to save tethered mobile data",
                    enabled = state.hotspotSaverMode,
                    onClick = onToggleHotspotSaver
                )
                SettingsToggleRow(
                    title = "DeArrow Clean Titles",
                    subtitle = "Replace clickbait titles with community titles",
                    enabled = state.deArrowEnabled,
                    onClick = onToggleDeArrow
                )
                SettingsToggleRow(
                    title = "Send to Car (Wi-Fi Companion)",
                    subtitle = state.companionServerUrl?.let { "Open $it on passenger phone" }
                        ?: "Start local hotspot web queue (no Play Services needed)",
                    enabled = state.companionServerUrl != null,
                    onClick = onToggleCompanion
                )

                HorizontalDivider(color = Color(0xFF2B2B2B))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = Color(0xFF272727),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .carFocusable(RoundedCornerShape(10.dp), onImportSubs)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("Import Takeout / NewPipe", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    Surface(
                        color = Color(0xFF272727),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .carFocusable(RoundedCornerShape(10.dp), onExportSubs)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("Export Subs (${state.subscribedChannels.size})", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF222222), RoundedCornerShape(10.dp))
            .carFocusable(RoundedCornerShape(10.dp), onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = CarColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = CarColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        Surface(
            color = if (enabled) CarColors.Accent else Color(0xFF3A3A3A),
            shape = CircleShape
        ) {
            Text(
                text = if (enabled) "ON" else "OFF",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}
