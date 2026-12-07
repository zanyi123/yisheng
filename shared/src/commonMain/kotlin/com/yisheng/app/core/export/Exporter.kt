package com.yisheng.app.core.export

import com.yisheng.app.AppRuntime
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.model.SegmentStatus
import com.yisheng.app.core.pipeline.WavMerger
import com.yisheng.app.core.store.Repos
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * M3 导出管理器（开发文档 7.5 / 完成标准 1-3）：
 * 按章导出 —— 音频（M4A，格式 A）+ SRT 字幕 + 工程 JSON，写入导出目录。
 * 后台执行、可取消；顺序与停顿和 App 内播放一致（完成标准 3）。
 */
class ExportManager(private val scope: CoroutineScope) {

    data class Progress(
        val running: Boolean,
        val cancelled: Boolean,
        val phase: String,
        val doneChapters: Int,
        val totalChapters: Int,
        val lastExportDir: String? = null,
    )

    val progress = MutableStateFlow(Progress(running = false, cancelled = false, phase = "", doneChapters = 0, totalChapters = 0))
    private var job: Job? = null

    fun isRunning(): Boolean = progress.value.running

    fun start(workId: String, workTitle: String, chapterIds: List<String>, chapterTitles: Map<String, String>, outDir: File) {
        if (progress.value.running) return
        com.yisheng.app.platform.KeepAlive.start() // 后台导出保活
        val settings = AppRuntime.settings
        job = scope.launch {
            try {
                progress.value = Progress(running = true, cancelled = false, phase = "准备导出…", 0, chapterIds.size)
                val dir = outDir.apply { mkdirs() }
                for ((i, chId) in chapterIds.withIndex()) {
                    if (progress.value.cancelled) {
                        progress.value = progress.value.copy(running = false, phase = "已取消（已完成部分保留）")
                        return@launch
                    }
                    val title = chapterTitles[chId] ?: chId
                    progress.value = progress.value.copy(phase = "导出：$title", doneChapters = i)
                    val file = exportChapter(workId, chId, title, dir, settings.gapAfterSegmentMs.toLong(), settings.gapAfterParagraphMs.toLong(), workTitle)
                    progress.value = progress.value.copy(
                        doneChapters = i + 1,
                        phase = file?.let { "完成：${it.name}" } ?: "跳过（无已合成段）：$title",
                        lastExportDir = dir.absolutePath,
                    )
                }
                progress.value = progress.value.copy(
                    running = false,
                    phase = "导出完成：${chapterIds.size} 章 → ${dir.absolutePath}",
                    lastExportDir = dir.absolutePath,
                )
            } finally {
                com.yisheng.app.platform.KeepAlive.stop()
            }
        }
    }

    fun cancelExport() {
        val p = progress.value
        if (p.running) progress.value = p.copy(cancelled = true)
        com.yisheng.app.platform.KeepAlive.stop()
    }

    /**
     * 导出一章：READY 段按 order 拼接（含段间停顿）→ wav → M4A（格式 A）+ SRT + 工程 JSON。
     * 返回产出音频文件；无可合成段返回 null。
     */
    private suspend fun exportChapter(
        workId: String,
        chapterId: String,
        chapterTitle: String,
        outDir: File,
        gapAfterSegmentMs: Long,
        gapAfterParagraphMs: Long,
        workTitle: String,
    ): File? {
        val segments = Repos.segmentsOf(chapterId)
            .filter { it.status == SegmentStatus.READY && it.audioPath.isNotBlank() }
            .sortedBy { it.order }
        if (segments.isEmpty()) return null
        if (progress.value.cancelled) return null

        val tags = Repos.tagsOf(workId).associateBy { it.id }
        fun speakerOf(seg: Segment): String = seg.tagId?.let { tags[it]?.displayName } ?: "旁白"

        val parts = segments.map {
            WavMerger.Part(
                segmentId = it.id,
                paragraphIndex = it.paragraphIndex,
                wavBytes = File(it.audioPath).readBytes(),
                sampleRate = 24000,
            )
        }
        val merged = WavMerger.merge(parts, gapAfterSegmentMs, gapAfterParagraphMs)

        val safe = chapterTitle.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60)
        val wavFile = File(outDir, "$safe.wav")
        wavFile.writeBytes(merged.wav)

        val m4aFile = File(outDir, "$safe.m4a")
        val encoded = AacEncoder.encodeWavToM4a(wavFile, m4aFile)
        val audioOut = if (encoded) m4aFile else wavFile // 编码失败回落 wav
        if (encoded) wavFile.delete()

        val texts = segments.associate { it.id to it.displayText }
        File(outDir, "$safe.srt").writeText(SrtBuilder.build(merged.timeline, texts))

        File(outDir, "$safe.json").writeText(
            ProjectJsonBuilder.build(
                ProjectJsonBuilder.Input(
                    workTitle = workTitle,
                    chapterTitle = chapterTitle,
                    exportedAt = System.currentTimeMillis(),
                    segments = segments,
                    speakerNames = segments.associate { seg -> seg.id to speakerOf(seg) },
                    timeline = merged.timeline,
                )
            )
        )
        return audioOut
    }
}

/** 平台音频编码器（M3：Android=MediaCodec AAC 原生；桌面=本机 ffmpeg 命令行，不打包） */
expect object AacEncoder {
    /** wav → m4a；成功返回 true */
    fun encodeWavToM4a(wavFile: File, outFile: File): Boolean
}
