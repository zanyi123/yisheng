package com.yisheng.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yisheng.app.AppRuntime
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.model.SegmentStatus
import com.yisheng.app.core.store.Repos
import com.yisheng.app.platform.AudioPlayer
import com.yisheng.app.platform.AudioQueueItem
import com.yisheng.app.ui.AppTopBar
import kotlinx.coroutines.launch

/**
 * 播放页（类网易云，开发文档 7.4）：工作台"预览"页签和配音库共用本界面。
 * 当前段高亮放大并滚到中间；点击跳转；上一段/播放暂停/下一段；段间停顿按设置。
 */
@Composable
fun PlayerScreen(
    workId: String,
    chapterId: String?,
    onBack: () -> Unit,
) {
    val work = androidx.compose.runtime.produceState<com.yisheng.app.core.model.Work?>(null, workId) {
        value = Repos.getWork(workId)
    }.value

    // chapterId 为空（配音库直接播放）时选第一个有已合成片段的章
    var effectiveChapterId by remember { mutableStateOf(chapterId) }
    LaunchedEffect(workId, chapterId) {
        if (effectiveChapterId == null) {
            effectiveChapterId = Repos.chaptersOfWork(workId)
                .firstOrNull { c -> Repos.segmentsOf(c.id).any { it.status == SegmentStatus.READY } }
                ?.id
        }
    }
    val cid = effectiveChapterId

    val segments = androidx.compose.runtime.produceState<List<Segment>>(emptyList(), cid) {
        value = cid?.let { Repos.segmentsOf(it) } ?: emptyList()
    }.value
    val tags = androidx.compose.runtime.produceState<List<com.yisheng.app.core.model.Character>>(emptyList(), workId) {
        value = Repos.tagsOf(workId)
    }.value
    val settings = AppRuntime.settings
    val chapterTitle by androidx.compose.runtime.produceState("播放", workId, cid) {
        value = cid?.let { id -> Repos.chaptersOfWork(workId).firstOrNull { it.id == id }?.title } ?: "播放"
    }

    // 双语显示（D19）：听日文原文、看中文翻译；错位长按片段手动修正
    var translationTick by remember { mutableStateOf(0) }
    var editTarget by remember { mutableStateOf<Segment?>(null) }
    var menuTarget by remember { mutableStateOf<Segment?>(null) }
    var regenBusy by remember { mutableStateOf(false) }
    val translations = androidx.compose.runtime.produceState<Map<String, String>>(
        emptyMap(), work?.translationWorkId, cid, segments, translationTick,
    ) {
        val w = work
        value = if (w != null && cid != null) Repos.translationsForChapter(w, cid) else emptyMap()
    }.value

    // 只把已合成的段放进队列
    val queue = remember(segments, settings) {
        val playable = segments.filter { it.status == SegmentStatus.READY && it.audioPath.isNotBlank() }
        playable.mapIndexed { idx, seg ->
            val next = playable.getOrNull(idx + 1)
            val gap = if (next == null) 0L
            else if (next.paragraphIndex != seg.paragraphIndex) settings.gapAfterParagraphMs.toLong()
            else settings.gapAfterSegmentMs.toLong()
            AudioQueueItem(seg.order, seg.audioPath, gap) to seg
        }
    }

    val player = remember { AudioPlayer().also { it.setVolume(settings.playerVolume) } }
    DisposableEffect(Unit) {
        onDispose { player.release() }
    }
    LaunchedEffect(queue) {
        if (queue.isNotEmpty()) player.load(queue.map { it.first }, startIndex = 0)
    }

    val currentIndex by player.currentIndex.collectAsState()
    val playing by player.playing.collectAsState()
    val listState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    // 当前段滚到中间
    LaunchedEffect(currentIndex) {
        if (queue.isEmpty()) return@LaunchedEffect
        val target = queue.getOrNull(currentIndex)?.second?.order ?: return@LaunchedEffect
        val displayIdx = segments.indexOfFirst { it.order == target }
        if (displayIdx >= 0) listState.animateScrollToItem(displayIdx)
    }

    fun currentSegmentOrder(): Int? = queue.getOrNull(currentIndex)?.second?.order

    Column(Modifier.fillMaxSize()) {
        AppTopBar(title = chapterTitle, onBack = onBack)

        if (queue.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("本章还没有可播放的音频")
                Text("请先在工作台「生成」页签完成合成", style = MaterialTheme.typography.bodySmall)
            }
            return@Column
        }

        // 中部：片段列表（台词行显示标签名，7.4）
        Box(Modifier.weight(1f)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item { Spacer(Modifier.height(40.dp)) }
                for (segment in segments) {
                    val isCurrent = currentSegmentOrder() == segment.order
                    val inQueue = queue.any { it.second.order == segment.order }
                    val tagName = segment.tagId?.let { id -> tags.firstOrNull { it.id == id }?.displayName }
                    val cn = translations[segment.id].orEmpty()
                    item(key = segment.id) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 6.dp)
                                .combinedClickable(
                                    onClick = {
                                        queue.firstOrNull { it.second.order == segment.order }
                                            ?.let { player.seekTo(it.first.order) }
                                    },
                                    onLongClick = { menuTarget = segment },
                                )
                                .then(
                                    if (isCurrent) Modifier.background(
                                        MaterialTheme.colorScheme.primaryContainer,
                                        RoundedCornerShape(12.dp),
                                    ) else Modifier
                                ),
                        ) {
                            Column(Modifier.padding(10.dp).fillMaxWidth()) {
                                if (tagName != null) {
                                    Text(
                                        tagName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    text = cn.ifBlank { segment.displayText },
                                    style = if (isCurrent) MaterialTheme.typography.titleMedium
                                    else MaterialTheme.typography.bodyLarge,
                                    textAlign = TextAlign.Center,
                                    color = when {
                                        isCurrent -> MaterialTheme.colorScheme.onPrimaryContainer
                                        inQueue -> MaterialTheme.colorScheme.onSurface
                                        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (cn.isNotBlank()) {
                                    // 有翻译时原文小字保留（听日文、看中文）
                                    Text(
                                        text = segment.displayText,
                                        style = MaterialTheme.typography.bodySmall,
                                        textAlign = TextAlign.Center,
                                        color = when {
                                            isCurrent -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f)
                                            inQueue -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(40.dp)) }
            }
        }

        // 下部控制条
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
                    if (queue.size < segments.size) "（已合成 ${queue.size} 段）" else "",
                style = MaterialTheme.typography.bodySmall,
            )
            // 音量（0-100%，拖动即时生效，松手存设置）
            var volume by remember(settings.playerVolume) { mutableStateOf(settings.playerVolume) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("🔊", style = MaterialTheme.typography.bodyMedium)
                androidx.compose.material3.Slider(
                    value = volume,
                    onValueChange = {
                        volume = it
                        player.setVolume(it)
                    },
                    onValueChangeFinished = {
                        AppRuntime.saveSettings(settings.copy(playerVolume = volume))
                    },
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(
                    "${(volume * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(38.dp),
                    textAlign = TextAlign.Right,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    val prev = queue.lastOrNull { it.first.order < (currentSegmentOrder() ?: 0) }
                    prev?.let { player.seekTo(it.first.order) }
                }) { Text("⏮", style = MaterialTheme.typography.titleLarge) }
                IconButton(onClick = { if (playing) player.pause() else player.play() }) {
                    Text(if (playing) "⏸" else "▶", style = MaterialTheme.typography.titleLarge)
                }
                IconButton(onClick = {
                    val next = queue.firstOrNull { it.first.order > (currentSegmentOrder() ?: 0) }
                    next?.let { player.seekTo(it.first.order) }
                }) { Text("⏭", style = MaterialTheme.typography.titleLarge) }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    // 长按菜单：重生成（3 候选）/ 候选切换 / 改翻译
    menuTarget?.let { seg ->
        androidx.compose.material3.DropdownMenu(
            expanded = menuTarget?.id == seg.id,
            onDismissRequest = { menuTarget = null },
        ) {
            val candidates = Repos.parseCandidates(seg.candidatesJson)
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(if (regenBusy) "重生成中…" else "重生成（3 个候选）") },
                onClick = {
                    menuTarget = null
                    val client = AppRuntime.client()
                    if (client == null) {
                        editTarget = null
                        // 无 Key：忽略
                    } else {
                        regenBusy = true
                        scope.launch {
                            AppRuntime.orchestrator.regenerateSegment(workId, cid ?: "", seg.id, client, AppRuntime.settings)
                            regenBusy = false
                            translationTick++
                        }
                    }
                },
            )
            if (candidates.size > 1) {
                candidates.forEachIndexed { idx, path ->
                    val isCurrent = seg.audioPath == path
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("候选 ${idx + 1}" + if (isCurrent) " ✓" else "") },
                        onClick = {
                            menuTarget = null
                            scope.launch { Repos.switchCandidate(seg.id, path) }
                        },
                    )
                }
            }
            androidx.compose.material3.DropdownMenuItem(
                text = { Text("改翻译…") },
                onClick = { menuTarget = null; editTarget = seg },
            )
        }
    }

    // 改翻译（D19 错位修正）：传空串恢复自动对齐
    if (editTarget != null) {
        val target = editTarget!!
        var text by remember(target.id) { mutableStateOf(translations[target.id] ?: target.displayText) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { editTarget = null },
            title = { Text("修改翻译") },
            text = {
                Column {
                    Text(
                        "原文：${segmentOriginalText(segments, target.id)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    editTarget = null
                    val t = text
                    scope.launch {
                        Repos.setSegmentTranslation(target.id, t.trim())
                        translationTick++
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { editTarget = null }) { Text("取消") }
            },
        )
    }
}

/** 查片段原文（编辑对话框显示用） */
private fun segmentOriginalText(segments: List<Segment>, id: String): String =
    segments.firstOrNull { it.id == id }?.displayText.orEmpty()
