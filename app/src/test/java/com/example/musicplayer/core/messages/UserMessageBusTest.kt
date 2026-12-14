package com.example.musicplayer.core.messages

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Unit tests for the app-wide action feedback channel. */
@OptIn(ExperimentalCoroutinesApi::class)
class UserMessageBusTest {

    @Test
    fun `success and error messages keep their kind`() = runTest {
        val bus = UserMessageBus()
        // Unconfined so the collector is subscribed before the emissions below.
        val received = backgroundScope.async(UnconfinedTestDispatcher(testScheduler)) {
            bus.messages.take(2).toList()
        }

        bus.showSuccess("Added to the queue")
        bus.showError("Couldn't add to the queue")

        assertEquals(
            listOf(
                UserMessage("Added to the queue", UserMessageKind.SUCCESS),
                UserMessage("Couldn't add to the queue", UserMessageKind.ERROR),
            ),
            received.await(),
        )
    }
}
