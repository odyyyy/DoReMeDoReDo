package com.example.musicplayer.core.messages

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Visual severity of a transient user message. */
enum class UserMessageKind {
    INFO,
    SUCCESS,
    ERROR,
}

/**
 * One short-lived piece of feedback shown as a dismissible popup.
 *
 * @property text Message body. Kept plain so it can be rendered anywhere.
 * @property kind How the popup presents this message.
 */
data class UserMessage(
    val text: String,
    val kind: UserMessageKind = UserMessageKind.SUCCESS,
)

/**
 * App-wide event channel for transient action feedback.
 *
 * Actions are performed in the playback and library layers, while the popup is
 * rendered once at the app level. Routing the feedback through this bus keeps
 * every screen from having to own a snackbar and guarantees that the same action
 * reports the same way wherever it was triggered.
 *
 * Delivery is best-effort: with no collector (or while the UI is not composed)
 * messages are simply dropped, which is correct for feedback that only matters
 * while the user is looking at the app. The buffer holds a burst of quick
 * actions without blocking the caller.
 */
@Singleton
class UserMessageBus @Inject constructor() {

    private val _messages = MutableSharedFlow<UserMessage>(
        replay = 0,
        extraBufferCapacity = MESSAGE_BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Messages to display. Hot flow: collection starts when the UI appears. */
    val messages: SharedFlow<UserMessage> = _messages.asSharedFlow()

    fun showInfo(text: String) {
        _messages.tryEmit(UserMessage(text = text, kind = UserMessageKind.INFO))
    }

    /** Reports that an action completed successfully. */
    fun showSuccess(text: String) {
        _messages.tryEmit(UserMessage(text = text, kind = UserMessageKind.SUCCESS))
    }

    /** Reports that an action could not be completed. */
    fun showError(text: String) {
        _messages.tryEmit(UserMessage(text = text, kind = UserMessageKind.ERROR))
    }

    private companion object {
        /** Enough for a quick sequence of taps without unbounded growth. */
        const val MESSAGE_BUFFER = 8
    }
}
