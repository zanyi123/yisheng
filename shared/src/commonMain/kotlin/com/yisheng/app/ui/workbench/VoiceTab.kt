package com.yisheng.app.ui.workbench

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.yisheng.app.AppRuntime
import com.yisheng.app.core.store.Repos
import com.yisheng.app.ui.screens.VoiceExtractDialog

/**
 * 工作台"声线"页签（7.2）：左边作品的标签，右边声线库。
 * 给每个标签选一条声线；没有合适的就地提取新声线。
 */
@Composable
fun VoiceTab(workId: String, chapterId: String) {
    val tags by Repos.tagsFlow(workId).collectAsState(initial = emptyList())
    var modelWarn by remember { mutableStateOf<String?>(null) }
    val voices by Repos.voicesFlow().collectAsState(initial = emptyList())
    val readyVoices = voices.filter { it.status == com.yisheng.app.core.model.VoiceStatus.READY }
    var extractDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        Text(
            "给每个标签选一条声线。生成时台词用标签的声线，旁白用旁白标签的声线。",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(tags, key = { it.id }) { tag ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .padding(vertical = 2.dp)
                                    .background(
                                        Color(tag.colorArgb).copy(alpha = 0.15f),
                                        androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                                    )
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    tag.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(tag.colorArgb),
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                if (tag.displayName == "旁白") "旁白固定标签" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        val bound = readyVoices.firstOrNull { it.id == tag.voiceId }
                        Text(
                            if (tag.voiceId.isBlank()) "未绑定声线" else "已绑定：${bound?.displayName ?: "…"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (tag.voiceId.isBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        if (readyVoices.isEmpty()) {
                            Text(
                                "声线库是空的：点下面「提取新声线」，或用生成页的系统音色兜底。",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            // 声线选择 chips
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (voice in readyVoices.take(6)) {
                                    androidx.compose.material3.AssistChip(
                                        onClick = { scope.launch { Repos.bindVoiceToTag(tag.id, voice.id) } },
                                        label = {
                                            Text(
                                                (if (tag.voiceId == voice.id) "● " else "") + voice.displayName
                                            )
                                        },
                                    )
                                }
                            }
                            if (readyVoices.size > 6) {
                                Text("还有 ${readyVoices.size - 6} 条在声线库里", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                Button(onClick = { extractDialog = true }) { Text("提取新声线（就地）") }
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    if (extractDialog) {
        VoiceExtractDialog(
            onDismiss = { extractDialog = false },
            onDone = { extractDialog = false },
        )
    }
}
