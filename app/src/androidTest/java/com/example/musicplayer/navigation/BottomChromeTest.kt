package com.example.musicplayer.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BottomChromeTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun miniPlayerSlidesDownAndBackUpWithBottomBar() {
        val showBottomBar = mutableStateOf(true)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            Box(Modifier.size(240.dp), contentAlignment = Alignment.BottomCenter) {
                BottomChrome(
                    showMiniPlayer = true,
                    showBottomBar = showBottomBar.value,
                    miniPlayer = { Box(Modifier.size(240.dp, 56.dp).testTag("miniPlayer")) },
                    bottomBar = { Box(Modifier.size(240.dp, 64.dp)) },
                )
            }
        }

        fun playerTop() = composeRule.onNodeWithTag("miniPlayer").getUnclippedBoundsInRoot().top
        val initial = playerTop()
        showBottomBar.value = false
        composeRule.mainClock.advanceTimeBy(96)
        val descending = playerTop()
        composeRule.mainClock.advanceTimeBy(224)
        val lowered = playerTop()

        assertTrue(initial < descending && descending < lowered)
        assertEquals(64f, (lowered - initial).value, 1f)

        showBottomBar.value = true
        composeRule.mainClock.advanceTimeBy(96)
        val ascending = playerTop()
        composeRule.mainClock.advanceTimeBy(224)

        assertTrue(initial < ascending && ascending < lowered)
        assertEquals(initial, playerTop())
    }
}
