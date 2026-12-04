package com.yisheng.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.yisheng.app.AppRuntime
import com.yisheng.app.core.bailian.BailianClient
import com.yisheng.app.getPlatform
import com.yisheng.app.platform.SecretStore
import com.yisheng.app.core.store.Repos
import com.yisheng.app.platform.openUrl
import com.yisheng.app.ui.AppTopBar
import com.yisheng.app.ui.rememberTextFilePicker
import kotlinx.coroutines.launch

private data class WizardStep(val title: String, val desc: String, val url: String)

private val STEPS = listOf(
    WizardStep(
        "① 实名认证",
        "不实名不发免费额度。",
        "https://myaccount.console.aliyun.com/cert-info"
    ),
    WizardStep(
        "② 开通百炼",
        "用阿里云主账号登录后自动开通并发免费额度。",
        "https://bailian.console.aliyun.com/"
    ),
    WizardStep(
        "③ 创建 API Key",
        "Key 只在创建成功时完整显示一次，马上复制保存。权限建议选「自定义」，只勾要用的模型。",
        "https://bailian.console.aliyun.com/cn-beijing/model/settings/api-key"
    ),
    WizardStep(
        "④ 免费额度用完即停（可选）",
        "防止意外扣费。开关默认关闭，只能在电脑上操作。",
        "https://bailian.console.aliyun.com/cn-beijing/costing-balance/free-quota"
    ),
)

/** 接入向导（开发文档 7：每步一个按钮打开官方页面，最后粘贴 Key 立即验证） */
@Composable
fun WizardScreen(onDone: () -> Unit) {
    var keyText by remember { mutableStateOf("") }
    var validating by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val isDesktop = getPlatform().name.startsWith("Java")

    Column(Modifier.fillMaxSize()) {
        AppTopBar("接入向导")

        LazyColumn(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Spacer(Modifier.height(8.dp))
                Text(
                    "欢迎使用易声。只需配置一次你自己的阿里云百炼 Key，之后建音色、合成全部在 App 内完成。每个用户用自己的账号付费。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
            }
            items(STEPS) { step ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(step.title, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(step.desc, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { openUrl(step.url) }) {
                            Text("打开官方页面")
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                Text("⑤ 粘贴 Key 并验证", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    "App 会用系统音色合成一句 10 字测试语来验证 Key（约几厘钱）。",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (isDesktop) {
                    Text(
                        "提示：Key 保存在本应用数据目录，此电脑上的其他程序可能读取。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = keyText,
                    onValueChange = { keyText = it.trim() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                errorText?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        validating = true
                        errorText = null
                        scope.launch {
                            try {
                                val client = BailianClient(keyText, AppRuntime.settings.baseUrl)
                                client.validateKey()
                                SecretStore.saveApiKey(com.yisheng.app.core.store.Repos.currentProfileId, keyText)
                                AppRuntime.saveSettings(AppRuntime.settings.copy(wizardDone = true))
                                client.close()
                                onDone()
                            } catch (e: Throwable) {
                                errorText = e.message ?: "验证失败"
                            } finally {
                                validating = false
                            }
                        }
                    },
                    enabled = keyText.isNotBlank() && !validating,
                ) {
                    if (validating) {
                        CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.height(0.dp))
                        Text(" 验证中…")
                    } else {
                        Text("验证并开始使用")
                    }
                }
                Spacer(Modifier.height(4.dp))
                val keyFilePicker = rememberTextFilePicker { text ->
                    if (text != null) {
                        val k = Regex("sk-[A-Za-z0-9.-]{20,}").find(text)?.value
                        if (k != null) {
                            keyText = k
                            errorText = null
                        } else {
                            errorText = "文件里没找到 sk- 开头的 Key"
                        }
                    }
                }
                TextButton(onClick = { keyFilePicker() }, enabled = !validating) {
                    Text("从 txt 文件导入 Key（免手输）")
                }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onDone, enabled = !validating) {
                    Text("先不填，随便看看")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
