package com.yisheng.app.platform

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android 实现：Android Keystore 里生成不可导出的 AES-256 密钥，
 * 用它加密 API Key 后按档案存进应用数据目录。
 */
actual object SecretStore {

    private const val KEY_ALIAS = "yisheng_api_key_key"
    private const val TRANSFORM = "AES/GCM/NoPadding"

    private fun secretFile(profileId: String): File =
        File(appSubDir("profiles", profileId), "secret.key")

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    actual fun saveApiKey(profileId: String, key: String) {
        val f = secretFile(profileId)
        f.parentFile?.mkdirs()
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(key.toByteArray(Charsets.UTF_8))
        val payload = ByteArray(1 + iv.size + encrypted.size)
        payload[0] = iv.size.toByte()
        iv.copyInto(payload, 1)
        encrypted.copyInto(payload, 1 + iv.size)
        f.writeBytes(payload)
    }

    actual fun loadApiKey(profileId: String): String? {
        val f = secretFile(profileId)
        if (!f.isFile) return null
        return try {
            val payload = f.readBytes()
            val ivSize = payload[0].toInt()
            val iv = payload.copyOfRange(1, 1 + ivSize)
            val encrypted = payload.copyOfRange(1 + ivSize, payload.size)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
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
