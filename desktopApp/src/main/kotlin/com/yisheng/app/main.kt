package com.yisheng.app

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.yisheng.app.platform.initAppStorage
import com.yisheng.app.ui.App
import java.io.File

fun main() = application {
    // 应用数据目录：Windows 用 %APPDATA%\YiSheng，其他系统用 ~/.yisheng（开发文档 4.4）
    val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
        ?.let { File(it, "YiSheng") }
        ?: File(System.getProperty("user.home"), ".yisheng")
    initAppStorage(appData.path)
    com.yisheng.app.core.db.initDatabaseProvider(appData.path)

    Window(
        onCloseRequest = ::exitApplication,
        title = "易声",
    ) {
        App()
    }
}
