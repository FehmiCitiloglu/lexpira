package com.lexpira.feature.reader

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState

/**
 * Lightweight Android platform [MediaSession] bridge for offline Read-Aloud playback.
 *
 * Exposes lock-screen, Bluetooth, and keyboard media controls (Play, Pause, Next/Previous
 * sentence, Stop) directly to [ReadAloudController] with zero extra third-party dependencies.
 */
class ReadAloudMediaBridge(
    context: Context,
    private val onPlayPause: () -> Unit,
    private val onNext: () -> Unit,
    private val onPrevious: () -> Unit,
    private val onStop: () -> Unit,
) {
    private val session: MediaSession? = runCatching {
        MediaSession(context.applicationContext, "TomevoReadAloud").apply {
            setCallback(
                object : MediaSession.Callback() {
                    override fun onPlay() { onPlayPause() }
                    override fun onPause() { onPlayPause() }
                    override fun onSkipToNext() { onNext() }
                    override fun onSkipToPrevious() { onPrevious() }
                    override fun onStop() { this@ReadAloudMediaBridge.onStop() }
                },
            )
        }
    }.getOrNull()

    fun update(documentTitle: String, state: ReadAloudState) {
        val ms = session ?: return
        runCatching {
            if (!state.isActive) {
                ms.isActive = false
                ms.setPlaybackState(
                    PlaybackState.Builder()
                        .setState(PlaybackState.STATE_STOPPED, 0L, 0f)
                        .setActions(0L)
                        .build(),
                )
                return
            }

            ms.isActive = true
            val actions = PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_STOP

            val playbackState = if (state.isPlaying) {
                PlaybackState.STATE_PLAYING
            } else {
                PlaybackState.STATE_PAUSED
            }

            ms.setPlaybackState(
                PlaybackState.Builder()
                    .setState(playbackState, state.sentenceIndex.toLong(), if (state.isPlaying) state.speechRate else 0f)
                    .setActions(actions)
                    .build(),
            )
            ms.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, documentTitle)
                    .putString(
                        MediaMetadata.METADATA_KEY_ARTIST,
                        "Page ${state.pageIndex + 1} / ${state.pageCount.coerceAtLeast(1)}",
                    )
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, state.currentSentence.take(120))
                    .build(),
            )
        }
    }

    fun release() {
        runCatching {
            session?.isActive = false
            session?.release()
        }
    }
}
