package com.yisheng.app.core.pipeline

/**
 * M3 技术验证（开发文档 M3）：把多段 24kHz/16-bit/单声道 PCM wav 按播放顺序拼接，
 * 段间按"片段间隔/段落间隔"插入静音，输出单个 wav 与每段时间轴（供 SRT/工程 JSON）。
 * 纯 Kotlin 字节操作，两端共用；不做重采样——采样率不一致时抛错。
 */
object WavMerger {

    data class Part(val segmentId: String, val paragraphIndex: Int, val wavBytes: ByteArray, val sampleRate: Int)
    data class TimelineEntry(val segmentId: String, val startMs: Long, val endMs: Long)
    data class Merged(val wav: ByteArray, val timeline: List<TimelineEntry>, val durationMs: Long)

    fun merge(
        parts: List<Part>,
        gapAfterSegmentMs: Long = 350,
        gapAfterParagraphMs: Long = 900,
    ): Merged {
        require(parts.isNotEmpty()) { "没有可合并的段" }
        val sorted = parts.sortedBy { it.paragraphIndex }.let { _ -> parts } // 保持调用顺序，不重排
        val sampleRate = parts.first().sampleRate
        require(parts.all { it.sampleRate == sampleRate }) { "采样率不一致" }
        val bytesPerMs = sampleRate * 2 / 1000.0 // 16-bit 单声道

        val pcmOut = java.io.ByteArrayOutputStream()
        val timeline = mutableListOf<TimelineEntry>()
        var cursorMs = 0L

        for ((i, part) in parts.withIndex()) {
            val pcm = extractPcm(part.wavBytes) ?: throw IllegalArgumentException("不是有效的 PCM wav: ${part.segmentId}")
            val startMs = cursorMs
            pcmOut.write(pcm)
            val endMs = cursorMs + pcm.size.toLong() * 1000 / (sampleRate * 2)
            timeline.add(TimelineEntry(part.segmentId, startMs, endMs))
            cursorMs = endMs
            if (i < parts.size - 1) {
                val gapMs = if (parts[i + 1].paragraphIndex != part.paragraphIndex) gapAfterParagraphMs else gapAfterSegmentMs
                pcmOut.write(ByteArray((gapMs * bytesPerMs).toInt()))
                cursorMs += gapMs
            }
        }

        val pcm = pcmOut.toByteArray()
        val wav = makeWav(pcm, sampleRate)
        return Merged(wav, timeline, cursorMs)
    }

    /** 从 wav 字节提取 PCM data 块（16-bit PCM；兼容 size 字段异常的流式写法） */
    fun extractPcm(wav: ByteArray): ByteArray? {
        if (wav.size < 44 || wav.slice(0..3).toByteArray().decodeToString() != "RIFF") return null
        var pos = 12
        while (pos + 8 <= wav.size) {
            val id = wav.slice(pos..pos + 3).toByteArray().decodeToString()
            var size = leInt(wav, pos + 4)
            if (size < 0 || pos + 8 + size > wav.size) size = wav.size - pos - 8 // 按剩余截取
            if (id == "data") {
                return wav.slice(pos + 8..pos + 8 + size - 1).toByteArray()
            }
            pos += 8 + size + (size % 2)
        }
        return null
    }

    /** 44 字节标准 PCM wav 头 + 数据 */
    fun makeWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun w(b: ByteArray) = out.write(b)
        fun i4(v: Int) {
            out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF)
        }
        fun i2(v: Int) {
            out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
        }
        w("RIFF".toByteArray()); i4(36 + pcm.size); w("WAVE".toByteArray())
        w("fmt ".toByteArray()); i4(16); i2(1); i2(1)
        i4(sampleRate); i4(sampleRate * 2); i2(2); i2(16)
        w("data".toByteArray()); i4(pcm.size); w(pcm)
        return out.toByteArray()
    }

    private fun leInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)
}
