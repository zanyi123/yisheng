package com.yisheng.app.platform

/**
 * 下载更新包并"交给用户"（D20 应用内更新）：
 * Android → 下载 APK 到应用外部目录并拉起系统安装器；
 * 桌面 → 下载压缩包到 Downloads 并打开所在文件夹（用户自行解压替换）。
 * 返回落盘路径；下载失败抛异常由调用方转成 Failed 状态。
 */
expect suspend fun downloadAndOfferUpdate(apkUrl: String, desktopUrl: String, onProgress: (Float) -> Unit): String
