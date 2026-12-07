package com.yisheng.app.platform

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.sound.sampled.AudioSystem

/**
 * 桌面实现：javax.sound.sampled 逐段播放 wav，片段之间按设置停顿。
 * 暂停记录当前片段的播放位置，继续播放时从该位置续。
 */
actual class AudioPlayer {
    actual constructor() {}

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _currentIndex = MutableStateFlow(0)
    actual val currentIndex: StateFlow<Int> = _currentIndex

    private val _playing = MutableStateFlow(false)
    actual val playing: StateFlow<Boolean> = _playing

    private var items: List<AudioQueueItem> = emptyList()
    private var playJob: Job? = null

    @Volatile private var paused = false
    @Volatile private var pausedAtMicros = 0L
    @Volatile private var clipRunning = false
    @Volatile private var volume = 1f
    @Volatile private var currentClip: javax.sound.sampled.Clip? = null

    actual fun setVolume(level: Float) {
        volume = level.coerceIn(0f, 1f)
        applyVolume()
    }

    /** 对当前片段应用音量（MASTER_GAIN，dB = 20·log10(volume)；混音器不支持就跳过） */
    private fun applyVolume() {
        val clip = currentClip ?: return
        try {
            val gain = clip.getControl(javax.sound.sampled.FloatControl.Type.MASTER_GAIN)
                as? javax.sound.sampled.FloatControl ?: return
            val db = if (volume <= 0.01f) gain.minimum else 20.0 * kotlin.math.ln(volume.toDouble()) / kotlin.math.ln(10.0)
            gain.value = db.toFloat().coerceIn(gain.minimum, gain.maximum)
        } catch (_: IllegalArgumentException) {
            // 该混音器没有 MASTER_GAIN：保持原始电平
        }
    }

    actual fun load(newItems: List<AudioQueueItem>, startIndex: Int) {
        stopInternal()
        items = newItems
        _currentIndex.value = startIndex
    }

    actual fun play() {
        if (_playing.value || items.isEmpty()) return
        paused = false
        _playing.value = true
        playJob = scope.launch {
            var i = _currentIndex.value
            while (i < items.size) {
                _currentIndex.value = i
                val item = items[i]
                if (!playClip(item)) return@launch // 被暂停
                if (paused) return@launch

                val gap = item.gapAfterMs
                if (gap > 0) {
                    var waited = 0L
                    while (waited < gap) {
                        delay(50)
                        if (paused) return@launch
                        waited += 50
                    }
                }
                i++
                _currentIndex.value = i
            }
            // 播完了：停在最后一段上
            _playing.value = false
            _currentIndex.value = items.size - 1
        }
    }

    /** 播放一段 wav；返回 false 表示中途被暂停（位置记在 pausedAtMicros） */
    private suspend fun playClip(item: AudioQueueItem): Boolean {
        clipRunning = true
        try {
            val clip = AudioSystem.getClip()
            val stream = AudioSystem.getAudioInputStream(java.io.File(item.audioPath))
            clip.open(stream)
            currentClip = clip
            applyVolume()
            clip.microsecondPosition = pausedAtMicros
            pausedAtMicros = 0L
            clip.start()
            while (clip.isRunning) {
                delay(50)
                if (paused) {
                    pausedAtMicros = clip.microsecondPosition
                    clip.stop()
                    return false
                }
            }
            clip.close()
        } finally {
            clipRunning = false
        }
        return true
    }

    actual fun pause() {
        if (!_playing.value) return
        paused = true
        _playing.value = false
    }

    actual fun seekTo(itemIndex: Int) {
        val wasPlaying = _playing.value
        stopInternal()
        _currentIndex.value = itemIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        if (wasPlaying) play()
    }

    actual fun release() {
        stopInternal()
        scope.coroutineContext.cancelChildren()
    }

    private fun stopInternal() {
        paused = false
        pausedAtMicros = 0L
        playJob?.cancel()
        playJob = null
        _playing.value = false
    }
}
