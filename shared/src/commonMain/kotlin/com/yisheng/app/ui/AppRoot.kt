package com.yisheng.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material3.lightColorScheme
import com.yisheng.app.AppRuntime
import com.yisheng.app.ui.screens.AudioLibraryScreen
import com.yisheng.app.ui.screens.PlayerScreen
import com.yisheng.app.ui.screens.SettingsScreen
import com.yisheng.app.ui.screens.TextLibraryScreen
import com.yisheng.app.ui.screens.VoiceLibraryScreen
import com.yisheng.app.ui.screens.WizardScreen
import com.yisheng.app.ui.workbench.WorkbenchScreen

/** 路由 */
sealed interface Screen {
    data object TextLibrary : Screen
    data object AudioLibrary : Screen
    data object VoiceLibrary : Screen
    data object Settings : Screen
    data class Wizard(val fromSettings: Boolean = false) : Screen
    data class Workbench(val workId: String, val chapterId: String?) : Screen
    data class Player(val workId: String, val chapterId: String?) : Screen
}

/** 四个入口（开发文档 7.1） */
private enum class Entry(val label: String) {
    TEXT_LIBRARY("文本库"),
    AUDIO_LIBRARY("配音库"),
    VOICE_LIBRARY("声线库"),
    SETTINGS("设置"),
}

@Composable
fun App() {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Color(0xFF6750A4),
            secondary = Color(0xFF625B71),
            tertiary = Color(0xFF7D5260),
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val ready by AppRuntime.ready.collectAsState()
            val pinLocked by AppRuntime.pinLocked.collectAsState()
            LaunchedEffect(Unit) { AppRuntime.init() }
            // 启动静默检查更新（D20）；失败不打扰，发现新版由 UpdateDialog 提示
            LaunchedEffect(ready) {
                if (ready) com.yisheng.app.core.update.UpdateManager.check(silent = true)
            }
            if (!ready) {
                Box(Modifier.fillMaxSize()) {}
            } else if (pinLocked) {
                PinGate()
            } else {
                RootNav()
            }
            UpdateDialog()
        }
    }
}

/** 发现新版时的更新提示（只在启动静默检查后弹；手动检查的结果在设置页内联显示） */
@Composable
private fun UpdateDialog() {
    val state by com.yisheng.app.core.update.UpdateManager.state.collectAsState()
    var dismissed by remember { mutableStateOf(false) }
    if (dismissed) return
    when (val s = state) {
        is com.yisheng.app.core.update.UpdateManager.State.Available -> {
            if (com.yisheng.app.core.update.UpdateManager.lastCheckWasSilent) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { dismissed = true },
                    title = { Text("发现新版本 v" + s.info.versionName) },
                    text = {
                        Column {
                            if (s.info.notes.isNotBlank()) Text(s.info.notes)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "当前 v" + com.yisheng.app.core.update.UpdateManager.VERSION_NAME,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            com.yisheng.app.core.update.UpdateManager.startDownload()
                        }) { Text("立即更新") }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { dismissed = true }) { Text("暂不") }
                    },
                )
            }
        }
        is com.yisheng.app.core.update.UpdateManager.State.Downloading -> {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = {},
                title = { Text("正在下载更新") },
                text = {
                    Column {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { s.progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("已下载 ${(s.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {},
            )
        }
        else -> {}
    }
}

/** 启动密码门（M2 完成标准 7：当前档案设了密码就先输密码） */
@Composable
private fun PinGate() {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("输入密码解锁", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(16.dp))
        androidx.compose.material3.OutlinedTextField(
            value = pin,
            onValueChange = { pin = it },
            label = { Text("密码") },
            singleLine = true,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            isError = error != null,
            modifier = Modifier.fillMaxWidth(),
        )
        if (error != null) {
            Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(12.dp))
        androidx.compose.material3.Button(
            onClick = {
                scope.launch {
                    if (!AppRuntime.verifyPin(pin)) error = "密码不对"
                    else pin = ""
                }
            },
            enabled = pin.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("解锁") }
    }
}

@Composable
private fun RootNav() {
    LaunchedEffect(Unit) {
        // 未完成向导（或没有 Key）时先走向导
        if (!AppRuntime.settings.wizardDone || !AppRuntime.hasKey()) {
            backStackHolder.stack.add(Screen.Wizard(fromSettings = false))
        }
    }
    val backStack = backStackHolder.stack
    val current = backStack.lastOrNull() ?: Screen.TextLibrary

    // 手机用底部标签栏，桌面用左侧导航栏（7.1）——按窗口宽度自适应
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 700.dp
        val body: @Composable () -> Unit = {
            Crossfade(targetState = current, label = "nav") { screen ->
                when (screen) {
                    Screen.TextLibrary -> TextLibraryScreen(
                        onOpenWorkbench = { workId, chapterId -> backStack.add(Screen.Workbench(workId, chapterId)) },
                    )

                    Screen.AudioLibrary -> AudioLibraryScreen(
                        onOpenPlayer = { workId, chapterId -> backStack.add(Screen.Player(workId, chapterId)) },
                        onBackToWorkbench = { workId, chapterId -> backStack.add(Screen.Workbench(workId, chapterId)) },
                    )

                    Screen.VoiceLibrary -> VoiceLibraryScreen()

                    Screen.Settings -> SettingsScreen(
                        onBack = { backStack.removeLastOrNull() },
                        onReWizard = { backStack.add(Screen.Wizard(fromSettings = true)) },
                    )

                    is Screen.Wizard -> WizardScreen(onDone = {
                        if (screen.fromSettings) backStack.removeLastOrNull() else {
                            backStack.clear(); backStack.add(Screen.TextLibrary)
                        }
                    })

                    is Screen.Workbench -> WorkbenchScreen(
                        workId = screen.workId,
                        initialChapterId = screen.chapterId,
                        onBack = { backStack.removeLastOrNull() },
                        onOpenPlayer = { chapterId -> backStack.add(Screen.Player(screen.workId, chapterId)) },
                    )

                    is Screen.Player -> PlayerScreen(
                        workId = screen.workId,
                        chapterId = screen.chapterId,
                        onBack = { backStack.removeLastOrNull() },
                    )
                }
            }
        }

        if (isWide) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail {
                    for (entry in Entry.entries) {
                        NavigationRailItem(
                            selected = current::class.simpleName == entryRouteClass(entry),
                            onClick = { switchTo(backStack, entry) },
                            icon = { Text(entry.label.take(1)) },
                            label = { Text(entry.label) },
                        )
                    }
                }
                Box(Modifier.weight(1f)) { body() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { body() }
                NavigationBar {
                    for (entry in Entry.entries) {
                        NavigationBarItem(
                            selected = current::class.simpleName == entryRouteClass(entry),
                            onClick = { switchTo(backStack, entry) },
                            icon = { Text(entry.label.take(1)) },
                            label = { Text(entry.label) },
                        )
                    }
                }
            }
        }
    }
}

private fun entryRouteClass(entry: Entry): String = when (entry) {
    Entry.TEXT_LIBRARY -> "TextLibrary"
    Entry.AUDIO_LIBRARY -> "AudioLibrary"
    Entry.VOICE_LIBRARY -> "VoiceLibrary"
    Entry.SETTINGS -> "Settings"
}

private fun switchTo(backStack: MutableList<Screen>, entry: Entry) {
    // 清掉非入口页，回到对应入口（重复点当前入口=回到该入口根部）
    backStack.removeAll { it !is Screen.TextLibrary && it !is Screen.AudioLibrary && it !is Screen.VoiceLibrary && it !is Screen.Settings }
    val target: Screen = when (entry) {
        Entry.TEXT_LIBRARY -> Screen.TextLibrary
        Entry.AUDIO_LIBRARY -> Screen.AudioLibrary
        Entry.VOICE_LIBRARY -> Screen.VoiceLibrary
        Entry.SETTINGS -> Screen.Settings
    }
    if (backStack.lastOrNull() != target) backStack.add(target)
}

/** 导航栈放在对象里，避免在 Crossfade 重建时丢失 */
internal object backStackHolder {
    val stack = mutableStateListOf<Screen>(Screen.TextLibrary)
}
