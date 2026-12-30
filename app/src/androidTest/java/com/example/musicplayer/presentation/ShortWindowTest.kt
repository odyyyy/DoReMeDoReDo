package com.example.musicplayer.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.musicplayer.player.PlaybackRepeatMode
import com.example.musicplayer.presentation.library.LibraryScanStatus
import com.example.musicplayer.presentation.library.ScanFailedContent
import com.example.musicplayer.presentation.player.NowPlayingContent
import com.example.musicplayer.presentation.player.PlayerUiState
import org.junit.Rule
import org.junit.Test

class ShortWindowTest {
    @get:Rule val rule = createComposeRule()

    private fun shortWindow(content: @Composable () -> Unit) {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                Box(Modifier.height(320.dp)) { content() }
            }
        }
    }

    @Test
    fun scanProgressStaysBelowTheFolderNameInAShortWindow() {
        val folderName = "Long music folder name ".repeat(5)
        shortWindow { LibraryScanStatus(folderName = folderName) }

        rule.onNodeWithText("Scanning music folder…").assertIsDisplayed()
        val folder = rule.onNodeWithText(folderName).assertIsDisplayed()
        val progress = rule.onNode(SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo,
            ProgressBarRangeInfo.Indeterminate,
        )).assertIsDisplayed()
        check(folder.getUnclippedBoundsInRoot().bottom < progress.getUnclippedBoundsInRoot().top)
    }

    @Test
    fun scanRecoveryRemainsReachable() {
        var retried = false
        var changed = false
        shortWindow {
            ScanFailedContent("Long folder ".repeat(10), "Access failed. ".repeat(8),
                onRetryClicked = { retried = true }, onChangeFolderClicked = { changed = true })
        }
        rule.onNodeWithText("Retry").performScrollTo().assertIsDisplayed().performClick()
        rule.onNodeWithText("Change Folder").performScrollTo().assertIsDisplayed().performClick()
        rule.runOnIdle { check(retried && changed) }
    }

    @Test
    fun transportRemainsReachableAfterPlaybackError() {
        var played = false
        shortWindow {
            NowPlayingContent(
                state = PlayerUiState(
                    trackUri = "content://test/song", title = "Long title ".repeat(12),
                    artist = "Long artist ".repeat(10), album = null, artworkUri = null,
                    isPlaying = false, isBuffering = false, hasNext = true, hasPrevious = true,
                    shuffleModeEnabled = false, repeatMode = PlaybackRepeatMode.entries.first(),
                    hasEnded = false, errorMessage = "Playback failed. ".repeat(10),
                ),
                progress = { null }, onBackClicked = {}, onOpenQueue = {},
                onTogglePlayPause = { played = true }, onNext = {}, onPrevious = {},
                onToggleShuffle = {}, onCycleRepeatMode = {}, onSeekTo = {},
            )
        }
        rule.onNodeWithContentDescription("Play").performScrollTo().assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("Queue").performScrollTo().assertIsDisplayed()
        rule.runOnIdle { check(played) }
    }
}
