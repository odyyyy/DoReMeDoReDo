package com.example.musicplayer.presentation.album

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.core.messages.UserMessageBus
import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.domain.usecase.indexAlbums
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.presentation.library.TrackLibrary
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlbumOpeningTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun firstLayoutUsesPreparedRowsAndRescanCanRemoveAlbum() {
        val tracks = List(100) { index ->
            Track(
                uri = "file:///track$index.mp3",
                title = "Song $index",
                artist = "Artist",
                album = "Collection",
                durationMs = 60_000L,
                trackNumber = 100 - index,
                albumId = null,
                artworkUri = null,
                dateAdded = 0L,
            )
        }
        val index = AlbumIndex(TrackLibrary(tracks), indexAlbums(tracks))
        val albums = MutableStateFlow<AlbumIndex?>(index)
        val viewModel = AlbumViewModel(
            SavedStateHandle(mapOf("albumId" to index.albums.single().id)),
            PlayerController(InstrumentationRegistry.getInstrumentation().targetContext, UserMessageBus()),
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AlbumScreen(albumIndex = albums, onBackClicked = {}, viewModel = viewModel)
        }
        composeRule.onNodeWithText("Song 99").assertIsDisplayed()
        composeRule.onNodeWithText("Song 98").assertIsDisplayed()

        composeRule.mainClock.autoAdvance = true
        composeRule.runOnIdle { albums.value = AlbumIndex(TrackLibrary(emptyList()), emptyList()) }
        composeRule.onNodeWithText("Album Not Found").assertIsDisplayed()
    }
}
