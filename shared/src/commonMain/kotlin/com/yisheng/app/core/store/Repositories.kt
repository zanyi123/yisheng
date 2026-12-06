package com.yisheng.app.core.store

import com.yisheng.app.core.bailian.BailianClient
import com.yisheng.app.core.db.AppDatabase
import com.yisheng.app.core.db.DatabaseProvider
import com.yisheng.app.core.model.Chapter
import com.yisheng.app.core.model.Character
import com.yisheng.app.core.model.NarratorTag
import com.yisheng.app.core.model.Profile
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.model.SegmentKind
import com.yisheng.app.core.model.SegmentStatus
import com.yisheng.app.core.model.Settings
import com.yisheng.app.core.model.TagSource
import com.yisheng.app.core.model.UsageRecord
import com.yisheng.app.core.model.Voice
import com.yisheng.app.core.model.VoiceStatus
import com.yisheng.app.core.model.Volume
import com.yisheng.app.core.model.Work
import com.yisheng.app.core.model.WorkStage
import com.yisheng.app.AppRuntime
import com.yisheng.app.core.pipeline.Splitter
import com.yisheng.app.core.pipeline.TranslationAligner
import com.yisheng.app.platform.appSubDir
import com.yisheng.app.platform.nowMs
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * 仓库层（开发文档 4.6）：界面和流程代码只通过这里存取数据，不直接碰数据库。
 * 全部查询限定在当前档案内。
 */
object Repos {

    val db: AppDatabase get() = DatabaseProvider.get()

    // ---------- 当前档案（M1 只有默认档案，界面在 M2） ----------

    const val DEFAULT_PROFILE_ID = "default"
    @Volatile
    var currentProfileId: String = DEFAULT_PROFILE_ID
        private set

    /** 启动时调用：没有档案就建默认档案 */
    suspend fun ensureDefaultProfile(): Profile {
        val dao = db.profileDao()
        dao.get(DEFAULT_PROFILE_ID)?.let { return it }
        val profile = Profile(
            id = DEFAULT_PROFILE_ID,
            name = "我的档案",
            createdAt = nowMs(),
        )
        dao.upsert(profile)
        // 默认设置
        if (db.settingsDao().get(DEFAULT_PROFILE_ID) == null) {
            db.settingsDao().upsert(Settings(profileId = DEFAULT_PROFILE_ID))
        }
        return profile
    }

    // ---------- 设置 ----------

    suspend fun loadSettings(): Settings =
        db.settingsDao().get(currentProfileId) ?: Settings(profileId = currentProfileId)

    suspend fun saveSettings(settings: Settings) {
        db.settingsDao().upsert(settings.copy(profileId = currentProfileId))
    }

    // ---------- 文本库 ----------

    fun worksByStage(stage: WorkStage): Flow<List<Work>> =
        db.workDao().byStage(currentProfileId, stage)

    /** 文本库作品（文本库 + 工作台进行中，7.1） */
    fun textLibraryWorks(): Flow<List<Work>> = db.workDao().textLibraryFlow(currentProfileId)

    /** 配音库作品（已入配音库） */
    fun audioLibraryWorks(): Flow<List<Work>> = db.workDao().byStage(currentProfileId, WorkStage.IN_AUDIO_LIBRARY)

    suspend fun getWork(workId: String): Work? = db.workDao().get(workId)

    suspend fun volumesOf(workId: String): List<Volume> = db.volumeDao().byWork(workId)

    suspend fun chaptersOf(volumeId: String): List<Chapter> = db.chapterDao().byVolume(volumeId)

    suspend fun chaptersOfWork(workId: String): List<Chapter> = db.chapterDao().byWork(workId)

    suspend fun getChapter(id: String): Chapter? = db.chapterDao().get(id)

    suspend fun chapterContent(chapter: Chapter): String? {
        if (chapter.htmlPath.isBlank()) return null
        val f = File(chapter.htmlPath)
        return if (f.isFile) f.readText() else null
    }

    /** 作品文件根目录：profiles/<档案>/works/<作品ID> */
    fun workDir(workId: String): File =
        File(appSubDir("profiles", currentProfileId, "works", workId)).apply { mkdirs() }

    /**
     * 导入一部作品（目录 + 卷章结构入库），作品进入文本库。
     * caller 已通过下载器拿到 Work 和 volumes；章内容尚未下载。
     */
    suspend fun importWork(work: Work, volumes: List<Volume>, chapters: List<Chapter>) {
        val withProfile = work.copy(profileId = currentProfileId, createdAt = nowMs())
        db.workDao().upsert(withProfile)
        db.volumeDao().upsertAll(volumes)
        db.chapterDao().upsertAll(chapters)
    }

    /** 保存章内容到文件并更新路径 */
    suspend fun saveChapterContent(chapter: Chapter, contentHtml: String) {
        val dir = File(workDir(chapter.workId), "chapters").apply { mkdirs() }
        val f = File(dir, "${chapter.id}.html")
        f.writeText(contentHtml)
        db.chapterDao().updateHtmlPath(chapter.id, f.path)
    }

    suspend fun deleteWork(workId: String) {
        // 两步删除（4.6）：先大文件，再数据库记录；每步可独立重来
        workDir(workId).deleteRecursively()
        db.segmentDao().deleteByWork(workId)
        db.workDao().delete(workId)
        db.volumeDao().deleteByWork(workId)
        db.chapterDao().deleteByWork(workId)
        db.characterDao().byWork(workId).forEach { db.characterDao().delete(it.id) }
    }

    // ---------- 工作台：切分 / 标签 / 片段 ----------

    /** 章进入工作台：规则切分成片段（幂等：已有片段不重复切） */
    suspend fun ensureSegments(workId: String, chapterId: String) {
        if (db.segmentDao().byChapter(chapterId).isNotEmpty()) return
        val chapter = db.chapterDao().get(chapterId) ?: return
        val content = chapterContent(chapter) ?: return
        ensureNarratorTag(workId)
        val segments = Splitter.split(workId, chapterId, content)
        db.segmentDao().upsertAll(segments)
    }

    /** 每部作品自带一枚固定的"旁白"标签 */
    suspend fun ensureNarratorTag(workId: String) {
        val dao = db.characterDao()
        if (dao.get(NarratorTag.ID + "_$workId") == null) {
            dao.upsert(
                Character(
                    id = NarratorTag.ID + "_$workId",
                    workId = workId,
                    displayName = NarratorTag.NAME,
                    colorArgb = NarratorTag.COLOR,
                    sortOrder = -1,
                )
            )
        }
    }

    fun tagsFlow(workId: String): Flow<List<Character>> = db.characterDao().byWorkFlow(workId)

    suspend fun tagsOf(workId: String): List<Character> = db.characterDao().byWork(workId)

    suspend fun newTag(workId: String, name: String, colorArgb: Long): Character {
        val existing = db.characterDao().byWork(workId)
        val tag = Character(
            id = "tag_${nowMs()}",
            workId = workId,
            displayName = name,
            colorArgb = colorArgb,
            sortOrder = existing.size,
        )
        db.characterDao().upsert(tag)
        return tag
    }

    suspend fun renameTag(tagId: String, name: String) {
        val tag = db.characterDao().get(tagId) ?: return
        db.characterDao().upsert(tag.copy(displayName = name))
    }

    /** 删除标签：贴在片段上的引用一并清空（界面已提示"片段会变回未标注"） */
    suspend fun deleteTag(tagId: String) {
        db.segmentDao().clearTag(tagId)
        db.characterDao().delete(tagId)
    }

    /** 给标签绑定声线（声线阶段） */
    suspend fun bindVoiceToTag(tagId: String, voiceId: String) {
        db.characterDao().bindVoice(tagId, voiceId)
    }

    fun segmentsFlow(chapterId: String): Flow<List<Segment>> = db.segmentDao().byChapterFlow(chapterId)

    suspend fun segmentsOf(chapterId: String): List<Segment> = db.segmentDao().byChapter(chapterId)

    suspend fun getSegment(id: String): Segment? = db.segmentDao().get(id)

    suspend fun updateSynthResult(segmentId: String, status: SegmentStatus, audioPath: String, durationMs: Long, voiceId: String) =
        db.segmentDao().updateSynthResult(segmentId, status.name, audioPath, durationMs, voiceId)

    /** 贴标签（点选或拖动，手动模式） */
    suspend fun tagSegment(segmentId: String, tagId: String) {
        val seg = db.segmentDao().get(segmentId) ?: return
        db.segmentDao().update(
            seg.copy(tagId = tagId, tagSource = TagSource.MANUAL, confidence = null, status = SegmentStatus.TAGGED)
        )
    }

    /** 拆下标签：变回未标注 */
    suspend fun untagSegment(segmentId: String) {
        val seg = db.segmentDao().get(segmentId) ?: return
        db.segmentDao().update(seg.copy(tagId = null, tagSource = null, confidence = null, status = SegmentStatus.PENDING))
    }

    /** 片段拆分成两个：[current 长度 splitAt] 前半留原 ID，后半新建 */
    suspend fun splitSegment(segmentId: String, splitAtDisplayTextEnd: Int, splitAtSpeakTextEnd: Int): Segment? {
        val seg = db.segmentDao().get(segmentId) ?: return null
        val head = seg.copy(
            displayText = seg.displayText.take(splitAtDisplayTextEnd),
            speakText = seg.speakText.take(splitAtSpeakTextEnd),
        )
        val tail = seg.copy(
            id = seg.id + "_x${nowMs() % 100000}",
            displayText = seg.displayText.drop(splitAtDisplayTextEnd),
            speakText = seg.speakText.drop(splitAtSpeakTextEnd),
            status = SegmentStatus.PENDING,
            tagId = null,
            tagSource = null,
            audioPath = "",
            durationMs = 0,
            locked = false,
        )
        db.segmentDao().update(head)
        db.segmentDao().upsertAll(reorderAfterInsert(seg.chapterId, seg.order, tail))
        return tail
    }

    /** 与下一个片段合并：文本并进当前片段，后面的片段 order 前移 */
    suspend fun mergeWithNext(segmentId: String) {
        val seg = db.segmentDao().get(segmentId) ?: return
        val siblings = db.segmentDao().byChapter(seg.chapterId)
        val next = siblings.firstOrNull { it.order > seg.order } ?: return
        val rebuilt = siblings
            .filter { it.id != next.id }
            .map {
                var s = if (it.order > next.order) it.copy(order = it.order - 1) else it
                if (s.id == seg.id) {
                    s = s.copy(
                        displayText = s.displayText + next.displayText,
                        speakText = s.speakText + next.speakText,
                    )
                }
                s
            }
        db.segmentDao().deleteByChapter(seg.chapterId)
        db.segmentDao().upsertAll(rebuilt)
    }

    /** 在 order 处插入片段并重排其后的所有片段 */
    private suspend fun reorderAfterInsert(chapterId: String, insertAtOrder: Int, newSegment: Segment): List<Segment> {
        val siblings = db.segmentDao().byChapter(chapterId)
        val updated = siblings
            .filter { it.id != newSegment.id }
            .map { if (it.order > insertAtOrder) it.copy(order = it.order + 1) else it }
        db.segmentDao().deleteByChapter(chapterId)
        val all = updated + newSegment
        db.segmentDao().upsertAll(all)
        return all
    }

    /** 改类型：旁白 ↔ 台词（7.3 长按菜单） */
    suspend fun changeKind(segmentId: String, newKind: SegmentKind) {
        val seg = db.segmentDao().get(segmentId) ?: return
        db.segmentDao().update(seg.copy(kind = newKind))
    }

    /** 锁定 / 解锁 */
    suspend fun setLocked(segmentId: String, locked: Boolean) {
        val seg = db.segmentDao().get(segmentId) ?: return
        db.segmentDao().update(seg.copy(locked = locked))
    }

    /** 确认完成：作品进入配音库 */
    suspend fun confirmComplete(workId: String) {
        db.workDao().updateStage(workId, WorkStage.IN_AUDIO_LIBRARY)
    }

    suspend fun backToWorkbench(workId: String) {
        db.workDao().updateStage(workId, WorkStage.IN_WORKBENCH)
    }

    // ---------- 双语对齐（D19） ----------

    /** 配对翻译作品（听日文原文、看中文翻译）。传空串解除配对 */
    suspend fun setTranslationPair(workId: String, translationWorkId: String) {
        db.workDao().updateTranslationPair(workId, translationWorkId)
    }

    /** 手动修正某片段的翻译文字（错位修）；传空串恢复自动对齐 */
    suspend fun setSegmentTranslation(segmentId: String, text: String) {
        db.segmentDao().updateTranslationText(segmentId, text)
    }

    /**
     * 一章全部片段的翻译（播放页显示用，D19）。键=片段 id；没有翻译的不在表里。
     * 优先级：手动修正 > AI 对齐（每章跑一次，结果落库）> 顺序块自动对齐（AI 失败时兜底）。
     */
    suspend fun translationsForChapter(work: Work, chapterId: String): Map<String, String> {
        val segments = db.segmentDao().byChapter(chapterId)
        val manual = segments
            .filter { it.translationText.isNotBlank() }
            .associate { it.id to it.translationText }
            .toMutableMap()
        if (work.translationWorkId.isBlank()) return manual

        val chapter = db.chapterDao().get(chapterId) ?: return manual
        // 哔哩目录每卷开头的「插图」占位章不参与对齐（无文字内容，会造成错位）
        val cnChapter = db.chapterDao().byWork(work.translationWorkId)
            .filter { it.title.trim() != "插图" }
            .getOrNull(chapter.order) ?: return manual

        if (cnChapter.htmlPath.isBlank()) return manual
        // 翻译章可能从没打开过工作台；切分幂等（已切分则直接返回）
        ensureSegments(work.translationWorkId, cnChapter.id)
        val cnSegments = db.segmentDao().byChapter(cnChapter.id)

        // 手动修正没有覆盖全章时，跑一次 AI 对齐（结果写进 translationText，之后不再调用）
        if (manual.size < segments.size) {
            val ai = runAiAlignment(work.translationWorkId, segments, cnSegments)
            if (ai != null && ai.isNotEmpty()) {
                for ((segId, text) in ai) {
                    db.segmentDao().updateTranslationText(segId, text)
                }
                val merged = ai.toMutableMap()
                for ((id, t) in manual) merged[id] = t // 手动修正优先
                return merged
            }
        }

        // 回落：顺序块自动对齐（手动修正仍优先）
        for ((id, t) in TranslationAligner.chapterTranslations(segments, cnSegments)) {
            manual.putIfAbsent(id, t)
        }
        return manual
    }

    /**
     * AI 段落对齐：把两版段落列表交给大模型。成功返回 片段id→中文（可部分）；
     * 无 Key / 网络失败 / 解析失败返回 null（调用方回落自动对齐）。
     */
    private suspend fun runAiAlignment(
        translationWorkId: String,
        jpSegments: List<Segment>,
        cnSegments: List<Segment>,
    ): Map<String, String>? {
        val client = AppRuntime.client() ?: return null
        return try {
            val jpParas = paragraphsOf(jpSegments)
            val cnParas = paragraphsOf(cnSegments)
            if (jpParas.isEmpty() || cnParas.isEmpty()) return null
            val raw = client.chat(
                system = "你是排版对齐助手，只输出 JSON 数组本身。",
                user = TranslationAligner.alignmentPrompt(jpParas, cnParas),
                model = AppRuntime.settings.llmModel,
            )
            val mapping = TranslationAligner.parseAiAlignment(raw)
            if (mapping.isEmpty()) return null
            TranslationAligner.translationsFromMapping(jpSegments, cnSegments, mapping)
        } catch (e: Throwable) {
            println("[yisheng][ai-align] 失败: ${e::class.simpleName}: ${e.message}")
            null
        }
    }

    /** 按段落号分块取整段文字（块内按 order 拼接），序号=列表位置=段落号 */
    private fun paragraphsOf(segments: List<Segment>): List<String> =
        segments.sortedBy { it.order }
            .groupBy { it.paragraphIndex }
            .map { (_, segs) -> segs.sortedBy { it.order }.joinToString("") { it.displayText } }

    /** 文本库全部作品（配对翻译源的选择列表用） */
    suspend fun allWorks(): List<Work> = db.workDao().all(currentProfileId)

    // ---------- 声线库 ----------

    fun voicesFlow(): Flow<List<Voice>> = db.voiceDao().byProfileFlow(currentProfileId)

    suspend fun readyVoices(): List<Voice> = db.voiceDao().readyByProfile(currentProfileId)

    suspend fun saveVoice(voice: Voice) {
        db.voiceDao().upsert(voice.copy(profileId = currentProfileId))
    }

    suspend fun renameVoice(id: String, name: String) = db.voiceDao().rename(id, name)

    suspend fun deleteVoice(id: String) {
        // 声线被标签绑定的：解绑（标签保留，变回未绑定）
        db.voiceDao().delete(id)
    }

    fun voiceDir(voiceId: String): File =
        File(appSubDir("profiles", currentProfileId, "voices", voiceId)).apply { mkdirs() }

    /** 某声线绑定的标签数（声线库展示用） */
    suspend fun boundTagCount(voiceId: String, profileWorkIds: List<String>): Int =
        profileWorkIds.sumOf { wId -> db.characterDao().byWork(wId).count { it.voiceId == voiceId } }

    // ---------- 费用 ----------

    suspend fun addUsage(record: UsageRecord) {
        db.usageDao().insert(record.copy(profileId = currentProfileId, time = nowMs()))
    }

    suspend fun usageRecords(): List<UsageRecord> = db.usageDao().byProfile(currentProfileId)

    /** 估算费用（5.6）：cosyvoice 按字符，qwen 按 token */
    suspend fun estimateCost(): Double {
        val records = usageRecords()
        return records.sumOf { r ->
            when {
                r.model.startsWith("cosyvoice") -> r.characters * 0.8 / 10000
                else -> r.inputTokens * 1.5 / 1_000_000 + r.outputTokens * 12.0 / 1_000_000
            }
        }
    }
}
