package com.example.musicplayer.presentation.library

import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.domain.model.TrackSort
import com.example.musicplayer.domain.usecase.filterAndSortTracks
import com.example.musicplayer.presentation.components.TrackRowUi
import com.example.musicplayer.presentation.components.toTrackRowUi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn

/**
 * UI state of the Tracks list, kept separate from the folder/scan lifecycle
 * state in [LibraryUiState].
 */
sealed interface TracksUiState {

    /** The first emission from Room has not arrived yet. */
    data object Loading : TracksUiState

    /** Reading the indexed library failed; nothing was deleted. */
    data class Error(val message: String) : TracksUiState

    /**
     * The library is loaded and the current search/sort has been applied.
     *
     * Deliberately *not* a data class: every instance is a freshly computed
     * projection, and structural equality over thousands of rows would cost far
     * more than the identity check that a `StateFlow`, a `stateIn` cache or a
     * Compose parameter comparison actually needs. Identity equality also makes
     * `MutableStateFlow` accept a recomputed projection without walking it
     * twice.
     *
     * @property tracks Result of filtering + sorting, used as the playback queue
     *   when a row is tapped. Never read by the list itself.
     * @property rows Display models of [tracks], in the same order: the list
     *   draws these directly, so a visible row does no string work.
     * @property totalTracks Size of the whole indexed library.
     * @property query Debounced search input the list was filtered with.
     * @property sort Active sort order.
     */
    class Ready(
        val tracks: List<Track>,
        val rows: List<TrackRowUi>,
        val totalTracks: Int,
        val query: String,
        val sort: TrackSort,
    ) : TracksUiState {

        /** True when the list is narrowed down by the search query. */
        val isFiltered: Boolean
            get() = tracks.size != totalTracks
    }
}

/** Search input must settle this long before the list is re-filtered. */
const val SEARCH_DEBOUNCE_MS = 300L

/**
 * The active sort order together with the seed of its Shuffle order.
 *
 * Keeping both values in one immutable state makes a Sort/Shuffle selection a
 * single StateFlow update. Passing the mode and seed as two independent flows
 * let `combine` emit an intermediate state (for example a Shuffle order with
 * the previous seed, followed by the new seed), which produced two shuffles for
 * one shuffle tap.
 */
data class TrackSortSelection(
    val sort: TrackSort = TrackSort.TITLE,
    val shuffleSeed: Long = 0L,
) {
    /** Returns the next selection, advancing the seed when Shuffle is chosen. */
    fun selecting(sort: TrackSort): TrackSortSelection =
        if (sort == TrackSort.SHUFFLE) {
            copy(sort = sort, shuffleSeed = shuffleSeed + 1)
        } else {
            copy(sort = sort)
        }
}

/**
 * Builds the Track-list state stream from the three inputs that drive it.
 *
 * - [searchQuery] is debounced by [SEARCH_DEBOUNCE_MS] so typing does not
 *   re-filter per keystroke. A blank query bypasses the debounce, so the
 *   initial library appears without waiting.
 * - Explicit [sortSelection] changes apply immediately (the debounce only gates
 *   the query stage of the `combine`).
 * - Filtering, sorting, and the row projections (format badge, duration label)
 *   run on [dispatcher] rather than the main thread; a failing source is
 *   surfaced as [TracksUiState.Error] instead of crashing the stream.
 */
@OptIn(FlowPreview::class) // debounce() is still marked preview.
fun buildTracksUiState(
    tracks: Flow<List<Track>>,
    searchQuery: Flow<String>,
    sortSelection: Flow<TrackSortSelection>,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): Flow<TracksUiState> {
    // Explicit type: R must widen to TracksUiState so .catch can emit Error.
    val rowCache = RowProjectionCache()
    val state: Flow<TracksUiState> = combine(
        tracks,
        searchQuery.debounce { if (it.isBlank()) 0L else SEARCH_DEBOUNCE_MS },
        sortSelection,
    ) { allTracks, query, selection ->
        val visible = filterAndSortTracks(
            tracks = allTracks,
            query = query,
            sort = selection.sort,
            shuffleSeed = selection.shuffleSeed,
        )
        TracksUiState.Ready(
            tracks = visible,
            rows = rowCache.rowsFor(library = allTracks, visible = visible),
            totalTracks = allTracks.size,
            query = query,
            sort = selection.sort,
        )
    }
    return state
        .flowOn(dispatcher)
        .catch { throwable ->
            emit(TracksUiState.Error(throwable.message ?: "Unknown error while loading tracks"))
        }
}

/** Convenience overload for callers that keep the sort and seed as two flows. */
@OptIn(FlowPreview::class)
fun buildTracksUiState(
    tracks: Flow<List<Track>>,
    searchQuery: Flow<String>,
    sort: Flow<TrackSort>,
    shuffleSeed: Flow<Long> = flowOf(0L),
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): Flow<TracksUiState> = buildTracksUiState(
    tracks = tracks,
    searchQuery = searchQuery,
    sortSelection = combine(sort, shuffleSeed) { activeSort, seed ->
        TrackSortSelection(sort = activeSort, shuffleSeed = seed)
    },
    dispatcher = dispatcher,
)

/**
 * Reuses track display models across search/sort emissions.
 *
 * Filtering changes which rows are visible and sorting changes their order, but
 * neither changes what a row looks like: without this cache every keystroke and
 * every sort change would rebuild the format badge and duration label for the
 * whole library again. The models are built once per Room emission (the
 * [library] instance changes) and then only reordered.
 *
 * Confined to the flow's own collector: [buildTracksUiState] runs this on a
 * single dispatcher and emissions are processed sequentially, so no locking is
 * needed. The cache holds one small model per indexed track - the same objects a
 * full, unfiltered list would retain anyway.
 */
private class RowProjectionCache {
    private var cachedLibrary: List<Track>? = null
    private var fullRows: List<TrackRowUi> = emptyList()
    private val rowsByUri = HashMap<String, TrackRowUi>()

    fun rowsFor(library: List<Track>, visible: List<Track>): List<TrackRowUi> {
        if (cachedLibrary !== library) {
            cachedLibrary = library
            rowsByUri.clear()
            val rows = ArrayList<TrackRowUi>(library.size)
            for (track in library) {
                val row = track.toTrackRowUi()
                rowsByUri[track.uri] = row
                rows += row
            }
            fullRows = rows
        }
        // The default view (no query, title order) is already in library order,
        // so `filterAndSortTracks` hands back the library instance itself and
        // the prebuilt list can be returned without touching it again.
        if (visible === library) return fullRows
        return visible.map { track -> rowsByUri[track.uri] ?: track.toTrackRowUi() }
    }
}
