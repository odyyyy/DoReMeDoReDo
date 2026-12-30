package com.example.musicplayer.presentation.queue

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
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

    @Test
    fun longPressCanMoveTheCurrentRowAfterOpening() {
        var move: Pair<Int, Int>? = null
        val snapshot = queueAt(70)
        val queue = snapshot.copy(
            items = snapshot.items.mapIndexed { i, item -> item.copy(title = "Track $i") },
        )
        composeRule.setContent {
            QueueList(
                queue = queue,
                listState = rememberQueueListState(queue),
                isPlaying = false,
                canReorder = true,
                onSelect = {},
                onMove = { from, to, _ -> move = from to to },
                onRemove = {},
            )
        }
        composeRule.onNodeWithText("Track 70").performTouchInput {
            down(center)
            advanceEventTime(800)
            moveBy(Offset(0f, 74.dp.toPx()))
            up()
        }
        composeRule.runOnIdle { assertEquals(70 to 71, move) }
    }

    @Test
    fun accessibleMovesRespectBoundariesAndShuffle() {
        val queue = queueAt(0).copy(items = queueAt(0).items.take(2).mapIndexed { i, item ->
            item.copy(title = "Row $i")
        })
        val enabled = mutableStateOf(true)
        var moved: Pair<Int, Int>? = null
        composeRule.setContent {
            QueueList(
                queue = queue,
                listState = rememberQueueListState(queue),
                isPlaying = false,
                canReorder = enabled.value,
                onSelect = {},
                onMove = { from, to, snapshot ->
                    check(snapshot === queue.items)
                    moved = from to to
                },
                onRemove = {},
            )
        }
        fun actions(index: Int) = composeRule.onNodeWithText("Row $index")
            .fetchSemanticsNode().config[SemanticsActions.CustomActions]
        val down = actions(0).single()
        assertEquals("Move down", down.label)
        assertEquals("Move up", actions(1).single().label)
        composeRule.runOnIdle {
            check(down.action())
            assertEquals(0 to 1, moved)
            enabled.value = false
        }
        val config = composeRule.onNodeWithText("Row 0").fetchSemanticsNode().config
        check(SemanticsActions.CustomActions !in config)
    }

    private fun queueAt(index: Int): PlaybackQueue {
        val track = PlaybackTrack("file:///track.mp3", "track", "Track", null, null, null, 1_000L)
        return PlaybackQueue(items = List(100) { track }, currentIndex = index)
    }
}
