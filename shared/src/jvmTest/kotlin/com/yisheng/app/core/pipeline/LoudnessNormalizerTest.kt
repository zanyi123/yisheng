package com.yisheng.app.core.pipeline

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 响度归一化（用户反馈"音量拉满也只像正常说话"）：
 * 1) 安静语音体 + 高尖峰 → 主体被抬向目标响度，尖峰被限幅器压住不削波
 * 2) 已够响的文件幂等跳过
 */
class LoudnessNormalizerTest {

    private fun makeWav(pcm: ShortArray, sampleRate: Int = 24000): ByteArray {
        val bytes = ByteArray(pcm.size * 2)
        for (i in pcm.indices) {
            bytes[2 * i] = (pcm[i].toInt() and 0xFF).toByte()
            bytes[2 * i + 1] = ((pcm[i].toInt() shr 8) and 0xFF).toByte()
        }
        return WavMerger.makeWav(bytes, sampleRate)
    }

    private fun pcmOf(wav: ByteArray): ShortArray {
        val data = WavMerger.extractPcm(wav)!!
        return ShortArray(data.size / 2) {
            ((data[2 * it].toInt() and 0xFF) or (data[2 * it + 1].toInt() shl 8)).toShort()
        }
    }

    private fun rmsDb(pcm: ShortArray): Double {
        var acc = 0.0
        for (s in pcm) acc += (s.toDouble() / 32768.0).let { it * it }
        if (acc <= 0.0) return Double.NaN
        return 10.0 * kotlin.math.ln(acc / pcm.size) / kotlin.math.ln(10.0)
    }

    private fun peak(pcm: ShortArray): Double {
        var p = 0.0
        for (s in pcm) p = maxOf(p, kotlin.math.abs(s.toDouble() / 32768.0))
        return p
    }

    @Test
    fun `安静语音主体被抬响且峰值不削波`() {
        // 24kHz、2 秒：安静 220Hz 主体（RMS ≈ -31dB）+ 每 100ms 一个 0.9 幅度的 5 样本尖峰
        val sr = 24000
        val n = sr * 2
        val pcm = ShortArray(n)
        for (i in 0 until n) {
            var v = 0.028 * sin(2 * PI * 220.0 * i / sr)
            if (i % 2400 < 5) v += 0.9 * (if (i % 2 == 0) 1.0 else -1.0) // 交替尖峰，模拟瞬态
            pcm[i] = (v * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
        }
        val startRms = rmsDb(pcm)
        assertTrue(startRms < -25.0, "测试前置：起始应明显偏安静，实际 $startRms")

        val result = LoudnessNormalizer.normalize(makeWav(pcm))
        assertNotNull(result, "安静音频应被处理")
        val (newWav, gainDb) = result
        assertTrue(gainDb > 1.0, "应施加显著增益，实际 $gainDb dB")

        val out = pcmOf(newWav)
        assertEquals(pcm.size, out.size, "样本数不变")
        val outRms = rmsDb(out)
        assertTrue(outRms > startRms + 3.0, "响度应显著提升：$startRms → $outRms")
        assertTrue(outRms < -8.0, "不应过响（安全边界），实际 $outRms")
        assertTrue(peak(out) <= 0.925, "峰值必须压在天花板内（限幅生效），实际 ${peak(out)}")
    }

    @Test
    fun `已够响的音频幂等跳过`() {
        // 满幅正弦：RMS ≈ -3dB，远高于目标 → 不处理
        val sr = 24000
        val pcm = ShortArray(sr) { (0.9 * sin(2 * PI * 220.0 * it / sr) * 32767.0).toInt().toShort() }
        assertNull(LoudnessNormalizer.normalize(makeWav(pcm)), "够响的文件应返回 null（幂等）")
    }

    @Test
    fun `纯静音不处理`() {
        assertNull(LoudnessNormalizer.normalize(makeWav(ShortArray(24000))), "静音应跳过")
    }
}
