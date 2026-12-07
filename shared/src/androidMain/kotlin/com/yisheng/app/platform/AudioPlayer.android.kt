package com.yisheng.app.platform

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Android 实现：Media3 ExoPlayer 播放列表。
 * 队列 = [片段wav, 静音, 片段wav, 静音, ...]，片段序号 = mediaItem 序号 / 2。
 */
actual class AudioPlayer {
    actual constructor() {}

    private val context = OpenUrlHelper.appContext
        ?: throw IllegalStateException("AudioPlayer 需要 App Context（MainActivity 里 init）")

    private val player: ExoPlayer = ExoPlayer.Builder(context).build()
    private val sourceFactory = DefaultMediaSourceFactory(context)

    private val _currentIndex = MutableStateFlow(0)
    actual val currentIndex: StateFlow<Int> = _currentIndex

    private val _playing = MutableStateFlow(false)
    actual val playing: StateFlow<Boolean> = _playing

    private var items: List<AudioQueueItem> = emptyList()

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playing.value = isPlaying
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                _currentIndex.value = player.currentMediaItemIndex / 2
            }
        })
    }

    actual fun load(newItems: List<AudioQueueItem>, startIndex: Int) {
        items = newItems
        val sources = ArrayList<MediaSource>(newItems.size * 2)
        for ((idx, item) in newItems.withIndex()) {
            sources.add(sourceFactory.createMediaSource(MediaItem.fromUri("file://" + item.audioPath)))
            if (idx < newItems.size - 1) {
                val gap = if (item.gapAfterMs > 0) item.gapAfterMs else 1L
                sources.add(SilenceMediaSource(gap))
            }
        }
        player.setMediaSources(sources)
        player.seekToDefaultPosition(startIndex * 2)
        player.prepare()
        _currentIndex.value = startIndex
    }

    actual fun play() {
        player.play()
    }

    actual fun pause() {
        player.pause()
    }

    actual fun seekTo(itemIndex: Int) {
        val playIndex = itemIndex * 2
        if (playIndex < player.mediaItemCount) {
            player.seekToDefaultPosition(playIndex)
            player.play()
        }
    }

    actual fun setVolume(level: Float) {
        player.volume = level.coerceIn(0f, 1f)
    }

    actual fun release() {
        player.release()
    }
}
