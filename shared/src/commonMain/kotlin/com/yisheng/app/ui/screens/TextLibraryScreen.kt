package com.yisheng.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.unit.dp
import com.yisheng.app.AppRuntime
import com.yisheng.app.core.model.Chapter
import com.yisheng.app.core.model.Volume
import com.yisheng.app.core.model.Work
import com.yisheng.app.core.model.WorkStage
import com.yisheng.app.core.store.Repos
import com.yisheng.app.downloader.DownloaderException
import com.yisheng.app.platform.nowMs
import com.yisheng.app.ui.AppTopBar
import com.yisheng.app.ui.rememberTextFilePicker
import kotlinx.coroutines.launch

/**
 * 文本库（开发文档 7.1）：当前档案导入的作品，按 作品→卷→章 树展示，
 * 显示每章是否已标注、已合成。入口：粘贴作品网址下载、导入 TXT。
 * 每部作品"开始配音 / 继续"进入工作台。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextLibraryScreen(
    onOpenWorkbench: (String, String?) -> Unit,
) {
    var addDialog by remember { mutableStateOf(false) }
    var urlText by remember { mutableStateOf("") }
    var refreshTick by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var busyText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val works by Repos.textLibraryWorks().collectAsState(initial = emptyList())

    fun downloadUrl(url: String) {
        busy = true
        busyText = "正在获取作品信息…（网站限速，请耐心）"
        errorText = null
        scope.launch {  // 目录拉取需要 busy 状态反馈，保留页面作用域
            try {
                val source = AppRuntime.novelSource(url)
                    ?: throw DownloaderException("没有支持这个网址的来源：目前支持哔哩轻小说（bilinovel.com）和小説家になろう（syosetu.com）")
                val work = source.getNovel(url)
                val catalog = source.getCatalog(work)
                Repos.importWork(work, catalog.volumes, catalog.chapters)
                addDialog = false
                urlText = ""
            } catch (e: DownloaderException) {
                errorText = e.message
            } catch (e: Throwable) {
                errorText = "下载失败：${e.message}"
            } finally {
                busy = false
            }
        }
    }

    fun importTxt(content: String) {
        busy = true
        busyText = "导入中…"
        errorText = null
        scope.launch {
            try {
                importFromTxt(content)
                addDialog = false
            } catch (e: Throwable) {
                errorText = "导入失败：${e.message}"
            } finally {
                busy = false
            }
        }
    }

    val textPicker = rememberTextFilePicker { text ->
        if (text != null) importTxt(text)
    }

    Scaffold(
        topBar = { AppTopBar(title = "文本库") },
        floatingActionButton = {
            FloatingActionButton(onClick = { addDialog = true; errorText = null }) {
                Text("+", style = MaterialTheme.typography.titleLarge)
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            if (errorText != null) {
                Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (works.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("文本库是空的")
                    Text("点右下角 + 粘贴作品网址下载，或导入 TXT", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(works, key = { it.id }) { work ->
                        WorkTreeItem(
                            work = work,
                            refreshKey = refreshTick,
                            onOpenWorkbench = onOpenWorkbench,
                            onDownloadVolume = { volumeId ->
                                AppRuntime.bgScope.launch {
                                    try {
                                        downloadVolumeChapters(work.id, volumeId)
                                        refreshTick++
                                    } catch (e: Throwable) {
                                        errorText = "下载中断：${e.message}（已完成的章节已保存，可继续）"
                                    }
                                }
                            },
                        )
                    }
                    item { Spacer(Modifier.height(80.dp)) }
                }
            }
        }
    }

    if (addDialog) {
        AlertDialog(
            onDismissRequest = { if (!busy) addDialog = false },
            title = { Text("添加作品") },
            text = {
                Column {
                    Text(
                        "粘贴作品网址，App 会下载目录结构。支持：哔哩轻小说（https://www.bilinovel.net/novel/xxxx.html）、小説家になろう（https://ncode.syosetu.com/nxxxx/，日文原文）。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = urlText,
                        onValueChange = { urlText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("作品网址") },
                        singleLine = true,
                    )
                    if (busy) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.height(16.dp), strokeWidth = 2.dp)
                            Text("  $busyText", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    errorText?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { textPicker() }, enabled = !busy) {
                        Text("或：导入本地 TXT")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { downloadUrl(urlText.trim()) }, enabled = !busy && urlText.isNotBlank()) {
                    Text("下载")
                }
            },
            dismissButton = {
                TextButton(onClick = { if (!busy) addDialog = false }) { Text("取消") }
            },
        )
    }
}

/** 一部作品的可展开树：卷 → 章（显示标注/合成状态） */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun WorkTreeItem(
    work: Work,
    refreshKey: Int,
    onOpenWorkbench: (String, String?) -> Unit,
    onDownloadVolume: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var pairDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val volumes = androidx.compose.runtime.produceState<List<com.yisheng.app.core.model.Volume>>(emptyList(), work.id, refreshKey) {
        value = Repos.volumesOf(work.id)
    }.value

    Card(
        Modifier.fillMaxWidth().combinedClickable(
            onClick = { expanded = !expanded },
            onLongClick = { menuOpen = true },
        )
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(work.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        work.author.ifBlank { "佚名" } + " · " + work.siteId +
                            if (work.stage == WorkStage.IN_WORKBENCH) " · 配音进行中" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(onClick = { onOpenWorkbench(work.id, null) }) {
                    Text(if (work.stage == WorkStage.IN_WORKBENCH) "继续" else "开始配音")
                }
            }

            if (expanded) {
                Spacer(Modifier.height(4.dp))
                for (volume in volumes) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            volume.title.ifBlank { "正文" },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onDownloadVolume(volume.id) }) {
                            Text("下载本卷")
                        }
                    }
                    VolumeChapters(workId = work.id, volumeId = volume.id, onOpenChapter = { onOpenWorkbench(work.id, it) })
                }
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(if (work.translationWorkId.isBlank()) "配对翻译源…" else "更换配对翻译源…") },
                onClick = { menuOpen = false; pairDialog = true },
            )
            if (work.translationWorkId.isNotBlank()) {
                DropdownMenuItem(
                    text = { Text("取消配对") },
                    onClick = {
                        menuOpen = false
                        scope.launch {
                            Repos.setTranslationPair(work.id, "")
                            AppRuntime.booksVersion.value++
                        }
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("删除作品") },
                onClick = { menuOpen = false; deleteDialog = true },
            )
        }
    }

    if (pairDialog) {
        PairTranslationDialog(
            current = work,
            onDismiss = { pairDialog = false },
            onPick = { targetId ->
                pairDialog = false
                scope.launch {
                    Repos.setTranslationPair(work.id, targetId)
                    AppRuntime.booksVersion.value++
                }
            },
        )
    }
    if (deleteDialog) {
        AlertDialog(
            onDismissRequest = { deleteDialog = false },
            title = { Text("删除作品") },
            text = { Text("「${work.title}」的目录、标注和配音记录都会删除，无法恢复。确定？") },
            confirmButton = {
                TextButton(onClick = {
                    deleteDialog = false
                    scope.launch {
                        Repos.deleteWork(work.id)
                        AppRuntime.booksVersion.value++
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteDialog = false }) { Text("取消") } },
        )
    }
}

/** 配对翻译源（D19）：从其他作品里选一部当显示文字来源 */
@Composable
private fun PairTranslationDialog(current: Work, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val candidates = androidx.compose.runtime.produceState<List<Work>>(emptyList()) {
        value = Repos.allWorks().filter { it.id != current.id }
    }.value
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("配对翻译源") },
        text = {
            Column {
                Text(
                    "「${current.title}」合成用的原文不变，播放和预览时显示所选作品的文字（按章和段落顺序对齐，错位可在播放页长按片段修正）。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                if (candidates.isEmpty()) Text("没有其他作品。先把中文翻译版导入文本库。")
                for (w in candidates.take(12)) {
                    TextButton(onClick = { onPick(w.id) }) {
                        Text("${w.title}（${w.siteId}）", modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 章进度摘要（文本库树显示） */
data class ChapterProgress(val tagged: Int, val dialogues: Int, val ready: Int)

@Composable
private fun VolumeChapters(workId: String, volumeId: String, onOpenChapter: (String) -> Unit) {
    val chapters = androidx.compose.runtime.produceState<List<Chapter>>(emptyList(), volumeId) {
        value = Repos.chaptersOf(volumeId)
    }.value
    for (chapter in chapters) {
        val status = androidx.compose.runtime.produceState<ChapterProgress?>(null, chapter.id) {
            val segs = Repos.segmentsOf(chapter.id)
            value = if (segs.isEmpty()) null
            else ChapterProgress(
                tagged = segs.count { it.tagId != null && it.kind != com.yisheng.app.core.model.SegmentKind.NARRATION },
                dialogues = segs.count { it.kind != com.yisheng.app.core.model.SegmentKind.NARRATION },
                ready = segs.count { it.status == com.yisheng.app.core.model.SegmentStatus.READY },
            )
        }.value
        Row(
            Modifier.fillMaxWidth().clickable { onOpenChapter(chapter.id) }
                .padding(vertical = 6.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(chapter.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                if (chapter.htmlPath.isBlank()) "未下载"
                else status?.let {
                    buildString {
                        if (it.dialogues > 0) append("已标注 ${it.tagged}/${it.dialogues} ")
                        if (it.ready > 0) append("已合成 ${it.ready}")
                        if (it.ready == 0 && it.dialogues == 0) append("已下载")
                    }
                } ?: "已下载",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }
    }
}

/** 下载一卷里所有未下载的章（下载器内部自带限速；来源按作品网址路由） */
private suspend fun downloadVolumeChapters(workId: String, volumeId: String) {
    val chapters = Repos.chaptersOf(volumeId).filter { it.htmlPath.isBlank() }
    if (chapters.isEmpty()) return
    val work = Repos.getWork(workId)
        ?: throw DownloaderException("作品不存在：$workId")
    val source = AppRuntime.novelSource(work.sourceUrl)
        ?: throw DownloaderException("没有支持这个作品的来源：${work.sourceUrl}")
    com.yisheng.app.platform.KeepAlive.start() // 后台下载保活（校验通过后才开，异常路径不漏 stop）
    try {
        for (chapter in chapters) {
            val html = source.getChapter(chapter)
            Repos.saveChapterContent(chapter, html)
        }
    } finally {
        com.yisheng.app.platform.KeepAlive.stop()
    }
    AppRuntime.booksVersion.value++
}

/** TXT 兜底导入：按「第X章/卷/回」标题行切章；没有标题就整本一章 */
private suspend fun importFromTxt(content: String) {
    val lines = content.lines()
    val chapterRegex = Regex("^\\s*(第[0-9一二三四五六七八九十百千零两]+[章节卷回])[\\s　]*(.*)$")
    data class RawChapter(val title: String, val body: StringBuilder)

    val chapters = mutableListOf<RawChapter>()
    var current: RawChapter? = null
    for (line in lines) {
        val m = chapterRegex.matchEntire(line)
        if (m != null) {
            current = RawChapter(
                m.groupValues[1] + (m.groupValues[2].takeIf { it.isNotBlank() }?.let { " $it" } ?: ""),
                StringBuilder()
            )
            chapters.add(current)
        } else {
            if (current == null) {
                current = RawChapter("正文", StringBuilder())
                chapters.add(current)
            }
            current.body.append(line).append('\n')
        }
    }
    val valid = chapters.filter { it.body.isNotBlank() }
    if (valid.isEmpty()) throw IllegalStateException("TXT 里没有找到正文")

    val workId = "txt_${nowMs()}"
    val work = Work(
        id = workId,
        profileId = Repos.currentProfileId,
        title = "TXT 导入 · " + (valid.firstOrNull()?.title?.take(12) ?: "未命名"),
        siteId = "txt",
        sourceUrl = "",
        createdAt = nowMs(),
    )
    val volumes = listOf(
        com.yisheng.app.core.model.Volume(id = "v1", workId = workId, title = "全文", order = 0)
    )
    val chapterList = valid.mapIndexed { i, c ->
        Chapter(
            id = "${workId}_c$i", workId = workId, volumeId = "v1",
            title = c.title, order = i,
        )
    }
    Repos.importWork(work, volumes, chapterList)
    valid.forEachIndexed { i, c ->
        val html = c.body.lines().filter { it.isNotBlank() }.joinToString("\n") { "<p>${it.trim()}</p>" }
        Repos.saveChapterContent(chapterList[i], html)
    }
}
