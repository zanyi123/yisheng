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
}
