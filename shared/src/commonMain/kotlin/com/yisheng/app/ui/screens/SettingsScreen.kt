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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yisheng.app.AppRuntime
import com.yisheng.app.core.update.UpdateManager
import com.yisheng.app.getPlatform
import com.yisheng.app.platform.SecretStore
import com.yisheng.app.platform.openUrl
import com.yisheng.app.ui.AppTopBar
import java.io.File

/** 设置页（开发文档 7） */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onReWizard: () -> Unit,
) {
    val settings = AppRuntime.settings
    val usageFee = androidx.compose.runtime.produceState<Triple<Int, Long, Long>?>(null) {
        val records = com.yisheng.app.core.store.Repos.usageRecords()
        value = Triple(
            records.sumOf { it.characters },
            records.sumOf { it.inputTokens },
            records.sumOf { it.outputTokens },
        )
    }.value
    var changeKeyDialog by remember { mutableStateOf(false) }
    var aboutDialog by remember { mutableStateOf(false) }
    var clearConfirm by remember { mutableStateOf(false) }
    var llmModel by remember { mutableStateOf(settings.llmModel) }
    val isDesktop = getPlatform().name.startsWith("Java")

    fun update(transform: (com.yisheng.app.core.model.Settings) -> com.yisheng.app.core.model.Settings) {
        AppRuntime.saveSettings(transform(AppRuntime.settings))
    }

    Column(Modifier.fillMaxSize()) {
        AppTopBar(title = "设置", onBack = onBack)

        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            SectionTitle("接入")
            Text("API Key：${if (SecretStore.hasApiKey(com.yisheng.app.core.store.Repos.currentProfileId)) "已保存 ✓" else "未配置"}")
            if (isDesktop) {
                Text(
                    "桌面端 Key 保存在应用数据目录，此电脑上的其他程序可能读取。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { changeKeyDialog = true }) { Text("换 Key") }
                TextButton(onClick = onReWizard) { Text("重新走向导") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionTitle("档案")
            var profiles by remember { mutableStateOf<List<com.yisheng.app.core.model.Profile>>(emptyList()) }
            val scope2 = androidx.compose.runtime.rememberCoroutineScope()
            androidx.compose.runtime.LaunchedEffect(AppRuntime.booksVersion.collectAsState().value) {
                profiles = com.yisheng.app.core.store.Repos.allProfiles()
            }
            var newProfileDialog by remember { mutableStateOf(false) }
            var pinDialog by remember { mutableStateOf(false) }
            var switchConfirm by remember { mutableStateOf<com.yisheng.app.core.model.Profile?>(null) }
            var switchPinInput by remember { mutableStateOf("") }
            var profileError by remember { mutableStateOf<String?>(null) }
            for (p in profiles) {
                val isCurrent = p.id == com.yisheng.app.core.store.Repos.currentProfileId
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = p.name + (if (isCurrent) "（当前）" else "") + (if (p.pinHash.isNotBlank()) " 🔒" else ""),
                        modifier = Modifier.weight(1f),
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    if (!isCurrent) {
                        TextButton(onClick = {
                            if (p.pinHash.isNotBlank()) { switchConfirm = p; switchPinInput = "" }
                            else scope2.launch {
                                try { AppRuntime.switchProfile(p.id) } catch (e: Throwable) { profileError = e.message }
                            }
                        }) { Text("切换") }
                        TextButton(onClick = {
                            scope2.launch {
                                try {
                                    com.yisheng.app.core.store.Repos.deleteOtherProfile(p.id)
                                    profiles = com.yisheng.app.core.store.Repos.allProfiles()
                                } catch (e: Throwable) { profileError = e.message }
                            }
                        }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { newProfileDialog = true }) { Text("+ 新建档案") }
                TextButton(onClick = { pinDialog = true }) {
                    Text(if (profiles.firstOrNull { it.id == com.yisheng.app.core.store.Repos.currentProfileId }?.pinHash?.isNotBlank() == true) "取消当前档案密码" else "当前档案设密码")
                }
            }
            profileError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            if (newProfileDialog) {
                var nameText by remember { mutableStateOf("") }
                var pinText by remember { mutableStateOf("") }
                AlertDialog(
                    onDismissRequest = { newProfileDialog = false },
                    title = { Text("新建档案") },
                    text = {
                        Column {
                            OutlinedTextField(
                                value = nameText, onValueChange = { nameText = it },
                                label = { Text("档案名（如：张三的配音）") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = pinText, onValueChange = { pinText = it },
                                label = { Text("密码（可选，留空不设）") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            scope2.launch {
                                com.yisheng.app.core.store.Repos.createProfile(nameText, pinText)
                                AppRuntime.booksVersion.value++
                                newProfileDialog = false
                                profiles = com.yisheng.app.core.store.Repos.allProfiles()
                            }
                        }) { Text("创建") }
                    },
                    dismissButton = { TextButton(onClick = { newProfileDialog = false }) { Text("取消") } },
                )
            }
            switchConfirm?.let { target ->
                AlertDialog(
                    onDismissRequest = { switchConfirm = null },
                    title = { Text("输入「" + target.name + "」的密码") },
                    text = {
                        OutlinedTextField(
                            value = switchPinInput, onValueChange = { switchPinInput = it },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            scope2.launch {
                                try {
                                    AppRuntime.switchProfile(target.id)
                                    switchConfirm = null
                                } catch (e: Throwable) { profileError = "密码不对" }
                            }
                        }) { Text("切换") }
                    },
                    dismissButton = { TextButton(onClick = { switchConfirm = null }) { Text("取消") } },
                )
            }
            if (pinDialog) {
                var pinText by remember { mutableStateOf("") }
                AlertDialog(
                    onDismissRequest = { pinDialog = false },
                    title = { Text("当前档案密码") },
                    text = {
                        OutlinedTextField(
                            value = pinText, onValueChange = { pinText = it },
                            label = { Text("新密码（留空 = 取消密码）") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            scope2.launch {
                                com.yisheng.app.core.store.Repos.setProfilePin(com.yisheng.app.core.store.Repos.currentProfileId, pinText)
                                pinDialog = false
                                profiles = com.yisheng.app.core.store.Repos.allProfiles()
                            }
                        }) { Text("保存") }
                    },
                    dismissButton = { TextButton(onClick = { pinDialog = false }) { Text("取消") } },
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionTitle("模型")
            Text("合成模型（TTS）", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(
                    onClick = { update { it.copy(ttsModel = "qwen-audio-3.1-tts-flash") } },
                    label = {
                        Text(
                            (if (settings.ttsModel.startsWith("qwen-audio")) "● " else "") +
                                "qwen-audio-3.1-tts-flash"
                        )
                    }
                )
                AssistChip(
                    onClick = { update { it.copy(ttsModel = "cosyvoice-v3.5-flash") } },
                    label = {
                        Text(
                            (if (settings.ttsModel.startsWith("cosyvoice")) "● " else "") +
                                "cosyvoice-v3.5-flash"
                        )
                    }
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = llmModel,
                onValueChange = { llmModel = it },
                label = { Text("大语言模型（M2 标注用）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = { update { it.copy(llmModel = llmModel) } }) {
                Text("保存大语言模型")
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionTitle("朗读停顿")
            Text("片段之间：${settings.gapAfterSegmentMs} 毫秒（默认 350）")
            Slider(
                value = settings.gapAfterSegmentMs.toFloat(),
                onValueChange = { update { s -> s.copy(gapAfterSegmentMs = it.toInt()) } },
                valueRange = 0f..2000f,
            )
            Text("段落之间：${settings.gapAfterParagraphMs} 毫秒（默认 900）")
            Slider(
                value = settings.gapAfterParagraphMs.toFloat(),
                onValueChange = { update { s -> s.copy(gapAfterParagraphMs = it.toInt()) } },
                valueRange = 0f..3000f,
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionTitle("在线下载")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = settings.onlineDownloadEnabled,
                    onCheckedChange = { update { s -> s.copy(onlineDownloadEnabled = it) } },
                )
                Text("  启用哔哩轻小说在线下载（关闭后只能导入 TXT）")
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionTitle("费用记录（本档案累计）")
            val feeText = if (usageFee == null) "统计中…" else {
                val (chars, tin, tout) = usageFee
                "约 $chars 字；输入 token $tin / 输出 token $tout"
            }
            Text(feeText, style = MaterialTheme.typography.bodySmall)
            val cost = androidx.compose.runtime.produceState(0.0) {
                value = com.yisheng.app.core.store.Repos.estimateCost()
            }.value
            Text(
                "估算费用 ≈ %.2f 元（未扣免费额度；额度以百炼控制台为准）".format(cost),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "额度以百炼控制台为准；免费额度/用完即停请到控制台操作。",
                style = MaterialTheme.typography.bodySmall,
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionTitle("存储")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { clearConfirm = true }) { Text("清理音频缓存") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionTitle("版本与更新")
            val updateState by UpdateManager.state.collectAsState()
            Text(
                "当前版本 v" + UpdateManager.VERSION_NAME + "（" + UpdateManager.VERSION_CODE + "）",
                style = MaterialTheme.typography.bodySmall,
            )
            when (val s = updateState) {
                is UpdateManager.State.Checking ->
                    Text("检查更新中…", style = MaterialTheme.typography.bodySmall)
                is UpdateManager.State.UpToDate ->
                    Text("已是最新版本", style = MaterialTheme.typography.bodySmall)
                is UpdateManager.State.Available -> {
                    Text("发现新版本 v" + s.info.versionName, style = MaterialTheme.typography.bodyMedium)
                    if (s.info.notes.isNotBlank()) {
                        Text(s.info.notes, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { UpdateManager.startDownload() }) { Text("立即更新") }
                    }
                }
                is UpdateManager.State.Downloading -> {
                    Text(
                        "下载中 ${(s.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                }
                is UpdateManager.State.Failed ->
                    Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                is UpdateManager.State.Idle -> {}
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { scope2.launch { UpdateManager.check(false) } }) { Text("检查更新") }
                TextButton(onClick = { openUrl(UpdateManager.RELEASE_PAGE_URL) }) { Text("发布页") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionTitle("关于")
            TextButton(onClick = { aboutDialog = true }) { Text("开源许可") }
            Text(
                "易声 · 把轻小说按角色配上动画声优音色朗读 · 个人使用",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(40.dp))
        }
    }

    if (changeKeyDialog) {
        var newKey by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { changeKeyDialog = false },
            title = { Text("更换 API Key") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newKey,
                        onValueChange = { newKey = it.trim() },
                        label = { Text("新的 Key") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newKey.isNotBlank()) {
                        SecretStore.saveApiKey(com.yisheng.app.core.store.Repos.currentProfileId, newKey)
                    }
                    changeKeyDialog = false
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { changeKeyDialog = false }) { Text("取消") }
            },
        )
    }

    if (clearConfirm) {
        AlertDialog(
            onDismissRequest = { clearConfirm = false },
            title = { Text("清理音频缓存") },
            text = {
                Text(
                    "删除已合成的音频文件（不删标注/锁定状态，重新合成时会重新计费）。确定？"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    File(com.yisheng.app.platform.appSubDir("profiles", com.yisheng.app.core.store.Repos.currentProfileId, "audio"))
                        .deleteRecursively()
                    clearConfirm = false
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { clearConfirm = false }) { Text("取消") }
            },
        )
    }

    if (aboutDialog) {
        AlertDialog(
            onDismissRequest = { aboutDialog = false },
            title = { Text("开源许可") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "本应用使用了以下开源项目，在此致谢：\n\n" +
                            "bili_novel_packer（MIT）\n" +
                            "Copyright (c) 2020 montaro2017\n" +
                            "下载器解析逻辑移植自该项目。\n\n" +
                            "KSoup（MIT）fleeksoft — HTML 解析\n\n" +
                            "Ktor（Apache-2.0）JetBrains — 网络客户端\n\n" +
                            "kotlinx.serialization / coroutines（Apache-2.0）\n\n" +
                            "Compose Multiplatform / Material 3（Apache-2.0）\n\n" +
                            "OkHttp（Apache-2.0）Square\n\n" +
                            "AndroidX Media3（Apache-2.0）\n\n" +
                            "Coil（Apache-2.0）\n\n" +
                            "以上许可声明同时适用于其包含的代码。"
                    )
                }
            },
            confirmButton = { TextButton(onClick = { aboutDialog = false }) { Text("关闭") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(4.dp))
}
