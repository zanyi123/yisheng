package com.yisheng.app.platform

import java.io.File
import java.util.Base64

/**
 * 桌面实现：存应用数据目录的文件（Base64 遮蔽，非加密）。
 * 开发文档 4.4：界面上要提示"此电脑上的其他程序可能读取"。
 */
actual object SecretStore {

    private val secretFile: File get() = File(appDataDir(), "secret.key")

    actual fun saveApiKey(key: String) {
        secretFile.parentFile?.mkdirs()
        secretFile.writeText(
            Base64.getEncoder().encodeToString(key.toByteArray(Charsets.UTF_8))
        )
    }

    actual fun loadApiKey(): String? {
        if (!secretFile.isFile) return null
        return try {
            String(Base64.getDecoder().decode(secretFile.readText().trim()), Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }

    actual fun clearApiKey() {
        secretFile.delete()
    }

    actual fun hasApiKey(): Boolean = loadApiKey()?.isNotBlank() == true
}
