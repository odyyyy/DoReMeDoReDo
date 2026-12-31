package com.example.musicplayer.presentation.library

import com.example.musicplayer.navigation.TopLevelDestination

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicplayer.domain.model.Album
import com.example.musicplayer.presentation.components.AlbumCard
import com.example.musicplayer.presentation.components.LoadingStatus
import com.example.musicplayer.presentation.components.MessageStatus
import com.example.musicplayer.presentation.components.rememberAlbumCardStyle

/**
 * Albums tab: the indexed albums as an adaptive artwork grid.
 */
@Composable
fun AlbumsScreen(
    viewModel: LibraryViewModel,
    onAlbumSelected: (String) -> Unit,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var layout by rememberSaveable { mutableStateOf(AlbumLayout.Grid) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val albumsState by viewModel.albumsUiState.collectAsStateWithLifecycle()
    // Deferred to the search bar: typing must not re-compose the album grid.
    val searchQuery = viewModel.searchQuery.collectAsStateWithLifecycle()
    val queueSize = viewModel.queueSize.collectAsStateWithLifecycle()

    // Stable action wrappers: a fresh method reference per recomposition would
    // invalidate every child (and the visible album cards) while typing.
    val onFolderSelected = remember(viewModel) { viewModel::onFolderSelected }
    val onClearFolder = remember(viewModel) { viewModel::onClearFolder }
    val onRescan = remember(viewModel) {
        {
            if (viewModel.albumsUiState.value is AlbumsUiState.Error) viewModel.retryTracks()
            else viewModel.rescanCurrentFolder()
        }
    }
    val onQueryChange = remember(viewModel) { viewModel::onSearchQueryChange }
    val onOpenAlbum = remember(onAlbumSelected) {
        { album: Album -> onAlbumSelected(album.id) }
    }
    val deferredQuery = remember(searchQuery) { { searchQuery.value } }

    LibraryGate(
        state = uiState,
        onFolderSelected = onFolderSelected,
        onClearFolder = onClearFolder,
        onRescan = onRescan,
    ) {
        val countLabel = remember(albumsState) { albumsCountLabel(albumsState) }

        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            LibraryTopBar(
                destination = TopLevelDestination.ALBUMS,
                countLabel = countLabel,
                queueSize = { queueSize.value },
                onOpenQueue = onOpenQueue,
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Albums are filtered by the same search field as the track list.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SearchAndSortBar(
                    query = deferredQuery,
                    onQueryChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                )
                AlbumLayoutMenu(layout) { layout = it }
            }

            Spacer(modifier = Modifier.height(12.dp))

            AlbumsBody(
                albumsState = albumsState,
                layout = layout,
                onLayoutChange = { layout = it },
                onAlbumSelected = onOpenAlbum,
                onRescan = onRescan,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AlbumsBody(
    albumsState: AlbumsUiState,
    layout: AlbumLayout,
    onLayoutChange: (AlbumLayout) -> Unit,
    onAlbumSelected: (Album) -> Unit,
    onRescan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (albumsState) {
        is AlbumsUiState.Loading -> LoadingStatus(
            message = "Loading albums…",
            modifier = modifier,
        )

        is AlbumsUiState.Error -> MessageStatus(
            title = "Couldn't load albums",
            message = albumsState.message,
            actionLabel = "Retry",
            onAction = onRescan,
            isError = true,
            modifier = modifier,
        )

        is AlbumsUiState.Ready -> when {
            albumsState.totalAlbums == 0 -> MessageStatus(
                title = "No Albums Yet",
                message = "Albums appear here once tracks are indexed from the selected folder.",
                actionLabel = "Rescan Folder",
                onAction = onRescan,
                modifier = modifier,
            )

            albumsState.albums.isEmpty() -> MessageStatus(
                title = "No Matches",
                message = "No albums match the current search.",
                modifier = modifier,
            )

            else -> {
                // Resolved once for the whole grid: every cell would otherwise
                // read the colour scheme and typography on its own.
                val cardStyle = rememberAlbumCardStyle()

                LazyVerticalGrid(
                    columns = layout.columns,
                    modifier = modifier.fillMaxWidth().albumPinch(layout, onLayoutChange),
                    horizontalArrangement = Arrangement.spacedBy(layout.spacing),
                    verticalArrangement = Arrangement.spacedBy(layout.spacing),
                ) {
                    items(
                        items = albumsState.albums,
                        key = { it.id },
                        // One card layout for the whole grid: lets the lazy grid
                        // reuse the same composed nodes while scrolling.
                        contentType = { "album" },
                    ) { album ->
                        val onClick = remember(album, onAlbumSelected) {
                            { onAlbumSelected(album) }
                        }
                        AlbumCard(
                            album = album,
                            style = cardStyle,
                            compact = layout == AlbumLayout.Compact,
                            coversOnly = layout == AlbumLayout.Covers,
                            list = layout == AlbumLayout.List,
                            onClick = onClick,
                        )
                    }
                }
            }
        }
    }
}

private fun albumsCountLabel(state: AlbumsUiState): String? = when {
    state !is AlbumsUiState.Ready -> null
    state.isFiltered -> "${state.albums.size} of ${state.totalAlbums}"
    else -> state.totalAlbums.toString()
}