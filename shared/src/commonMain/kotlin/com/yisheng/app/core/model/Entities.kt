package com.yisheng.app.core.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 数据模型 v1.2（开发文档 4.2）：这些类同时是数据库里的表。
 * 除 Profile 外，所有记录都带 profileId，查询一律限定在当前档案内。
 */

/** 工作阶段（Work.stage） */
enum class WorkStage {
    /** 在文本库 */
    IN_TEXT_LIBRARY,
    /** 工作台进行中 */
    IN_WORKBENCH,
    /** 已入配音库 */
    IN_AUDIO_LIBRARY,
}

/** 片段标注来源 */
enum class TagSource {
    /** 用户手动贴的 */
    MANUAL,
    /** AI 的建议，还没确认（M2） */
    AI_SUGGESTED,
    /** 用户确认过的 AI 建议（M2） */
    AI_CONFIRMED,
}

/** 片段状态。TAGGED = 已标注（MANUAL 或 AI_CONFIRMED） */
enum class SegmentStatus { PENDING, TAGGED, SYNTHESIZING, READY, FAILED }

/** 重生成候选（M2 用，序列化成 JSON 存列里） */
data class AudioCandidate(
    val seed: Int,
    val emotion: String,
    val instruction: String,
    val audioPath: String,
    val selected: Boolean,
)

/** 档案。密码只存加盐哈希，不存明文 */
@Entity(tableName = "profiles")
data class Profile(
    @PrimaryKey val id: String,
    val name: String,
    val pinHash: String = "",
    val createdAt: Long = 0L,
)

/** 一部作品 */
@Entity(tableName = "works")
data class Work(
    @PrimaryKey val id: String,
    /** 下载器构造时留空，入库时由仓库填当前档案 */
    val profileId: String = "",
    val title: String,
    /** 来源站点标识：bilinovel / txt */
    val siteId: String,
    val sourceUrl: String,
    val author: String = "",
    val coverUrl: String = "",
    val createdAt: Long = 0L,
    /** 当前阶段：文本库 / 工作台进行中 / 已入配音库 */
    val stage: WorkStage = WorkStage.IN_TEXT_LIBRARY,
    /** 配对的翻译作品 id（D19：本作品出音频，翻译作品出显示文字）。空 = 没配对 */
    val translationWorkId: String = "",
)

/** 卷 */
@Entity(tableName = "volumes")
data class Volume(
    @PrimaryKey val id: String,
    val workId: String,
    val title: String,
    val order: Int,
)

/** 章。原始 HTML 落盘，数据库记路径 */
@Entity(tableName = "chapters", indices = [Index("workId"), Index("volumeId")])
data class Chapter(
    @PrimaryKey val id: String,
    val workId: String,
    val volumeId: String,
    val title: String,
    val order: Int,
    /** 章正文的文件路径（清理后的内容 HTML） */
    val htmlPath: String = "",
)

/**
 * 片段：合成和显示的最小单位（开发文档 3、4.2）。
 * 一行原文可能切成多个片段。
 */
@Entity(tableName = "segments", indices = [Index("chapterId"), Index("workId")])
data class Segment(
    @PrimaryKey val id: String,
    val chapterId: String,
    val workId: String,
    /** 章内顺序 */
    val order: Int,
    /** 用户可以在标注界面改（7.3） */
    val kind: SegmentKind = SegmentKind.NARRATION,
    /** 原文，用于显示 */
    val displayText: String,
    /** 送去合成的文本（去掉外层引号和装饰符号，不改写内容） */
    val speakText: String,
    /** 属于原第几段，用于判断段落间停顿 */
    val paragraphIndex: Int,
    /** 贴上的标签（Character.id）；null 表示未标注 */
    val tagId: String? = null,
    /** MANUAL（用户贴的）/ AI_SUGGESTED / AI_CONFIRMED；未标注为 null */
    val tagSource: TagSource? = null,
    /** AI 给出的把握 0–1；手动标注为 null */
    val confidence: Float? = null,
    /** M2 起使用 */
    val emotion: String = "calm",
    val intensity: Int = 1,
    val pace: String = "normal",
    val tone: String = "",
    /** 最终发给合成接口的指令 */
    val instruction: String = "",
    /** 实际合成时用的声线，默认取自标签绑定的声线 */
    val voiceId: String = "",
    val audioPath: String = "",
    val durationMs: Long = 0L,
    /** 重生成候选，序列化 JSON，最多 3 个（M2） */
    val candidatesJson: String = "[]",
    val status: SegmentStatus = SegmentStatus.PENDING,
    /** 用户确认过。批量重合成时不被覆盖 */
    val locked: Boolean = false,
    /** 手动修正的翻译文字（D19）。空 = 用配对作品按序对齐的结果 */
    val translationText: String = "",
    /** 静音段（只有标点的台词，如「……」）：不合成、不用标注（附录 A.4） */
    val silent: Boolean = false,
    /** AI 建议的说话人名（未确认）。确认后清空，tagId 落定 */
    val suggestedSpeaker: String = "",
    /** AI 建议的依据（一句话，界面上给用户判断用） */
    val suggestionReason: String = "",
    /** 句首拟声（附录 B：sighing/laughing/giggles/gasp/clears throat/cough） */
    val sfx: String = "",
)

/** 片段类型。MONOLOGUE 由用户或 AI 从 NARRATION 改成 */
enum class SegmentKind { NARRATION, DIALOGUE, MONOLOGUE }

/**
 * 角色标签：界面上是一枚带颜色的小牌子，数据上就是 Character。
 * 每部作品自带一枚 displayName="旁白" 的固定标签（id 固定 "narrator"）。
 * 新建的标签 voiceId 为空，绑声线在声线阶段操作。
 */
@Entity(tableName = "characters", indices = [Index("workId")])
data class Character(
    @PrimaryKey val id: String,
    val workId: String,
    val displayName: String,
    val aliases: List<String> = emptyList(),
    val colorArgb: Long = 0xFF607D8B,
    /** 绑定的声线（Voice.id）；空表示未绑定 */
    val voiceId: String = "",
    /** 标签栏里的排序 */
    val sortOrder: Int = 0,
    /** 语气设定（附录 B.1）：不超过 20 字，该标签的片段合成时都带上，M2 起使用 */
    val stylePrompt: String = "",
)

/**
 * 声线：从声优素材提取、已能在百炼使用的音色（百炼叫"音色"，同一东西）。
 * 同一条声线可以绑到多部作品的标签上。
 */
@Entity(tableName = "voices")
data class Voice(
    @PrimaryKey val id: String,
    val profileId: String,
    val displayName: String,
    /** 记录它来自哪位声优或角色 */
    val originName: String = "",
    /** 绑定的合成模型，音色不能跨模型使用 */
    val targetModel: String,
    /** 百炼返回的音色 ID；系统音色直接存系统音色名 */
    val providerVoiceId: String,
    val referenceAudioPath: String = "",
    val referenceText: String = "",
    val status: VoiceStatus = VoiceStatus.CREATING,
    val createdAt: Long = 0L,
)

enum class VoiceStatus { CREATING, READY, FAILED }

/** 应用设置，按档案保存。不含 Key 本身（Key 按档案在平台密钥库） */
@Entity(tableName = "settings")
data class Settings(
    @PrimaryKey val profileId: String,
    val baseUrl: String = "https://dashscope.aliyuncs.com/api/v1",
    val workspaceId: String = "",
    val ttsModel: String = "qwen-audio-3.1-tts-flash",
    val llmModel: String = "qwen-plus",
    val gapAfterSegmentMs: Int = 350,
    val gapAfterParagraphMs: Int = 900,
    /** 在线下载开关（开发文档 8.4） */
    val onlineDownloadEnabled: Boolean = true,
    /** 是否已完成接入向导 */
    val wizardDone: Boolean = false,
    /** 播放音量 0-1（应用内音量控制，用户实测反馈） */
    val playerVolume: Float = 1f,
)

/** 费用记录，追加写入数据库。客户端构造时 profileId 留空，入库时由仓库填当前档案 */
@Entity(tableName = "usage")
data class UsageRecord(
    @PrimaryKey(autoGenerate = true) val autoId: Long = 0,
    val profileId: String = "",
    val time: Long = 0L,
    val model: String = "",
    val characters: Int = 0,
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
    val workId: String = "",
    val chapterId: String = "",
)

/** 旁白固定标签的约定值 */
object NarratorTag {
    const val ID = "narrator"
    const val NAME = "旁白"
    const val COLOR = 0xFF8E8E93L
}
