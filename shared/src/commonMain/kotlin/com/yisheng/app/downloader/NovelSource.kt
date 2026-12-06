package com.yisheng.app.downloader

import com.yisheng.app.core.model.Chapter
import com.yisheng.app.core.model.Volume
import com.yisheng.app.core.model.Work
import com.yisheng.app.downloader.bilinovel.BiliNovelSource
import com.yisheng.app.downloader.narou.NarouSource

/**
 * 目录数据：卷列表 + 全书章列表（章带 volumeId，order 即全书顺序）。
 */
data class CatalogData(
    val volumes: List<Volume>,
    val chapters: List<Chapter>,
)

/**
 * 正文来源的统一接口（开发文档 8.4）。
 * 其余代码只准 import 本文件，不得 import 下载器的任何实现细节。
 */
interface NovelSource {
    /** 来源名称，如"哔哩轻小说" */
    val name: String

    /** 是否支持这个网址 */
    fun supportsUrl(url: String): Boolean

    /** 作品网址 → 作品信息 */
    suspend fun getNovel(url: String): Work

    /** 目录：卷列表 + 按全书顺序排列的章列表 */
    suspend fun getCatalog(work: Work): CatalogData

    /**
     * 章的完整正文，返回还原段落顺序并清理后的内容 HTML
     * （只有 <p> 正文段与插图 <img>，无脚本、广告节点）。
     * 失败抛 [DownloaderException]。
     */
    suspend fun getChapter(chapter: Chapter): String
}

/** 下载器对外的统一错误类型 */
class DownloaderException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** 已接入的来源（开发文档 8.4：整体可移除——删对应来源包、删这里一行） */
private val registeredSources: List<NovelSource> = listOf(
    BiliNovelSource(),
    NarouSource(),
)

/** 按网址挑来源；没有支持的来源时返回 null */
fun novelSourceFor(url: String): NovelSource? =
    registeredSources.firstOrNull { it.supportsUrl(url) }
