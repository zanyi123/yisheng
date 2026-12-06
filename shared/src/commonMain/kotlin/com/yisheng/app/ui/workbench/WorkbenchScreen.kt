package com.yisheng.app.ui.workbench

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yisheng.app.AppRuntime
import com.yisheng.app.core.model.Chapter
import com.yisheng.app.core.model.SegmentStatus
import com.yisheng.app.core.store.Repos
import com.yisheng.app.ui.AppTopBar
import kotlinx.coroutines.flow.map

private val TAB_NAMES = listOf("文本", "标注", "声线", "生成", "预览")

/**
 * 工作台（开发文档 7.2）：从导入到预览的整个工作界面，五个页签。
 * 手机上顶部五个页签；页签之间自由跳，状态自动保存（数据库实时写）。
 */
@Composable
fun WorkbenchScreen(
    workId: String,
    initialChapterId: String?,
    onBack: () -> Unit,
    onOpenPlayer: (String) -> Unit,
) {
    val work = produceState<com.yisheng.app.core.model.Work?>(null, workId) {
        value = Repos.getWork(workId)
    }.value
    var currentTab by remember { mutableIntStateOf(0) }
    var chapterId by remember { mutableStateOf(initialChapterId) }

    // 章选择器：没指定就选第一个已下载的章
    LaunchedEffect(workId, initialChapterId) {
        if (chapterId == null) {
            chapterId = Repos.chaptersOfWork(workId).firstOrNull { it.htmlPath.isNotBlank() }?.id
        }
    }

    // 换章时确保片段已按规则切分（幂等；同时建旁白标签）
    LaunchedEffect(workId, chapterId) {
        val cid = chapterId ?: return@LaunchedEffect
        Repos.ensureSegments(workId, cid)
    }

    Column(Modifier.fillMaxSize()) {
        AppTopBar(
            title = work?.title ?: "工作台",
            onBack = onBack,
        )

        // 章选择行：所有页签共享当前章
        ChapterSelector(workId = workId, chapterId = chapterId, onSelect = { chapterId = it })

        TabRow(selectedTabIndex = currentTab) {
            TAB_NAMES.forEachIndexed { i, name ->
                Tab(selected = currentTab == i, onClick = { currentTab = i }, text = { Text(name) })
            }
        }

        val cid = chapterId
        if (cid == null) {
            Text(
                "本章还没有正文，请先在「文本」页签下载本章。",
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall,
            )
            return@Column
        }

        when (currentTab) {
            0 -> TextTab(workId = workId, chapterId = cid)
            1 -> TagTab(workId = workId, chapterId = cid)
            2 -> VoiceTab(workId = workId, chapterId = cid)
            3 -> GenerateTab(workId = workId, chapterId = cid)
            4 -> PreviewTab(
                workId = workId, chapterId = cid,
                onOpenPlayer = { onOpenPlayer(cid) },
            )
        }
    }
}

/** 章选择行：横向滚动的章名 chips（已下载的可选） */
@Composable
private fun ChapterSelector(workId: String, chapterId: String?, onSelect: (String) -> Unit) {
    val chapters = produceState<List<Chapter>>(emptyList(), workId) {
        value = Repos.chaptersOfWork(workId)
    }.value
    if (chapters.isEmpty()) return
    androidx.compose.foundation.lazy.LazyRow(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (chapter in chapters) {
            val downloaded = chapter.htmlPath.isNotBlank()
            val selected = chapter.id == chapterId
            item(key = chapter.id) {
                AssistChip(
                    onClick = { if (downloaded) onSelect(chapter.id) },
                    label = {
                        Text(
                            (if (selected) "● " else "") + chapter.title.take(12) +
                                if (!downloaded) "（未下载）" else "",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                )
            }
        }
    }
}

/** 文本页签：看原文和下载进度（7.2） */
@Composable
private fun TextTab(workId: String, chapterId: String) {
    val chapter = produceState<Chapter?>(null, chapterId) {
        value = Repos.getChapter(chapterId)
    }.value
    val content = produceState<String?>(null, chapterId) {
        val c = Repos.getChapter(chapterId)
        value = c?.let { Repos.chapterContent(it) }
    }.value

    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp).verticalScroll(rememberScrollState())
    ) {
        Spacer(Modifier.height(8.dp))
        Text(chapter?.title ?: "", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        if (chapter != null && chapter.htmlPath.isBlank()) {
            Text("本章未下载。回到文本库点「下载本卷」，或在上面的章选择行换一章。", style = MaterialTheme.typography.bodySmall)
        } else {
            Text(
                content ?: "读取中…",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Spacer(Modifier.height(40.dp))
    }
}

/** 生成页签（7.2）：选范围、估算、开始/取消/进度，失败的段可单独重试 */
@Composable
private fun GenerateTab(workId: String, chapterId: String) {
    var scope_ by remember { mutableStateOf("本章") } // 本章 / 本卷 / 全部未生成的
    var errorText by remember { mutableStateOf<String?>(null) }
    val synthState by AppRuntime.orchestrator.progress.collectAsState()
    val state = synthState[com.yisheng.app.core.pipeline.SynthOrchestrator.key(workId, chapterId)]

    val preflight = produceState<com.yisheng.app.core.pipeline.SynthOrchestrator.Preflight?>(null, workId, chapterId, state?.done) {
        value = AppRuntime.orchestrator.preflight(workId, chapterId)
    }.value

    val chaptersForScope = produceState<List<Chapter>>(emptyList(), workId, chapterId) {
        val cid = chapterId
        val chapter = Repos.getChapter(cid)
        value = if (chapter == null) emptyList() else when (scope_) {
            "本章" -> listOf(chapter)
            "本卷" -> Repos.chaptersOf(chapter.volumeId)
            else -> Repos.chaptersOfWork(workId).filter { it.htmlPath.isNotBlank() }
        }
    }.value

    val totalChars = produceState(0, workId, chapterId, scope_) {
        var sum = 0
        for (c in chaptersForScope) {
            sum += Repos.segmentsOf(c.id).sumOf { it.speakText.length }
        }
        value = sum
    }.value

    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp).verticalScroll(rememberScrollState())
    ) {
        Spacer(Modifier.height(8.dp))
        // ---- 发音纠正（M2 完成标准 6）----
        var hotfixOpen by remember { mutableStateOf(false) }
        var hotfixEntries by remember(workId) {
            mutableStateOf(parseHotfixEntries(Repos.loadHotfix(workId)))
        }
        TextButton(onClick = { hotfixOpen = !hotfixOpen }) {
            Text(if (hotfixOpen) "收起发音纠正" else "发音纠正（人名/多音字读错的读法）")
        }
        if (hotfixOpen) {
            for ((idx, entry) in hotfixEntries.withIndex()) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = entry.first,
                        onValueChange = { v: String ->
                            hotfixEntries = hotfixEntries.toMutableList().also { list -> list[idx] = v to list[idx].second }
                        },
                        label = { Text("词条") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f),
                    )
                    OutlinedTextField(
                        value = entry.second,
                        onValueChange = { v: String ->
                            hotfixEntries = hotfixEntries.toMutableList().also { list -> list[idx] = list[idx].first to v }
                        },
                        label = { Text("读法（拼音+调）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        hotfixEntries = hotfixEntries.filterIndexed { i, _ -> i != idx }
                    }) { Text("删") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { hotfixEntries = hotfixEntries + ("" to "") }) { Text("+ 加一条") }
                TextButton(
                    onClick = {
                        Repos.saveHotfix(workId, hotfixEntries.filter { it.first.isNotBlank() && it.second.isNotBlank() })
                        hotfixOpen = false
                    },
                    enabled = hotfixEntries.isNotEmpty(),
                ) { Text("保存") }
            }
            Text(
                "保存后重新合成的段落按纠正读法发音（已合成的段落需长按片段重生成）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            )
        }

        Spacer(Modifier.height(12.dp))
        Text("合成范围", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (option in listOf("本章", "本卷", "全部未生成的")) {
                AssistChip(
                    onClick = { scope_ = option },
                    label = { Text((if (scope_ == option) "● " else "") + option) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "约 $totalChars 字，估算费用 ≈ %.2f 元（cosyvoice 口径；qwen 按 token 实际用量，未扣免费额度）"
                .format(totalChars / 10000.0 * 0.8 * 100 / 100),
            style = MaterialTheme.typography.bodySmall,
        )

        Spacer(Modifier.height(12.dp))
        if (preflight != null) {
            if (preflight.untaggedDialogue > 0) {
                Text(
                    "还有 ${preflight.untaggedDialogue} 句台词未标注，这些句子会跳过。建议先回「标注」页签处理。",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (preflight.tagsWithoutVoice.isNotEmpty()) {
                Text(
                    "标签「${preflight.tagsWithoutVoice.joinToString("、")}」还没绑定声线，相关段落会跳过。去「声线」页签绑定。",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                "共 ${preflight.total} 段（台词 ${preflight.dialogueTotal} 句），已合成 ${preflight.readyCount} 段。",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Spacer(Modifier.height(12.dp))
        errorText?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        val running = state?.running == true
        if (running) {
            val progress = if ((state?.total ?: 0) > 0) (state!!.done.toFloat() / state.total) else 0f
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Text(
                "${state?.done ?: 0}/${state?.total ?: 0} 段" +
                    (if ((state?.skipped ?: 0) > 0) "，跳过 ${state?.skipped} 段（未标注/未绑声线）" else "") +
                    (if ((state?.failed ?: 0) > 0) "，失败 ${state?.failed} 段" else ""),
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { AppRuntime.orchestrator.cancel(workId, chapterId) }) {
                Text("取消")
            }
        } else {
            Button(
                onClick = {
                    errorText = null
                    val client = AppRuntime.client()
                    if (client == null) {
                        errorText = "API Key 未配置，请到设置页重新走向导"
                        return@Button
                    }
                    AppRuntime.orchestrator.synthesizeMany(
                        workId = workId,
                        chapterIds = chaptersForScope.map { it.id },
                        client = client,
                        settings = AppRuntime.settings,
                    )
                },
                enabled = chaptersForScope.isNotEmpty(),
            ) {
                Text(if ((preflight?.readyCount ?: 0) > 0) "续做合成（已合成的段落不重复计费）" else "开始合成")
            }
            state?.message?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }

        // 失败的段单独重试（7.2）
        val failedSegments = produceState<List<com.yisheng.app.core.model.Segment>>(emptyList(), workId, chapterId, state?.failed) {
            value = Repos.segmentsOf(chapterId).filter { it.status == SegmentStatus.FAILED }
        }.value
        if (!running && failedSegments.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("失败的片段", style = MaterialTheme.typography.titleSmall)
            for (seg in failedSegments.take(20)) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(seg.speakText.take(24), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        val client = AppRuntime.client() ?: return@TextButton
                        AppRuntime.orchestrator.regenerateSegment(workId, chapterId, seg.id, client, AppRuntime.settings)
                    }) { Text("重试") }
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

/** 预览页签（7.2/7.4）：类网易云播放 + 确认完成。完整界面在 PlayerScreen，这里给出入口与确认完成 */
@Composable
private fun PreviewTab(workId: String, chapterId: String, onOpenPlayer: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "预览 = 类网易云的播放页：逐段高亮、点击跳转、单段重生成、换标签、锁定。",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(onClick = onOpenPlayer, enabled = true) { Text("▶ 打开预览播放页") }

        val stats = produceState<Triple<Int, Int, Int>?>(null, workId, chapterId) {
            val segs = Repos.segmentsOf(chapterId)
            value = Triple(
                segs.count { it.status == SegmentStatus.READY },
                segs.count { it.locked },
                segs.size,
            )
        }.value

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("本章状态", style = MaterialTheme.typography.titleSmall)
                Text(
                    stats?.let { (ready, locked, total) ->
                        "已合成 $ready/$total 段；已锁定 $locked 段"
                    } ?: "统计中…",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                ConfirmCompleteButton(workId = workId)
            }
        }
        Text(
            "确认完成后作品进入配音库；随时可以从配音库回到工作台继续改。",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ConfirmCompleteButton(workId: String) {
    var done by remember { mutableStateOf(false) }
    var confirmDialog by remember { mutableStateOf(false) }
    if (done) {
        Text("已确认完成 ✓ 作品在配音库里", color = MaterialTheme.colorScheme.primary)
    } else {
        Button(onClick = { confirmDialog = true }) { Text("确认完成") }
        if (confirmDialog) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmDialog = false },
                title = { Text("确认完成") },
                text = { Text("作品将进入配音库，之后随时可以回到工作台继续改。确定？") },
                confirmButton = {
                    TextButton(onClick = {
                        kotlinx.coroutines.runBlocking { Repos.confirmComplete(workId) }
                        done = true
                        confirmDialog = false
                    }) { Text("确定") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDialog = false }) { Text("取消") }
                },
            )
        }
    }
}


/** 解析发音纠正表 JSON（[{"word":..,"pinyin":..}]） */
internal fun parseHotfixEntries(raw: String): List<Pair<String, String>> = try {
    val arr = kotlinx.serialization.json.Json.parseToJsonElement(raw).jsonArray
    arr.mapNotNull { el ->
        val o = el.jsonObject
        val w = o["word"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        w to (o["pinyin"]?.jsonPrimitive?.contentOrNull ?: "")
    }
} catch (e: Throwable) {
    emptyList()
}
