package com.yisheng.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yisheng.app.AppRuntime
import com.yisheng.app.core.store.BookData
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.pipeline.Splitter
import com.yisheng.app.core.store.loadBook
import com.yisheng.app.core.store.loadVoices
import com.yisheng.app.core.store.saveBook
import com.yisheng.app.ui.AppTopBar

/** 合成页：选章（路由带来）、选音色，显示字数与费用估算，开始/取消/进度（开发文档 7） */
@Composable
fun SynthScreen(
    workId: String,
    chapterId: String,
    onBack: () -> Unit,
    onPlay: () -> Unit,
) {
    var book by remember { mutableStateOf<BookData?>(loadBook(workId)) }
    val voices = remember { loadVoices().filter { it.status == com.yisheng.app.core.model.VoiceStatus.READY } }
    var selectedVoiceId by remember { mutableStateOf(AppRuntime.settings.narrationVoiceId) }
    var useSystemVoice by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val synthState by AppRuntime.orchestrator.progress.collectAsState()
    val chapterState = synthState[com.yisheng.app.core.pipeline.SynthOrchestrator.key(workId, chapterId)]

    // 进合成页时确保片段已切分
    LaunchedEffect(chapterId) {
        val b = book ?: return@LaunchedEffect
        if (b.segments[chapterId] == null) {
            val content = b.chapterContents[chapterId]
            if (content != null) {
                preparing = true
                val segments = Splitter.split(chapterId, content)
                val newBook = b.copy(segments = b.segments + (chapterId to segments))
                saveBook(newBook)
                book = newBook
                preparing = false
            }
        }
    }

    val chapter = book?.volumes?.flatMap { it.chapters }?.firstOrNull { it.id == chapterId }
    val segments = book?.segments?.get(chapterId)

    Column(Modifier.fillMaxSize()) {
        AppTopBar(
            title = chapter?.title ?: "合成",
            onBack = onBack,
        )

        val b = book
        if (b == null || chapter == null) {
            Text("章节数据缺失", Modifier.padding(16.dp))
            return@Column
        }

        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(8.dp))

            // 片段统计
            if (segments == null) {
                if (preparing) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.height(16.dp), strokeWidth = 2.dp)
                        Text("  正在切分片段…")
                    }
                } else {
                    Text("本章还没有正文，请先在详情页下载本章。")
                }
                return@Column
            }
            val totalChars = segments.sumOf { it.speakText.length }
            Text(
                "共 ${segments.size} 个片段，约 $totalChars 字（约 ${(totalChars / 10000.0 * 0.8 * 100).toInt() / 100.0} 元按 cosyvoice 计；qwen 按 token 实际用量）",
                style = MaterialTheme.typography.bodySmall,
            )

            Spacer(Modifier.height(12.dp))
            Text("选择音色", style = MaterialTheme.typography.titleSmall)
            if (voices.isEmpty()) {
                Text(
                    "还没有复刻音色。要动画声优音色，请到书架右上角「音色」页用 10–20 秒 wav 素材创建；" +
                        "没有素材也可以先用系统音色体验整章朗读。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
                AssistChip(
                    onClick = { useSystemVoice = !useSystemVoice },
                    label = {
                        Text(
                            (if (useSystemVoice) "● " else "") +
                                "用系统音色（无需素材，音色固定）"
                        )
                    },
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (voice in voices) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AssistChip(
                                onClick = { selectedVoiceId = voice.id },
                                label = {
                                    Text(
                                        (if (voice.id == selectedVoiceId) "● " else "") + voice.displayName
                                    )
                                },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            errorText?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            val running = chapterState?.running == true
            if (running) {
                val progress = if ((chapterState?.total ?: 0) > 0)
                    (chapterState!!.done.toFloat() / chapterState!!.total) else 0f
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "${chapterState?.done ?: 0}/${chapterState?.total ?: 0} 段" +
                        (if ((chapterState?.failed ?: 0) > 0) "，失败 ${chapterState?.failed} 段" else ""),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        AppRuntime.orchestrator.cancel(workId, chapterId)
                    }) {
                        Text("取消")
                    }
                    if (chapterState?.message?.contains("完成") == true) {
                        Button(onClick = onPlay) { Text("去播放") }
                    }
                }
            } else {
                Button(
                    onClick = {
                        val model = AppRuntime.settings.ttsModel
                        val voice = voices.firstOrNull { it.id == selectedVoiceId }
                            ?: voices.firstOrNull()
                        if (voice == null && !useSystemVoice) {
                            errorText = "请先创建一个音色，或勾选「用系统音色」"
                            return@Button
                        }
                        errorText = null
                        val client = AppRuntime.client()
                        if (client == null) {
                            errorText = "API Key 未配置，请到设置页重新走向导"
                            return@Button
                        }
                        val providerVoiceId = if (voice != null && !useSystemVoice) {
                            selectedVoiceId = voice.id
                            voice.providerVoiceId
                        } else {
                            com.yisheng.app.core.bailian.BailianClient.systemVoiceFor(model)
                        }
                        AppRuntime.orchestrator.synthesizeChapter(
                            book = b,
                            chapterId = chapterId,
                            providerVoiceId = providerVoiceId,
                            model = model,
                            client = client,
                        )
                    },
                    enabled = segments.isNotEmpty(),
                ) {
                    val already = segments.any { it.status == com.yisheng.app.core.model.SegmentStatus.READY }
                    Text(if (already) "续做合成（已合成的段落不重复计费）" else "开始合成")
                }
                if (segments.any { it.status == com.yisheng.app.core.model.SegmentStatus.READY }) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onPlay) { Text("▶ 播放本章") }
                }
                chapterState?.message?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(24.dp))

            // 片段预览（前 30 段）
            Text("片段预览（前 ${minOf(30, segments.size)} 段）", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            for (segment in segments.take(30)) {
                Card(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Column(Modifier.padding(8.dp)) {
                        Text(
                            (if (segment.kind == com.yisheng.app.core.model.SegmentKind.DIALOGUE) "对白" else "叙述")
                                + " · 段落${segment.paragraphIndex + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(segment.displayText, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}
