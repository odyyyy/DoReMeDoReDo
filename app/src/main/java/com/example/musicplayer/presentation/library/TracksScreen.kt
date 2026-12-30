package com.example.musicplayer.presentation.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.core.os.trace
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.domain.model.TrackSort
import com.example.musicplayer.presentation.components.LoadingStatus
import com.example.musicplayer.presentation.components.MessageStatus
import com.example.musicplayer.presentation.components.PlaybackErrorBanner
import com.example.musicplayer.presentation.components.TrackRow
import com.example.musicplayer.presentation.components.rememberTrackRowStyle

/** Content type shared by every row, so the lazy list can recycle its slots. */
private const val TRACK_ROW_CONTENT_TYPE = "track"

/**
 * Tracks tab: search, sort, and the indexed track list.
 *
 * Selecting a track starts playback with the currently displayed (filtered and
 * sorted) list as the queue, per the queue rules in `PlayerController`.
 *
 * The screen is rebuilt every time the tab becomes visible again, so it is
 * deliberately kept cheap to compose: the search/sort state lives in the
 * ViewModel, row content (format badge, duration) and the subtitle are
 * precomputed off the main thread, theme values are resolved once per list
 * instead of per row, and every fast-changing playback value is read by a leaf
 * composable rather than by the screen.
 */
@Composable
fun TracksScreen(
    viewModel: LibraryViewModel,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val tracksState by viewModel.tracksUiState.collectAsStateWithLifecycle()
    // Kept as a `State` object and read by the search bar only: typing then
    // re-composes the bar instead of the whole tab and its list container.
    val searchQuery = viewModel.searchQuery.collectAsStateWithLifecycle()

    // Playback projections stay `State` objects: reading `.value` here would
    // recompose this whole screen (search field and list included) whenever the
    // queue or playback state changes. The leaves below read them instead.
    val playbackHighlight = viewModel.playbackHighlight.collectAsStateWithLifecycle()
    val playbackError = viewModel.playbackError.collectAsStateWithLifecycle()
    val queueSize = viewModel.queueSize.collectAsStateWithLifecycle()

    // Actions are remembered on the ViewModel, whose identity is stable for the
    // screen's lifetime. Method references allocate a new instance on every
    // composition, which would make every child (and every visible list row)
    // look "changed" on each keystroke in the search field. Kotlin does not
    // guarantee cached references, so the stable wrappers are created once.
    val onFolderSelected = remember(viewModel) { viewModel::onFolderSelected }
    val onClearFolder = remember(viewModel) { viewModel::onClearFolder }
    val onRescan = remember(viewModel) { viewModel::rescanCurrentFolder }
    val onQueryChange = remember(viewModel) { viewModel::onSearchQueryChange }
    val onSortChange = remember(viewModel) { viewModel::onSortChange }
    val onTrackSelected = remember(viewModel) { viewModel::onTrackSelected }
    val onPlayRandom = remember(viewModel) { viewModel::playRandomTrack }
    val onPlayNext = remember(viewModel) { viewModel::onPlayNext }
    val onAddToQueue = remember(viewModel) { viewModel::onAddToQueue }
    val onRetry = remember(viewModel) { viewModel::retryTracks }
    val onDismissPlaybackError = remember(viewModel) { viewModel::dismissPlaybackError }
    val onClearQuery = remember(viewModel) { { viewModel.onSearchQueryChange("") } }
    val deferredQuery = remember(searchQuery) { { searchQuery.value } }

    // Lazy lists normally keep the old first visible row anchored by key when
    // the order changes, following that track to its new index. Pin the current
    // numeric scroll position before requesting shuffle, which clears the anchor
    // in LazyListState so the new order is rendered there in a single update.
    val listState = rememberLazyListState()
    val onShuffleTracks = remember(viewModel, listState) {
        {
            listState.requestScrollToItem(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
            )
            viewModel.shuffleTracks()
        }
    }

    val readyTracks = tracksState as? TracksUiState.Ready

    LibraryGate(
        state = uiState,
        onFolderSelected = onFolderSelected,
        onClearFolder = onClearFolder,
        onRescan = onRescan,
    ) { ready ->
        // Building the subtitle allocates; keep it keyed on the two inputs that
        // can change it instead of re-running it for every recomposition.
        val subtitle = remember(tracksState, ready.isScanning) {
            tracksSubtitle(tracksState, ready.isScanning)
        }

        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            LibraryTopBar(
                title = "Tracks",
                subtitle = subtitle,
                queueSize = { queueSize.value },
                onOpenQueue = onOpenQueue,
            )

            Spacer(modifier = Modifier.height(8.dp))

            SearchAndSortBar(
                query = deferredQuery,
                onQueryChange = onQueryChange,
            )

            PlaybackErrorHost(
                state = playbackError,
                onDismiss = onDismissPlaybackError,
            )

            Spacer(modifier = Modifier.height(8.dp))

            TracksQuickActions(
                sort = readyTracks?.sort ?: TrackSort.TITLE,
                enabled = readyTracks?.tracks?.isNotEmpty() == true,
                onSortChange = onSortChange,
                onShuffle = onShuffleTracks,
                onPlayRandom = onPlayRandom,
            )

            Spacer(modifier = Modifier.height(12.dp))

            TracksBody(
                tracksState = tracksState,
                isScanning = ready.isScanning,
                playbackHighlight = playbackHighlight,
                listState = listState,
                onTrackSelected = onTrackSelected,
                onPlayNext = onPlayNext,
                onAddToQueue = onAddToQueue,
                onRetry = onRetry,
                onRescan = onRescan,
                onClearQuery = onClearQuery,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Playback failure banner.
 *
 * Isolated because it is the only consumer of the error stream: a failure
 * appearing or being dismissed re-composes this tiny composable instead of the
 * whole tab, and it costs nothing at all while playback is healthy.
 */
@Composable
private fun PlaybackErrorHost(
    state: State<String?>,
    onDismiss: () -> Unit,
) {
    val message = state.value ?: return

    Spacer(modifier = Modifier.height(8.dp))

    PlaybackErrorBanner(
        message = message,
        onDismiss = onDismiss,
    )
}

@Composable
private fun TracksBody(
    tracksState: TracksUiState,
    isScanning: Boolean,
    playbackHighlight: State<PlaybackHighlight?>,
    listState: LazyListState,
    onTrackSelected: (Int) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onRetry: () -> Unit,
    onRescan: () -> Unit,
    onClearQuery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (tracksState) {
        is TracksUiState.Loading -> LoadingStatus(
            message = "Loading library…",
            modifier = modifier,
        )

        is TracksUiState.Error -> MessageStatus(
            title = "Couldn't load tracks",
            message = tracksState.message,
            actionLabel = "Retry",
            onAction = onRetry,
            isError = true,
            modifier = modifier,
        )

        is TracksUiState.Ready -> when {
            // Nothing indexed yet: show progress while the first scan runs.
            tracksState.totalTracks == 0 && isScanning -> LoadingStatus(
                message = "Scanning music folder…",
                modifier = modifier,
            )

            tracksState.totalTracks == 0 -> MessageStatus(
                title = "No Tracks Yet",
                message = "No supported audio files were found in this folder.\n" +
                    "Supported formats: MP3, FLAC, WAV, M4A, AAC, OGG, OPUS.",
                actionLabel = "Rescan Folder",
                onAction = onRescan,
                modifier = modifier,
            )

            tracksState.rows.isEmpty() -> MessageStatus(
                title = "No Matches",
                message = "No tracks match \"${tracksState.query}\".",
                actionLabel = "Clear Search",
                onAction = onClearQuery,
                modifier = modifier,
            )

            else -> TrackList(
                state = tracksState,
                playbackHighlight = playbackHighlight,
                listState = listState,
                onTrackSelected = onTrackSelected,
                onPlayNext = onPlayNext,
                onAddToQueue = onAddToQueue,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun TrackList(
    state: TracksUiState.Ready,
    playbackHighlight: State<PlaybackHighlight?>,
    listState: LazyListState,
    onTrackSelected: (Int) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Resolved once for the whole list: every row would otherwise read the
    // colour scheme and typography from composition locals on its own.
    val rowStyle = rememberTrackRowStyle()
    val firstDraw = remember(state) { java.util.concurrent.atomic.AtomicBoolean(true) }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth().drawWithContent {
            if (firstDraw.getAndSet(false)) {
                trace("Library.firstRowsDraw") { drawContent() }
            } else {
                drawContent()
            }
        },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // Key lookups include offscreen neighbours. Format only composed rows.
        items(
            count = state.tracks.size,
            key = { index -> state.tracks[index].uri },
            // One row layout for the whole list: lets the lazy list reuse the
            // same composed nodes while scrolling a large library.
            contentType = { TRACK_ROW_CONTENT_TYPE },
        ) { index ->
            val row = state.rows[index]
            // Filtered per row: a track change invalidates only the row that
            // stopped being current and the one that became current, instead of
            // every visible row (which is what reading the highlight in this
            // lambda would do).
            val rowHighlight by remember(row.uri) {
                derivedStateOf {
                    playbackHighlight.value?.takeIf { it.trackUri == row.uri }
                }
            }

            TrackRow(
                row = row,
                style = rowStyle,
                isCurrent = rowHighlight != null,
                isPlaying = rowHighlight?.isPlaying == true,
                onClick = { onTrackSelected(index) },
                onPlayNext = { onPlayNext(state.tracks[index]) },
                onAddToQueue = { onAddToQueue(state.tracks[index]) },
            )
        }
    }
}

/** Subtitle line under the tab title: library size, active filter, sort order. */
private fun tracksSubtitle(state: TracksUiState, isScanning: Boolean): String = when {
    isScanning -> "Scanning folder…"
    state is TracksUiState.Ready && state.totalTracks > 0 -> buildString {
        append(
            if (state.isFiltered) {
                "${state.tracks.size} of ${state.totalTracks} tracks"
            } else {
                "${state.totalTracks} tracks"
            },
        )
        append(" · ")
        append(state.sort.label)
    }

    else -> "Local files"
}
