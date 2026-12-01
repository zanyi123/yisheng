package com.yisheng.app.platform

import java.io.File
import java.util.Base64

/**
 * 桌面实现：按档案存应用数据目录的文件（Base64 遮蔽，非加密）。
 * 开发文档 4.4：界面上要提示"此电脑上的其他程序可能读取"。
 */
actual object SecretStore {

    private fun secretFile(profileId: String): File =
        File(appSubDir("profiles", profileId), "secret.key")

    actual fun saveApiKey(profileId: String, key: String) {
        val f = secretFile(profileId)
        f.parentFile?.mkdirs()
        f.writeText(Base64.getEncoder().encodeToString(key.toByteArray(Charsets.UTF_8)))
    }

    actual fun loadApiKey(profileId: String): String? {
        val f = secretFile(profileId)
        if (!f.isFile) return null
        return try {
            String(Base64.getDecoder().decode(f.readText().trim()), Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }

    actual fun clearApiKey(profileId: String) {
        secretFile(profileId).delete()
    }

    actual fun hasApiKey(profileId: String): Boolean =
        loadApiKey(profileId)?.isNotBlank() == true
}
