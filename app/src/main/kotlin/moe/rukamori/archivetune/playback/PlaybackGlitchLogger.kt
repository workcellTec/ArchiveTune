/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import timber.log.Timber

/**
 * Diagnostic listener: writes every audible-glitch signal (underruns, backward jumps, speed
 * changes, silence skipping, buffering) to the app log so the cause of stutter can be read from
 * Settings > Logcat instead of guessed. Tag: PlaybackGlitch.
 */
@UnstableApi
internal class PlaybackGlitchLogger(
    private val label: String,
) : AnalyticsListener {
    override fun onAudioUnderrun(
        eventTime: AnalyticsListener.EventTime,
        bufferSize: Int,
        bufferSizeMs: Long,
        elapsedSinceLastFeedMs: Long,
    ) {
        Timber.tag(TAG).w("[$label] UNDERRUN pos=${eventTime.currentPlaybackPositionMs}ms buffer=${bufferSizeMs}ms sinceLastFeed=${elapsedSinceLastFeedMs}ms")
    }

    override fun onAudioSinkError(
        eventTime: AnalyticsListener.EventTime,
        audioSinkError: Exception,
    ) {
        Timber.tag(TAG).e(audioSinkError, "[$label] AUDIO_SINK_ERROR pos=${eventTime.currentPlaybackPositionMs}ms")
    }

    override fun onAudioTrackInitialized(
        eventTime: AnalyticsListener.EventTime,
        audioTrackConfig: AudioSink.AudioTrackConfig,
    ) {
        Timber.tag(TAG).i("[$label] AUDIO_TRACK_INIT rate=${audioTrackConfig.sampleRate} bufferBytes=${audioTrackConfig.bufferSize} offload=${audioTrackConfig.offload}")
    }

    override fun onPositionDiscontinuity(
        eventTime: AnalyticsListener.EventTime,
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        val delta = newPosition.positionMs - oldPosition.positionMs
        val sameItem = oldPosition.mediaItemIndex == newPosition.mediaItemIndex
        val suspicious = reason == Player.DISCONTINUITY_REASON_INTERNAL || reason == Player.DISCONTINUITY_REASON_SKIP
        val backwards = sameItem && delta < -250
        val level = if (backwards || suspicious) "JUMP" else "discontinuity"
        Timber.tag(TAG).w("[$label] $level reason=${reasonName(reason)} item=${oldPosition.mediaItemIndex}->${newPosition.mediaItemIndex} ${oldPosition.positionMs}ms->${newPosition.positionMs}ms delta=${delta}ms")
    }

    override fun onPlaybackParametersChanged(
        eventTime: AnalyticsListener.EventTime,
        playbackParameters: PlaybackParameters,
    ) {
        Timber.tag(TAG).w("[$label] SPEED speed=${playbackParameters.speed} pitch=${playbackParameters.pitch}")
    }

    override fun onSkipSilenceEnabledChanged(
        eventTime: AnalyticsListener.EventTime,
        skipSilenceEnabled: Boolean,
    ) {
        Timber.tag(TAG).i("[$label] SKIP_SILENCE enabled=$skipSilenceEnabled")
    }

    override fun onPlaybackStateChanged(
        eventTime: AnalyticsListener.EventTime,
        state: Int,
    ) {
        if (state == Player.STATE_BUFFERING) {
            Timber.tag(TAG).w("[$label] BUFFERING pos=${eventTime.currentPlaybackPositionMs}ms bufferedAhead=${eventTime.totalBufferedDurationMs}ms")
        }
    }

    override fun onIsPlayingChanged(
        eventTime: AnalyticsListener.EventTime,
        isPlaying: Boolean,
    ) {
        Timber.tag(TAG).d("[$label] isPlaying=$isPlaying pos=${eventTime.currentPlaybackPositionMs}ms")
    }

    override fun onPlayerError(
        eventTime: AnalyticsListener.EventTime,
        error: PlaybackException,
    ) {
        Timber.tag(TAG).e(error, "[$label] PLAYER_ERROR ${error.errorCodeName} pos=${eventTime.currentPlaybackPositionMs}ms")
    }

    private fun reasonName(reason: Int): String =
        when (reason) {
            Player.DISCONTINUITY_REASON_AUTO_TRANSITION -> "AUTO_TRANSITION"
            Player.DISCONTINUITY_REASON_SEEK -> "SEEK"
            Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT -> "SEEK_ADJUSTMENT"
            Player.DISCONTINUITY_REASON_SKIP -> "SKIP"
            Player.DISCONTINUITY_REASON_REMOVE -> "REMOVE"
            Player.DISCONTINUITY_REASON_INTERNAL -> "INTERNAL"
            else -> "UNKNOWN($reason)"
        }

    private companion object {
        const val TAG = "PlaybackGlitch"
    }
}
