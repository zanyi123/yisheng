package com.yisheng.app.platform

import java.io.File

private lateinit var baseDirPath: String

actual fun initAppStorage(baseDir: String) {
    File(baseDir).mkdirs()
    baseDirPath = baseDir
}

actual fun appDataDir(): String {
    check(::baseDirPath.isInitialized) { "AppStorage 未初始化（应在 App 启动时调用 initAppStorage）" }
    return baseDirPath
}

actual fun appSubDir(vararg parts: String): String =
    File(appDataDir(), parts.joinToString("/")).path
