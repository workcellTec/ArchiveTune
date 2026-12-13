/*
 * Perfect Music — estado do botão "Vibe" (rádio da música que está tocando).
 */

package moe.rukamori.archivetune.playback

import androidx.media3.common.MediaItem
import moe.rukamori.archivetune.playback.queues.Queue

sealed interface VibeState {
    data object Off : VibeState

    data class Loading(val seedId: String) : VibeState

    data class On(val seedId: String, val seedTitle: String) : VibeState
}

/** What the vibe replaced, so turning it off brings the previous queue back. */
internal class VibeSnapshot(
    val upcoming: List<MediaItem>,
    val queue: Queue,
    val title: String?,
)
