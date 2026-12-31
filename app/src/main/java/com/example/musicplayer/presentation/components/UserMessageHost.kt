package com.example.musicplayer.presentation.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.musicplayer.core.messages.UserMessage
import com.example.musicplayer.core.messages.UserMessageKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

/** How long one message stays on screen when the user does not dismiss it. */
private const val USER_MESSAGE_TIMEOUT_MS = 3_500L

/** Duration of the popup's enter/leave motion. */
private const val USER_MESSAGE_ANIMATION_MS = 160

/** Shared constant so the popup does not allocate a shape per message. */
private val UserMessageShape = RoundedCornerShape(12.dp)

/**
 * Renders the newest [UserMessage] as a popup above the app's bottom chrome.
 *
 * A new message replaces the visible one and restarts the auto-dismiss timer, so
 * a burst of actions always shows the latest feedback instead of replaying a
 * queue of stale messages. Swiping the popup sideways dismisses it immediately;
 * it also disappears on its own after [USER_MESSAGE_TIMEOUT_MS].
 *
 * The popup is a plain Compose surface rather than a `SnackbarHost` so success
 * and failure can carry different icons and colours while the dismissal gesture
 * stays a horizontal swipe in both directions.
 */
@Composable
fun UserMessageHost(
    messages: Flow<UserMessage>,
    modifier: Modifier = Modifier,
) {
    var current by remember { mutableStateOf<UserMessage?>(null) }
    // Bumped for every delivered message: a repeated message is still a new
    // event, so the timer below has to restart for it as well.
    var revision by remember { mutableIntStateOf(0) }

    LaunchedEffect(messages) {
        messages.collect { message ->
            current = message
            revision++
        }
    }

    LaunchedEffect(revision) {
        if (current == null) return@LaunchedEffect
        delay(USER_MESSAGE_TIMEOUT_MS)
        current = null
    }

    AnimatedContent(
        targetState = current,
        transitionSpec = {
            (fadeIn(tween(USER_MESSAGE_ANIMATION_MS)) +
                slideInVertically(tween(USER_MESSAGE_ANIMATION_MS)) { height -> height / 2 })
                .togetherWith(
                    fadeOut(tween(USER_MESSAGE_ANIMATION_MS)) +
                        slideOutVertically(tween(USER_MESSAGE_ANIMATION_MS)) { height -> height / 2 },
                )
        },
        label = "UserMessage",
        modifier = modifier,
    ) { message ->
        if (message == null) {
            // AnimatedContent still needs a node for the hidden state; a
            // zero-size spacer keeps the slot from reserving any height.
            Spacer(modifier = Modifier)
        } else {
            val dismissState = rememberSwipeToDismissBoxState()

            SwipeToDismissBox(
                state = dismissState,
                enableDismissFromStartToEnd = true,
                enableDismissFromEndToStart = true,
                backgroundContent = {},
                onDismiss = { current = null },
            ) {
                UserMessageCard(message = message)
            }
        }
    }
}

/** Information is shown as plain text, action feedback also has a status icon. */
@Composable
private fun UserMessageCard(message: UserMessage) {
    val colors = MaterialTheme.colorScheme
    val isError = message.kind == UserMessageKind.ERROR
    val containerColor = if (isError) colors.errorContainer else colors.surfaceContainerHigh
    val contentColor = if (isError) colors.onErrorContainer else colors.onSurface
    val accentColor = if (isError) colors.error else colors.primary

    Surface(
        // Announced by screen readers when it appears; the popup is not a
        // focusable control itself, so a live region is the right vehicle.
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        shape = UserMessageShape,
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (message.kind != UserMessageKind.INFO) {
                Icon(
                    imageVector = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = accentColor,
                )
            }

            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor,
            )
        }
    }
}
