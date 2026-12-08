package com.yisheng.app.ui.workbench

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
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

    val dialogueList = segments.filter { it.kind != SegmentKind.NARRATION && !it.silent }
    val taggedCount = dialogueList.count { it.tagId != null }
    val suggestionCount = dialogueList.count { it.suggestedSpeaker.isNotBlank() }
    var multiSelect by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var filterTagId by remember { mutableStateOf<String?>(null) }
    var filterMenu by remember { mutableStateOf(false) }
    // AI 预填后台化（M2 遗留）：任务挂全局 PrefillManager，离开本页也继续跑
    val prefillState by com.yisheng.app.core.ai.PrefillManager.state.collectAsState()
    val prefillRunning = prefillState is com.yisheng.app.core.ai.PrefillManager.State.Running
    var confirmTarget by remember { mutableStateOf<com.yisheng.app.core.model.Segment?>(null) }
    var confirmAllJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var emotionTarget by remember { mutableStateOf<com.yisheng.app.core.model.Segment?>(null) }
    var styleEditTag by remember { mutableStateOf<com.yisheng.app.core.model.Character?>(null) }
    val workSiteId = androidx.compose.runtime.produceState("", workId) {
        value = Repos.getWork(workId)?.siteId.orEmpty()
    }.value

    fun runAiPrefill() {
        com.yisheng.app.core.ai.PrefillManager.start(workId, chapterId)
    }

    val displayList = sequence {
        var list = segments.filter { it.kind != SegmentKind.NARRATION && !it.silent }
        if (onlyUntagged) list = list.filter { it.tagId == null }
        filterTagId?.let { ft -> list = list.filter { it.tagId == ft } }
        yieldAll(list)
    }.toList()

    // ---- 批量操作（M2 完成标准 5）：多选片段一次贴同一标签 ----
    fun toggleSelect(segmentId: String) {
        selectedIds = if (segmentId in selectedIds) selectedIds - segmentId else selectedIds + segmentId
    }

    fun pasteBatch(tagId: String) {
        scope.launch {
            for (id in selectedIds) Repos.tagSegment(id, tagId)
            selectedIds = emptySet()
            multiSelect = false
        }
    }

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
                            else styleEditTag = tag // 没选片段时点标签 = 编辑语气设定（7.3）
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
                Text(
                    "已标注 $taggedCount / ${dialogueList.size}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { confirmAllJob = scope.launch { Repos.confirmAllSuggestions(chapterId) } },
                    enabled = suggestionCount > 0 && !prefillRunning,
                ) { Text("全部确认($suggestionCount)") }
                TextButton(onClick = {
                    if (prefillRunning) com.yisheng.app.core.ai.PrefillManager.cancel() else runAiPrefill()
                }) {
                    Text(if (prefillRunning) "取消预填" else "AI 预填")
                }
                TextButton(onClick = {
                    multiSelect = !multiSelect
                    selectedIds = emptySet()
                }) { Text(if (multiSelect) "退出多选" else "多选") }
                Text("只看未标注", style = MaterialTheme.typography.bodySmall)
                Switch(checked = onlyUntagged, onCheckedChange = { onlyUntagged = it })
            }
            // ---- 按标签筛选（M2 完成标准 5） ----
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("筛选：", style = MaterialTheme.typography.bodySmall)
                FilterChip(
                    selected = filterTagId == null,
                    onClick = { filterTagId = null },
                    label = { Text("全部") },
                )
                Box {
                    FilterChip(
                        selected = filterTagId != null,
                        onClick = { filterMenu = true },
                        label = {
                            Text(
                                filterTagId?.let { ft -> tags.firstOrNull { it.id == ft }?.displayName ?: "该标签" }
                                    ?: "按标签",
                            )
                        },
                    )
                    DropdownMenu(expanded = filterMenu, onDismissRequest = { filterMenu = false }) {
                        DropdownMenuItem(text = { Text("全部") }, onClick = { filterTagId = null; filterMenu = false })
                        for (t in tags) {
                            DropdownMenuItem(
                                text = { Text(t.displayName) },
                                onClick = { filterTagId = t.id; filterMenu = false },
                            )
                        }
                    }
                }
            }
            // ---- 多选操作条 ----
            if (multiSelect) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("已选 ${selectedIds.size}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.weight(1f))
                    var batchMenu by remember { mutableStateOf(false) }
                    Box {
                        TextButton(
                            onClick = { batchMenu = true },
                            enabled = selectedIds.isNotEmpty(),
                        ) { Text("贴标签…") }
                        DropdownMenu(expanded = batchMenu, onDismissRequest = { batchMenu = false }) {
                            for (t in tags) {
                                DropdownMenuItem(
                                    text = { Text(t.displayName) },
                                    onClick = { batchMenu = false; pasteBatch(t.id) },
                                )
                            }
                        }
                    }
                }
            }
            when (val ps = prefillState) {
                is com.yisheng.app.core.ai.PrefillManager.State.Running ->
                    Text(
                        text = ps.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    )
                is com.yisheng.app.core.ai.PrefillManager.State.Finished ->
                    Text(
                        text = ps.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ps.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    )
                else -> {}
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
                                    onClick = {
                                        if (multiSelect && isDialogue) toggleSelect(segment.id)
                                        else selectedSegmentId = segment.id
                                    },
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
                                    } else if (segment.suggestedSpeaker.isNotBlank()) {
                                        // AI 建议（虚线风格示意）：点击确认或忽略
                                        Box(
                                            Modifier
                                                .fillMaxSize()
                                                .border(
                                                    1.dp,
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                                    RoundedCornerShape(6.dp),
                                                )
                                                .clickable { confirmTarget = segment },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    segment.suggestedSpeaker + "？",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                                if (segment.confidence != null && segment.confidence < 0.8f) {
                                                    Text(
                                                        "需确认",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.error,
                                                    )
                                                }
                                            }
                                        }
                                    } else if (segment.silent) {
                                        Text(
                                            "静音",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                            modifier = Modifier
                                                .border(
                                                    1.dp,
                                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
                                                    RoundedCornerShape(6.dp),
                                                )
                                                .padding(horizontal = 6.dp, vertical = 4.dp),
                                        )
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
                            Column(Modifier.weight(1f).padding(vertical = 2.dp)) {
                                Text(
                                    text = segment.displayText,
                                    style = if (isDialogue) MaterialTheme.typography.bodyMedium
                                    else MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                    ),
                                )
                                if (segment.suggestedSpeaker.isNotBlank() && segment.suggestionReason.isNotBlank()) {
                                    Text(
                                        "依据：${segment.suggestionReason}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                    )
                                }
                            }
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
                    if (!seg.silent) {
                        TextButton(onClick = { emotionTarget = seg; menuTarget = null }) { Text("改情绪…") }
                    }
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

    // ---- 改情绪对话框（附录 B：手动模式选情绪/强度/语速；保存后只重合成这一段） ----
    emotionTarget?.let { seg ->
        var emotion by remember(seg.id) { mutableStateOf(seg.emotion) }
        var intensity by remember(seg.id) { mutableStateOf(seg.intensity) }
        var pace by remember(seg.id) { mutableStateOf(seg.pace) }
        val emotions = listOf(
            "calm" to "平静", "happy" to "开心", "excited" to "兴奋", "sad" to "难过",
            "angry" to "生气", "surprised" to "惊讶", "afraid" to "害怕", "shy" to "害羞",
            "serious" to "严肃", "whisper" to "耳语", "shout" to "大喊", "sarcastic" to "吐槽",
            "reluctant" to "别扭", "tired" to "疲倦", "curious" to "好奇",
        )
        AlertDialog(
            onDismissRequest = { emotionTarget = null },
            title = { Text("情绪与语速") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("台词：${seg.displayText.take(24)}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Text("情绪", style = MaterialTheme.typography.labelMedium)
                    // 第一行：默认 + 常用
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = emotion == "calm" && intensity == 1 && pace == "normal",
                            onClick = { emotion = "calm"; intensity = 1; pace = "normal" },
                            label = { Text("默认") },
                        )
                        for ((key, label) in emotions.drop(1).take(5)) {
                            FilterChip(
                                selected = emotion == key,
                                onClick = { emotion = key },
                                label = { Text(label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    // 其余情绪
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for ((key, label) in emotions.drop(6)) {
                            FilterChip(
                                selected = emotion == key,
                                onClick = { emotion = key },
                                label = { Text(label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("强度", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.width(8.dp))
                        for ((v, label) in listOf(1 to "轻", 2 to "中", 3 to "强")) {
                            FilterChip(
                                selected = intensity == v,
                                onClick = { intensity = v },
                                label = { Text(label) },
                                modifier = Modifier.padding(horizontal = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("语速", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.width(8.dp))
                        for ((v, label) in listOf("slow" to "慢", "normal" to "中", "fast" to "快")) {
                            FilterChip(
                                selected = pace == v,
                                onClick = { pace = v },
                                label = { Text(label) },
                                modifier = Modifier.padding(horizontal = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (workSiteId == "narou") "日文原文按实测不加控制，此设置对日文暂不生效"
                        else "保存后只重合成这一段",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    emotionTarget = null
                    scope.launch { Repos.setSegmentEmotion(seg.id, emotion, intensity, pace) }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { emotionTarget = null }) { Text("取消") } },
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

    // ---- 确认/忽略 AI 建议 ----
    confirmTarget?.let { seg ->
        AlertDialog(
            onDismissRequest = { confirmTarget = null },
            title = { Text("确认 AI 建议") },
            text = {
                Column {
                    Text(
                        "说话人：${seg.suggestedSpeaker}" +
                            (seg.confidence?.let { "（把握 ${(it * 100).toInt()}%）" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (seg.suggestionReason.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text("依据：${seg.suggestionReason}", style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("台词：${seg.displayText}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        buildString {
                            append("情绪：${seg.emotion} ×${seg.intensity}，语速 ${seg.pace}")
                            if (seg.tone.isNotBlank()) append("，语气「${seg.tone}」")
                            if (seg.sfx.isNotBlank()) append("，句首拟声 ${seg.sfx}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "确认后「${seg.suggestedSpeaker}」将" +
                            if (tags.any { it.displayName == seg.suggestedSpeaker || seg.suggestedSpeaker in it.aliases })
                                "绑定到已有标签"
                            else "创建为新标签",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmTarget = null
                    scope.launch { Repos.confirmSuggestion(seg.id) }
                }) { Text("确认") }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirmTarget = null
                    scope.launch { Repos.dismissSuggestion(seg.id) }
                }) { Text("忽略") }
            },
        )
    }

    // ---- 标签语气设定（附录 B.1：这个标签的片段合成时都带上） ----
    styleEditTag?.let { tag ->
        var style by remember(tag.id) { mutableStateOf(tag.stylePrompt) }
        AlertDialog(
            onDismissRequest = { styleEditTag = null },
            title = { Text("「${tag.displayName}」的语气设定") },
            text = {
                Column {
                    Text(
                        "这个标签名下的片段合成时都带上（不超过 20 个字），例：开朗活泼的少女音",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = style,
                        onValueChange = { if (it.length <= 20) style = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        supportingText = { Text("${style.length}/20") },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    styleEditTag = null
                    scope.launch { Repos.setTagStylePrompt(tag.id, style) }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { styleEditTag = null }) { Text("取消") } },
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
