package com.yisheng.app.core.pipeline

import com.yisheng.app.core.bailian.BailianClient
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.model.SegmentKind
import com.yisheng.app.core.model.SegmentStatus
import com.yisheng.app.core.model.Settings
import com.yisheng.app.core.store.Repos
import com.yisheng.app.platform.appSubDir
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.security.MessageDigest

/**
 * 合成编排器（开发文档 4.3 第 6 步 + 7.2 生成/预览页签）。
 * - 按标签绑定的声线逐段合成：台词用标签的声线，旁白用旁白标签的声线。
 * - 缓存键 = sha256(模型 + 声线 + speakText + 指令 + seed)，命中即跳过 → 续做不重复计费。
 * - 并发 1–2；429/5xx 由客户端退避重试；单段失败标 FAILED 不阻塞。
 * - 锁定且已就绪的片段在批量合成时不被覆盖。
 * - 台词未标注 / 标签未绑声线：生成前预检提示（7.3 约束），运行时跳过并计数。
 */
class SynthOrchestrator(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    data class ChapterSynthState(
        val total: Int,
        val done: Int,
        val failed: Int,
        val skipped: Int,
        val running: Boolean,
        val message: String = "",
    )

    /** 生成前预检结果（7.3：未标注/未绑定提示） */
    data class Preflight(
        val total: Int,
        val dialogueTotal: Int,
        val untaggedDialogue: Int,
        val tagsWithoutVoice: List<String>,
        val readyCount: Int,
    )

    private val _progress = MutableStateFlow<Map<String, ChapterSynthState>>(emptyMap())
    val progress: StateFlow<Map<String, ChapterSynthState>> = _progress

    private val jobs = mutableMapOf<String, Job>()
    private val semaphore = Semaphore(2)

    fun stateFor(workId: String, chapterId: String): ChapterSynthState? =
        _progress.value[key(workId, chapterId)]

    suspend fun preflight(workId: String, chapterId: String): Preflight {
        val segments = Repos.segmentsOf(chapterId)
        val tags = Repos.tagsOf(workId).associateBy { it.id }
        val dialogues = segments.filter { it.kind != SegmentKind.NARRATION }
        val untagged = dialogues.count { it.tagId == null }
        val noVoice = tags.values
            .filter { it.voiceId.isBlank() && segments.any { s -> s.tagId == it.id } }
            .map { it.displayName }
        return Preflight(
            total = segments.size,
            dialogueTotal = dialogues.size,
            untaggedDialogue = untagged,
            tagsWithoutVoice = noVoice,
            readyCount = segments.count { it.status == SegmentStatus.READY },
        )
    }

    /** 合成一章。已在跑则忽略 */
    fun synthesizeChapter(workId: String, chapterId: String, client: BailianClient, settings: Settings) {
        startJob(workId, listOf(chapterId), client, settings)
    }

    /** 合成多章（7.2 生成阶段的范围选择：本卷 / 全部未生成的） */
    fun synthesizeMany(workId: String, chapterIds: List<String>, client: BailianClient, settings: Settings) {
        if (chapterIds.isEmpty()) return
        startJob(workId, chapterIds, client, settings)
    }

    private fun startJob(workId: String, chapterIds: List<String>, client: BailianClient, settings: Settings) {
        val key = key(workId, chapterIds.first())
        if (jobs[key]?.isActive == true) return
        jobs[key] = scope.launch {
            update(key) { it.copy(running = true, message = "") }
            for (chapterId in chapterIds) {
                runChapter(workId, chapterId, client, settings)
            }
            // （继续在下方处理完成态）
            update(key) { it.copy(running = false, message = "合成完成") }
            delay(3_000)
            _progress.value = _progress.value - key
        }
    }

    private suspend fun runChapter(workId: String, chapterId: String, client: BailianClient, settings: Settings) {
        val stateKey = key(workId, chapterId)
        val segments = Repos.segmentsOf(chapterId)
        if (segments.isEmpty()) return
        val tags = Repos.tagsOf(workId).associateBy { it.id }
        val voices = Repos.readyVoices().associateBy { it.id }
        val narratorTagId = com.yisheng.app.core.model.NarratorTag.ID + "_$workId"
        val audioDir = audioDirFor(workId, chapterId)

        var done = 0
        var failed = 0
        var skipped = 0
        val total = segments.size
        update(stateKey) { it.copy(total = total, done = 0, failed = 0, skipped = 0) }

        val parallel = segments.map { segment ->
            this@SynthOrchestrator.scope.launch {
                semaphore.withPermit {
                    when (val outcome = resolveOutcome(segment, tags, voices, narratorTagId)) {
                        is SegmentOutcome.LockOrDone -> {}
                        is SegmentOutcome.Skip -> {
                            synchronized(this@SynthOrchestrator) { skipped++ }
                            val s = skipped
                            update(stateKey) { it.copy(skipped = s) }
                        }
                        is SegmentOutcome.Synthesize -> {
                            val ok = synthSegment(client, settings.ttsModel, outcome.providerVoiceId, segment, audioDir)
                            val fresh = Repos.getSegment(segment.id) ?: segment
                            if (ok) {
                                val f = audioFileFor(Repos.currentProfileId, workId, chapterId, fresh, settings.ttsModel, outcome.providerVoiceId)
                                Repos.updateSynthResult(segment.id, SegmentStatus.READY, f.path, WavUtil.durationMs(f), outcome.providerVoiceId)
                            } else {
                                Repos.updateSynthResult(segment.id, SegmentStatus.FAILED, "", 0, outcome.providerVoiceId)
                            }
                            synchronized(this@SynthOrchestrator) {
                                if (ok) done++ else failed++
                                val d = done; val fl = failed
                                update(stateKey) { it.copy(done = d, failed = fl) }
                            }
                        }
                    }
                }
            }
        }
        parallel.forEach { it.join() }
    }

    /** 每段在批量合成里的处理结果 */
    private sealed interface SegmentOutcome {
        data object LockOrDone : SegmentOutcome
        data object Skip : SegmentOutcome
        data class Synthesize(val providerVoiceId: String) : SegmentOutcome
    }

    private fun resolveOutcome(
        segment: Segment,
        tags: Map<String, com.yisheng.app.core.model.Character>,
        voices: Map<String, com.yisheng.app.core.model.Voice>,
        narratorTagId: String,
    ): SegmentOutcome {
        // 锁定且已就绪：批量时不覆盖
        if (segment.locked && segment.status == SegmentStatus.READY) return SegmentOutcome.LockOrDone
        // 静音段（只有标点，附录 A.4）跳过
        if (segment.speakText.isBlank()) return SegmentOutcome.Skip
        // 旁白段默认贴"旁白"标签（未显式贴标签时）；台词必须已标注，未标注跳过并计数
        if (segment.kind != SegmentKind.NARRATION && segment.tagId == null) return SegmentOutcome.Skip
        val tag = tags[segment.tagId ?: narratorTagId] ?: return SegmentOutcome.Skip
        val voice = voices[tag.voiceId] ?: return SegmentOutcome.Skip
        return SegmentOutcome.Synthesize(voice.providerVoiceId)
    }

    /** 单段重生成（预览页签 7.4）：换 seed 强制新结果；锁定段需先解锁 */
    fun regenerateSegment(workId: String, chapterId: String, segmentId: String, client: BailianClient, settings: Settings) {
        scope.launch {
            val segment = Repos.getSegment(segmentId) ?: return@launch
            val tag = segment.tagId?.let { id -> Repos.tagsOf(workId).firstOrNull { it.id == id } }
            val voice = tag?.voiceId?.let { id -> Repos.readyVoices().firstOrNull { it.id == id } }
                ?: return@launch
            val audioDir = audioDirFor(workId, chapterId)
            val seed = (0..65535).random()
            Repos.updateSynthResult(segmentId, SegmentStatus.SYNTHESIZING, "", 0, voice.providerVoiceId)
            try {
                val result = client.synthesize(
                    model = settings.ttsModel,
                    text = segment.speakText,
                    voice = voice.providerVoiceId,
                    instruction = segment.instruction.ifBlank { null },
                    seed = seed,
                )
                val f = File(audioDir, cacheKey(settings.ttsModel, voice.providerVoiceId, segment.speakText, segment.instruction, seed) + ".wav")
                f.parentFile?.mkdirs()
                f.writeBytes(result.audio)
                Repos.addUsage(result.usage.copy(workId = workId, chapterId = chapterId))
                Repos.updateSynthResult(segmentId, SegmentStatus.READY, f.path, WavUtil.durationMs(f), voice.providerVoiceId)
            } catch (_: Throwable) {
                Repos.updateSynthResult(segmentId, SegmentStatus.FAILED, "", 0, voice.providerVoiceId)
            }
        }
    }

    fun cancel(workId: String, chapterId: String) {
        jobs.remove(key(workId, chapterId))?.cancel()
        update(key(workId, chapterId)) { it.copy(running = false, message = "已取消") }
    }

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
            Repos.addUsage(result.usage)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun update(key: String, transform: (ChapterSynthState) -> ChapterSynthState) {
        _progress.value = _progress.value.toMutableMap().apply {
            val cur = this[key] ?: ChapterSynthState(total = 0, done = 0, failed = 0, skipped = 0, running = false)
            this[key] = transform(cur)
        }
    }

    companion object {
        fun key(workId: String, chapterId: String) = "$workId/$chapterId"

        /** 开发文档 4.3：缓存键 = sha256(模型 + 声线 + speakText + 指令 + seed) */
        fun cacheKey(model: String, voice: String, text: String, instruction: String, seed: Int): String {
            val raw = "$model|$voice|$text|$instruction|$seed"
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}

/** 段音频目录：profiles/<档案>/audio/<作品ID>/<章ID>（开发文档 4.6） */
fun audioDirFor(workId: String, chapterId: String): File =
    File(appSubDir("profiles", Repos.currentProfileId, "audio", workId, chapterId)).apply { mkdirs() }

/** 段音频文件路径（seed=0 的主缓存） */
fun audioFileFor(
    profileId: String,
    workId: String,
    chapterId: String,
    segment: Segment,
    model: String,
    providerVoiceId: String,
): File = File(
    File(appSubDir("profiles", profileId, "audio", workId, chapterId)).apply { mkdirs() },
    SynthOrchestrator.cacheKey(model, providerVoiceId, segment.speakText, segment.instruction, 0) + ".wav"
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
