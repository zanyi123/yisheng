package com.yisheng.app.core.pipeline

import com.yisheng.app.core.bailian.BailianClient
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.model.UsageRecord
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
        val dialogues = segments.filter { it.kind != SegmentKind.NARRATION && !it.silent }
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
        println("[yisheng][synth] synthesizeMany workId=$workId chapters=$chapterIds")
        if (chapterIds.isEmpty()) return
        com.yisheng.app.platform.KeepAlive.start() // 前台服务保活（后台不被杀）
        startJob(workId, chapterIds, client, settings)
    }

    private fun startJob(workId: String, chapterIds: List<String>, client: BailianClient, settings: Settings) {
        val key = key(workId, chapterIds.first())
        if (jobs[key]?.isActive == true) return
        jobs[key] = scope.launch {
            try {
                update(key) { it.copy(running = true, message = "") }
                for (chapterId in chapterIds) {
                    runChapter(workId, chapterId, client, settings)
                }
                // （继续在下方处理完成态）
                update(key) { it.copy(running = false, message = "合成完成") }
            } finally {
                com.yisheng.app.platform.KeepAlive.stop()
            }
            delay(3_000)
            _progress.value = _progress.value - key
        }
    }

    private suspend fun runChapter(workId: String, chapterId: String, client: BailianClient, settings: Settings) {
        val model = settings.ttsModel
        println("[yisheng][synth] runChapter $chapterId 开始")
        val stateKey = key(workId, chapterId)
        val segments = Repos.segmentsOf(chapterId)
        if (segments.isEmpty()) { println("[yisheng][synth] 无段，返回"); return }
        val tags = Repos.tagsOf(workId).associateBy { it.id }
        val voices = Repos.readyVoices().associateBy { it.id }
        val narratorTagId = com.yisheng.app.core.model.NarratorTag.ID + "_$workId"
        val audioDir = audioDirFor(workId, chapterId)
        // B.5：日文原文主场景不加控制；qwen-audio 系才有情绪标签
        val isJapanese = Repos.getWork(workId)?.siteId == "narou"
        val hasEmotionTags = settings.ttsModel.startsWith("qwen-audio")
        val hotfix = Repos.loadHotfix(workId)

        var done = 0
        var failed = 0
        var skipped = 0
        val total = segments.size
        update(stateKey) { it.copy(total = total, done = 0, failed = 0, skipped = 0) }

        val parallel = segments.map { segment ->
            this@SynthOrchestrator.scope.launch {
                try {
                semaphore.withPermit {
                    when (val outcome = resolveOutcome(segment, tags, voices, narratorTagId, isJapanese, hasEmotionTags, model)) {
                        is SegmentOutcome.LockOrDone -> {}
                        is SegmentOutcome.Skip -> {
                            synchronized(this@SynthOrchestrator) { skipped++ }
                            val s = skipped
                            update(stateKey) { it.copy(skipped = s) }
                        }
                        is SegmentOutcome.Synthesize -> {
                            val ok = synthSegment(client, settings.ttsModel, outcome.providerVoiceId, segment, audioDir, outcome.text, outcome.instruction, hotfix)
                            if (ok) {
                                // 与 synthSegment 的写入键一致（拼装后的 text/instruction）
                                val f = File(audioDir, cacheKey(settings.ttsModel, outcome.providerVoiceId, outcome.text, outcome.instruction ?: "", 0) + ".wav")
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
                } catch (e: Throwable) {
                    println("[yisheng][synth] 段异常 ${segment.id}: ${e::class.simpleName}: ${e.message}")
                }
            }
        }
        parallel.forEach { it.join() }
    }

    /** 每段在批量合成里的处理结果（internal 供单测） */
    internal sealed interface SegmentOutcome {
        data object LockOrDone : SegmentOutcome
        data object Skip : SegmentOutcome
        data class Synthesize(val providerVoiceId: String, val text: String, val instruction: String?) : SegmentOutcome
    }

    /** internal 供单测（M2 标准 10：锁定片段不被批量重合成覆盖的行为固化） */
    internal fun resolveOutcome(
        segment: Segment,
        tags: Map<String, com.yisheng.app.core.model.Character>,
        voices: Map<String, com.yisheng.app.core.model.Voice>,
        narratorTagId: String,
        isJapanese: Boolean,
        hasEmotionTags: Boolean,
        model: String,
    ): SegmentOutcome {
        // 锁定且已就绪：批量时不覆盖
        if (segment.locked && segment.status == SegmentStatus.READY) return SegmentOutcome.LockOrDone
        if (segment.speakText.isBlank()) return SegmentOutcome.Skip
        if (segment.silent || com.yisheng.app.core.ai.AnnotationAssistant.isSilent(segment.speakText)) return SegmentOutcome.Skip
        // 非正文内容（制作组名单/站点声明/链接）不进语音
        if (Splitter.isNonContent(segment.displayText) || Splitter.isNonContent(segment.speakText)) return SegmentOutcome.Skip
        if (segment.kind != SegmentKind.NARRATION && segment.tagId == null) {
            println("[yisheng][synth] Skip(未标注) ${segment.id}")
            return SegmentOutcome.Skip
        }
        val tag = tags[segment.tagId ?: narratorTagId] ?: run {
            println("[yisheng][synth] Skip(无标签) ${segment.id} tagId=${segment.tagId}")
            return SegmentOutcome.Skip
        }
        val voice = voices[tag.voiceId] ?: run {
            println("[yisheng][synth] Skip(标签无声线) ${segment.id} tag=${tag.displayName} voiceId=${tag.voiceId}")
            return SegmentOutcome.Skip
        }
        // 声线与模型匹配防护（5.2）：音色绑定模型，模型换后旧音色请求必失败
        if (voice.targetModel != model) {
            println("[yisheng][synth] Skip(声线模型不匹配) ${segment.id} voice=${voice.displayName} voiceModel=${voice.targetModel} 当前模型=$model")
            return SegmentOutcome.Skip
        }
        // 附录 B.2（v1.4）+ B.5：情绪/语气设定/拟声/语速 → text 标签与 instruction
        val parts = SpeechAssembler.assemble(
            speakText = segment.speakText,
            emotion = segment.emotion,
            intensity = segment.intensity,
            pace = segment.pace,
            tone = segment.tone,
            sfx = segment.sfx,
            stylePrompt = tag.stylePrompt,
            isJapanese = isJapanese,
            hasEmotionTags = hasEmotionTags,
        )
        return SegmentOutcome.Synthesize(voice.providerVoiceId, parts.text, parts.instruction)
    }

    /** 单段重生成（预览页签 7.4）：换 seed 强制新结果；锁定段需先解锁 */
    fun regenerateSegment(workId: String, chapterId: String, segmentId: String, client: BailianClient, settings: Settings) {
        scope.launch {
            val segment = Repos.getSegment(segmentId) ?: return@launch
            val tag = segment.tagId?.let { id -> Repos.tagsOf(workId).firstOrNull { it.id == id } }
            val voice = tag?.voiceId?.let { id -> Repos.readyVoices().firstOrNull { it.id == id } }
                ?: return@launch
            val isJapanese = Repos.getWork(workId)?.siteId == "narou"
            val parts = SpeechAssembler.assemble(
                speakText = segment.speakText,
                emotion = segment.emotion,
                intensity = segment.intensity,
                pace = segment.pace,
                tone = segment.tone,
                sfx = segment.sfx,
                stylePrompt = tag?.stylePrompt ?: "",
                isJapanese = isJapanese,
                hasEmotionTags = settings.ttsModel.startsWith("qwen-audio"),
            )
            val audioDir = audioDirFor(workId, chapterId)
            val hotfix = Repos.loadHotfix(workId)
            Repos.updateSynthResult(segmentId, SegmentStatus.SYNTHESIZING, "", 0, voice.providerVoiceId)
            try {
                // 完成标准 4：重生成保留最多 3 个候选，自动选第一个，用户可在播放页切换
                val candidates = mutableListOf<String>()
                var pickedPath = ""
                var pickedUsage: UsageRecord? = null
                for (n in 0 until 3) {
                    val seed = (0..65535).random()
                    val result = client.synthesize(
                        model = settings.ttsModel,
                        text = parts.text,
                        voice = voice.providerVoiceId,
                        instruction = parts.instruction,
                        seed = seed,
                        hotFix = hotfix,
                    )
                    val f = File(audioDir, cacheKey(settings.ttsModel, voice.providerVoiceId, parts.text, parts.instruction ?: "", seed, hotfix) + ".wav")
                    f.parentFile?.mkdirs()
                    f.writeBytes(result.audio)
                    LoudnessNormalizer.normalizeInPlace(f) // 响度归一（失败保持原样）
                    candidates.add(f.path)
                    Repos.addUsage(result.usage.copy(workId = workId, chapterId = chapterId))
                    if (n == 0) pickedPath = f.path
                }
                Repos.addUsage((pickedUsage ?: return@launch).copy(workId = workId, chapterId = chapterId))
                    val candidatesJson = candidates.joinToString(",", "[", "]") { """{"path":"$it"}""" }
                Repos.updateSynthResult(segmentId, SegmentStatus.READY, pickedPath, WavUtil.durationMs(File(pickedPath)), voice.providerVoiceId)
                Repos.setCandidates(segmentId, candidatesJson)
            } catch (_: Throwable) {
                Repos.updateSynthResult(segmentId, SegmentStatus.FAILED, "", 0, voice.providerVoiceId)
            }
        }
    }

    fun cancel(workId: String, chapterId: String) {
        jobs.remove(key(workId, chapterId))?.cancel()
        update(key(workId, chapterId)) { it.copy(running = false, message = "已取消") }
        com.yisheng.app.platform.KeepAlive.stop()
    }

    private suspend fun synthSegment(
        client: BailianClient,
        model: String,
        providerVoiceId: String,
        segment: Segment,
        audioDir: File,
        text: String,
        instruction: String?,
        hotfix: String = "[]",
    ): Boolean {
        println("[yisheng][synth] 合成入参: text=${text.take(24)} instruction=$instruction hotfix=${hotfix.take(20)} voice=$providerVoiceId")
        val target = File(audioDir, cacheKey(model, providerVoiceId, text, instruction ?: "", 0, hotfix) + ".wav")
        if (target.isFile && target.length() > 44) return true
        return try {
            val result = client.synthesize(
                model = model,
                text = text,
                voice = providerVoiceId,
                instruction = instruction,
                seed = 0,
                hotFix = hotfix,
            )
            target.parentFile?.mkdirs()
            target.writeBytes(result.audio)
            LoudnessNormalizer.normalizeInPlace(target) // 响度归一（失败保持原样）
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
        fun cacheKey(model: String, voice: String, text: String, instruction: String, seed: Int, extra: String = ""): String {
            val raw = "$model|$voice|$text|$instruction|$seed|$extra"
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}

/** 段音频目录：profiles/<档案>/audio/<作品ID>/<章ID>（开发文档 4.6） */
fun audioDirFor(workId: String, chapterId: String): File =
    File(appSubDir("profiles", Repos.currentProfileId, "audio", workId, chapterId)).apply { mkdirs() }

/** 段音频文件路径（seed=0 的主缓存） */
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
