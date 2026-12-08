package com.yisheng.app.platform

import com.yisheng.app.core.update.downloadToFile
import java.io.File

actual suspend fun downloadAndOfferUpdate(apkUrl: String, desktopUrl: String, onProgress: (Float) -> Unit): String {
    val downloads = File(System.getProperty("user.home"), "Downloads").takeIf { it.isDirectory }
        ?: File(appSubDir())
    val name = desktopUrl.substringAfterLast('/').ifBlank { "yisheng-update.zip" }
    val dest = File(downloads, name)
    downloadToFile(desktopUrl, dest, onProgress)
    java.awt.Desktop.getDesktop().open(dest.parentFile) // 打开下载文件夹，用户自行解压替换
    return dest.path
}
