package com.example.musicplayer.presentation.queue

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.musicplayer.player.PlaybackQueue
import com.example.musicplayer.player.PlaybackTrack
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QueueOpeningTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun cachedQueueStartsAtCurrentItemOnFirstComposition() {
        var initialIndex: Int? = null
        composeRule.setContent {
            val state = rememberQueueListState(queueAt(70))
            SideEffect { if (initialIndex == null) initialIndex = state.firstVisibleItemIndex }
            LazyColumn(state = state) {
                items(100) { Text("Track $it", modifier = Modifier.height(48.dp)) }
            }
        }

        composeRule.runOnIdle { assertEquals(70, initialIndex) }
    }

    @Test
    fun lateQueuePositionsOnceWhenItArrives() {
        val queue = mutableStateOf(PlaybackQueue())
        lateinit var listState: LazyListState
        composeRule.setContent {
            val snapshot = queue.value
            val state = rememberQueueListState(snapshot)
            SideEffect { listState = state }
            LazyColumn(state = state) {
                items(snapshot.size) { Text("Track $it", modifier = Modifier.height(48.dp)) }
            }
        }

        composeRule.runOnIdle { queue.value = queueAt(60) }
        composeRule.runOnIdle {
            assertEquals(60, listState.firstVisibleItemIndex)
            queue.value = queue.value.withCurrentIndex(75)
        }
        composeRule.runOnIdle { assertEquals(60, listState.firstVisibleItemIndex) }
    }

    private fun queueAt(index: Int): PlaybackQueue {
        val track = PlaybackTrack("file:///track.mp3", "track", "Track", null, null, null, 1_000L)
        return PlaybackQueue(items = List(100) { track }, currentIndex = index)
    }
}
