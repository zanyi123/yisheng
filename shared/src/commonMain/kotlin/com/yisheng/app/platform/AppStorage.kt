package com.yisheng.app.platform

/**
 * 应用数据目录（开发文档 4.4）：Android 用 context.filesDir，
 * 桌面 Windows 用 %APPDATA%\YiSheng，其他系统用 ~/.yisheng。
 */
expect fun initAppStorage(baseDir: String)

/** 数据目录绝对路径；未 init 会抛错 */
expect fun appDataDir(): String

/** 数据目录下按 parts 逐级拼接的子目录路径（不存在时由调用方负责创建） */
expect fun appSubDir(vararg parts: String): String

/** 用系统浏览器/外部应用打开链接（接入向导的官方页面） */
expect fun openUrl(url: String)
