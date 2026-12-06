package com.yisheng.app.core.export

import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.pipeline.WavMerger
import com.yisheng.app.core.pipeline.WavMerger.TimelineEntry

/** SRT 字幕生成（M3 完成标准 1：时间按各段时长与间隔累加） */
object SrtBuilder {

    fun build(timeline: List<WavMerger.TimelineEntry>, texts: Map<String, String>): String {
        val sb = StringBuilder()
        var n = 1
        for (t in timeline) {
            val text = texts[t.segmentId] ?: continue
            if (text.isBlank()) continue
            sb.append(n++).append('\n')
            sb.append(formatTime(t.startMs)).append(" --> ").append(formatTime(t.endMs)).append('\n')
            sb.append(text.trim()).append("\n\n")
        }
        return sb.toString()
    }

    /** 00:00:01,350 形式 */
    fun formatTime(ms: Long): String {
        val h = ms / 3_600_000
        val m = ms % 3_600_000 / 60_000
        val s = ms % 60_000 / 1000
        val msec = ms % 1000
        return "%02d:%02d:%02d,%03d".format(h, m, s, msec)
    }
}

/**
 * 工程 JSON（M3 完成标准 1）：作品/章/片段元数据 + 时间轴，
 * 供日后重开工程或外部工具使用。
 */
object ProjectJsonBuilder {

    data class Input(
        val workTitle: String,
        val chapterTitle: String,
        val exportedAt: Long,
        val segments: List<Segment>,               // 已按 order 排序的 READY 段
        val speakerNames: Map<String, String>,      // segmentId -> 标签名
        val timeline: List<WavMerger.TimelineEntry>,
    )

    fun build(input: Input): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"work\": {\"title\": ").append(jsonStr(input.workTitle))
        sb.append(", \"chapter\": ").append(jsonStr(input.chapterTitle)).append("},\n")
        sb.append("  \"exportedAt\": ").append(input.exportedAt).append(",\n")
        sb.append("  \"segments\": [\n")
        for ((i, seg) in input.segments.withIndex()) {
            val t = input.timeline.firstOrNull { it.segmentId == seg.id }
            sb.append("    {\"id\": ").append(jsonStr(seg.id))
            sb.append(", \"speaker\": ").append(jsonStr(input.speakerNames[seg.id] ?: "旁白"))
            sb.append(", \"emotion\": ").append(jsonStr(seg.emotion))
            sb.append(", \"intensity\": ").append(seg.intensity)
            sb.append(", \"pace\": ").append(jsonStr(seg.pace))
            if (seg.tone.isNotBlank()) sb.append(", \"tone\": ").append(jsonStr(seg.tone))
            sb.append(", \"text\": ").append(jsonStr(seg.displayText.trim()))
            if (t != null) {
                sb.append(", \"startMs\": ").append(t.startMs).append(", \"endMs\": ").append(t.endMs)
            }
            sb.append("}")
            if (i < input.segments.size - 1) sb.append(",")
            sb.append('\n')
        }
        sb.append("  ]\n}\n")
        return sb.toString()
    }

    private fun jsonStr(s: String): String {
        val b = StringBuilder("\"")
        for (ch in s) {
            when (ch) {
                '"' -> b.append("\\\"")
                '\\' -> b.append("\\\\")
                '\n' -> b.append("\\n")
                '\r' -> b.append("\\r")
                '\t' -> b.append("\\t")
                else -> if (ch.code < 0x20) b.append("\\u%04x".format(ch.code)) else b.append(ch)
            }
        }
        b.append('"')
        return b.toString()
    }
}
