package com.yisheng.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yisheng.app.AppRuntime
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.pipeline.segmentAudioFile
import com.yisheng.app.core.store.loadBook
import com.yisheng.app.platform.AudioPlayer
import com.yisheng.app.platform.AudioQueueItem
import com.yisheng.app.ui.AppTopBar
import java.io.File

/**
 * 播放页（类网易云，开发文档 7）：
 * 中部可滚动片段列表，当前段高亮并自动滚到中间；点击片段跳转；
 * 下部上一段/播放暂停/下一段 + 本章进度；段间停顿按设置。
 */
@Composable
fun PlayerScreen(
    workId: String,
    chapterId: String,
    onBack: () -> Unit,
) {
    val book = remember { loadBook(workId) }
    val settings = AppRuntime.settings
    val segments = remember(book) {
        book?.segments?.get(chapterId)?.sortedBy { it.order } ?: emptyList()
    }
    val chapterTitle = book?.volumes?.flatMap { it.chapters }
        ?.firstOrNull { it.id == chapterId }?.title ?: "播放"

    // 只把已合成好的段放进播放队列
    data class Playable(val segment: Segment, val queueIndex: Int)

    val queue = remember(segments) {
        val playable = segments.filter { it.status == com.yisheng.app.core.model.SegmentStatus.READY }
        playable.mapIndexed { idx, seg ->
            val file = segmentAudioFile(workId, chapterId, seg, settings.ttsModel, seg.voiceId)
            val next = playable.getOrNull(idx + 1)
            val gap = if (next == null) 0L
            else if (next.paragraphIndex != seg.paragraphIndex) settings.gapAfterParagraphMs.toLong()
            else settings.gapAfterSegmentMs.toLong()
            AudioQueueItem(seg.order, file.path, gap) to seg
        }
    }

    val player = remember { AudioPlayer() }
    DisposableEffect(Unit) {
        onDispose { player.release() }
    }
    LaunchedEffect(queue) {
        if (queue.isNotEmpty()) player.load(queue.map { it.first }, startIndex = 0)
    }

    val currentIndex by player.currentIndex.collectAsState()
    val playing by player.playing.collectAsState()
    val listState = rememberLazyListState()

    // 当前段高亮滚动到中间
    LaunchedEffect(currentIndex) {
        if (queue.isEmpty()) return@LaunchedEffect
        val target = queue.getOrNull(currentIndex)?.second?.order ?: return@LaunchedEffect
        val displayIdx = segments.indexOfFirst { it.order == target }
        if (displayIdx >= 0) listState.animateScrollToItem(displayIdx)
    }

    fun currentSegmentOrder(): Int? =
        queue.getOrNull(currentIndex)?.second?.order

    Column(Modifier.fillMaxSize()) {
        AppTopBar(title = chapterTitle, onBack = onBack)

        if (queue.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("本章还没有可播放的音频")
                Text(
                    "请先在合成页完成合成（每段都要 READY）",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            return@Column
        }

        // 中部：片段列表
        Box(Modifier.weight(1f)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item { Spacer(Modifier.height(40.dp)) }
                for (segment in segments) {
                    item(key = segment.id) {
                        val isCurrent = currentSegmentOrder() == segment.order
                        val inQueue = queue.any { it.second.order == segment.order }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 6.dp)
                                .clickable {
                                    queue.firstOrNull { it.second.order == segment.order }
                                        ?.let { player.seekTo(it.first.order) }
                                }
                                .then(
                                    if (isCurrent) Modifier.background(
                                        MaterialTheme.colorScheme.primaryContainer,
                                        RoundedCornerShape(12.dp)
                                    ) else Modifier
                                )
                        ) {
                            Text(
                                text = segment.displayText,
                                style = if (isCurrent) MaterialTheme.typography.titleMedium
                                else MaterialTheme.typography.bodyLarge,
                                textAlign = TextAlign.Center,
                                color = when {
                                    isCurrent -> MaterialTheme.colorScheme.onPrimaryContainer
                                    inQueue -> MaterialTheme.colorScheme.onSurface
                                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                                },
                                modifier = Modifier.padding(10.dp).fillMaxWidth(),
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(40.dp)) }
            }
        }

        // 下部：控制条
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LinearProgressIndicator(
                progress = {
                    if (segments.isEmpty()) 0f
                    else (currentSegmentOrder()?.plus(1)?.toFloat() ?: 0f) / segments.size
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "第 ${(currentSegmentOrder() ?: 0) + 1} / ${segments.size} 段" +
                    if (queue.size < segments.size) "（共 ${segments.size} 段，已合成 ${queue.size} 段）" else "",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    val prev = queue.lastOrNull { it.first.order < (currentSegmentOrder() ?: 0) }
                    prev?.let { player.seekTo(it.first.order) }
                }) {
                    Text("⏮", style = MaterialTheme.typography.titleLarge)
                }
                IconButton(onClick = { if (playing) player.pause() else player.play() }) {
                    Text(
                        if (playing) "⏸" else "▶",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                IconButton(onClick = {
                    val next = queue.firstOrNull { it.first.order > (currentSegmentOrder() ?: 0) }
                    next?.let { player.seekTo(it.first.order) }
                }) {
                    Text("⏭", style = MaterialTheme.typography.titleLarge)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
