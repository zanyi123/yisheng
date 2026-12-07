package com.yisheng.app.platform

import kotlinx.coroutines.flow.StateFlow

/** 播放队列的一项：一个片段的 wav + 播完之后的停顿毫秒数 */
data class AudioQueueItem(
    val order: Int,
    val audioPath: String,
    val gapAfterMs: Long,
)

/**
 * 章播放器（开发文档 4.4）。
 * load 后用 currentIndex 观察当前片段（播放页高亮滚动用）。
 */
expect class AudioPlayer {
    constructor()

    fun load(newItems: List<AudioQueueItem>, startIndex: Int)

    fun play()
    fun pause()

    /** 跳到第几个片段（从头播该片段） */
    fun seekTo(itemIndex: Int)

    /** 播放音量 0-1（1 = 原始电平；拖动即时生效，之后所有片段沿用） */
    fun setVolume(level: Float)

    fun release()

    /** 当前正在播放的片段序号（队列下标） */
    val currentIndex: StateFlow<Int>
    val playing: StateFlow<Boolean>
}
