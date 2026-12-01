package com.yisheng.app.core.pipeline

import com.yisheng.app.core.bailian.BailianClient
import com.yisheng.app.core.store.BookData
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.model.SegmentStatus
import com.yisheng.app.core.store.appendUsage
import com.yisheng.app.core.store.chapterAudioDir
import com.yisheng.app.core.store.saveBook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.security.MessageDigest

/**
 * 一键合成一章（M1 单音色）。
 * - 缓存键 = sha256(模型 + 音色 + speakText + 指令 + seed)（开发文档 4.3 第 6 步），
 *   文件存在即跳过 → 中途退出再进来续做不重复计费。
 * - 并发 1–2；429/5xx 由 BailianClient 内部退避重试。
 * - 单段失败标 FAILED，不阻塞其余片段。
 */
class SynthOrchestrator(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val _progress = MutableStateFlow<Map<String, ChapterSynthState>>(emptyMap())
    val progress: StateFlow<Map<String, ChapterSynthState>> = _progress

    private val jobs = mutableMapOf<String, Job>()
    private val semaphore = Semaphore(2)

    data class ChapterSynthState(
        val total: Int,
        val done: Int,
        val failed: Int,
        val running: Boolean,
        val message: String = "",
    )

    fun stateFor(workId: String, chapterId: String): ChapterSynthState? =
        _progress.value[key(workId, chapterId)]

    /** 启动/续做一章的合成；已在跑则忽略。book 由调用方从磁盘加载 */
    fun synthesizeChapter(
        book: BookData,
        chapterId: String,
        providerVoiceId: String,
        model: String,
        client: BailianClient,
    ) {
        val workId = book.work.id
        val key = key(workId, chapterId)
        if (jobs[key]?.isActive == true) return

        val segments = book.segments[chapterId] ?: return
        val audioDir = chapterAudioDir(workId, chapterId)

        jobs[key] = scope.launch {
            update(key) { it.copy(running = true, message = "") }
            var done = 0
            var failed = 0
            val total = segments.size
            update(key) { it.copy(total = total, done = 0, failed = 0) }

            val parallel = segments.map { segment ->
                launch {
                    semaphore.withPermit {
                        val ok = synthSegment(client, model, providerVoiceId, segment, audioDir)
                        synchronized(this@SynthOrchestrator) {
                            if (ok) done++ else failed++
                            val d = done; val f = failed
                            update(key) { it.copy(done = d, failed = f) }
                        }
                    }
                }
            }
            parallel.forEach { it.join() }

            // 把状态写回 book.json（供播放页与续做判断）
            persistSegmentStates(book, chapterId, providerVoiceId, model)

            val message = if (failed == 0) "合成完成" else "完成，$failed 段失败（可重试）"
            update(key) { it.copy(running = false, message = message) }
            // 保留最终状态几秒再清掉，让界面能看到"合成完成"
            kotlinx.coroutines.delay(3_000)
            _progress.value = _progress.value - key
        }
    }

    fun cancel(workId: String, chapterId: String) {
        jobs.remove(key(workId, chapterId))?.cancel()
        update(key(workId, chapterId)) { it.copy(running = false, message = "已取消") }
    }

    /** 单段合成：命中缓存直接成功；否则请求接口并落盘。返回是否就绪 */
    private suspend fun synthSegment(
        client: BailianClient,
        model: String,
        providerVoiceId: String,
        segment: Segment,
        audioDir: File,
    ): Boolean {
        val target = File(audioDir, cacheKey(model, providerVoiceId, segment.speakText, segment.instruction, 0) + ".wav")
        if (target.isFile && target.length() > 44) return true

        return try {
            val result = client.synthesize(
                model = model,
                text = segment.speakText,
                voice = providerVoiceId,
                instruction = segment.instruction.ifBlank { null },
                seed = 0,
            )
            target.parentFile?.mkdirs()
            target.writeBytes(result.audio)
            appendUsage(result.usage.copy(chapterId = segment.chapterId))
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** 合成结束后把每段状态/音频路径写回 book.json（播放页用） */
    private fun persistSegmentStates(
        book: BookData,
        chapterId: String,
        voiceId: String,
        model: String,
    ) {
        val segments = book.segments[chapterId] ?: return
        val workId = book.work.id
        val audioDir = chapterAudioDir(workId, chapterId)
        val updated = segments.map { seg ->
            val f = segmentAudioFile(workId, chapterId, seg, model, voiceId)
            if (f.isFile && f.length() > 44) {
                seg.copy(
                    status = SegmentStatus.READY,
                    voiceId = voiceId,
                    audioPath = f.path,
                    durationMs = WavUtil.durationMs(f),
                )
            } else {
                seg.copy(status = SegmentStatus.FAILED)
            }
        }
        saveBook(book.copy(segments = book.segments + (chapterId to updated)))
    }

    private fun update(key: String, transform: (ChapterSynthState) -> ChapterSynthState) {
        _progress.value = _progress.value.toMutableMap().apply {
            val cur = this[key] ?: ChapterSynthState(total = 0, done = 0, failed = 0, running = false)
            this[key] = transform(cur)
        }
    }

    companion object {
        fun key(workId: String, chapterId: String) = "$workId/$chapterId"

        /** 开发文档 4.3：缓存键 = sha256(模型 + 音色 + speakText + 指令 + seed) */
        fun cacheKey(model: String, voice: String, text: String, instruction: String, seed: Int): String {
            val raw = "$model|$voice|$text|$instruction|$seed"
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}

/** 段的音频文件路径（播放时按段现算） */
fun segmentAudioFile(workId: String, chapterId: String, segment: Segment, model: String, voiceId: String): File =
    File(
        chapterAudioDir(workId, chapterId),
        SynthOrchestrator.cacheKey(model, voiceId, segment.speakText, segment.instruction, 0) + ".wav"
    )

/** 读取 16-bit PCM wav 的时长（毫秒）；读不出返回 0 */
object WavUtil {
    fun durationMs(file: File): Long = try {
        val bytes = file.inputStream().use { it.readBytes() }
        if (bytes.size < 44 || bytes.decodeToString(0, 4) != "RIFF") return 0
        var pos = 12
        var sampleRate = 0
        var channels = 1
        var bits = 16
        var dataSize = 0
        while (pos + 8 <= bytes.size) {
            val chunkId = bytes.decodeToString(pos, pos + 4)
            val chunkSize = leInt(bytes, pos + 4)
            if (chunkId == "fmt ") {
                channels = leShort(bytes, pos + 10)
                sampleRate = leInt(bytes, pos + 12)
                bits = leShort(bytes, pos + 22)
            } else if (chunkId == "data") {
                dataSize = chunkSize
                break
            }
            pos += 8 + chunkSize + (chunkSize % 2)
        }
        if (sampleRate <= 0 || bits <= 0 || channels <= 0) 0
        else dataSize.toLong() * 8000L / (sampleRate.toLong() * bits * channels)
    } catch (_: Throwable) {
        0
    }

    private fun leInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun leShort(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
}
