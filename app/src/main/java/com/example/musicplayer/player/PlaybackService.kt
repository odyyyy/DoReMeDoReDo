package com.example.musicplayer.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.musicplayer.MainActivity
import com.example.musicplayer.data.mapper.toTrack
import com.example.musicplayer.data.repository.TrackRepository
import com.example.musicplayer.domain.model.LastPlaybackState
import com.example.musicplayer.domain.repository.SettingsRepository
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Background playback service and the single owner of the app's ExoPlayer.
 *
 * Interruption handling follows Media3's guidance and is deliberately delegated
 * to ExoPlayer rather than re-implemented here:
 *
 * - **Audio focus** is requested by the player itself
 *   ([ExoPlayer.Builder.setAudioAttributes] with `handleAudioFocus = true`, usage
 *   `USAGE_MEDIA`, content type `AUDIO_CONTENT_TYPE_MUSIC`). A permanent loss
 *   pauses playback, a transient loss pauses and resumes when focus returns, and
 *   a transient loss that allows ducking lowers the volume. The app therefore
 *   never plays on top of a phone call or another music app.
 * - **Becoming noisy** ([ExoPlayer.Builder.setHandleAudioBecomingNoisy]`(true)`)
 *   pauses playback when headphones or a Bluetooth sink disconnect.
 * - **Screen off** is covered by [ExoPlayer.Builder.setWakeMode] with
 *   `C.WAKE_MODE_LOCAL`, which keeps the CPU and a partial wake lock while audio
 *   plays.
 * - **Foreground service and notification** are provided by
 *   [MediaSessionService]: it promotes itself to the foreground while playback
 *   is ongoing and publishes the standard media notification with previous,
 *   play/pause and next actions plus the session activity set below.
 * - **Task removal** keeps the default [MediaSessionService.onTaskRemoved]
 *   behaviour: swiping the app away while playing leaves playback and the
 *   notification running; when nothing is playing the session is stopped.
 *
 * The last track and position are persisted while playing and on the way out,
 * then restored paused on the next launch (see [restoreLastPlaybackState]); the
 * queue itself is not restored, so a restored track starts as a one-item queue.
 */
@AndroidEntryPoint
@UnstableApi
class PlaybackService : MediaSessionService() {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var trackRepository: TrackRepository

    private var mediaSession: MediaSession? = null
    private var volumeNormalizer: VolumeNormalizer? = null
    private var serviceJob: Job? = null
    private var serviceScope: CoroutineScope? = null
    private var saveStateJob: Job? = null
    private var saveStateListener: Player.Listener? = null

    /** Last snapshot handed to DataStore, so duplicate writes are skipped. */
    private var lastSavedState: LastPlaybackState? = null

    /**
     * Scope for the final state write in [onDestroy].
     *
     * It is deliberately not cancelled with [serviceJob]: a normal service stop
     * must still be able to finish the DataStore edit after the player is gone.
     */
    private val exitSaveScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()

        // Progressive audio only, but still honour each item's clipping window
        // (single-file CUE albums rely on it to play one track's interval per
        // item). A bare ProgressiveMediaSource.Factory is used instead of
        // DefaultMediaSourceFactory because the latter pulls in optional
        // HLS/DASH/RTSP modules this app does not bundle and fails playback for
        // plain audio items when one of those classes cannot be loaded.
        val mediaSourceFactory = ClippingProgressiveMediaSourceFactory(
            ProgressiveMediaSource.Factory(DefaultDataSource.Factory(this)),
        )

        // Audio attributes define how the system treats this app's audio, so
        // they must describe music playback and let ExoPlayer manage audio
        // focus; both are what drives the interruption behaviour above.
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        val normalizer = VolumeNormalizer(player)
        volumeNormalizer = normalizer

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                normalizer.onAudioSessionIdChanged(audioSessionId)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                normalizer.onMediaItemTransition(mediaItem)
            }

            override fun onMetadata(metadata: Metadata) {
                normalizer.onMetadata(metadata)
            }
        })

        val job = SupervisorJob()
        serviceJob = job
        val scope = CoroutineScope(Dispatchers.Main + job)
        serviceScope = scope
        scope.launch {
            settingsRepository.isVolumeNormalizationEnabled.collect { enabled ->
                normalizer.isEnabled = enabled
            }
        }

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(openAppPendingIntent())
            .setCallback(PlaybackSessionCallback())
            .build()

        // Runs after the session exists, so the restored item goes through the
        // same player/session path as any other playback.
        scope.launch { restoreLastPlaybackState(player) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        persistStateBeforeDestroy()
        serviceJob?.cancel()
        serviceJob = null
        serviceScope = null
        volumeNormalizer?.release()
        volumeNormalizer = null
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    /** Tapping the media notification returns to the app. */
    private fun openAppPendingIntent(): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /**
     * Restores the track and position saved before the last exit, then starts
     * persisting state changes.
     *
     * The item is only loaded, never played: the app must not start audio on its
     * own. A saved track that is no longer in the library is dropped instead of
     * resurrecting a dead entry. Restoring into a player that already has a
     * queue is skipped, so a command issued during startup always wins.
     */
    private suspend fun restoreLastPlaybackState(player: ExoPlayer) {
        val saved = settingsRepository.lastPlaybackState.first()
        if (saved != null && player.mediaItemCount == 0) {
            val track = trackRepository.getByUri(saved.trackUri)?.toTrack()
            if (track == null) {
                settingsRepository.setLastPlaybackState(null)
            } else {
                val positionMs = saved.positionFor(track.durationMs)
                player.setMediaItem(track.toMediaItem(), positionMs)
                player.prepare()
                lastSavedState = LastPlaybackState(saved.trackUri, positionMs)
            }
        }
        startSavingLastPlaybackState(player)
    }

    /**
     * Persists the current track and position on every meaningful change and
     * periodically while playback advances.
     *
     * A hard process kill cannot run [onDestroy], so the periodic tick is what
     * bounds the lost progress to [SAVE_STATE_INTERVAL_MS] in that case.
     */
    private fun startSavingLastPlaybackState(player: ExoPlayer) {
        val scope = serviceScope ?: return

        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                saveLastPlaybackState(player)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // Pausing is the most common way to leave the app; persist the
                // exact position instead of waiting for the next periodic tick.
                if (!isPlaying) saveLastPlaybackState(player)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                // A seek while paused would otherwise never be persisted.
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    saveLastPlaybackState(player)
                }
            }

            override fun onEvents(player: Player, events: Player.Events) {
                // An emptied queue must not come back on the next launch.
                if (events.contains(Player.EVENT_TIMELINE_CHANGED) &&
                    player.mediaItemCount == 0
                ) {
                    clearLastPlaybackState()
                }
            }
        }
        saveStateListener = listener
        player.addListener(listener)

        saveStateJob = scope.launch {
            while (isActive) {
                delay(SAVE_STATE_INTERVAL_MS)
                if (player.isPlaying) saveLastPlaybackState(player)
            }
        }
    }

    /**
     * Persists the current item and position, skipping duplicate snapshots.
     *
     * Called on the main thread only, so [lastSavedState] needs no
     * synchronisation. Writes are launched in call order on the main dispatcher,
     * which keeps DataStore's edit queue in the same order.
     */
    private fun saveLastPlaybackState(player: Player) {
        val item = player.currentMediaItem ?: return
        val state = LastPlaybackState(
            trackUri = item.mediaId,
            // A finished track restores from the beginning, not at its end.
            positionMs = if (player.playbackState == Player.STATE_ENDED) {
                0L
            } else {
                player.currentPosition.coerceAtLeast(0L)
            },
        )
        if (state == lastSavedState) return
        lastSavedState = state
        (serviceScope ?: exitSaveScope).launch {
            settingsRepository.setLastPlaybackState(state)
        }
    }

    private fun clearLastPlaybackState() {
        lastSavedState = null
        (serviceScope ?: exitSaveScope).launch {
            settingsRepository.setLastPlaybackState(null)
        }
    }

    /**
     * Writes the final track and position before the player is released.
     *
     * The position is read here, on the main thread; the DataStore edit is
     * handed to [exitSaveScope], which survives the service, so a normal stop
     * records the exact position even though [serviceJob] is about to be
     * cancelled.
     */
    private fun persistStateBeforeDestroy() {
        val player = mediaSession?.player ?: return

        saveStateListener?.let(player::removeListener)
        saveStateListener = null
        saveStateJob?.cancel()
        saveStateJob = null

        val item = player.currentMediaItem ?: return
        val state = LastPlaybackState(
            trackUri = item.mediaId,
            positionMs = if (player.playbackState == Player.STATE_ENDED) {
                0L
            } else {
                player.currentPosition.coerceAtLeast(0L)
            },
        )
        exitSaveScope.launch {
            settingsRepository.setLastPlaybackState(state)
        }
    }

    /**
     * Exposes the read-only shuffle-order command to the app's controller and
     * the one shuffle mutation a `MediaController` cannot perform itself.
     *
     * Media3 keeps the shuffle traversal order private on the
     * `androidx.media3.common.Player` surface exposed through a [MediaSession],
     * so the service answers a custom command
     * with a projection of `ExoPlayer.shuffleOrder`. The controller only reads
     * it to render the Queue in the order shuffle will play; nothing about the
     * player or its position is changed.
     *
     * The second command draws a *new* random order. Media3 creates the order
     * once per playlist, so without it every later toggle of shuffle mode would
     * replay the same order (and the same first track) for the whole life of the
     * queue.
     */
    private inner class PlaybackSessionCallback : MediaSession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(PlaybackSessionCommands.getShuffleOrder)
                .add(PlaybackSessionCommands.regenerateShuffleOrder)
                .build()
            // Build from the session and the controller info so its activity
            // (notification tap target) and other connection defaults are
            // preserved.
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> =
            when (customCommand.customAction) {
                PlaybackSessionCommands.ACTION_GET_SHUFFLE_ORDER -> {
                    val extras = Bundle().apply {
                        putIntArray(
                            PlaybackSessionCommands.EXTRA_SHUFFLE_ORDER,
                            currentShuffleOrder(),
                        )
                    }
                    Futures.immediateFuture(
                        SessionResult(SessionResult.RESULT_SUCCESS, extras),
                    )
                }

                PlaybackSessionCommands.ACTION_REGENERATE_SHUFFLE_ORDER ->
                    Futures.immediateFuture(
                        SessionResult(
                            if (regenerateShuffleOrder()) {
                                SessionResult.RESULT_SUCCESS
                            } else {
                                SessionResult.RESULT_ERROR_INVALID_STATE
                            },
                        ),
                    )

                else -> Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED),
                )
            }

        /**
         * Replaces the player's shuffle order with a freshly randomised one.
         *
         * `setShuffleOrder` keeps the current item and its position, so the track
         * being played is never interrupted; only the traversal of the remaining
         * items changes. It also publishes a timeline change, which is what makes
         * both the controller's Next/Previous and the Queue projection pick the
         * new order up.
         */
        private fun regenerateShuffleOrder(): Boolean {
            val player = mediaSession?.player as? ExoPlayer ?: return false
            val count = player.mediaItemCount
            if (count == 0) return false
            return runCatching {
                player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(count))
            }.isSuccess
        }
    }

    /** Playlist indices in the order Media3 will traverse them while shuffling. */
    private fun currentShuffleOrder(): IntArray {
        val player = mediaSession?.player as? ExoPlayer ?: return IntArray(0)
        val order = player.shuffleOrder
        val result = IntArray(order.length)
        val seen = BooleanArray(order.length)
        var index = order.getFirstIndex()
        var position = 0

        while (index != C.INDEX_UNSET &&
            index in 0 until order.length &&
            !seen[index] &&
            position < result.size
        ) {
            seen[index] = true
            result[position++] = index
            index = order.getNextIndex(index)
        }

        return if (position == result.size) result else result.copyOf(position)
    }

    private companion object {
        /**
         * How often the position is persisted while playback advances. Five
         * seconds keeps a hard process kill from losing more than a few
         * seconds of progress without writing DataStore too often.
         */
        const val SAVE_STATE_INTERVAL_MS = 5_000L
    }
}
