package com.yisheng.app.core.pipeline

import com.yisheng.app.platform.appSubDir
import java.io.File
import kotlin.math.pow

/**
 * 响度归一化（用户实测反馈：合成音频比音乐类 App 明显小声，音量拉满也只像正常说话）。
 * 实测整章均值约 -21.7 dBFS、峰值已近满幅（-0.9 dBFS）——直接加增益会削波破音，
 * 所以这里做两件事：语音主体增益抬向 -16 dBFS（接近主流音乐/播客响度），
 * 瞬态峰值用包络限幅器（快攻击/慢释放）压在 -0.8 dBFS 内。
 * 纯 Kotlin 双端共用；已够响的文件返回"无需处理"，批量迁移幂等。
 */
object LoudnessNormalizer {

    /** 语音主体响度目标（dBFS，整段 RMS） */
    private val TARGET_RMS_DB = -16.0

    /** 峰值天花板（线性 ≈ 0.912），限幅器把样本压在这以下，不削波 */
    private val CEILING = 10.0.pow(-0.8 / 20.0)

    /** 单次最大增益：防止极端安静/近静音文件被爆拉 */
    private val MAX_GAIN_DB = 12.0

    /** 差异小于此值不动（幂等；避免反复重写文件） */
    private const val SKIP_GAIN_DB = 0.5

    /**
     * 归一一个 wav 字节（16-bit PCM）。返回新 wav 与实际增益 dB；无需处理或格式不符返回 null。
     */
    fun normalize(wav: ByteArray): Pair<ByteArray, Double>? {
        val pcm = WavMerger.extractPcm(wav) ?: return null
        val sampleRate = sampleRateOf(wav) ?: return null
        val n = pcm.size / 2
        if (n == 0) return null
        val x = DoubleArray(n) {
            (((pcm[2 * it].toInt() and 0xFF) or (pcm[2 * it + 1].toInt() shl 8)).toShort().toInt()) / 32768.0
        }

        val meanSq = x.fold(0.0) { acc, v -> acc + v * v } / n
        if (meanSq <= 0.0) return null // 纯静音
        val rmsDb = 10.0 * kotlin.math.ln(meanSq) / kotlin.math.ln(10.0)
        var gainDb = TARGET_RMS_DB - rmsDb
        if (gainDb < SKIP_GAIN_DB) return null // 已够响
        gainDb = gainDb.coerceAtMost(MAX_GAIN_DB)
        val masterGain = 10.0.pow(gainDb / 20.0)

        // 静态软拐点整形：主体（|g·x| ≪ 天花板）完全线性、照常增益；
        // 过冲的瞬态峰值被 tanh 平滑压进天花板——无硬削波、无动态抽吸。
        // （逐样本限幅器在语音基音周期级别的密集峰上释放不过来，主体抬不响，故不用）
        for (i in 0 until n) {
            x[i] = CEILING * kotlin.math.tanh(masterGain * x[i] / CEILING)
        }

        val out = ByteArray(pcm.size)
        for (i in 0 until n) {
            val s = (x[i] * 32767.0).toInt().coerceIn(-32768, 32767)
            out[2 * i] = (s and 0xFF).toByte()
            out[2 * i + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return WavMerger.makeWav(out, sampleRate) to gainDb
    }

    /** 原地归一一个 wav 文件；返回实际增益 dB（0 = 没动/失败，失败不影响原文件内容语义） */
    fun normalizeInPlace(file: File): Double {
        return try {
            val bytes = file.readBytes()
            val (newWav, gainDb) = normalize(bytes) ?: return 0.0
            file.writeBytes(newWav)
            gainDb
        } catch (_: Throwable) {
            0.0
        }
    }

    /**
     * 存量音频一次性迁移（AppRuntime.init 后台调用）：归一所有已合成段音频。
     * 标记文件防重复；重复执行幂等（已处理的文件 normalize 返回 null 直接跳过）。
     * 返回实际改写的文件数。
     */
    fun migrateExistingAudio(): Int {
        val marker = File(appSubDir(), "loudness_migrated_v1")
        if (marker.isFile) return 0
        var changed = 0
        val root = File(appSubDir("profiles"))
        if (root.isDirectory) {
            root.walkTopDown()
                .filter { it.isFile && it.extension.equals("wav", ignoreCase = true) && it.path.split('\\', '/').contains("audio") }
                .forEach { if (normalizeInPlace(it) > 0.0) changed++ }
        }
        marker.writeText("done")
        println("[yisheng] 响度归一迁移完成：改写 $changed 个文件")
        return changed
    }

    /** 从 wav 头读采样率；非标准结构返回 null */
    private fun sampleRateOf(wav: ByteArray): Int? {
        if (wav.size < 44 || wav.slice(0..3).toByteArray().decodeToString() != "RIFF") return null
        var pos = 12
        while (pos + 8 <= wav.size) {
            val id = wav.slice(pos..pos + 3).toByteArray().decodeToString()
            val size = leInt(wav, pos + 4)
            if (id == "fmt " && pos + 16 <= wav.size) return leInt(wav, pos + 12)
            pos += 8 + size + (size % 2)
        }
        return null
    }

    private fun leInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)
}
