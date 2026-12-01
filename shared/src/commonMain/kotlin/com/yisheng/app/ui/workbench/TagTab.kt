package com.yisheng.app.ui.workbench

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.yisheng.app.core.model.Character
import com.yisheng.app.core.model.SegmentKind
import com.yisheng.app.core.store.Repos
import kotlinx.coroutines.launch

/**
 * 标注界面（开发文档 7.3，M1 手动模式的核心）：
 * - 标签栏：旁白固定标签 + 角色标签（名字+颜色+声线绑定小字）+ 新建标签。
 * - 贴标签两种操作：点选（先点台词、再点标签）+ 拖动（长按标签拖到片段上松手吸附）。
 * - 贴上后显示"标签名：台词"，左侧竖条为标签颜色；名字不进 speakText。
 * - 修正：点已贴标签打开菜单（拆下）；片段长按菜单：拆分、合并、改旁白/台词。
 * - 进度：已标注 x/y + "只看未标注"。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TagTab(workId: String, chapterId: String) {
    val tags by Repos.tagsFlow(workId).collectAsState(initial = emptyList())
    val segments by Repos.segmentsFlow(chapterId).collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    var selectedSegmentId by remember { mutableStateOf<String?>(null) }
    var onlyUntagged by remember { mutableStateOf(false) }
    var newTagDialog by remember { mutableStateOf(false) }
    var menuTarget by remember { mutableStateOf<com.yisheng.app.core.model.Segment?>(null) }
    var splitTarget by remember { mutableStateOf<com.yisheng.app.core.model.Segment?>(null) }

    var dragTagId by remember { mutableStateOf<String?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    val segmentBounds = remember { mutableMapOf<String, Rect>() }
    val tagBounds = remember { mutableMapOf<String, Rect>() }

    val dialogueList = segments.filter { it.kind != SegmentKind.NARRATION }
    val taggedCount = dialogueList.count { it.tagId != null }
    val displayList = if (onlyUntagged) {
        segments.filter { it.kind != SegmentKind.NARRATION && it.tagId == null }
    } else segments

    fun pasteTag(segmentId: String, tagId: String) {
        scope.launch { Repos.tagSegment(segmentId, tagId) }
    }

    fun onDragEnd() {
        val tagId = dragTagId
        dragTagId = null
        if (tagId == null) return
        val hit = segmentBounds.entries.firstOrNull { (_, rect) -> rect.contains(dragPos) }?.key
        if (hit != null) pasteTag(hit, tagId)
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // ---- 标签栏 ----
            LazyRow(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(tags, key = { it.id }) { tag ->
                    TagChip(
                        tag = tag,
                        showPasteHint = selectedSegmentId != null &&
                            (segments.firstOrNull { it.id == selectedSegmentId })?.kind != SegmentKind.NARRATION,
                        onClick = {
                            val segId = selectedSegmentId
                            if (segId != null) pasteTag(segId, tag.id)
                        },
                        onPositioned = { tagBounds[tag.id] = it },
                        onDragStart = {
                            dragTagId = tag.id
                            dragPos = tagBounds[tag.id]?.center ?: Offset.Zero
                        },
                        onDragDelta = { dragPos += it },
                        onDragEnd = { onDragEnd() },
                    )
                }
                item {
                    TextButton(onClick = { newTagDialog = true }) { Text("+ 新建标签") }
                }
            }

            // ---- 进度行 ----
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("已标注 $taggedCount / ${dialogueList.size}", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                Text("只看未标注", style = MaterialTheme.typography.bodySmall)
                Switch(checked = onlyUntagged, onCheckedChange = { onlyUntagged = it })
            }

            // ---- 正文（懒加载）----
            val listState = rememberLazyListState()
            LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp), state = listState) {
                item { Spacer(Modifier.height(6.dp)) }
                for (segment in displayList) {
                    val isDialogue = segment.kind != SegmentKind.NARRATION
                    val isSelected = segment.id == selectedSegmentId
                    val tag = segment.tagId?.let { id -> tags.firstOrNull { it.id == id } }

                    item(key = segment.id) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { segmentBounds[segment.id] = it.boundsInRoot() }
                                .padding(vertical = 2.dp)
                                .then(
                                    if (isSelected) Modifier.background(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(8.dp),
                                    ) else Modifier
                                )
                                .combinedClickable(
                                    onClick = { selectedSegmentId = segment.id },
                                    onLongClick = { menuTarget = segment },
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            if (isDialogue) {
                                Box(
                                    Modifier.width(76.dp).height(30.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (tag != null) {
                                        Box(
                                            Modifier
                                                .fillMaxSize()
                                                .background(Color(tag.colorArgb).copy(alpha = 0.2f), RoundedCornerShape(6.dp))
                                                .border(1.dp, Color(tag.colorArgb), RoundedCornerShape(6.dp))
                                                .clickable { menuTarget = segment },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                tag.displayName,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Color(tag.colorArgb),
                                            )
                                        }
                                    } else {
                                        Text(
                                            "＋标签",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                                            modifier = Modifier
                                                .border(
                                                    1.dp,
                                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                                                    RoundedCornerShape(6.dp),
                                                )
                                                .padding(horizontal = 6.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(6.dp))
                                Box(
                                    Modifier.width(3.dp).height(30.dp).background(
                                        tag?.let { Color(it.colorArgb) } ?: MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(2.dp),
                                    )
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                text = segment.displayText,
                                style = if (isDialogue) MaterialTheme.typography.bodyMedium
                                else MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                ),
                                modifier = Modifier.weight(1f).padding(vertical = 2.dp),
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(60.dp)) }
            }
        }

        // 拖动悬浮指示
        val draggingTag = dragTagId?.let { id -> tags.firstOrNull { it.id == id } }
        if (draggingTag != null) {
            Box(
                Modifier
                    .offset { IntOffset(dragPos.x.toInt(), dragPos.y.toInt()) }
                    .background(Color(draggingTag.colorArgb).copy(alpha = 0.9f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(draggingTag.displayName, style = MaterialTheme.typography.labelMedium, color = Color.White)
            }
        }
    }

    // ---- 片段长按菜单 ----
    menuTarget?.let { seg ->
        AlertDialog(
            onDismissRequest = { menuTarget = null },
            title = { Text(seg.displayText.take(20)) },
            text = {
                Column {
                    TextButton(onClick = { menuTarget = null; splitTarget = seg }) { Text("拆分成两个片段") }
                    TextButton(onClick = {
                        scope.launch { Repos.mergeWithNext(seg.id) }
                        menuTarget = null
                    }) { Text("与下一个片段合并") }
                    TextButton(onClick = {
                        scope.launch { Repos.changeKind(seg.id, SegmentKind.NARRATION) }
                        menuTarget = null
                    }) { Text("改成旁白") }
                    TextButton(onClick = {
                        scope.launch { Repos.changeKind(seg.id, SegmentKind.DIALOGUE) }
                        menuTarget = null
                    }) { Text("改成台词") }
                    if (seg.tagId != null) {
                        TextButton(onClick = {
                            scope.launch { Repos.untagSegment(seg.id) }
                            menuTarget = null
                        }) { Text("拆下标签") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { menuTarget = null }) { Text("关闭") } },
        )
    }

    // ---- 新建标签对话框 ----
    if (newTagDialog) {
        var nameText by remember { mutableStateOf("") }
        var colorIdx by remember { mutableStateOf(0) }
        val palette = listOf(
            0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047,
            0xFF1E88E5, 0xFF8E24AA, 0xFF00897B, 0xFF6D4C41,
        )
        AlertDialog(
            onDismissRequest = { newTagDialog = false },
            title = { Text("新建标签") },
            text = {
                Column {
                    OutlinedTextField(
                        value = nameText,
                        onValueChange = { nameText = it },
                        label = { Text("角色名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        palette.forEachIndexed { i, c ->
                            Box(
                                Modifier
                                    .width(28.dp).height(28.dp)
                                    .background(Color(c), RoundedCornerShape(6.dp))
                                    .border(
                                        width = if (colorIdx == i) 2.dp else 1.dp,
                                        color = if (colorIdx == i) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp),
                                    )
                                    .clickable { colorIdx = i },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (nameText.isNotBlank()) {
                        scope.launch {
                            Repos.newTag(workId, nameText.trim(), palette[colorIdx])
                            newTagDialog = false
                        }
                    }
                }) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { newTagDialog = false }) { Text("取消") } },
        )
    }

    // ---- 拆分对话框 ----
    splitTarget?.let { seg ->
        var position by remember(seg.id) { mutableStateOf(0.5f) }
        AlertDialog(
            onDismissRequest = { splitTarget = null },
            title = { Text("拆分片段") },
            text = {
                Column {
                    Text(
                        "前半：" + seg.displayText.take((seg.displayText.length * position).toInt()),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "后半：" + seg.displayText.drop((seg.displayText.length * position).toInt()),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    Slider(value = position, onValueChange = { position = it }, valueRange = 0.1f..0.9f)
                    Text("拆分位置：${(position * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val atDisplay = (seg.displayText.length * position).toInt()
                        val ratio = if (seg.displayText.isEmpty()) 0.5
                        else atDisplay.toDouble() / seg.displayText.length
                        Repos.splitSegment(seg.id, atDisplay, (seg.speakText.length * ratio).toInt())
                        splitTarget = null
                    }
                }) { Text("拆分") }
            },
            dismissButton = { TextButton(onClick = { splitTarget = null }) { Text("取消") } },
        )
    }
}

/** 标签栏里的一枚标签：名字+颜色；小字显示声线绑定状态；支持长按拖动 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TagChip(
    tag: Character,
    showPasteHint: Boolean,
    onClick: () -> Unit,
    onPositioned: (Rect) -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Offset) -> Unit,
    onDragEnd: () -> Unit,
) {
    Column(
        Modifier
            .onGloballyPositioned { onPositioned(it.boundsInRoot()) }
            .background(Color(tag.colorArgb).copy(alpha = 0.15f), RoundedCornerShape(8.dp))
            .border(1.dp, Color(tag.colorArgb), RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onDragStart)
            .pointerInput(tag.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { onDragStart() },
                    onDrag = { change, amount ->
                        change.consume()
                        onDragDelta(amount)
                    },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragEnd() },
                )
            }
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            (if (showPasteHint) "◀" else "") + tag.displayName,
            style = MaterialTheme.typography.labelMedium,
            color = Color(tag.colorArgb),
        )
        Text(
            if (tag.voiceId.isNotBlank()) "已绑声线" else "未绑定",
            style = MaterialTheme.typography.labelSmall,
            color = if (tag.voiceId.isNotBlank()) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.error,
        )
    }
}
