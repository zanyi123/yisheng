package com.yisheng.app.core.model

import kotlinx.serialization.Serializable

/**
 * 数据模型，字段以开发文档 4.2 为准。
 * 唯一偏离：Volume 增加 chapters 字段（下载器接口按"卷-章"结构返回目录），
 * 已记入 DEVLOG 2026-11-30 V6 条目。
 */

/** 一部作品 */
@Serializable
data class Work(
    val id: String,
    val title: String,
    /** 来源站点标识，例如 "bilinovel" */
    val siteId: String,
    val sourceUrl: String,
    val author: String = "",
    val coverUrl: String = "",
    val createdAt: Long = 0L,
)

/** 卷。下载器返回的目录按卷组织，卷下带章节列表 */
@Serializable
data class Volume(
    val id: String,
    val workId: String,
    val title: String,
    val order: Int,
    val chapters: List<Chapter> = emptyList(),
)

/** 章。原始 HTML 由下载器落盘后填 [htmlPath] */
@Serializable
data class Chapter(
    val id: String,
    val workId: String,
    val volumeId: String,
    val title: String,
    /** 在全书章节里的顺序（从 0 开始） */
    val order: Int,
    val htmlPath: String = "",
)

/** 片段：合成和显示的最小单位（开发文档 3、4.2） */
@Serializable
data class Segment(
    val id: String,
    val chapterId: String,
    /** 章内顺序 */
    val order: Int,
    val kind: SegmentKind = SegmentKind.NARRATION,
    /** 原文，用于显示 */
    val displayText: String,
    /** 送去合成的文本（去掉外层引号和装饰符号，不改写内容） */
    val speakText: String,
    /** 属于原第几段，用于判断段落间停顿 */
    val paragraphIndex: Int,
    // ---- 以下字段 M2 标注阶段启用，先给默认值 ----
    val speakerCharacterId: String = "narrator",
    val confidence: Float = 1f,
    val emotion: String = "calm",
    val intensity: Int = 1,
    val pace: String = "normal",
    val tone: String = "",
    /** 最终发给合成接口的指令 */
    val instruction: String = "",
    val voiceId: String = "",
    val audioPath: String = "",
    val durationMs: Long = 0L,
    val status: SegmentStatus = SegmentStatus.PENDING,
    val locked: Boolean = false,
)

@Serializable
enum class SegmentKind { NARRATION, DIALOGUE, MONOLOGUE }

@Serializable
enum class SegmentStatus { PENDING, ANNOTATED, SYNTHESIZING, READY, FAILED }

/** 角色。旁白是 id="narrator" 的固定角色 */
@Serializable
data class Character(
    val id: String,
    val workId: String,
    val displayName: String,
    val aliases: List<String> = emptyList(),
    val colorArgb: Long = 0xFF607D8B,
    val voiceId: String = "",
)

/** 音色：复刻音色（或系统音色）在本 App 里的记录 */
@Serializable
data class Voice(
    val id: String,
    val displayName: String,
    /** 绑定的合成模型，音色不能跨模型使用 */
    val targetModel: String,
    /** 百炼返回的音色 ID */
    val providerVoiceId: String,
    val referenceAudioPath: String = "",
    val referenceText: String = "",
    val status: VoiceStatus = VoiceStatus.CREATING,
    val createdAt: Long = 0L,
)

@Serializable
enum class VoiceStatus { CREATING, READY, FAILED }

/** 应用设置。注意：不含 Key 本身，Key 在 SecretStore 里 */
@Serializable
data class Settings(
    val baseUrl: String = "https://dashscope.aliyuncs.com/api/v1",
    val workspaceId: String = "",
    val ttsModel: String = "qwen-audio-3.1-tts-flash",
    val llmModel: String = "qwen-plus",
    /** 单音色朗读用的默认音色 */
    val narrationVoiceId: String = "",
    val gapAfterSegmentMs: Int = 350,
    val gapAfterParagraphMs: Int = 900,
    /** 在线下载开关（开发文档 8.4，关闭后只能导入 TXT） */
    val onlineDownloadEnabled: Boolean = true,
    /** 是否已完成接入向导 */
    val wizardDone: Boolean = false,
)

/** 费用记录，追加写入 usage.jsonl */
@Serializable
data class UsageRecord(
    val time: Long,
    val model: String,
    val characters: Int,
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
    val chapterId: String = "",
)
