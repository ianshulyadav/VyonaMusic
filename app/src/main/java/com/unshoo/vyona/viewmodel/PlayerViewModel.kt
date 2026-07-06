package com.unshoo.vyona.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import android.webkit.CookieManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.codetrio.spatialflow.data.db.HistoryEventEntity
import com.codetrio.spatialflow.data.db.PlaylistDao
import com.codetrio.spatialflow.data.innertube.AccountManager
import com.codetrio.spatialflow.data.innertube.InnerTubeClient
import com.codetrio.spatialflow.data.innertube.UserProfile
import com.codetrio.spatialflow.data.innertube.YouTubeMusic
import com.codetrio.spatialflow.data.innertube.YouTubeTelemetryManager
import com.codetrio.spatialflow.data.lyrics.LrcParser
import com.codetrio.spatialflow.data.lyrics.LyricsRepository
import com.codetrio.spatialflow.data.lyrics.LyricsResult
import com.unshoo.vyona.data.SearchFilter
import com.unshoo.vyona.data.SearchResultItem
import com.unshoo.vyona.data.VyonaSong
import com.unshoo.vyona.data.YouTubeSearchClient
import com.unshoo.vyona.data.model.Lyrics
import com.unshoo.vyona.data.model.Song
import com.unshoo.vyona.data.model.SyncedLine
import com.unshoo.vyona.data.model.SyncedWord
import com.unshoo.vyona.data.preferences.CarouselStyle
import com.unshoo.vyona.data.preferences.FullPlayerLoadingTweaks
import com.unshoo.vyona.data.preferences.ThemePreference
import com.unshoo.vyona.presentation.viewmodel.StablePlayerState
import com.unshoo.vyona.presentation.viewmodel.LyricsSearchUiState
import com.unshoo.vyona.data.model.ArtistRef
import com.unshoo.vyona.ui.theme.ColorSchemePair
import com.unshoo.vyona.presentation.viewmodel.FullPlayerSlice
import com.unshoo.vyona.ui.theme.ArtworkSchemeEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.Calendar

@HiltViewModel
class PlayerViewModel @Inject constructor(
    application: Application,
    private val playlistDao: PlaylistDao
) : AndroidViewModel(application) {
    companion object {
        private const val TAG = "PlayerViewModel"
    }

    private val player = ExoPlayer.Builder(application).build()
    private val lyricsRepository = LyricsRepository.getInstance(application)
    private var searchJob: Job? = null
    private var playbackJob: Job? = null
    private var autoQueueJob: Job? = null
    private var currentPlaybackToken = 0L

    // YouTube telemetry manager — sends watchtime/playback pings to YT Music history
    private val telemetry = YouTubeTelemetryManager(
        httpClient = OkHttpClient(),
        clientProvider = { InnerTubeClient }
    )

    // User profile (name, handle, avatar)
    private val _userProfile = MutableStateFlow<UserProfile?>(null)
    val userProfile: StateFlow<UserProfile?> = _userProfile.asStateFlow()

    // Sync enabled flag backed by AccountManager SharedPrefs
    private val _syncEnabled = MutableStateFlow(
        AccountManager.isSyncEnabled(application)
    )
    val syncEnabled: StateFlow<Boolean> = _syncEnabled.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentSong = MutableStateFlow<VyonaSong?>(null)
    val currentSong: StateFlow<VyonaSong?> = _currentSong.asStateFlow()

    private val _currentThemedAlbumArtUri = MutableStateFlow<String?>(null)
    val currentThemedAlbumArtUri = _currentThemedAlbumArtUri.asStateFlow()

    private val _colorSchemePair = MutableStateFlow<ColorSchemePair?>(null)
    val colorSchemePair: StateFlow<ColorSchemePair?> = _colorSchemePair.asStateFlow()

    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition: StateFlow<Long> = _currentPosition.asStateFlow()

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    private val _currentLyrics = MutableStateFlow<Lyrics?>(null)
    private val _isLoadingLyrics = MutableStateFlow(false)
    private val _lyricsSyncOffset = MutableStateFlow(0)

    private val _isPlayerExpanded = MutableStateFlow(false)
    val isPlayerExpanded: StateFlow<Boolean> = _isPlayerExpanded.asStateFlow()
    fun expandPlayerSheet() = setPlayerExpanded(true)

    val sheetState: StateFlow<com.unshoo.vyona.presentation.viewmodel.PlayerSheetState> = _isPlayerExpanded
        .map { expanded ->
            if (expanded) com.unshoo.vyona.presentation.viewmodel.PlayerSheetState.EXPANDED
            else com.unshoo.vyona.presentation.viewmodel.PlayerSheetState.COLLAPSED
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.unshoo.vyona.presentation.viewmodel.PlayerSheetState.COLLAPSED)

    private val _predictiveBackCollapseFraction = MutableStateFlow(0f)
    val predictiveBackCollapseFraction: StateFlow<Float> = _predictiveBackCollapseFraction.asStateFlow()
    fun updatePredictiveBackCollapseFraction(fraction: Float) { _predictiveBackCollapseFraction.value = fraction }

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private val _searchResults = MutableStateFlow<List<SearchResultItem>>(emptyList())
    val searchResults: StateFlow<List<SearchResultItem>> = _searchResults.asStateFlow()
    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()
    private val _searchFilter = MutableStateFlow(SearchFilter.ALL)
    val searchFilter: StateFlow<SearchFilter> = _searchFilter.asStateFlow()
    private val _searchActive = MutableStateFlow(false)
    val searchActive: StateFlow<Boolean> = _searchActive.asStateFlow()

    private val _queue = MutableStateFlow<List<VyonaSong>>(emptyList())
    val queue: StateFlow<List<VyonaSong>> = _queue.asStateFlow()
    private val _currentQueueIndex = MutableStateFlow(-1)
    val currentQueueIndex: StateFlow<Int> = _currentQueueIndex.asStateFlow()

    val uiQueueFlow: StateFlow<ImmutableList<Song>> = _queue
        .map { list -> list.map { it.toSong() }.toImmutableList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), persistentListOf())

    val stablePlayerState: StateFlow<StablePlayerState> = combine(
        listOf(
            _currentSong,
            _isPlaying,
            _duration,
            _currentLyrics,
            _isLoadingLyrics,
            _isBuffering,
            _currentQueueIndex
        )
    ) { values ->
        val song = values[0] as VyonaSong?
        val playing = values[1] as Boolean
        val dur = values[2] as Long
        val lyrics = values[3] as Lyrics?
        val loadingLyrics = values[4] as Boolean
        val buffering = values[5] as Boolean
        val queueIndex = values[6] as Int
        StablePlayerState(
            currentSong = song?.toSong()?.copy(duration = dur),
            currentMediaItemIndex = queueIndex,
            isPlaying = playing,
            playWhenReady = playing,
            totalDuration = dur,
            isLoadingLyrics = loadingLyrics,
            lyrics = lyrics,
            isBuffering = buffering
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StablePlayerState())

    val fullPlayerSlice: StateFlow<com.unshoo.vyona.presentation.viewmodel.FullPlayerSlice> = _lyricsSyncOffset
        .map { com.unshoo.vyona.presentation.viewmodel.FullPlayerSlice(lyricsSyncOffset = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.unshoo.vyona.presentation.viewmodel.FullPlayerSlice())

    private val _lyricsSearchUiState = MutableStateFlow<LyricsSearchUiState>(LyricsSearchUiState.Idle)
    val lyricsSearchUiState: StateFlow<LyricsSearchUiState> = _lyricsSearchUiState.asStateFlow()

    private val _isLoggedIn = MutableStateFlow(false)
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    // Recently played history
    private val _historyState = MutableStateFlow<List<VyonaSong>>(emptyList())
    val historyState: StateFlow<List<VyonaSong>> = _historyState.asStateFlow()
    private val _isLoadingHistory = MutableStateFlow(false)
    val isLoadingHistory: StateFlow<Boolean> = _isLoadingHistory.asStateFlow()

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _isPlaying.value = isPlaying
                // Inform telemetry so watchtime pings pause/resume correctly
                telemetry.onPlaybackStateChanged(isPlaying)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _isBuffering.value = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    _duration.value = player.duration.takeIf { it > 0 } ?: _duration.value
                }
                if (playbackState == Player.STATE_ENDED) skipNext()
            }
        })

        viewModelScope.launch {
            _currentSong.collect { song ->
                if (song == null) {
                    _colorSchemePair.value = null
                    _currentThemedAlbumArtUri.value = null
                } else {
                    _colorSchemePair.value = com.unshoo.vyona.ui.theme.ArtworkSchemeEngine.extract(application, song.thumbnailUrl)
                    _currentThemedAlbumArtUri.value = song.thumbnailUrl
                }
            }
        }

        // Smooth 120fps-capable position updates: 16ms when playing, 250ms when paused
        viewModelScope.launch {
            while (true) {
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.takeIf { it > 0 } ?: _duration.value
                _currentPosition.value = pos
                _duration.value = dur
                // Feed position into telemetry for watchtime heartbeats
                if (player.isPlaying) {
                    telemetry.updateProgress(pos, dur)
                    delay(16L)
                } else {
                    delay(250L)
                }
            }
        }

        // Load recently played history on startup
        loadRecentlyPlayed()
        // Load profile if already signed in
        val savedCookie = AccountManager.getAuthCookie(application)
        if (!savedCookie.isNullOrBlank()) {
            YouTubeMusic.setCookie(savedCookie)
            loadUserProfile()
        }
    }

    fun playSong(song: VyonaSong) {
        val nextQueue = _queue.value.toMutableList()
        if (nextQueue.none { it.videoId == song.videoId }) nextQueue.add(song)
        _queue.value = nextQueue
        _currentQueueIndex.value = nextQueue.indexOfFirst { it.videoId == song.videoId }
        startPlayback(song)
    }

    fun playSongAtIndex(index: Int) {
        val songs = _queue.value
        if (index in songs.indices) {
            _currentQueueIndex.value = index
            startPlayback(songs[index])
        }
    }

    private fun startPlayback(song: VyonaSong) {
        currentPlaybackToken++
        val token = currentPlaybackToken
        playbackJob?.cancel()
        _currentSong.value = song
        _isPlaying.value = true // Instantly update playing state to reflect play UI changes
        _currentLyrics.value = null
        _currentPosition.value = 0L
        _duration.value = parseDurationText(song.durationText)
        _isBuffering.value = true
        fetchLyricsForCurrentSong()
        // Stop previous telemetry session before starting new one
        telemetry.stopTelemetry()

        playbackJob = viewModelScope.launch {
            YouTubeMusic.getStreamUrl(song.videoId).fold(
                onSuccess = { streamUrl ->
                    if (token != currentPlaybackToken) return@fold
                    val durationMs = parseDurationText(song.durationText)
                    val item = MediaItem.Builder()
                        .setUri(streamUrl)
                        .setMediaId(song.videoId)
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(song.title)
                                .setArtist(song.artist)
                                .setArtworkUri(song.thumbnailUrl?.let(Uri::parse))
                                .build()
                        )
                        .build()
                    player.setMediaItem(item)
                    player.prepare()
                    player.playWhenReady = true
                    _isPlaying.value = true
                    recordSongHistory(song)
                    appendRelatedSongs(song.videoId)
                    // Start YT Music history telemetry for this song
                    telemetry.onSongChanged(song.videoId, durationMs)
                },
                onFailure = { error ->
                    if (token != currentPlaybackToken) return@fold
                    _isPlaying.value = false
                    _isBuffering.value = false
                    sendToast("Unable to play ${song.title}")
                    Log.e(TAG, "Stream resolution failed for ${song.videoId}", error)
                }
            )
        }
    }

    /** Records a play event to local Room DB and refreshes history feed. */
    private fun recordSongHistory(song: VyonaSong) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                playlistDao.insertHistoryEvent(
                    HistoryEventEntity(
                        eventId = 0L,
                        songId = song.videoId,
                        title = song.title,
                        artist = song.artist,
                        duration = parseDurationText(song.durationText),
                        thumbnailUrl = song.thumbnailUrl,
                        timestamp = System.currentTimeMillis(),
                        hourOfDay = hour
                    )
                )
                // Instantly update the in-memory cache so Recently Played UI updates without delay!
                synchronized(cachedHistorySongs) {
                    cachedHistorySongs.removeAll { it.videoId == song.videoId }
                    cachedHistorySongs.add(0, song)
                }
                _historyState.value = cachedHistorySongs.toList().take(historyLimit)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to record song history", e)
            }
        }
    }

    private val cachedHistorySongs = java.util.Collections.synchronizedList(mutableListOf<VyonaSong>())
    private var historyLimit = 15
    private var isHistoryLoadingMore = false

    /**
     * Loads recently played songs:
     * - Populates instantly from in-memory cache if available
     * - Falls back to local Room DB first, then fetches YT Music history remotely
     */
    fun loadRecentlyPlayed(resetLimit: Boolean = true) {
        if (resetLimit) {
            historyLimit = 15
        }
        
        // Return memory cached items instantly if already fetched (prevents reload cycles/crashes)
        if (!resetLimit && cachedHistorySongs.isNotEmpty()) {
            _historyState.value = cachedHistorySongs.toList().take(historyLimit)
            return
        }

        viewModelScope.launch {
            _isLoadingHistory.value = true
            try {
                // 1. Populate from local Room DB first to show immediate content
                val localEvents = playlistDao.getAllHistoryEventsFlow().first()
                val localSongs = localEvents.map {
                    VyonaSong(
                        videoId = it.songId,
                        title = it.title,
                        artist = it.artist,
                        durationText = null,
                        thumbnailUrl = it.thumbnailUrl,
                        albumName = null
                    )
                }
                
                synchronized(cachedHistorySongs) {
                    cachedHistorySongs.clear()
                    cachedHistorySongs.addAll(localSongs)
                }
                _historyState.value = cachedHistorySongs.toList().take(historyLimit)

                // 2. Fetch remote YT Music history in background, merge and cache it
                val storedCookie = AccountManager.getAuthCookie(getApplication())
                val webCookie = CookieManager.getInstance().getCookie("https://music.youtube.com")
                val cookie = storedCookie?.takeIf { it.isNotBlank() } ?: webCookie
                
                if (!cookie.isNullOrBlank() && _syncEnabled.value) {
                    YouTubeMusic.history().fold(
                        onSuccess = { remoteSongs ->
                            val remoteMapped = remoteSongs.map {
                                VyonaSong(
                                    videoId = it.videoId,
                                    title = it.title,
                                    artist = it.artist,
                                    durationText = it.duration,
                                    thumbnailUrl = it.thumbnailUrl,
                                    albumName = it.albumName
                                )
                            }
                            
                            synchronized(cachedHistorySongs) {
                                val existingIds = cachedHistorySongs.map { it.videoId }.toSet()
                                val newItems = remoteMapped.filter { it.videoId !in existingIds }
                                cachedHistorySongs.addAll(0, newItems)
                            }
                            _historyState.value = cachedHistorySongs.toList().take(historyLimit)

                            // Save new remote items to local database in the background
                            viewModelScope.launch(Dispatchers.IO) {
                                try {
                                    val currentEvents = playlistDao.getAllHistoryEventsFlow().first()
                                    val dbExistingIds = currentEvents.map { it.songId }.toSet()
                                    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                                    
                                    remoteSongs.forEachIndexed { index, song ->
                                        if (song.videoId !in dbExistingIds) {
                                            val stamp = System.currentTimeMillis() - (index * 60000L)
                                            playlistDao.insertHistoryEvent(
                                                HistoryEventEntity(
                                                    eventId = 0L,
                                                    songId = song.videoId,
                                                    title = song.title,
                                                    artist = song.artist,
                                                    duration = parseDurationText(song.duration),
                                                    thumbnailUrl = song.thumbnailUrl,
                                                    timestamp = stamp,
                                                    hourOfDay = hour
                                                )
                                            )
                                        }
                                    }
                                } catch (e: Exception) {
                                    Log.e(TAG, "Failed to save remote history to DB", e)
                                }
                            }
                        },
                        onFailure = { Log.w(TAG, "Failed to load remote history: ${it.message}") }
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load recently played", e)
            } finally {
                _isLoadingHistory.value = false
            }
        }
    }

    /**
     * Triggered when scrolling to load more history content
     */
    fun loadMoreHistory() {
        if (isHistoryLoadingMore) return
        isHistoryLoadingMore = true
        historyLimit = historyLimit + 15
        _historyState.value = cachedHistorySongs.toList().take(historyLimit)
        isHistoryLoadingMore = false
    }

    /** Load the signed-in user's YouTube Music profile (name, handle, avatar) */
    fun loadUserProfile() {
        viewModelScope.launch {
            YouTubeMusic.accountProfile().fold(
                onSuccess = { profile -> _userProfile.value = profile },
                onFailure = { Log.w(TAG, "Failed to load user profile: ${it.message}") }
            )
        }
    }

    /** Clear cached user profile on sign-out */
    fun clearUserProfile() {
        _userProfile.value = null
    }

    /** Persist sync-enabled preference and refresh history accordingly */
    fun setSyncEnabled(enabled: Boolean) {
        _syncEnabled.value = enabled
        AccountManager.setSyncEnabled(getApplication(), enabled)
        loadRecentlyPlayed()
    }

    /** Called from AccountScreen when sign-in completes */
    fun onUserSignedIn(cookie: String) {
        AccountManager.saveLoginState(getApplication(), cookie)
        YouTubeMusic.setCookie(cookie)
        _isLoggedIn.value = true
        loadUserProfile()
        loadRecentlyPlayed()
    }

    /** Called from AccountScreen when sign-out is requested */
    fun onUserSignedOut() {
        AccountManager.logout(getApplication())
        YouTubeMusic.setCookie(null)
        _isLoggedIn.value = false
        clearUserProfile()
        _historyState.value = emptyList()
        telemetry.stopTelemetry()
    }

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
        _isPlaying.value = player.isPlaying
    }
    fun skipNext() { val idx = _currentQueueIndex.value + 1; if (idx < _queue.value.size) playSongAtIndex(idx) }
    fun skipPrevious() { val idx = _currentQueueIndex.value - 1; if (idx >= 0) playSongAtIndex(idx) }
    fun seekTo(position: Long) { player.seekTo(position); _currentPosition.value = position }
    fun setPlayerExpanded(expanded: Boolean) { _isPlayerExpanded.value = expanded }
    fun updatePosition(pos: Long) { _currentPosition.value = pos }
    fun updateDuration(dur: Long) { _duration.value = dur }
    fun setIsPlaying(playing: Boolean) { if (playing) player.play() else player.pause(); _isPlaying.value = playing }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        searchJob?.cancel()
        if (query.length >= 2) {
            _isSearching.value = true
            searchJob = viewModelScope.launch {
                delay(300)
                YouTubeSearchClient.search(query, _searchFilter.value).fold(
                    onSuccess = { _searchResults.value = it },
                    onFailure = { _searchResults.value = emptyList() }
                )
                _isSearching.value = false
            }
        } else {
            _searchResults.value = emptyList()
            _isSearching.value = false
        }
    }

    fun setSearchFilter(filter: SearchFilter) { _searchFilter.value = filter; _searchQuery.value.takeIf { it.length >= 2 }?.let { setSearchQuery(it) } }
    fun setSearchActive(active: Boolean) { _searchActive.value = active }
    fun setLoggedIn(loggedIn: Boolean) { _isLoggedIn.value = loggedIn }
    fun triggerArtistNavigationFromPlayer(artistId: Long) {}

    fun playPause() = togglePlayPause()
    fun nextSong() = skipNext()
    fun previousSong() = skipPrevious()
    fun collapsePlayerSheet() = setPlayerExpanded(false)
    fun toggleShuffle() {}
    fun cycleRepeatMode() {}
    fun toggleFavorite() {}
    fun triggerAlbumNavigationFromPlayer(albumId: Long) {}
    fun resetLyricsForCurrentSong() { _currentLyrics.value = null; fetchLyricsForCurrentSong(forcePick = true) }

    fun fetchLyricsForCurrentSong(forcePick: Boolean = false) {
        val song = _currentSong.value ?: return
        _isLoadingLyrics.value = true
        _lyricsSearchUiState.value = LyricsSearchUiState.Loading
        val callback = object : LyricsRepository.ExtendedLyricsCallback {
            override fun onLyricsFound(result: LyricsResult) = applyLyricsResult(result)
            override fun onLyricsUpgraded(betterResult: LyricsResult) = applyLyricsResult(betterResult)
            override fun onLyricsNotFound(reason: String) {
                _isLoadingLyrics.value = false
                _lyricsSearchUiState.value = LyricsSearchUiState.NotFound(reason)
            }
            override fun onInstrumental() {
                val lyrics = Lyrics(plain = emptyList(), synced = emptyList(), areFromRemote = true)
                _currentLyrics.value = lyrics
                _isLoadingLyrics.value = false
                _lyricsSearchUiState.value = LyricsSearchUiState.Success(lyrics)
            }
            override fun onSearchStatus(message: String) = Unit
        }

        val durationMs = parseDurationText(song.durationText)
        if (forcePick) {
            lyricsRepository.retryLyrics(song.title, song.artist, song.albumName, durationMs, null, callback, song.videoId)
        } else {
            lyricsRepository.fetchLyrics(song.title, song.artist, song.albumName, durationMs, null, callback, song.videoId)
        }
    }

    fun acceptLyricsSearchResultForCurrentSong(result: Any?) {}
    fun searchLyricsManually(title: String, artist: String) {}
    fun resetLyricsSearchState() { _lyricsSearchUiState.value = LyricsSearchUiState.Idle }
    fun setLyricsSyncOffset(offset: Long) { _lyricsSyncOffset.value = offset.toInt() }
    fun saveLyricsToFile(song: Song, lyrics: Lyrics, preferSynced: Boolean) {}
    fun onWritePermissionResult(granted: Boolean) {}
    fun onDeletePermissionResult(granted: Boolean) {}

    private val _toastEvents = MutableSharedFlow<String>()
    val toastEvents = _toastEvents.asSharedFlow()
    fun sendToast(message: String) { viewModelScope.launch { _toastEvents.emit(message) } }
    fun importLyricsFromFile(songId: Long, validatedImport: Any?) {}
    val showNoInternetDialog = MutableSharedFlow<Unit>().asSharedFlow()
    fun setImmersiveTemporarilyDisabled(disabled: Boolean) {}
    val predictiveBackSwipeEdge = MutableStateFlow<Int?>(null).asStateFlow()
    fun updatePredictiveBackSwipeEdge(edge: Int?) {}
    val activePlayerColorSchemePair = colorSchemePair
    fun dismissPlaylistAndShowUndo() {}
    fun setMiniPlayerDismissing(disabled: Boolean) {}
    fun updateQueueSheetVisibility(visible: Boolean) {}
    val playerContentExpansionFraction = androidx.compose.animation.core.Animatable(0f)
    fun togglePlayerSheetState() { _isPlayerExpanded.value = !_isPlayerExpanded.value }
    fun setSliderUiMounted(mounted: Boolean) {}
    val isCurrentSongFavorite = MutableStateFlow(false).asStateFlow()
    val playerUiState = MutableStateFlow(PlayerUiState()).asStateFlow()
    fun refreshLocalConnectionInfo() {}
    val deletePermissionRequest = MutableSharedFlow<android.content.IntentSender>().asSharedFlow()
    val writePermissionRequest = MutableSharedFlow<android.content.IntentSender>().asSharedFlow()
    fun cancelSleepTimer() {}
    fun cancelCountedPlay() {}
    fun playCounted(plays: Int) {}
    fun setEndOfTrackTimer(enable: Boolean) {}

    val queueFlow = uiQueueFlow
    val activeTimerValueDisplay = MutableStateFlow<String?>(null).asStateFlow()
    val activeTimerDurationMinutes = MutableStateFlow(0).asStateFlow()
    val playCount = MutableStateFlow(0).asStateFlow()
    val isEndOfTrackTimerActive = MutableStateFlow(false).asStateFlow()

    fun showAndPlaySong(song: Song, contextSongs: List<Song>, queueName: String, indexInQueue: Int) {
        if (contextSongs.isNotEmpty()) {
            _queue.value = contextSongs.map { it.toVyonaSong() }
            playSongAtIndex(indexInQueue.coerceIn(0, contextSongs.lastIndex))
        } else {
            playSong(song.toVyonaSong())
        }
    }
    fun removeSongFromQueue(songId: String) {
        val currentId = _currentSong.value?.videoId
        _queue.value = _queue.value.filterNot { it.videoId == songId && it.videoId != currentId }
        _currentQueueIndex.value = _queue.value.indexOfFirst { it.videoId == currentId }
    }
    fun undoRemoveSongFromQueue() {}
    fun reorderQueueItem(from: Int, to: Int) {
        val list = _queue.value.toMutableList()
        if (from !in list.indices || to !in list.indices) return
        val moved = list.removeAt(from)
        list.add(to, moved)
        _queue.value = list
        _currentQueueIndex.value = list.indexOfFirst { it.videoId == _currentSong.value?.videoId }
    }
    fun clearQueueExceptCurrent() {
        _currentSong.value?.let {
            _queue.value = listOf(it)
            _currentQueueIndex.value = 0
        }
    }
    fun setSleepTimer(minutes: Int) {}

    data class PlayerConfig(
        val navBarCornerRadius: Int = 26,
        val navBarStyle: String = "",
        val carouselStyle: String = CarouselStyle.NO_PEEK,
        val fullPlayerLoadingTweaks: FullPlayerLoadingTweaks = FullPlayerLoadingTweaks(),
        val tapBackgroundClosesPlayer: Boolean = false,
        val useSmoothCorners: Boolean = false,
        val playerThemePreference: String = ThemePreference.ALBUM_ART
    )
    val playerConfigSlice = MutableStateFlow(PlayerConfig()).asStateFlow()

    private fun appendRelatedSongs(videoId: String) {
        autoQueueJob?.cancel()
        autoQueueJob = viewModelScope.launch {
            YouTubeMusic.relatedSongs(videoId).onSuccess { related ->
                val existing = _queue.value.map { it.videoId }.toHashSet()
                val appended = related
                    .filter { it.videoId !in existing }
                    .take(25)
                    .map {
                        VyonaSong(
                            videoId = it.videoId,
                            title = it.title,
                            artist = it.artist,
                            durationText = it.duration,
                            thumbnailUrl = it.thumbnailUrl,
                            albumName = it.albumName
                        )
                    }
                if (appended.isNotEmpty()) _queue.value = _queue.value + appended
                appended.take(4).forEach { YouTubeMusic.prefetch(it.videoId) }
            }.onFailure { Log.w(TAG, "Related queue fetch failed for $videoId", it) }
        }
    }

    private fun applyLyricsResult(result: LyricsResult) {
        val lyrics = result.toVyonaLyrics()
        _currentLyrics.value = lyrics
        _isLoadingLyrics.value = false
        _lyricsSearchUiState.value = LyricsSearchUiState.Success(lyrics)
    }

    private fun LyricsResult.toVyonaLyrics(): Lyrics {
        val syncedLines = syncedLyrics?.takeIf { it.isNotBlank() }?.let { lrc ->
            LrcParser.parse(lrc).map { line ->
                SyncedLine(
                    time = line.startTimeMs.toInt(),
                    line = line.content,
                    words = line.words.takeIf { it.isNotEmpty() }?.map { word ->
                        SyncedWord(word.absoluteStartTimeMs.toInt(), word.text, true)
                    }
                )
            }
        }
        val plainLines = plainLyrics?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }
        return Lyrics(plain = plainLines, synced = syncedLines, areFromRemote = true)
    }

    private fun VyonaSong.toSong(): Song = Song(
        id = videoId,
        title = title,
        artist = artist,
        artistId = 0L,
        artists = emptyList(),
        album = albumName ?: "",
        albumId = 0L,
        albumArtist = null,
        path = "",
        contentUriString = "https://music.youtube.com/watch?v=$videoId",
        albumArtUriString = thumbnailUrl,
        duration = parseDurationText(durationText),
        genre = null,
        lyrics = null,
        isFavorite = false,
        trackNumber = 0,
        discNumber = null,
        year = 0,
        dateAdded = 0,
        dateModified = 0,
        mimeType = null,
        bitrate = null,
        sampleRate = null,
        navidromeId = null,
        jellyfinId = null
    )

    private fun Song.toVyonaSong(): VyonaSong = VyonaSong(
        videoId = id,
        title = title,
        artist = displayArtist,
        durationText = duration.takeIf { it > 0 }?.let(::formatDuration),
        thumbnailUrl = albumArtUriString,
        albumName = album
    )

    private fun parseDurationText(durationText: String?): Long {
        val parts = durationText?.split(":")?.mapNotNull { it.toLongOrNull() }.orEmpty()
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000
            else -> 0L
        }
    }

    private fun formatDuration(durationMs: Long): String {
        val seconds = durationMs / 1000
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }

    override fun onCleared() {
        playbackJob?.cancel()
        autoQueueJob?.cancel()
        lyricsRepository.cancelCurrent()
        telemetry.destroy()
        player.release()
        super.onCleared()
    }
}

data class PlayerUiState(
    val currentQueueSourceName: String = "",
    val preparingSongId: String? = null
)
