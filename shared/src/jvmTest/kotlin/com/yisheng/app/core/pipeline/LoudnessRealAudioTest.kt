package com.yisheng.app.core.pipeline

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 真实音频响度归一效果验证（用户反馈"音量拉满也只像正常说话"）。
 * 只在 YISHENG_LOUD=1 时运行：
 *   YISHENG_LOUD=1 ./gradlew :shared:jvmTest --tests "*LoudnessRealAudio*"
 * 取 build/m3_out/序章_合并.wav（M3 技术验证产物，均值约 -21.9dB）复制一份归一，
 * 打印前后 RMS/峰值对比。
 */
class LoudnessRealAudioTest {

    private fun pcmOf(wav: ByteArray): ShortArray {
        val data = WavMerger.extractPcm(wav)!!
        return ShortArray(data.size / 2) {
            ((data[2 * it].toInt() and 0xFF) or (data[2 * it + 1].toInt() shl 8)).toShort()
        }
    }

    private fun rmsDb(pcm: ShortArray): Double {
        var acc = 0.0
        for (s in pcm) acc += (s.toDouble() / 32768.0).let { it * it }
        return 10.0 * kotlin.math.ln(acc / pcm.size) / kotlin.math.ln(10.0)
    }

    private fun peak(pcm: ShortArray): Double {
        var p = 0.0
        for (s in pcm) p = maxOf(p, kotlin.math.abs(s.toDouble() / 32768.0))
        return p
    }

    @Test
    fun `真实合并音频归一前后对比`() {
        if (System.getenv("YISHENG_LOUD") != "1") {
            println("Loudness: 跳过（未设置 YISHENG_LOUD=1）")
        } else {
            val src = File("build/m3_out/序章_合并.wav")
            require(src.isFile) { "先有 M3 产物：build/m3_out/序章_合并.wav" }
            val work = File("build/loudness_test.wav")
            work.writeBytes(src.readBytes())

            val before = pcmOf(work.readBytes())
            val gain = LoudnessNormalizer.normalizeInPlace(work)
            val after = pcmOf(work.readBytes())

            println("Loudness: 增益 ${"%.2f".format(gain)} dB")
            println("Loudness: RMS ${"%.1f".format(rmsDb(before))} → ${"%.1f".format(rmsDb(after))} dBFS")
            println("Loudness: 峰值 ${"%.2f".format(peak(before))} → ${"%.2f".format(peak(after))}（天花板 0.912）")
            assertTrue(after.size == before.size, "样本数不变")
            assertTrue(peak(after) <= 0.925, "峰值不超天花板")
        }
    }
}
