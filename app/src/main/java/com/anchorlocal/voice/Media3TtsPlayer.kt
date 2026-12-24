package com.anchorlocal.voice

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Sequential sentence-chunked TTS playback powered by Jetpack Media3 [ExoPlayer].
 * Audio playback begins as soon as the first synthesized sentence WAV is enqueued.
 */
class Media3TtsPlayer(
    context: Context,
) : TtsAudioPlayer {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private val pendingFiles = ConcurrentLinkedQueue<File>()
    private var currentlyPlaying: File? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    override fun enqueueWav(file: File) {
        if (!file.exists() || file.length() <= 44L) return
        mainHandler.post {
            val exo = ensurePlayer()
            pendingFiles.add(file)
            if (currentlyPlaying == null && exo.playbackState != Player.STATE_BUFFERING && !exo.isPlaying) {
                playNext(exo)
            } else {
                exo.addMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                if (!exo.isPlaying) {
                    exo.prepare()
                    exo.play()
                }
            }
        }
    }

    override fun stop() {
        mainHandler.post {
            player?.stop()
            player?.clearMediaItems()
            currentlyPlaying?.delete()
            currentlyPlaying = null
            while (true) {
                val f = pendingFiles.poll() ?: break
                f.delete()
            }
            _isPlaying.value = false
        }
    }

    override fun release() {
        stop()
        mainHandler.post {
            player?.release()
            player = null
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        return ExoPlayer.Builder(appContext).build().also { exo ->
            exo.addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    currentlyPlaying?.delete()
                    currentlyPlaying = pendingFiles.poll()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) {
                        currentlyPlaying?.delete()
                        currentlyPlaying = null
                        if (pendingFiles.isNotEmpty()) {
                            playNext(exo)
                        } else {
                            _isPlaying.value = false
                        }
                    } else if (playbackState == Player.STATE_READY && exo.playWhenReady) {
                        _isPlaying.value = true
                    }
                }
            })
            player = exo
        }
    }

    private fun playNext(exo: ExoPlayer) {
        val next = pendingFiles.poll() ?: run {
            _isPlaying.value = false
            return
        }
        currentlyPlaying = next
        _isPlaying.value = true
        exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(next)))
        exo.prepare()
        exo.play()
    }
}
