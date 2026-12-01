package com.yisheng.app.platform

import java.awt.Desktop
import java.io.File
import java.net.URI

private lateinit var baseDirPath: String

actual fun initAppStorage(baseDir: String) {
    File(baseDir).mkdirs()
    baseDirPath = baseDir
}

actual fun appDataDir(): String {
    check(::baseDirPath.isInitialized) { "AppStorage 未初始化（应在 main 里调用 initAppStorage）" }
    return baseDirPath
}

actual fun appSubDir(vararg parts: String): String =
    File(appDataDir(), parts.joinToString("/")).path

actual fun openUrl(url: String) {
    try {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(URI(url))
            return
        }
    } catch (_: Throwable) {
    }
    // 兜底：让系统自己挑默认浏览器
    val os = System.getProperty("os.name").lowercase()
    val cmd = when {
        os.contains("win") -> arrayOf("cmd", "/c", "start", "", url)
        os.contains("mac") -> arrayOf("open", url)
        else -> arrayOf("xdg-open", url)
    }
    Runtime.getRuntime().exec(cmd)
}
