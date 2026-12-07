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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.yisheng.app.core.bailian.BailianClient
import com.yisheng.app.core.bailian.BailianException
import com.yisheng.app.core.model.Voice
import com.yisheng.app.core.model.VoiceStatus
import com.yisheng.app.core.pipeline.WavUtil
import com.yisheng.app.core.store.Repos
import com.yisheng.app.getPlatform
import com.yisheng.app.platform.AudioPlayer
import com.yisheng.app.platform.AudioQueueItem
import com.yisheng.app.platform.nowMs
import com.yisheng.app.ui.AppTopBar
import com.yisheng.app.ui.rememberAudioFilePicker
import kotlinx.coroutines.launch
import java.io.File
import java.util.Base64

/**
 * 声线库（开发文档 7.1）：当前档案提取过的声线，按时间排列。
 * 每条可试听、改名、删除；有"提取新声线"。
 */
@Composable
fun VoiceLibraryScreen() {
    val voices by Repos.voicesFlow().collectAsState(initial = emptyList())
    var extractDialog by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<Voice?>(null) }
    val scope = rememberCoroutineScope()

    fun audition(voice: Voice) {
        val client = AppRuntime.client()
        if (client == null) {
            errorText = "API Key 未配置，请先完成接入向导"
            return
        }
        scope.launch {
            try {
                val result = client.synthesize(
                    model = voice.targetModel,
                    text = "你好，这是我的声音，很高兴认识你。",
                    voice = voice.providerVoiceId,
                )
                val file = File(Repos.voiceDir(voice.id), "audition_${nowMs()}.wav")
                file.writeBytes(result.audio)
                val player = AudioPlayer()
                player.setVolume(AppRuntime.settings.playerVolume)
                player.load(listOf(AudioQueueItem(0, file.path, 0)), 0)
                player.play()
            } catch (e: Throwable) {
                errorText = "试听失败：${e.message}"
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        AppTopBar(title = "声线库")

        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Spacer(Modifier.height(8.dp))
                Text(
                    "声线 = 从声优素材提取、能在百炼使用的音色。同一条声线可以绑到多部作品的标签上。" +
                        "换合成模型后需要用同一段素材重新提取。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(4.dp))
                Button(onClick = { extractDialog = true }) { Text("提取新声线") }
                Spacer(Modifier.height(8.dp))
            }
            items(voices, key = { it.id }) { voice ->
                Card(Modifier.fillMaxWidth()) {
                    var menuOpen by remember { mutableStateOf(false) }
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(voice.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    buildString {
                                        append("来自：${voice.originName.ifBlank { "未知" }} · ")
                                        append("模型：${voice.targetModel} · ")
                                        append("状态：${when (voice.status) {
                                            VoiceStatus.CREATING -> "创建中"
                                            VoiceStatus.READY -> "就绪"
                                            VoiceStatus.FAILED -> "失败"
                                        }}")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            TextButton(onClick = { menuOpen = true }) { Text("···") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("改名") },
                                    onClick = {
                                        menuOpen = false
                                        renameTarget = voice
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("删除") },
                                    onClick = {
                                        menuOpen = false
                                        scope.launch {
                                            Repos.deleteVoice(voice.id)
                                            Repos.voiceDir(voice.id).deleteRecursively()
                                        }
                                    }
                                )
                            }
                        }
                        if (voice.status == VoiceStatus.READY) {
                            TextButton(onClick = { audition(voice) }) { Text("试听一句") }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }

    errorText?.let {
        AlertDialog(
            onDismissRequest = { errorText = null },
            title = { Text("提示") },
            text = { Text(it) },
            confirmButton = { TextButton(onClick = { errorText = null }) { Text("好的") } },
        )
    }

    renameTarget?.let { voice ->
        var nameText by remember(voice.id) { mutableStateOf(voice.displayName) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("改名") },
            text = {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("声线名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        Repos.renameVoice(voice.id, nameText)
                        renameTarget = null
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("取消") } },
        )
    }

    if (extractDialog) {
        VoiceExtractDialog(
            onDismiss = { extractDialog = false },
            onDone = { extractDialog = false },
        )
    }
}

/** 提取新声线：选音频 → 显示时长 → 上传 → 等待就绪 → 试听一句（7.2 声线阶段同款流程） */
@Composable
fun VoiceExtractDialog(
    onDismiss: () -> Unit,
    onDone: (Voice) -> Unit,
) {
    var pickedPath by remember { mutableStateOf<String?>(null) }
    var durationMs by remember { mutableStateOf<Long?>(null) }
    var displayName by remember { mutableStateOf("") }
    var originName by remember { mutableStateOf("") }
    var uploading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val settings = AppRuntime.settings

    val picker = rememberAudioFilePicker { path ->
        if (path != null) {
            val d = WavUtil.durationMs(File(path))
            if (d == 0L) {
                errorText = "读不出这个文件的时长。素材需要 wav 格式（16-bit，采样率不低于 16kHz）；mp3/m4a 请先转换。"
            } else {
                pickedPath = path
                durationMs = d
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!uploading) onDismiss() },
        title = { Text("提取新声线") },
        text = {
            Column {
                Text(
                    "准备 10–20 秒、单人清晰说话、无背景音乐的 wav（16-bit，采样率不低于 16kHz）。" +
                        "不是唱歌，内容不涉及敏感词。会占用百炼的音色额度（前 1000 个免费）。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = { picker(); errorText = null }, enabled = !uploading) {
                    Text(if (pickedPath == null) "① 选择 wav 文件" else "重新选择")
                }
                pickedPath?.let {
                    Spacer(Modifier.height(6.dp))
                    val d = durationMs ?: 0
                    Text(
                        "时长 ${d / 1000} 秒" + when {
                            d < 10_000 -> "（不足 10 秒，无法创建）"
                            d > 60_000 -> "（超过 60 秒上限，请裁剪）"
                            else -> "（合适）"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text("② 声线名称（如：女主·清冷）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = originName,
                        onValueChange = { originName = it },
                        label = { Text("③ 来自哪位声优或角色（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (uploading) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.height(16.dp), strokeWidth = 2.dp)
                        Text("  $statusText", style = MaterialTheme.typography.bodySmall)
                    }
                }
                errorText?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (getPlatform().name.startsWith("Java")) {
                    Text(
                        "注意：Key 保存在本应用数据目录，此电脑上的其他程序可能读取。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val path = pickedPath
                    if (path == null || displayName.isBlank()) return@Button
                    val d = durationMs ?: 0
                    if (d < 10_000 || d > 60_000) {
                        errorText = "音频时长需在 10–60 秒之间"
                        return@Button
                    }
                    val client = AppRuntime.client()
                    if (client == null) {
                        errorText = "API Key 未配置，请先完成接入向导"
                        return@Button
                    }
                    uploading = true
                    errorText = null
                    statusText = "正在上传并创建音色…"
                    scope.launch {
                        try {
                            val bytes = File(path).readBytes()
                            val dataUri = "data:audio/wav;base64," + Base64.getEncoder().encodeToString(bytes)
                            val providerVoiceId = client.createVoice(
                                targetModel = settings.ttsModel,
                                audio = dataUri,
                            )
                            statusText = "等待部署就绪（最长 60 秒）…"
                            val ready = client.waitVoiceReady(providerVoiceId)
                            val voice = Voice(
                                id = "voice_${nowMs()}",
                                profileId = Repos.currentProfileId,
                                displayName = displayName,
                                originName = originName,
                                targetModel = settings.ttsModel,
                                providerVoiceId = providerVoiceId,
                                referenceAudioPath = path,
                                status = if (ready) VoiceStatus.READY else VoiceStatus.CREATING,
                                createdAt = nowMs(),
                            )
                            Repos.saveVoice(voice)
                            onDone(voice)
                        } catch (e: BailianException) {
                            errorText = e.message
                            uploading = false
                        } catch (e: Throwable) {
                            errorText = "创建失败：${e.message}"
                            uploading = false
                        }
                    }
                },
                enabled = pickedPath != null && displayName.isNotBlank() && !uploading,
            ) {
                Text("④ 上传提取")
            }
        },
        dismissButton = {
            TextButton(onClick = { if (!uploading) onDismiss() }) { Text("关闭") }
        },
    )
}
