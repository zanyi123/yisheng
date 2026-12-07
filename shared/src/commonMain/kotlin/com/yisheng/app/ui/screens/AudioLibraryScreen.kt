package com.yisheng.app.ui.screens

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
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yisheng.app.core.model.SegmentStatus
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.yisheng.app.AppRuntime
import com.yisheng.app.platform.appSubDir
import com.yisheng.app.core.store.Repos
import com.yisheng.app.ui.AppTopBar

/** 配音库（开发文档 7.1）：已配好的作品。点开直接播放，另有"回到工作台继续改" */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioLibraryScreen(
    onOpenPlayer: (String, String?) -> Unit,
    onBackToWorkbench: (String, String?) -> Unit,
) {
    val works by Repos.audioLibraryWorks().collectAsState(initial = emptyList())
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val exportManager = androidx.compose.runtime.remember { com.yisheng.app.core.export.ExportManager(AppRuntime.bgScope) }
    val exportProgress by exportManager.progress.collectAsState()
    var exportTarget by remember { mutableStateOf<com.yisheng.app.core.model.Work?>(null) }
    var cleanupConfirm by remember { mutableStateOf<com.yisheng.app.core.model.Work?>(null) }

    Scaffold(topBar = { AppTopBar(title = "配音库") }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            if (works.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("配音库是空的")
                    Text("在工作台预览页签点「确认完成」，作品就会进入配音库", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(works, key = { it.id }) { work ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text(work.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    work.author.ifBlank { "佚名" } + " · 已配音",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Button(onClick = { onOpenPlayer(work.id, null) }) { Text("▶ 播放") }
                                    OutlinedButton(onClick = { onBackToWorkbench(work.id, null) }) {
                                        Text("回到工作台继续改")
                                    }
                                    OutlinedButton(onClick = { exportTarget = work }) { Text("导出…") }
                                    OutlinedButton(onClick = {
                                        cleanupConfirm = work
                                    }) { Text("清理音频") }
                                }
                                // 找第一个已合成的章，供播放按钮使用
                                val firstReadyChapter = produceState<String?>(null, work.id) {
                                    value = Repos.chaptersOfWork(work.id)
                                        .firstOrNull { chapter ->
                                            Repos.segmentsOf(chapter.id)
                                                .any { it.status == SegmentStatus.READY }
                                        }?.id
                                }.value
                                Text(
                                    firstReadyChapter?.let { "可直接播放" } ?: "还没有已合成的章节",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 导出对话框：选章 → 进度/取消 → 完成路径
    exportTarget?.let { work ->
        var chapters by remember(work.id) { mutableStateOf<List<com.yisheng.app.core.model.Chapter>>(emptyList()) }
        var selected by remember(work.id) { mutableStateOf<Set<String>>(emptySet()) }
        androidx.compose.runtime.LaunchedEffect(work.id) {
            chapters = Repos.chaptersOfWork(work.id)
                .filter { Repos.segmentsOf(it.id).any { seg -> seg.status == SegmentStatus.READY } }
            selected = chapters.map { it.id }.toSet()
        }
        AlertDialog(
            onDismissRequest = { if (!exportProgress.running) exportTarget = null },
            title = { Text("导出") },
            text = {
                Column {
                    Text(
                        "格式：M4A。每章一个音频文件，附带 SRT 字幕与工程 JSON。选择要导出的章：",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (chapters.isEmpty()) {
                        Text("没有可导出的章节（需先在生成页签完成合成）", style = MaterialTheme.typography.bodySmall)
                    }
                    for (ch in chapters) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.Checkbox(
                                checked = ch.id in selected,
                                onCheckedChange = {
                                    selected = if (it) selected + ch.id else selected - ch.id
                                },
                            )
                            Text(ch.title, modifier = Modifier.weight(1f))
                        }
                    }
                    if (exportProgress.running) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            exportProgress.phase + "（${exportProgress.doneChapters}/${exportProgress.totalChapters}）",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { exportManager.cancelExport() }) { Text("取消导出") }
                        }
                    }
                    exportProgress.lastExportDir?.let {
                        Text(
                            "导出目录：$it",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val ids = selected.toList()
                        exportTarget = null
                        scope.launch {
                            val w = Repos.getWork(work.id) ?: return@launch
                            val titles = chapters.associate { it.id to it.title }
                            exportManager.start(
                                workId = work.id, workTitle = w.title,
                                chapterIds = ids, chapterTitles = titles,
                                outDir = java.io.File(
                                    com.yisheng.app.platform.appSubDir("exports", w.id)
                                ).apply { mkdirs() },
                            )
                        }
                    },
                    enabled = selected.isNotEmpty() && !exportProgress.running,
                ) { Text("开始导出") }
            },
            dismissButton = { TextButton(onClick = { exportTarget = null }) { Text("关闭") } },
        )
    }

    // 清理音频缓存确认
    cleanupConfirm?.let { work ->
        AlertDialog(
            onDismissRequest = { cleanupConfirm = null },
            title = { Text("清理音频缓存") },
            text = { Text("「${work.title}」的所有音频文件将被删除（标注与锁定状态保留），之后可用「续做合成」重新生成。确定？") },
            confirmButton = {
                TextButton(onClick = {
                    cleanupConfirm = null
                    scope.launch {
                        Repos.cleanupAudioCache(work.id)
                        AppRuntime.booksVersion.value++
                    }
                }) { Text("清理", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { cleanupConfirm = null }) { Text("取消") } },
        )
    }
}
