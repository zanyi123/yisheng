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
import androidx.compose.foundation.lazy.items



import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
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
import com.yisheng.app.core.store.BookData
import com.yisheng.app.core.store.listWorks
import com.yisheng.app.core.store.saveBook
import com.yisheng.app.downloader.DownloaderException
import com.yisheng.app.platform.nowMs
import com.yisheng.app.ui.rememberTextFilePicker
import kotlinx.coroutines.launch

/** 书架：作品列表；入口：粘贴网址下载、导入 TXT（开发文档 7） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShelfScreen(
    onOpenWork: (String) -> Unit,
    onOpenVoice: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var addDialog by remember { mutableStateOf(false) }
    var urlText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var busyText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val booksVersion by AppRuntime.booksVersion.collectAsState()
    val works = remember(booksVersion) { listWorks() }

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

    fun downloadUrl(url: String) {
        busy = true
        busyText = "正在获取作品信息…（网站限速，请耐心）"
        errorText = null
        scope.launch {
            try {
                importFromUrl(url)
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

    Scaffold(
        topBar = {
            com.yisheng.app.ui.AppTopBar(
                title = "易声书架",
                actions = {
                    com.yisheng.app.ui.TextButtonSimple("音色", onOpenVoice)
                    com.yisheng.app.ui.TextButtonSimple("设置", onOpenSettings)
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { addDialog = true; errorText = null }) {
                Text("+", style = MaterialTheme.typography.titleLarge)
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            if (errorText != null) {
                Text(
                    errorText!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            if (works.isEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("书架空空如也")
                    Text(
                        "点右下角 + 粘贴作品网址下载，或导入 TXT",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(works) { work ->
                        Card(Modifier.clickable { onOpenWork(work.id) }) {
                            Column(Modifier.padding(12.dp)) {
                                Text(work.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    work.author.ifBlank { "佚名" } + " · ${work.siteId}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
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
                        "粘贴哔哩轻小说的作品网址（如 https://www.bilinovel.net/novel/xxxx.html），App 会下载目录结构。",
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
                    TextButton(
                        onClick = {
                            // 先关掉软键盘焦点问题：先弹文件选择
                            textPicker()
                        },
                        enabled = !busy,
                    ) {
                        Text("或：导入本地 TXT")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { downloadUrl(urlText.trim()) },
                    enabled = !busy && urlText.isNotBlank(),
                ) {
                    Text("下载")
                }
            },
            dismissButton = {
                TextButton(onClick = { if (!busy) addDialog = false }) { Text("取消") }
            },
        )
    }
}

/** 走下载器：作品详情 + 目录 → book.json */
private suspend fun importFromUrl(url: String) {
    if (!AppRuntime.settings.onlineDownloadEnabled) {
        throw DownloaderException("在线下载已关闭（设置里可打开），请导入 TXT")
    }
    val source = AppRuntime.novelSource()
    val work = source.getNovel(url)
    val volumes = source.getCatalog(work)
    saveBook(BookData(work = work.copy(createdAt = nowMs()), volumes = volumes))
    AppRuntime.booksVersion.value++
}

/** TXT 兜底导入：按「第X章/卷」标题行切章；没有标题就整本一章 */
private fun importFromTxt(text: String) {
    val lines = text.lines()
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

    val workId = "txt_" + nowMs()
    val work = com.yisheng.app.core.model.Work(
        id = workId,
        title = "TXT 导入 · " + (valid.firstOrNull()?.title?.take(12) ?: "未命名"),
        siteId = "txt",
        sourceUrl = "",
        createdAt = nowMs(),
    )
    val volume = com.yisheng.app.core.model.Volume(
        id = "v1", workId = workId, title = "全文", order = 0,
        chapters = valid.mapIndexed { i, c ->
            com.yisheng.app.core.model.Chapter(
                id = "${workId}_c$i",
                workId = workId,
                volumeId = "v1",
                title = c.title,
                order = i,
            )
        },
    )
    val contents = valid.mapIndexed { i, c ->
        val paragraphs = c.body.lines().filter { it.isNotBlank() }
        val html = paragraphs.joinToString("\n") { "<p>${it.trim()}</p>" }
        "${workId}_c$i" to html
    }.toMap()
    saveBook(BookData(work = work, volumes = listOf(volume), chapterContents = contents))
    AppRuntime.booksVersion.value++
}
