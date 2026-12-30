package com.example.musicplayer.presentation.library

import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.domain.model.TrackSort
import com.example.musicplayer.domain.usecase.filterAndSortTracks
import com.example.musicplayer.domain.usecase.indexAlbums
import com.example.musicplayer.presentation.album.AlbumIndex
import com.example.musicplayer.presentation.album.AlbumUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Virtual-time tests for the Tracks state stream: search debounce, sorting,
 * and error propagation.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TracksUiStateTest {

    @Test
    fun largeLibrarySearchAndAlbumIndexCosts() {
        for (size in listOf(5_000, 10_000)) {
            val tracks = List(size) { i ->
                track("content://test/$i", "Song $i").copy(album = "Album ${i / 10}")
            }
            val search = mutableListOf<Long>()
            val rebuild = mutableListOf<Long>()
            repeat(11) { pass ->
                val start = System.nanoTime()
                val visible = filterAndSortTracks(
                    tracks = tracks, query = "Song 4", sort = TrackSort.TITLE, shuffleSeed = 0L,
                )
                val split = System.nanoTime()
                val index = AlbumIndex(TrackLibrary(tracks), indexAlbums(tracks))
                val end = System.nanoTime()
                assertEquals(1_111, visible.size)
                assertEquals(size / 10, index.albums.size)
                if (pass > 0) {
                    search += split - start
                    rebuild += end - split
                }
            }
            // Timings are diagnostic only. CI scheduling must not decide correctness.
            fun medianUs(samples: List<Long>): Long = samples.sorted().let { (it[4] + it[5]) / 2_000 }
            println("Library rows=$size searchUs=${medianUs(search)} rebuildUs=${medianUs(rebuild)}")
        }
    }

    private fun track(
        uri: String,
        title: String,
        durationMs: Long = 0L,
    ) = Track(
        uri = uri,
        title = title,
        artist = "Artist",
        album = "Album",
        durationMs = durationMs,
        albumId = null,
        artworkUri = null,
        dateAdded = 0L,
    )

    @Test
    fun `large library formats only requested rows and shares them across lists`() {
        val reads = mutableListOf<Int>()
        val tracks = object : AbstractList<Track>() {
            override val size = 10_000
            override fun get(index: Int): Track {
                reads.add(index)
                return track("uri://$index", "Song $index")
            }
        }
        val library = TrackLibrary(tracks)
        val rows = library.rowsFor(tracks)
        assertEquals(10_000, rows.size)
        assertTrue(reads.isEmpty())
        val last = rows.last()
        assertEquals(listOf(9_999), reads)
        assertSame(last, library.rowsFor(listOf(tracks.last())).first())
    }

    @Test
    fun `opening an album reuses ordered rows from the unfiltered library until a rescan`() {
        val tracks = listOf(
            track("a", "Alpha", 2_000).copy(trackNumber = 2, album = " ALBUM "),
            track("b", "Beta", 3_000).copy(trackNumber = 1, artworkUri = "cover"),
            track("c", "Gamma").copy(albumId = "tagged"),
        ) + List(10_000) { track("other$it", "Song").copy(album = "Other") }
        val library = TrackLibrary(tracks)
        val index = AlbumIndex(library, indexAlbums(tracks))
        val id = index.albums.single { it.trackCount == 2 }.id
        val album = index[id] as AlbumUiState.Ready

        assertSame(album, index[id])
        assertEquals(listOf("b", "a"), album.tracks.map { it.uri })
        assertSame(library.rowsFor(tracks)[1], album.rows.first())
        assertEquals(5_000L, album.totalDurationMs)
        assertEquals("cover", album.album.artworkUri)
        assertEquals(1, (index["tagged"] as AlbumUiState.Ready).tracks.size)

        val rescanned = tracks.drop(2)
        val refreshed = AlbumIndex(TrackLibrary(rescanned), indexAlbums(rescanned))
        assertSame(AlbumUiState.NotFound, refreshed[id])
    }

    @Test
    fun `initial library appears without waiting for the search debounce`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val results = mutableListOf<TracksUiState>()

        backgroundScope.launch(dispatcher) {
            buildTracksUiState(
                tracks = flowOf(listOf(track("uri://1", "Alpha"))),
                searchQuery = MutableStateFlow(""),
                sort = MutableStateFlow(TrackSort.TITLE),
                dispatcher = dispatcher,
            ).collect { results.add(it) }
        }

        advanceTimeBy(1)
        runCurrent()

        assertEquals(1, results.size)
        val ready = results.single() as TracksUiState.Ready
        assertEquals(1, ready.totalTracks)
        assertEquals("", ready.query)
    }

    @Test
    fun `rapid search input is debounced and settles on the final query`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val query = MutableStateFlow("")
        val results = mutableListOf<TracksUiState>()

        backgroundScope.launch(dispatcher) {
            buildTracksUiState(
                tracks = flowOf(
                    listOf(
                        track("uri://1", "Alpha"),
                        track("uri://2", "Beta"),
                    ),
                ),
                searchQuery = query,
                sort = MutableStateFlow(TrackSort.TITLE),
                dispatcher = dispatcher,
            ).collect { results.add(it) }
        }

        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, results.size)

        // Two keystrokes within the debounce window.
        query.value = "alp"
        advanceTimeBy(100)
        runCurrent()
        query.value = "alpha"
        advanceTimeBy(100)
        runCurrent()

        // Nothing has settled yet: the intermediate value was swallowed.
        assertEquals(1, results.size)

        advanceTimeBy(SEARCH_DEBOUNCE_MS + 100)
        runCurrent()

        assertEquals(2, results.size)
        val ready = results.last() as TracksUiState.Ready
        assertEquals("alpha", ready.query)
        assertEquals(listOf("Alpha"), ready.tracks.map { it.title })
        assertTrue(ready.isFiltered)
        assertEquals(2, ready.totalTracks)
    }

    @Test
    fun `row models are reused when the search query changes`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val query = MutableStateFlow("")
        val results = mutableListOf<TracksUiState>()

        backgroundScope.launch(dispatcher) {
            buildTracksUiState(
                tracks = flowOf(
                    listOf(
                        track("uri://1", "Alpha"),
                        track("uri://2", "Beta"),
                    ),
                ),
                searchQuery = query,
                sort = MutableStateFlow(TrackSort.TITLE),
                dispatcher = dispatcher,
            ).collect { results.add(it) }
        }

        advanceTimeBy(1)
        runCurrent()

        val initial = results.single() as TracksUiState.Ready
        assertEquals(listOf("Alpha", "Beta"), initial.rows.map { it.title })

        query.value = "alpha"
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 100)
        runCurrent()

        val filtered = results.last() as TracksUiState.Ready
        assertEquals(listOf("Alpha"), filtered.rows.map { it.title })
        // Same library emission, so the matching row must be the very same
        // display model: only the visible subset changed, not the row content.
        assertSame(initial.rows[0], filtered.rows[0])
    }

    @Test
    fun `changing the sort order applies immediately`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sort = MutableStateFlow(TrackSort.TITLE)
        val results = mutableListOf<TracksUiState>()

        backgroundScope.launch(dispatcher) {
            buildTracksUiState(
                tracks = flowOf(
                    listOf(
                        track("uri://1", "Alpha", durationMs = 300),
                        track("uri://2", "Beta", durationMs = 100),
                    ),
                ),
                searchQuery = MutableStateFlow(""),
                sort = sort,
                dispatcher = dispatcher,
            ).collect { results.add(it) }
        }

        advanceTimeBy(1)
        runCurrent()
        sort.value = TrackSort.DURATION
        advanceTimeBy(1)
        runCurrent()

        assertEquals(2, results.size)
        val ready = results.last() as TracksUiState.Ready
        assertEquals(TrackSort.DURATION, ready.sort)
        assertEquals(listOf("Beta", "Alpha"), ready.tracks.map { it.title })
    }

    @Test
    fun `a failing source becomes an error state instead of crashing`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val results = mutableListOf<TracksUiState>()

        backgroundScope.launch(dispatcher) {
            buildTracksUiState(
                tracks = flow<List<Track>> { throw IllegalStateException("db gone") },
                searchQuery = MutableStateFlow(""),
                sort = MutableStateFlow(TrackSort.TITLE),
                dispatcher = dispatcher,
            ).collect { results.add(it) }
        }

        advanceTimeBy(1)
        runCurrent()

        assertEquals(1, results.size)
        val error = results.single() as TracksUiState.Error
        assertEquals("Could not load the library. Retry the request.", error.message)
    }
}