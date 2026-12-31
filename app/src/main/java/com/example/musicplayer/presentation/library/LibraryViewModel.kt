package com.example.musicplayer.presentation.library

import android.net.Uri
import androidx.core.os.trace
import android.util.Log
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.musicplayer.core.messages.UserMessageBus
import com.example.musicplayer.data.scanner.ScanOutcome
import com.example.musicplayer.data.scanner.ScanState
import com.example.musicplayer.data.scanner.ScanSummary
import com.example.musicplayer.domain.model.CompletedScan
import com.example.musicplayer.domain.model.SelectedFolder
import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.domain.model.TrackSort
import com.example.musicplayer.domain.repository.FolderRepository
import com.example.musicplayer.domain.repository.ScanStatusRepository
import com.example.musicplayer.domain.repository.SettingsRepository
import com.example.musicplayer.domain.usecase.GetAlbumsUseCase
import com.example.musicplayer.domain.usecase.GetSelectedFolderUseCase
import com.example.musicplayer.domain.usecase.GetTracksUseCase
import com.example.musicplayer.domain.usecase.ScanMusicFolderUseCase
import com.example.musicplayer.domain.usecase.SetSelectedFolderUseCase
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.presentation.album.AlbumIndex
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * ViewModel managing folder selection, scan-driven library persistence, the
 * Tracks view, and the Albums view.
 */
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val getSelectedFolderUseCase: GetSelectedFolderUseCase,
    private val setSelectedFolderUseCase: SetSelectedFolderUseCase,
    private val scanMusicFolderUseCase: ScanMusicFolderUseCase,
    private val scanStatusRepository: ScanStatusRepository,
    private val folderRepository: FolderRepository,
    private val getTracksUseCase: GetTracksUseCase,
    private val getAlbumsUseCase: GetAlbumsUseCase,
    private val playerController: PlayerController,
    private val settingsRepository: SettingsRepository,
    private val userMessages: UserMessageBus,
) : ViewModel() {

    val isVolumeNormalizationEnabled: StateFlow<Boolean> = settingsRepository.isVolumeNormalizationEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setVolumeNormalizationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            try {
                settingsRepository.setVolumeNormalizationEnabled(enabled)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                userMessages.showError("Couldn't save the audio setting")
            }
        }
    }

    val compactAlbumLayout = settingsRepository.compactAlbumLayout
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setCompactAlbumLayout(compact: Boolean) {
        viewModelScope.launch {
            try {
                settingsRepository.setCompactAlbumLayout(compact)
            } catch (e: java.io.IOException) {
                userMessages.showError("Couldn't save the album layout")
            }
        }
    }

    val isStartupAnimationEnabled: StateFlow<Boolean> = settingsRepository.isStartupAnimationEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setStartupAnimationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            try {
                settingsRepository.setStartupAnimationEnabled(enabled)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                userMessages.showError("Couldn't save the startup setting")
            }
        }
    }

    private val _uiState = MutableStateFlow<LibraryUiState>(LibraryUiState.Loading)

    /** Folder/scan lifecycle state of the Library screen. */
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")

    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    // Each published root owns its Room subscription and all derived projections.
    private var publishedRoot: String? = null
    private val snapshot = MutableStateFlow<TrackLibrary?>(null)
    private val _albumIndex = MutableStateFlow<AlbumIndex?>(null)
    internal val albumIndex = _albumIndex.asStateFlow()
    private val _albumsUiState = MutableStateFlow<AlbumsUiState>(AlbumsUiState.Loading)
    val albumsUiState = _albumsUiState.asStateFlow()
    private val _tracksUiState = MutableStateFlow<TracksUiState>(TracksUiState.Loading)
    val tracksUiState = _tracksUiState.asStateFlow()

    @OptIn(FlowPreview::class)
    private fun albumStates() = combine(
        albumIndex.filterNotNull().map { it.albums },
        // Same debounce as the track list: a keystroke must not re-filter and
        // re-emit the whole album grid. A blank query bypasses the debounce so
        // the initial grid appears immediately.
        _searchQuery.debounce { if (it.isBlank()) 0L else SEARCH_DEBOUNCE_MS },
    ) { albums, query ->
        val needle = query.trim()
        val filtered = if (needle.isEmpty()) {
            albums
        } else {
            // Case-insensitive matching without lowercasing every album title
            // and artist on each keystroke.
            albums.filter { album ->
                album.title.contains(needle, ignoreCase = true) ||
                    album.artist.contains(needle, ignoreCase = true)
            }
        }
        AlbumsUiState.Ready(
            albums = filtered,
            totalAlbums = albums.size,
            isFiltered = needle.isNotEmpty(),
        )
    }
        // Search filtering and the album projection are O(n); keep them off the
        // main thread so a large library does not jank while typing.
        .flowOn(Dispatchers.Default)

    /**
     * Current track + play/pause state for the row highlight. Derived without
     * position so the list does not recompose on every playback tick.
     */
    val playbackHighlight: StateFlow<PlaybackHighlight?> = playerController.state
        .map { playback ->
            playback.currentTrack?.let { track ->
                PlaybackHighlight(trackUri = track.mediaId, isPlaying = playback.isPlaying)
            }
        }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    /** User-facing playback failure, or `null` when playback is healthy. */
    val playbackError: StateFlow<String?> = playerController.state
        .map { it.playbackError }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    /** Number of items currently in the playback queue. */
    val queueSize: StateFlow<Int> = playerController.state
        .map { it.queue.size }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = 0,
        )

    /**
     * Active sort order and Shuffle seed as one atomic state. Updating the mode
     * and the seed separately could make the combined state stream observe an
     * intermediate Shuffle emission and shuffle the list twice for one tap.
     */
    private val _sortSelection = MutableStateFlow(TrackSortSelection())

    private var tracksJob: Job? = null

    /**
     * Whether this process has already checked the library for artwork files
     * that disappeared (for example after a backup restore). Checked once so a
     * missing image that cannot be regenerated does not trigger a scan on every
     * library re-render.
     */
    private var artworkRepairChecked = false
    private val folderSelection = MutableStateFlow<FolderSelection?>(null)

    init {
        observeLibrary()
    }

    /** Whether the selected folder currently exists and is readable. */
    private sealed interface FolderAvailability {
        data object None : FolderAvailability
        data class Revoked(val folder: SelectedFolder) : FolderAvailability
        data class Unavailable(val folder: SelectedFolder) : FolderAvailability
        data class Available(val folder: SelectedFolder) : FolderAvailability
    }

    private fun observeLibrary() {
        viewModelScope.launch {
            combine(
                selectedFolderAvailability(),
                scanMusicFolderUseCase.scanState,
                scanStatusRepository.lastCompletedScan,
                folderSelection,
            ) { availability, scanState, completedScan, selection ->
                LibrarySnapshot(availability, scanState, completedScan, selection)
            }.collectLatest { (availability, scanState, completedScan, selection) ->
                // Wait for the saved selection to reach the folder observer.
                // A previous result for the same URI must not swallow a new picker request.
                if (selection != folderSelection.value || selection?.saved == false) return@collectLatest
                val availableFolder = (availability as? FolderAvailability.Available)?.folder
                val availableUri = availableFolder?.uri
                if (selection != null && availableUri != selection.uri) {
                    val unavailableUri = when (availability) {
                        is FolderAvailability.Revoked -> availability.folder.uri
                        is FolderAvailability.Unavailable -> availability.folder.uri
                        else -> null
                    }
                    if (unavailableUri != selection.uri) return@collectLatest
                    folderSelection.value = null
                }

                if (availableUri != scanFolderUri) scanJob?.cancel()
                if (availableUri != publishedRoot && publishedRoot != null) publishRoot(null)
                // Completed is emitted only after the durable marker write. Its flow
                // can arrive before DataStore's observer catches up.
                val indexedUri = (scanState as? ScanState.Completed)?.folderUri ?: completedScan?.folderUri
                if (availableUri != null && indexedUri == availableUri && publishedRoot != availableUri) {
                    publishRoot(availableUri)
                    viewModelScope.launch { folderRepository.releaseUnused() }
                }
                if (availableFolder != null && selection?.uri == availableFolder.uri) {
                    _uiState.value = LibraryUiState.Ready(availableFolder, ScanState.Scanning(availableFolder.uri))
                    startScan(availableFolder)
                    folderSelection.value = null
                    if (!availableFolder.isAccessPersisted) {
                        userMessages.showError("Temporary access only. Select the folder again after restart.")
                    }
                    return@collectLatest
                }

                when (availability) {
                    // Revoked folders keep their indexed records: only the
                    // recovery UI changes, nothing is deleted from Room.
                    is FolderAvailability.None -> _uiState.value = LibraryUiState.NoFolderSelected

                    is FolderAvailability.Revoked -> _uiState.value = LibraryUiState.FolderAccessRevoked(
                        folderUri = availability.folder.uri,
                        displayName = availability.folder.displayName,
                    )

                    is FolderAvailability.Unavailable -> {
                        val folder = availability.folder
                        _uiState.value = LibraryUiState.Ready(
                            folder,
                            ScanState.Failed(folder.uri, "Folder unavailable. Reconnect storage and retry."),
                        )
                    }

                    is FolderAvailability.Available ->
                        render(availability.folder, scanState, completedScan)
                }
            }
        }
    }

    /**
     * Observes the Room library as domain tracks, applying search + sorting
     * off the main thread. Restartable: a failed stream is replaced wholesale
     * when the user retries.
     */
    private fun publishRoot(root: String?) {
        tracksJob?.cancel()
        publishedRoot = root
        snapshot.value = null
        _tracksUiState.value = TracksUiState.Loading
        _albumIndex.value = null
        _albumsUiState.value = AlbumsUiState.Loading
        if (root == null) return

        tracksJob = viewModelScope.launch {
            try {
                // A failed Room producer cancels its own projections and can be restarted.
                coroutineScope {
                    val library = getTracksUseCase().map { trace("Library.snapshot") { TrackLibrary(it) } }
                        .flowOn(Dispatchers.Default)
                        .shareIn(this, SharingStarted.Eagerly, replay = 1)
                    launch { library.collect { snapshot.value = it } }
                    launch {
                        buildLibraryTracksUiState(library, _searchQuery, _sortSelection)
                            .collect { trace("Library.tracksReady") { _tracksUiState.value = it } }
                    }
                    launch {
                        combine(_albumIndex.subscriptionCount, _albumsUiState.subscriptionCount) { a, b ->
                            a + b > 0
                        }.first { it }
                        library.map {
                            trace("Library.albumIndex") { AlbumIndex(it, getAlbumsUseCase.details(it.tracks)) }
                        }
                            .flowOn(Dispatchers.Default)
                            .collect { _albumIndex.value = it }
                    }
                    launch {
                        _albumsUiState.subscriptionCount.map { it > 0 }.distinctUntilChanged()
                            .collectLatest { visible ->
                                if (visible) albumStates().collect { trace("Library.albumsReady") { _albumsUiState.value = it } }
                            }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _tracksUiState.value = TracksUiState.Error("Could not read the music library.")
                _albumsUiState.value = AlbumsUiState.Error("Could not read the music library.")
                _albumIndex.value = AlbumIndex(TrackLibrary(emptyList()), emptyList())
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        trace("Library.searchInput") { _searchQuery.value = query }
    }

    fun onSortChange(sort: TrackSort) {
        // A single atomic StateFlow update: choosing Shuffle advances the seed
        // at the same time as the mode changes, so the list is shuffled once.
        _sortSelection.value = _sortSelection.value.selecting(sort)
    }

    /**
     * Toggles the current track or starts a new queue from the displayed list.
     *
     * The index comes straight from the list, so tapping a row in a 10,000-track
     * library does not search the list for the tapped track.
     */
    fun onTrackSelected(index: Int) {
        val state = _tracksUiState.value as? TracksUiState.Ready ?: return
        playerController.selectTrack(state.tracks, index)
    }

    /**
     * Starts a new queue from the currently displayed tracks in a fresh random
     * order: a random track starts playing and every following track is
     * shuffled.
     */
    fun playRandomTrack() {
        val state = _tracksUiState.value as? TracksUiState.Ready ?: return
        if (state.tracks.isEmpty()) return
        playerController.playShuffled(state.tracks)
    }

    /**
     * Shuffles the displayed track order, drawing a new random order every
     * time the action is used.
     */
    fun shuffleTracks() {
        onSortChange(TrackSort.SHUFFLE)
    }

    /** Appends [track] to the end of the playback queue. */
    fun onAddToQueue(track: Track) {
        playerController.addToQueue(track)
    }

    /** Inserts [track] immediately after the current item. */
    fun onPlayNext(track: Track) {
        playerController.playNext(track)
    }

    /** Dismisses the last playback failure message. */
    fun dismissPlaybackError() {
        playerController.dismissPlaybackError()
    }

    /** Restarts the library observation after [TracksUiState.Error]. */
    fun retryTracks() {
        publishRoot(publishedRoot)
    }

    private fun selectedFolderAvailability(): Flow<FolderAvailability> =
        getSelectedFolderUseCase()
            .map { folder ->
                when {
                    folder == null -> FolderAvailability.None
                    // The repository already ran the access check when it read
                    // the folder, and exposed its result. Repeating it here used
                    // to mean two more content-provider queries per launch, on
                    // the path that gates the whole library screen.
                    !folder.canRead && folder.isAccessPersisted -> FolderAvailability.Unavailable(folder)
                    !folder.canRead -> FolderAvailability.Revoked(folder)

                    else -> FolderAvailability.Available(folder)
                }
            }
            // The folder read itself (DataStore + access check) must never run
            // on the main thread, where a slow provider could block the first
            // frame or trigger an ANR.
            .flowOn(Dispatchers.IO)

    private suspend fun render(
        folder: SelectedFolder,
        scanState: ScanState,
        completedScan: CompletedScan?,
    ) {
        // A scan of this folder is running or finished during this session:
        // mirror the canonical state (covers Rescan and first-run scans).
        if (scanState.folderUri == folder.uri) {
            _uiState.value = LibraryUiState.Ready(
                folder = folder,
                scanState = scanState,
                lastScanSummary = retainedScanSummary(folder),
            )
            return
        }

        // Persisted proof that this folder was already indexed: the library is
        // loaded from Room, no filesystem scan runs on startup. Rescanning stays
        // a manual action.
        if (completedScan?.folderUri == folder.uri) {
            _uiState.value = LibraryUiState.Ready(
                folder = folder,
                scanState = ScanState.Idle,
            )
            // Artwork is stored in app-private space that auto backup excludes,
            // while the database itself is backed up. A restore therefore leaves
            // rows pointing at images that are gone. Detect that once per
            // process and run the incremental scan, which only re-reads the
            // affected tracks, instead of showing placeholders until the user
            // finds Rescan.
            if (!artworkRepairChecked) {
                val state = tracksUiState.first { it !is TracksUiState.Loading }
                if (state !is TracksUiState.Ready) return
                // The replayed library includes tracks hidden by the current search.
                // Reuse it instead of querying both artwork columns again on startup.
                val missing = try {
                    scanMusicFolderUseCase.hasMissingArtwork(snapshot.filterNotNull().first().tracks)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    userMessages.showError("Couldn't check album artwork")
                    return
                }
                artworkRepairChecked = true
                if (missing) startScan(folder)
            }
            return
        }

        // No successful scan exists for this folder (first launch, or a new
        // folder was selected): perform the initial indexing scan.
        _uiState.value = LibraryUiState.Ready(
            folder = folder,
            scanState = ScanState.Scanning(folder.uri),
        )
        startScan(folder)
    }

    /**
     * Keeps the previous completed scan visible while a rescan of the same
     * folder is running; results from another folder are never carried over.
     */
    private fun retainedScanSummary(folder: SelectedFolder): ScanSummary? {
        val current = _uiState.value as? LibraryUiState.Ready ?: return null
        if (current.folder.uri != folder.uri) return null
        return current.scanSummary
    }

    private var scanJob: Job? = null
    private var scanFolderUri: String? = null

    /**
     * Runs a scan of [folder].
     *
     * @param announceResult whether the outcome is posted as a transient popup.
     *   Only user-initiated rescans announce, so the automatic first scan and the
     *   silent artwork repair do not interrupt the first run with a popup.
     */
    private fun startScan(folder: SelectedFolder, announceResult: Boolean = false) {
        // Keep the scan independent of scan-state re-emissions from collectLatest.
        if (scanFolderUri == folder.uri && scanJob?.isActive == true) return
        scanFolderUri = folder.uri
        scanJob = viewModelScope.launch {
            when (val outcome = scanMusicFolderUseCase(folder.uri.toUri())) {
                is ScanOutcome.Executed -> {
                    // A completed scan may have added, replaced, or removed
                    // covers. The queue's media items copied the old artwork
                    // metadata when they were created, so refresh the player's
                    // artwork overlay now. Failed scans leave the indexed
                    // library untouched and therefore need no refresh.
                    if (outcome.state is ScanState.Completed) {
                        if (_tracksUiState.value is TracksUiState.Error && publishedRoot == folder.uri) {
                            publishRoot(folder.uri)
                        }
                        queueArtworkRefresh?.cancel()
                        queueArtworkRefresh = viewModelScope.launch { refreshQueueArtwork() }
                    } else if (outcome.state is ScanState.Failed) {
                        folderRepository.refreshSelectedFolderAccess()
                    }
                    if (announceResult) announceScanResult(outcome.state)
                }

                ScanOutcome.Skipped -> Unit
            }
        }
    }

    /** Posts a user-facing result for a manual rescan. */
    private fun announceScanResult(state: ScanState) {
        when (state) {
            is ScanState.Completed -> {
                val persistence = state.persistence
                val changes = buildList {
                    if (persistence.added > 0) add("${persistence.added} added")
                    if (persistence.updated > 0) add("${persistence.updated} updated")
                    if (persistence.removed > 0) add("${persistence.removed} removed")
                }
                userMessages.showSuccess(
                    if (changes.isEmpty()) {
                        "Library is up to date"
                    } else {
                        "Library updated: ${changes.joinToString(", ")}"
                    },
                )
            }

            is ScanState.Failed -> userMessages.showError("Scan failed: ${state.message}")
            // Scanning/Idle cannot be produced by a finished scan.
            is ScanState.Scanning, ScanState.Idle -> Unit
        }
    }

    private var queueArtworkRefresh: Job? = null

    /**
     * Re-reads the freshly indexed artwork and hands it to the player.
     *
     * This is a one-shot read independent of [snapshot]. The shared
     * observation has a replay cache that may still hold pre-scan rows. Only an
     * active queue needs updating, so an idle player does no work at all.
     */
    private suspend fun refreshQueueArtwork() {
        while (true) {
            val items = playerController.state.value.queue.items
            if (items.isEmpty()) return
            val artworkByUri = try {
                withContext(Dispatchers.Default) {
                    val mediaIds = items.mapTo(HashSet()) { it.mediaId }
                    getTracksUseCase.currentArtwork(mediaIds)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("LibraryViewModel", "Could not refresh queue artwork")
                return
            }
            // Re-read for the new queue if it changed while Room was queried.
            if (playerController.updateQueueArtwork(items, artworkByUri)) return
        }
    }

    fun onFolderSelected(uri: Uri) {
        if (folderSelection.value != null) return
        val selection = FolderSelection(uri.toString())
        folderSelection.value = selection
        _uiState.value = LibraryUiState.Loading
        viewModelScope.launch {
            try {
                if (setSelectedFolderUseCase(uri)) {
                    folderSelection.value = selection.copy(saved = true)
                } else {
                    folderSelection.value = null
                    userMessages.showError("Couldn't access the selected folder")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (folderSelection.value == selection) folderSelection.value = null
                userMessages.showError("Couldn't save the music folder")
                folderRepository.refreshSelectedFolderAccess()
            }
        }
    }

    /** Manual Rescan action: starts a fresh scan of the selected folder. */
    fun rescanCurrentFolder() {
        val folder = (_uiState.value as? LibraryUiState.Ready)?.folder ?: return
        if (folder.canRead) startScan(folder, announceResult = true)
        else folderRepository.refreshSelectedFolderAccess()
    }

    fun onClearFolder() {
        viewModelScope.launch {
            try {
                setSelectedFolderUseCase.clearFolder()
                _uiState.value = LibraryUiState.NoFolderSelected
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                userMessages.showError("Couldn't clear the music folder")
            }
        }
    }

    private data class FolderSelection(val uri: String, val saved: Boolean = false)

    /** One immutable combination of the inputs that drive the screen. */
    private data class LibrarySnapshot(
        val availability: FolderAvailability,
        val scanState: ScanState,
        val completedScan: CompletedScan?,
        val selection: FolderSelection?,
    )
}