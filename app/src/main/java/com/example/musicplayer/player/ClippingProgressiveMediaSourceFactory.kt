package com.example.musicplayer.player

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.ClippingMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Progressive-only [MediaSource.Factory] that honours a media item's clipping
 * window.
 *
 * The app plays local audio files, so a [ProgressiveMediaSource] is all that is
 * ever needed. [androidx.media3.exoplayer.source.DefaultMediaSourceFactory] would
 * also apply the clip, but it is content-type aware and tries to load optional
 * modules (HLS, DASH, RTSP) that this app does not depend on. For a plain audio
 * item that resolves to one of those types it throws
 * `IllegalStateException`/`ClassNotFoundException`, which aborts playback before
 * it starts. Wrapping [ProgressiveMediaSource.Factory] keeps the factory
 * progressive-only while still wrapping clipped items in a
 * [ClippingMediaSource] — the window used to bound single-file CUE album tracks.
 */
@UnstableApi
internal class ClippingProgressiveMediaSourceFactory(
    private val delegate: ProgressiveMediaSource.Factory,
) : MediaSource.Factory {

    override fun setDrmSessionManagerProvider(
        drmSessionManagerProvider: DrmSessionManagerProvider,
    ): MediaSource.Factory {
        delegate.setDrmSessionManagerProvider(drmSessionManagerProvider)
        return this
    }

    override fun setLoadErrorHandlingPolicy(
        loadErrorHandlingPolicy: LoadErrorHandlingPolicy,
    ): MediaSource.Factory {
        delegate.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
        return this
    }

    override fun getSupportedTypes(): IntArray = delegate.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val source = delegate.createMediaSource(mediaItem)
        val clipping = mediaItem.clippingConfiguration
        val isClipped = clipping.startPositionUs != 0L ||
            clipping.endPositionUs != C.TIME_END_OF_SOURCE ||
            clipping.relativeToDefaultPosition
        return if (isClipped) {
            ClippingMediaSource(source, clipping.startPositionUs, clipping.endPositionUs)
        } else {
            source
        }
    }
}