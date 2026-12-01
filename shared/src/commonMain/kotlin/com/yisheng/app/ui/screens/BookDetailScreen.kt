package com.yisheng.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import com.yisheng.app.core.model.SegmentStatus
import com.yisheng.app.core.store.BookData
import com.yisheng.app.core.store.loadBook
import com.yisheng.app.core.store.saveBook
import com.yisheng.app.ui.AppTopBar
import kotlinx.coroutines.launch

/** 作品详情：封面位、书名、卷章列表、下载与合成状态（开发文档 7） */
@Composable
fun BookDetailScreen(
    workId: String,
    onBack: () -> Unit,
    onOpenChapter: (String) -> Unit,
    onPlayChapter: (String) -> Unit,
) {
    val version by AppRuntime.booksVersion.collectAsState()
    var bookState by remember(version) { mutableStateOf<BookData?>(loadBook(workId)) }
    val scope = rememberCoroutineScope()

    var downloadProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) } // 已完成/总数
    var downloadError by remember { mutableStateOf<String?>(null) }

    fun downloadVolume(chapters: List<Chapter>) {
        val current = bookState ?: return
        val pending = chapters.filter { !current.chapterContents.containsKey(it.id) }
        if (pending.isEmpty()) return
        downloadError = null
        downloadProgress = 0 to pending.size
        scope.launch {
            val source = AppRuntime.novelSource()
            var contents = current.chapterContents
            try {
                for ((i, chapter) in pending.withIndex()) {
                    val html = source.getChapter(chapter)
                    contents = contents + (chapter.id to html)
                    downloadProgress = (i + 1) to pending.size
                }
                bookState = current.copy(chapterContents = contents)
                saveBook(bookState!!)
                AppRuntime.booksVersion.value++
            } catch (e: Throwable) {
                // 已下载的章节也保存下来（续传）
                bookState = current.copy(chapterContents = contents)
                saveBook(bookState!!)
                AppRuntime.booksVersion.value++
                downloadError = "下载中断：${e.message}（已完成的章节已保存，可继续）"
            } finally {
                downloadProgress = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        AppTopBar(
            title = bookState?.work?.title ?: "作品详情",
            onBack = onBack,
        )

        val b = bookState
        if (b == null) {
            Text("作品不存在", Modifier.padding(16.dp))
            return@Column
        }

        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            item {
                Spacer(Modifier.height(8.dp))
                Text(b.work.title, style = MaterialTheme.typography.titleLarge)
                Text(
                    "作者：${b.work.author.ifBlank { "佚名" }} · 来源：${b.work.siteId}",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (downloadProgress != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.height(16.dp), strokeWidth = 2.dp)
                        Text(
                            "  下载中 ${downloadProgress!!.first}/${downloadProgress!!.second} 章（网站限速约 15 次/分钟）",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                downloadError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
            }

            for (volume in b.volumes) {
                item(key = "vol_${volume.id}") {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            volume.title.ifBlank { "正文" },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        TextButton(onClick = { downloadVolume(volume.chapters) }) {
                            Text("下载本卷")
                        }
                    }
                    HorizontalDivider()
                }

                items(volume.chapters.size, key = { volume.chapters[it].id }) { idx ->
                    val chapter = volume.chapters[idx]
                    val hasContent = b.chapterContents.containsKey(chapter.id)
                    val hasAudio = b.segments[chapter.id]
                        ?.any { it.status == SegmentStatus.READY } == true
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenChapter(chapter.id) }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            chapter.title,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (hasAudio) {
                                AssistChip(onClick = { onPlayChapter(chapter.id) }, label = { Text("▶ 播放") })
                            }
                            AssistChip(
                                onClick = { onOpenChapter(chapter.id) },
                                label = { Text(if (hasContent) "已下载" else "未下载") },
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}
