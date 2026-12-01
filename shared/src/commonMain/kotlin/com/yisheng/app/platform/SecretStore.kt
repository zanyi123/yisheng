package com.yisheng.app.platform

/**
 * API Key 的本机安全存储（开发文档 4.4）。
 * Android：Android Keystore 生成 AES 密钥加密后存文件。
 * 桌面：存应用数据目录文件（界面上提示"此电脑上的其他程序可能读取"）。
 */
expect object SecretStore {
    fun saveApiKey(key: String)
    fun loadApiKey(): String?
    fun clearApiKey()
    fun hasApiKey(): Boolean
}
