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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.yisheng.app.core.store.loadVoices
import com.yisheng.app.core.store.saveVoices
import com.yisheng.app.core.store.voiceDir
import com.yisheng.app.getPlatform
import com.yisheng.app.platform.AudioPlayer
import com.yisheng.app.platform.AudioQueueItem
import com.yisheng.app.platform.nowMs
import com.yisheng.app.ui.AppTopBar
import com.yisheng.app.ui.rememberAudioFilePicker
import kotlinx.coroutines.launch
import java.io.File
import java.util.Base64

/** 音色页：列表 + 创建流程（选音频 → 显示时长 → 上传 → 等待就绪 → 试听）（开发文档 7） */
@Composable
fun VoiceScreen(onBack: () -> Unit) {
    var voices by remember { mutableStateOf(loadVoices()) }
    var createDialog by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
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
                val file = File(voiceDir("_audition"), "audition_${nowMs()}.wav")
                file.writeBytes(result.audio)
                val player = AudioPlayer()
                player.load(listOf(AudioQueueItem(0, file.path, 0)), 0)
                player.play()
            } catch (e: Throwable) {
                errorText = "试听失败：${e.message}"
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        AppTopBar(title = "音色", onBack = onBack)

        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Spacer(Modifier.height(8.dp))
                Text(
                    "音色绑定创建时的合成模型，不能跨模型使用。换合成模型后需要用同一段素材重新创建。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(4.dp))
                Button(onClick = { createDialog = true }) { Text("新建音色") }
                Spacer(Modifier.height(8.dp))
            }
            items(voices) { voice ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(voice.displayName, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "模型：${voice.targetModel} · 状态：${statusText(voice.status)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (voice.status == VoiceStatus.READY) {
                            TextButton(onClick = { audition(voice) }) {
                                Text("试听一句")
                            }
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

    if (createDialog) {
        CreateVoiceDialog(
            onDismiss = { createDialog = false },
            onCreated = {
                voices = loadVoices()
                createDialog = false
            },
        )
    }
}

private fun statusText(status: VoiceStatus): String = when (status) {
    VoiceStatus.CREATING -> "创建中"
    VoiceStatus.READY -> "就绪"
    VoiceStatus.FAILED -> "失败"
}

@Composable
private fun CreateVoiceDialog(
    onDismiss: () -> Unit,
    onCreated: (Voice) -> Unit,
) {
    var pickedPath by remember { mutableStateOf<String?>(null) }
    var durationMs by remember { mutableStateOf<Long?>(null) }
    var displayName by remember { mutableStateOf("") }
    var uploading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val settings = AppRuntime.settings

    val picker = rememberAudioFilePicker { path ->
        if (path != null) {
            val d = WavUtil.durationMs(File(path))
            if (d == 0L) {
                errorText = "读不出这个文件的时长。素材需要 wav 格式（16-bit）；mp3/m4a 请先转换。"
            } else {
                pickedPath = path
                durationMs = d
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!uploading) onDismiss() },
        title = { Text("新建音色") },
        text = {
            Column {
                Text(
                    "准备 10–20 秒、单人清晰说话、无背景音乐的 wav（16-bit，采样率不低于 16kHz）。不是唱歌，内容不涉及敏感词。",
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
                        label = { Text("② 音色名字（如：女主·清冷）") },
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
                            val dataUri = "data:audio/wav;base64," +
                                Base64.getEncoder().encodeToString(bytes)
                            statusText = "创建中…"
                            val providerVoiceId = client.createVoice(
                                targetModel = settings.ttsModel,
                                audio = dataUri,
                            )
                            statusText = "等待部署就绪（最长 60 秒）…"
                            val ready = client.waitVoiceReady(providerVoiceId)
                            val voice = Voice(
                                id = "voice_${nowMs()}",
                                displayName = displayName,
                                targetModel = settings.ttsModel,
                                providerVoiceId = providerVoiceId,
                                referenceAudioPath = path,
                                status = if (ready) VoiceStatus.READY else VoiceStatus.CREATING,
                                createdAt = nowMs(),
                            )
                            saveVoices(loadVoices() + voice)
                            if (AppRuntime.settings.narrationVoiceId.isBlank()) {
                                AppRuntime.saveSettings(
                                    AppRuntime.settings.copy(narrationVoiceId = voice.id)
                                )
                            }
                            onCreated(voice)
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
                Text("③ 上传创建")
            }
        },
        dismissButton = {
            TextButton(onClick = { if (!uploading) onDismiss() }) { Text("关闭") }
        },
    )
}
