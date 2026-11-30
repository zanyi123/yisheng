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
