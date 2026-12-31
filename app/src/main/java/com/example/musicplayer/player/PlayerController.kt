package com.example.musicplayer.player

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaLibraryInfo
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import android.os.Trace
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.example.musicplayer.core.messages.UserMessageBus
import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.domain.model.TrackArtwork
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * App-side connection to the service-owned player.
 *
 * This is the only place the UI layer talks to playback: screens and
 * ViewModels call the command methods and observe [state], while the single
 * ExoPlayer instance lives in [PlaybackService]. No screen or ViewModel creates
 * a player of its own.
 *
 * Commands issued before the [MediaController] finishes connecting are queued
 * and replayed once the connection is ready, so selecting a track immediately
 * after launch still starts playback.
 */
@OptIn(UnstableApi::class)
@Singleton
class PlayerController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val userMessages: UserMessageBus,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sessionToken by lazy {
        SessionToken(context, ComponentName(context, PlaybackService::class.java))
    }

    private val _state = MutableStateFlow(PlaybackState())

    /** Playback state published by the service connection. */
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var positionUpdates: Job? = null
    private val progressObservers = MutableStateFlow(0)

    /** State for visible progress surfaces. Other collectors do not request polling. */
    internal val progressState = state
        .onStart { progressObservers.update { it + 1 } }
        .onCompletion { progressObservers.update { it - 1 } }

    /**
     * Build of the last requested queue. Building thousands of media items is
     * CPU-bound, so it happens on a background dispatcher; a newer request wins
     * and the older one is cancelled instead of replacing the playlist late.
     */
    private var queueJob: Job? = null

    /** Commands that arrived before the controller connected. */
    private val pendingCommands = mutableListOf<PendingCommand>()

    /** Last playback failure; kept until a new queue starts or it is dismissed. */
    var lastError: String? = null
        private set

    /**
     * Last projected playlist. Reused for position-only publishes so a large
     * queue is not rebuilt twice a second; refreshed whenever the player emits
     * a playlist/timeline event.
     */
    private var cachedQueue: PlaybackQueue = PlaybackQueue()

    /**
     * Playlist indices in Media3's shuffle traversal order, or `null` when
     * shuffle is off. Fetched from the service because Media3 does not expose
     * the order on the `Player` interface; it is used only to project the
     * Queue screen in play order.
     */
    private var shuffleOrder: IntArray? = null

    /**
     * Sequence number of the newest shuffle-order request.
     *
     * Enabling shuffle issues one request for the order Media3 already had and a
     * second one for the order drawn by the reshuffle command. Only the newest
     * answer is applied, so a slow reply to the first request cannot overwrite
     * the fresh order with the stale one.
     */
    private var shuffleOrderRequestId = 0

    /**
     * Freshly indexed artwork for tracks currently in or entering the queue.
     * Media items keep the artwork they were created with, so this overlay lets
     * a rescan replace a cover without rebuilding the playlist.
     */
    private var artworkOverrides = emptyMap<String, TrackArtwork>()

    private var occurrence = 0L
    private var playlistEdited = false

    private val playerListener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) playlistEdited = true
        }

        override fun onMediaItemTransition(
            currentItem: MediaItem?,
            reason: Int,
        ) {
            // CUE split tracks are limited to their own interval by the media
            // item's clipping window, so no manual seek is needed here: the
            // player already enters the item at the clip start. Just refresh the
            // projection with the item Media3 is transitioning to (the player's
            // `currentMediaItem` can still lag behind).
            occurrence++
            // Replacements also send onEvents. Project the new playlist only once.
            controller?.let {
                if (!playlistEdited && it.mediaItemCount == cachedQueue.size) {
                    publish(it, QueueRefresh.CurrentIndex, currentItem)
                }
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            val edited = playlistEdited
            playlistEdited = false
            val shuffleChanged = events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)
            if (edited || shuffleChanged) refreshShuffleOrder(player)
            if (!edited && shuffleChanged && !player.shuffleModeEnabled &&
                cachedQueue.playlistIndices.isNotEmpty()
            ) {
                cachedQueue = cachedQueue.inPlaylistOrder(player.currentMediaItemIndex)
            }
            // Source updates (duration, buffering) do not change playlist membership.
            publish(player, if (edited) QueueRefresh.Full else QueueRefresh.None)
            if (events.contains(Player.EVENT_POSITION_DISCONTINUITY)) {
                positionUpdates?.cancel()
                updatePositionUpdates()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updatePositionUpdates()
        }

        override fun onPlayerError(error: PlaybackException) {
            lastError = error.toUserMessage()
            controller?.let { publish(it) }
        }
    }

    private val controllerListener = object : MediaController.Listener {
        override fun onDisconnected(controller: MediaController) {
            if (this@PlayerController.controller !== controller) return
            this@PlayerController.controller = null
            positionUpdates?.cancel()
            positionUpdates = null
            cachedQueue = PlaybackQueue()
            playlistEdited = false
            shuffleOrder = null
            artworkOverrides = emptyMap()
            _state.value = PlaybackState()
        }
    }

    init {
        scope.launch {
            progressObservers.map { it > 0 }.distinctUntilChanged().collect { observing ->
                if (observing) controller?.let { publish(it) }
                updatePositionUpdates()
            }
        }
    }

    /**
     * Binds to the playback service. Safe to call repeatedly; the first call
     * wins and later calls are ignored while connected/connecting.
     */
    fun connect() {
        if (controller != null || controllerFuture != null) return

        val future = try {
            MediaController.Builder(context, sessionToken)
                .setListener(controllerListener)
                .buildAsync()
        } catch (e: RuntimeException) {
            connectionFailed()
            return
        }
        controllerFuture = future
        future.addListener(
            listener@{
                if (controllerFuture !== future) return@listener
                controllerFuture = null
                runCatching { future.get() }
                    .onSuccess { mediaController ->
                        controller = mediaController
                        mediaController.addListener(playerListener)
                        _state.value = _state.value.copy(isConnected = true)
                        flushPendingCommands(mediaController)
                        publish(mediaController, QueueRefresh.Full)
                        refreshShuffleOrder(mediaController)
                        updatePositionUpdates()
                    }
                    .onFailure { connectionFailed() }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    /**
     * Replaces the player queue with [tracks] and starts at [startIndex].
     *
     * A whole-library queue can mean thousands of [MediaItem]/[Bundle]/[Uri]
     * instances, which is too much allocation work for the frame that handles
     * the row tap. Above [SYNCHRONOUS_QUEUE_BUILD_LIMIT] the items are built on
     * the default dispatcher and the newest request wins; below it the queue is
     * applied directly, which keeps small queues (and tests) synchronous.
     */
    fun setQueue(tracks: List<Track>, startIndex: Int) {
        replaceQueue(tracks, startIndex, shuffled = false)
    }

    /** Row taps toggle the current item even when the displayed list differs from the queue. */
    fun selectTrack(tracks: List<Track>, index: Int) {
        if (index in tracks.indices) {
            replaceQueue(tracks, index, shuffled = false, toggleCurrent = true)
        }
    }

    fun playShuffled(tracks: List<Track>) {
        replaceQueue(tracks, 0, shuffled = true)
    }

    internal suspend fun release() = withContext(Dispatchers.Main.immediate) {
        scope.cancel()
        controllerFuture?.let(MediaController::releaseFuture)
        controllerFuture = null
        controller?.let { connected ->
            connected.removeListener(playerListener)
            connected.release()
        }
        controller = null
    }

    private fun connectionFailed() {
        discard(pendingCommands)
        _state.value = _state.value.copy(
            isConnected = false,
            playbackError = "Could not connect to the playback service.",
        )
    }

    private val afterBuild = mutableListOf<PendingCommand>()

    private fun discard(commands: MutableList<PendingCommand>) {
        commands.forEach { it.failureMessage?.let(userMessages::showError) }
        commands.clear()
    }

    private fun replaceQueue(
        tracks: List<Track>,
        startIndex: Int,
        shuffled: Boolean,
        toggleCurrent: Boolean = false,
    ) {
        if (tracks.isEmpty()) return
        scope.launch {
            lastError = null
            queueJob?.cancel()
            queueJob = null
            discard(afterBuild)
            if (pendingCommands.any { it.replacesQueue }) discard(pendingCommands)
            val index = startIndex.coerceIn(0, tracks.lastIndex)
            // Cancel obsolete queue builds first so they cannot override this tap.
            if (toggleCurrent && controller?.currentMediaItem?.mediaId == tracks[index].uri) {
                togglePlayPause()
                return@launch
            }
            if (tracks.size <= SYNCHRONOUS_QUEUE_BUILD_LIMIT) {
                val order = if (shuffled) shuffledPlaybackQueue(tracks) else tracks
                applyQueue(order.map { it.toMediaItem() }, index)
                return@launch
            }
            queueJob = scope.launch {
                val items = withContext(Dispatchers.Default) {
                    val order = if (shuffled) shuffledPlaybackQueue(tracks) else tracks
                    order.map {
                        ensureActive()
                        it.toMediaItem()
                    }
                }
                queueJob = null
                applyQueue(items, index)
                val deferred = afterBuild.toList()
                afterBuild.clear()
                deferred.forEach { withController(it.successMessage, it.failureMessage, command = it.command) }
            }
        }
    }

    /** Hands a finished queue to the player. */
    private fun applyQueue(
        items: List<MediaItem>,
        index: Int,
    ) {
        withController(replacesQueue = true) { mediaController ->
            // The default start position is correct for every item: a CUE split
            // track's default position is its clip start (see Track.toMediaItem),
            // and a regular track starts at zero.
            artworkOverrides = emptyMap()
            mediaController.setMediaItems(items, index, C.TIME_UNSET)
            mediaController.prepare()
            mediaController.play()
        }
    }

    /**
     * Appends [track] to the end of the queue without changing playback.
     *
     * Reports success or failure to the app-level popup once the command has
     * actually run (including a command replayed after a delayed connection).
     */
    fun addToQueue(track: Track) = withController(
        successMessage = "Added \"${track.title}\" to the queue",
        failureMessage = "Couldn't add \"${track.title}\" to the queue",
    ) { mediaController ->
        mediaController.addMediaItem(track.toMediaItem())
    }

    /**
     * Inserts [track] immediately after the current item so it plays next.
     */
    fun playNext(track: Track) = withController(
        failureMessage = "Couldn't play \"${track.title}\" next",
    ) { mediaController ->
        val item = track.toMediaItem()
        val success = "\"${track.title}\" will play next"
        if (!mediaController.shuffleModeEnabled) {
            val index = (mediaController.currentMediaItemIndex + 1)
                .coerceIn(0, mediaController.mediaItemCount)
            mediaController.addMediaItem(index, item)
            userMessages.showSuccess(success)
        } else {
            val args = Bundle().apply {
                // Both endpoints use the same Media3 version within this app.
                putBundle(
                    PlaybackSessionCommands.EXTRA_ITEM,
                    item.toBundleIncludeLocalConfiguration(MediaLibraryInfo.INTERFACE_VERSION),
                )
            }
            val result = mediaController.sendCustomCommand(PlaybackSessionCommands.playNext, args)
            result.addListener({
                if (runCatching { result.get().resultCode }.getOrNull() == SessionResult.RESULT_SUCCESS) {
                    userMessages.showSuccess(success)
                    if (controller === mediaController) refreshShuffleOrder(mediaController)
                } else {
                    userMessages.showError("Couldn't play \"${track.title}\" next")
                }
            }, ContextCompat.getMainExecutor(context))
        }
    }

    /**
     * Moves the queue item at [fromIndex] to [toIndex].
     */
    fun moveQueueItem(
        fromIndex: Int,
        toIndex: Int,
        expectedItems: List<PlaybackTrack>? = null,
    ) = withController { mediaController ->
        if (expectedItems != null &&
            (state.value.queue.items !== expectedItems || mediaController.shuffleModeEnabled)
        ) return@withController
        val count = mediaController.mediaItemCount
        val from = cachedQueue.playlistIndexAt(fromIndex)
        val to = cachedQueue.playlistIndexAt(toIndex)
        if (from == to || from !in 0 until count || to !in 0 until count) {
            return@withController
        }
        mediaController.moveMediaItem(from, to)
    }

    /**
     * Removes the queue item at [index].
     */
    fun removeQueueItem(index: Int) {
        val title = cachedQueue.items.getOrNull(index)?.title
        withController(
            successMessage = title?.let { "Removed \"$it\" from the queue" },
            failureMessage = title?.let { "Couldn't remove \"$it\" from the queue" },
        ) { mediaController ->
            val playlistIndex = cachedQueue.playlistIndexAt(index)
            if (playlistIndex in 0 until mediaController.mediaItemCount) {
                mediaController.removeMediaItem(playlistIndex)
            }
        }
    }

    /**
     * Jumps playback to the queue item at [index] and starts it.
     */
    fun seekToQueueItem(index: Int) = withController { mediaController ->
        val playlistIndex = cachedQueue.playlistIndexAt(index)
        if (playlistIndex !in 0 until mediaController.mediaItemCount) return@withController

        // A CUE split item's default position is its clip start, so this starts
        // the track at its own offset instead of the shared file's beginning.
        mediaController.seekToDefaultPosition(playlistIndex)
        if (!mediaController.isPlaying) {
            if (mediaController.playbackState == Player.STATE_IDLE) {
                mediaController.prepare()
            }
            mediaController.play()
        }
    }

    fun play() = withController {
        if (it.playbackState == Player.STATE_IDLE) it.prepare()
        it.play()
    }

    fun pause() = withController { it.pause() }

    /**
     * Toggles play/pause, restarting the current queue when playback already
     * reached its end so the button is never a no-op.
     */
    fun togglePlayPause() = withController { mediaController ->
        // A queued tap can arrive after play() but before the first audio frame.
        if (mediaController.playWhenReady && mediaController.playbackState != Player.STATE_ENDED &&
            mediaController.playbackState != Player.STATE_IDLE
        ) {
            mediaController.pause()
        } else {
            if (mediaController.playbackState == Player.STATE_ENDED) {
                mediaController.seekToDefaultPosition()
            }
            if (mediaController.playbackState == Player.STATE_IDLE) {
                mediaController.prepare()
            }
            mediaController.play()
        }
    }

    fun seekTo(positionMs: Long) = withController { mediaController ->
        if (mediaController.canSeekInTrack()) {
            val duration = mediaController.duration
            val target = positionMs.coerceAtLeast(0L)
            mediaController.seekTo(if (duration > 0L) target.coerceAtMost(duration) else target)
        }
    }

    fun seekToNext() = withController { mediaController ->
        // Next walks the playlist; each CUE split item enters at its clip start
        // and the player wraps to the first item itself when repeat-all is on.
        mediaController.seekToNext()
        reloadIfFailed(mediaController)
    }

    /**
     * Applies the required previous-button rule: restart the current item after ~3 seconds,
     * otherwise move to the previous playlist item.
     */
    fun seekToPrevious() = withController { mediaController ->
        val current = mediaController.currentMediaItem
        if (current.isCueSplit) {
            // Positions are relative to the item's clip window, so "greater than
            // 3 seconds" is already the position inside the CUE track.
            val currentTrackPositionMs = mediaController.currentPosition.validOrZero()
            when {
                currentTrackPositionMs > 3_000L -> mediaController.seekTo(0L)
                mediaController.hasPreviousMediaItem() -> mediaController.seekToPrevious()
                else -> mediaController.seekTo(0L)
            }
        } else {
            mediaController.seekToPrevious()
        }
        reloadIfFailed(mediaController)
    }

    /**
     * Enables or disables Media3 shuffle mode.
     *
     * Turning it on draws a new shuffle order. Media3 creates the order once per
     * playlist, so without this request every later enable would replay the same
     * order and the same first track for as long as the queue lives.
     */
    fun setShuffleModeEnabled(enabled: Boolean) = withController { mediaController ->
        val drawNewOrder = enabled && !mediaController.shuffleModeEnabled
        mediaController.shuffleModeEnabled = enabled
        if (drawNewOrder) regenerateShuffleOrder(mediaController)
    }

    /** Flips Media3 shuffle mode, drawing a new shuffle order when it turns on. */
    fun toggleShuffle() = withController { mediaController ->
        val enabled = !mediaController.shuffleModeEnabled
        mediaController.shuffleModeEnabled = enabled
        if (enabled) regenerateShuffleOrder(mediaController)
    }

    /**
     * Asks the service to draw a new random shuffle order for the current queue.
     *
     * Read-only from the UI's point of view: the current item and position are
     * preserved, and the service publishes the resulting timeline change, which
     * refreshes both Next/Previous and the queue projection.
     */
    private fun regenerateShuffleOrder(mediaController: MediaController) {
        runCatching {
            val result = mediaController.sendCustomCommand(
                PlaybackSessionCommands.regenerateShuffleOrder,
                Bundle.EMPTY,
            )
            result.addListener({
                if (controller === mediaController && mediaController.shuffleModeEnabled) {
                    refreshShuffleOrder(mediaController)
                }
            }, ContextCompat.getMainExecutor(context))
        }.onFailure {
            Log.e(TAG, "Could not draw a new shuffle order")
        }
    }

    /** Applies [mode] to Media3. */
    fun setRepeatMode(mode: PlaybackRepeatMode) = withController { mediaController ->
        mediaController.repeatMode = mode.toPlayerRepeatMode()
    }

    /** Advances the repeat mode Off -> All -> One -> Off. */
    fun cycleRepeatMode() = withController { mediaController ->
        val current = PlaybackRepeatMode.fromPlayerRepeatMode(mediaController.repeatMode)
        mediaController.repeatMode = current.next().toPlayerRepeatMode()
    }

    /** Applies a completed lookup only while it still covers the displayed queue. */
    internal suspend fun updateQueueArtwork(
        items: List<PlaybackTrack>,
        artworkByUri: Map<String, TrackArtwork>,
    ): Boolean {
        val queue = state.value.queue
        // Media3 can publish the same sequence again while artwork is being projected.
        if (queue.items != items) return false
        val updated = withContext(Dispatchers.Default) { queue.withArtwork(artworkByUri) }
        if (cachedQueue.items != items) return false
        val player = controller ?: return true
        artworkOverrides = artworkByUri
        cachedQueue = cachedQueue.copy(items = updated.items)
        publish(player)
        return true
    }

    /** Hides the last playback failure without changing playback. */
    fun dismissPlaybackError() {
        if (lastError == null) return
        lastError = null
        controller?.let { publish(it) }
            ?: run { _state.value = _state.value.copy(playbackError = null) }
    }

    private fun reloadIfFailed(mediaController: MediaController) {
        if (mediaController.playbackState == Player.STATE_IDLE) {
            mediaController.prepare()
        }
    }

    private fun withController(
        successMessage: String? = null,
        failureMessage: String? = null,
        replacesQueue: Boolean = false,
        command: (MediaController) -> Unit,
    ) {
        scope.launch {
            val mediaController = controller
            when {
                queueJob?.isActive == true -> afterBuild +=
                    PendingCommand(successMessage, failureMessage, replacesQueue, command)
                mediaController != null -> runCommand(mediaController, successMessage, failureMessage, command)
                else -> {
                    pendingCommands += PendingCommand(successMessage, failureMessage, replacesQueue, command)
                    connect()
                }
            }
        }
    }

    private fun runCommand(
        mediaController: MediaController,
        successMessage: String?,
        failureMessage: String?,
        command: (MediaController) -> Unit,
    ) {
        scope.launch {
            if (controller !== mediaController) return@launch
            runCatching { command(mediaController) }
                .onSuccess {
                    successMessage?.let(userMessages::showSuccess)
                }
                .onFailure {
                    Log.e(TAG, "Playback command failed")
                    lastError = "Playback command failed."
                    failureMessage?.let(userMessages::showError)
                }
        }
    }

    private fun flushPendingCommands(mediaController: MediaController) {
        val commands = pendingCommands.toList()
        pendingCommands.clear()
        commands.forEach { pending ->
            runCatching { pending.command(mediaController) }
                .onSuccess {
                    pending.successMessage?.let(userMessages::showSuccess)
                }
                .onFailure {
                    Log.e(TAG, "Playback command failed")
                    lastError = "Playback command failed."
                    pending.failureMessage?.let(userMessages::showError)
                }
        }
    }

    private fun updatePositionUpdates() {
        if (progressObservers.value == 0 || controller?.isPlaying != true) {
            positionUpdates?.cancel()
            positionUpdates = null
            return
        }
        if (positionUpdates?.isActive == true) return
        positionUpdates = scope.launch {
            while (isActive) {
                val mediaController = controller ?: break
                delay(positionUpdateDelayMs(mediaController.currentPosition))
                if (controller !== mediaController) break
                if (!mediaController.isPlaying) break
                publish(mediaController)
            }
        }
    }

    /** Publishes a fresh [PlaybackState] snapshot. */
    private fun publish(
        player: Player,
        queueRefresh: QueueRefresh = QueueRefresh.None,
        item: MediaItem? = null,
    ) {
        val mediaItem = item ?: player.currentMediaItem
        val trackDurationMs = mediaItem?.mediaMetadata?.durationMs ?: 0L

        // A CUE split item is clipped to its own interval, so the player's window
        // duration is already this track's duration (not the whole file). Before
        // the clip is prepared the window duration may be unset, so fall back to
        // the indexed track duration.
        val fileDurationMs = player.duration.validOrZero()
        val durationMs = fileDurationMs.takeIf { it > 0L } ?: trackDurationMs

        // Position is relative to the item's window, so it needs no CUE offset.
        val rawPositionMs = player.currentPosition.validOrZero()
        val positionMs = if (durationMs > 0L) {
            rawPositionMs.coerceIn(0L, durationMs)
        } else {
            rawPositionMs
        }

        if (lastError != null && player.isPlaying) {
            lastError = null
        }

        cachedQueue = when {
            // A timeline or shuffle change rebuilds the whole projection.
            queueRefresh == QueueRefresh.Full -> buildQueue(player)
            // Safety net: even an event that did not report a timeline change
            // cannot leave a projection whose length disagrees with the player.
            cachedQueue.items.size != player.mediaItemCount -> buildQueue(player)
            // Track-to-track transitions only move the current index. Reusing
            // the item list keeps this O(1) instead of re-mapping a queue that
            // can hold the whole library.
            queueRefresh == QueueRefresh.CurrentIndex ->
                cachedQueue.withCurrentIndex(currentDisplayIndex(player))
            else -> cachedQueue
        }

        _state.value = PlaybackState(
            isConnected = true,
            currentTrack = mediaItem?.toPlaybackTrack(
                durationOverrideMs = durationMs.takeIf { it > 0L },
            ),
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            durationMs = durationMs,
            positionMs = positionMs,
            hasNext = player.hasNextMediaItem(),
            hasPrevious = player.hasPreviousMediaItem(),
            shuffleModeEnabled = player.shuffleModeEnabled,
            repeatMode = PlaybackRepeatMode.fromPlayerRepeatMode(player.repeatMode),
            hasEnded = player.playbackState == Player.STATE_ENDED,
            queue = cachedQueue,
            occurrence = occurrence,
            playbackError = lastError,
            canSeek = player.canSeekInTrack(),
        )
    }

    private fun Player.canSeekInTrack(): Boolean =
        isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) && isCurrentMediaItemSeekable

    private fun refreshShuffleOrder(player: Player) {
        val mediaController = player as? MediaController ?: return
        val requestId = ++shuffleOrderRequestId
        if (!player.shuffleModeEnabled) {
            shuffleOrder = null
            return
        }

        val future = runCatching {
            mediaController.sendCustomCommand(
                PlaybackSessionCommands.getShuffleOrder,
                Bundle.EMPTY,
            )
        }.getOrNull() ?: return

        future.addListener(
            {
                if (requestId != shuffleOrderRequestId) return@addListener
                if (controller !== mediaController) return@addListener
                if (!mediaController.shuffleModeEnabled) return@addListener

                val result = runCatching { future.get() }.getOrNull() ?: return@addListener
                val order = result.extras
                    .getIntArray(PlaybackSessionCommands.EXTRA_SHUFFLE_ORDER)
                    ?: return@addListener
                if (order.size != mediaController.mediaItemCount) return@addListener

                if (cachedQueue.size != order.size) return@addListener
                shuffleOrder = order
                cachedQueue = cachedQueue.inShuffleOrder(order, mediaController.currentMediaItemIndex)
                _state.value = _state.value.copy(queue = cachedQueue)
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    private fun buildQueue(player: Player): PlaybackQueue {
        Trace.beginSection("PlayerController.buildQueue")
        return try {
            projectPlaylist(player)
        } finally {
            Trace.endSection()
        }
    }

    private fun projectPlaylist(player: Player): PlaybackQueue {
        val count = player.mediaItemCount
        if (count == 0) {
            artworkOverrides = emptyMap()
            return PlaybackQueue()
        }

        val order = shuffleOrder
        if (player.shuffleModeEnabled && order != null && order.size == count) {
            val items = order.map { index ->
                player.getMediaItemAt(index).toPlaybackTrack()
            }
            val current = player.currentMediaItemIndex
            val currentDisplay = if (current == C.INDEX_UNSET) {
                -1
            } else {
                order.indexOf(current)
            }
            return PlaybackQueue(
                items = items,
                currentIndex = currentDisplay,
                playlistIndices = order.asList(),
            )
        }

        val items = ArrayList<PlaybackTrack>(count)
        for (index in 0 until count) {
            items += player.getMediaItemAt(index).toPlaybackTrack()
        }
        return PlaybackQueue(
            items = items,
            currentIndex = player.currentMediaItemIndex,
        )
    }

    /**
     * Display position of the current item inside the projected queue.
     *
     * With shuffle enabled the projection follows the shuffled traversal order,
     * so the playlist index is translated through
     * [PlaybackQueue.playlistIndices]; without it the two are the same index.
     */
    private fun currentDisplayIndex(player: Player): Int {
        val playlistIndex = player.currentMediaItemIndex
        if (playlistIndex == C.INDEX_UNSET) return -1
        val indices = cachedQueue.playlistIndices
        if (indices.isEmpty()) return playlistIndex
        return indices.indexOf(playlistIndex).takeIf { it >= 0 } ?: playlistIndex
    }

    private fun MediaItem.toPlaybackTrack(durationOverrideMs: Long? = null): PlaybackTrack {
        val artwork = artworkOverrides[mediaId]
        return PlaybackTrack(
            uri = localConfiguration?.uri?.toString() ?: mediaId,
            mediaId = mediaId,
            title = mediaMetadata.title?.toString().orEmpty(),
            artist = mediaMetadata.artist?.toString(),
            album = mediaMetadata.albumTitle?.toString(),
            artworkUri = if (artwork != null) {
                artwork.artworkUri
            } else {
                mediaMetadata.artworkUri?.toString()
            },
            durationMs = durationOverrideMs ?: mediaMetadata.durationMs ?: 0L,
            albumId = mediaMetadata.extras?.getString(EXTRA_ALBUM_ID),
            fullArtworkUri = if (artwork != null) {
                artwork.fullArtworkUri
            } else {
                mediaMetadata.extras?.getString(EXTRA_FULL_ARTWORK_URI)
            },
        )
    }

    private val MediaItem?.isCueSplit: Boolean
        get() {
            if (this == null) return false
            val extras = mediaMetadata.extras
            val hasCueExtra = extras?.containsKey(EXTRA_CUE_START_OFFSET_MS) == true
            return mediaId.isCueSplitUri() || hasCueExtra
        }

    private fun Long.validOrZero(): Long =
        if (this == C.TIME_UNSET || this < 0L) 0L else this

    private fun PlaybackException.toUserMessage(): String = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        -> "The track could not be read. The file may have been moved or access may have been revoked."

        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        -> "This audio format is not supported on this device."

        else -> "Playback failed."
    }

    private companion object {
        const val TAG = "PlayerController"

        /**
         * Keep album-sized selections immediate. Larger conversions can exceed
         * a frame on Main and already support cancellation on Default.
         */
        const val SYNCHRONOUS_QUEUE_BUILD_LIMIT = 100
    }

    /**
     * A player command that arrived before the controller connected, together
     * with the user feedback to post when it eventually runs.
     */
    private class PendingCommand(
        val successMessage: String?,
        val failureMessage: String?,
        val replacesQueue: Boolean,
        val command: (MediaController) -> Unit,
    )

    /** How much of the cached queue projection a [publish] has to recompute. */
    private enum class QueueRefresh { None, CurrentIndex, Full }
}

// Align ticks to the track clock after seeks and late callbacks. Avoid a tight
// loop if Media3 briefly reports the same position just before a boundary.
internal fun positionUpdateDelayMs(positionMs: Long): Long =
    (500L - positionMs.coerceAtLeast(0L) % 500L).coerceAtLeast(20L)
