package com.yisheng.app.downloader.bilinovel

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.nodes.Element
import com.yisheng.app.core.model.Chapter
import com.yisheng.app.core.model.Volume
import com.yisheng.app.core.model.Work
import com.yisheng.app.downloader.CatalogData
import com.yisheng.app.downloader.DownloaderException
import com.yisheng.app.downloader.NovelSource
import com.yisheng.app.platform.nowMs

/**
 * 哔哩轻小说（linovelib.com / bilinovel.com / bilinovel.net 及其子域）。
 * 移植自 bili_novel_packer（MIT）lib/light_novel/bili_novel/bili_novel_source.dart。
 * 许可证 MIT，"关于"页需保留原项目版权声明（见开发文档 8.1）。
 */
class BiliNovelSource : NovelSource {

    override val name: String = "哔哩轻小说"

    private val pipeline = TextRequestPipeline(USER_AGENT)

    /** 仅供同包测试发现作品网址用 */
    internal val requestPipeline: TextRequestPipeline get() = pipeline
    private val chapterLogResolver = ChapterLogResolver { url -> pipeline.getText(url) }

    override fun supportsUrl(url: String): Boolean = URL_REGEX.containsMatchIn(url)

    /** 释放网络资源（App 生命周期结束时调用） */
    suspend fun close() = pipeline.close()

    override suspend fun getNovel(url: String): Work {
        val id = extractId(url)
        val actualUrl = "${pipeline.baseUrl}/novel/$id.html"
        val html = pipeline.getText(actualUrl)
        return parseNovel(actualUrl, id, Ksoup.parse(html))
    }

    override suspend fun getCatalog(work: Work): CatalogData {
        val url = "/novel/${work.id}/catalog"
        val html = pipeline.getText(pipeline.baseUrl + url)
        val doc = Ksoup.parse(html)
        val items = doc.select(".volume-chapters > li")
        if (items.isEmpty()) throw DownloaderException("目录获取为空: $url")

        // 对齐 Dart 版：先建一个隐式卷（没有卷标题时整本书就是这一卷）
        val tempVolumes = mutableListOf<TempVolume>()
        var current = TempVolume(id = "${work.id}-v1", title = "", order = 0)

        for (item in items) {
            val classes = item.attr("class")
            when {
                classes.contains("chapter-bar") -> {
                    tempVolumes.add(current)
                    current = TempVolume(
                        id = "${work.id}-v${tempVolumes.size + 1}",
                        title = item.text(),
                        order = tempVolumes.size,
                    )
                }

                classes.contains("volume-cover") -> {
                    // 卷封面：第一版不存卷封面，跳过
                }

                classes.contains("jsChapter") -> {
                    val link = item.selectFirst("a")
                        ?: throw DownloaderException("目录章节缺少链接: ${item.text()}")
                    val href = link.attr("href")
                    if (href.contains("javascript")) {
                        // 链接缺失（旧版目录格式）：先放占位章，之后用相邻章节反推链接
                        current.chapters.add(
                            Chapter(
                                id = PLACEHOLDER_PREFIX + current.chapters.size,
                                workId = work.id,
                                volumeId = current.id,
                                title = link.text(),
                                order = tempVolumes.sumOf { it.chapters.size } + current.chapters.size,
                            )
                        )
                    } else {
                        val chapterUrl = "${pipeline.baseUrl}$href"
                        val chapterId = chapterIdFromUrl(chapterUrl)
                            ?: throw DownloaderException("章节链接里取不到 ID: $chapterUrl")
                        current.chapters.add(
                            Chapter(
                                id = chapterId,
                                workId = work.id,
                                volumeId = current.id,
                                title = link.text(),
                                order = tempVolumes.sumOf { it.chapters.size } + current.chapters.size,
                            )
                        )
                    }
                }
            }
        }
        tempVolumes.add(current)
        if (tempVolumes.isEmpty()) throw DownloaderException("目录解析后没有卷: $url")

        resolveMissingChapterUrls(tempVolumes)

        return CatalogData(
            volumes = tempVolumes.map { Volume(it.id, work.id, it.title, it.order) },
            chapters = tempVolumes.flatMap { it.chapters },
        )
    }

    /**
     * 补全 href 为 javascript: 的章节链接（对齐 Dart 版 _getChapterUrl）：
     * 1) 取下一章第一页里的"上一章"链接反推；2) 否则取上一章，沿"下一页"走到
     * 末页，从末页的"下一章"拿当前章链接。最多探 20 页。
     */
    private suspend fun resolveMissingChapterUrls(volumes: MutableList<TempVolume>) {
        val allChapters = volumes.flatMap { it.chapters }
        for ((index, chapter) in allChapters.withIndex()) {
            if (!chapter.id.startsWith(PLACEHOLDER_PREFIX)) continue

            val resolvedUrl = allChapters.getOrNull(index + 1)
                ?.takeIf { !it.id.startsWith(PLACEHOLDER_PREFIX) }
                ?.let { next -> fetchPageNavigation(rebuildChapterUrl(next)).prevChapterUrl }
                ?: run {
                    val prev = allChapters.getOrNull(index - 1)
                        ?.takeIf { !it.id.startsWith(PLACEHOLDER_PREFIX) }
                        ?: throw DownloaderException("无法反推章节链接（前后章都没有链接）: ${chapter.title}")
                    var pageUrl: String? = rebuildChapterUrl(prev)
                    var nextChapterUrl: String? = null
                    for (probe in 0 until MAX_URL_PROBES) {
                        val current = pageUrl ?: break
                        val nav = fetchPageNavigation(current)
                        if (nav.nextPageUrl == null) {
                            nextChapterUrl = nav.nextChapterUrl
                            break
                        }
                        pageUrl = nav.nextPageUrl
                    }
                    nextChapterUrl
                }
                ?: throw DownloaderException("反推章节链接失败（导航里没有相邻章链接）: ${chapter.title}")

            val id = chapterIdFromUrl(resolvedUrl)
                ?: throw DownloaderException(
                    "反推的章节链接里取不到 ID（resolved=$resolvedUrl）: ${chapter.title}"
                )
            replaceChapter(volumes, chapter.id, chapter.copy(id = id))
        }
    }

    private fun replaceChapter(
        volumes: List<TempVolume>,
        oldId: String,
        newChapter: Chapter,
    ) {
        for (volume in volumes) {
            val index = volume.chapters.indexOfFirst { it.id == oldId }
            if (index >= 0) {
                volume.chapters[index] = newChapter
                return
            }
        }
    }

    override suspend fun getChapter(chapter: Chapter): String {
        if (chapter.id.startsWith(PLACEHOLDER_PREFIX)) {
            throw DownloaderException(
                "章节「${chapter.title}」还是占位 ID，请先重新拉取目录（getCatalog）"
            )
        }
        val body = Ksoup.parseBodyFragment("").body()

        var pageUrl: String? = rebuildChapterUrl(chapter)
        while (pageUrl != null) {
            val html = pipeline.getText(pageUrl)
            val doc = Ksoup.parse(html)

            val content = CONTENT_SELECTORS.firstNotNullOfOrNull { selector ->
                doc.selectFirst(selector)
            } ?: throw DownloaderException("章节页找不到正文容器($CONTENT_SELECTORS): $pageUrl")

            cleanChapterContent(content)
            restoreChapterContent(doc, content)

            for (child in content.children()) {
                body.appendChild(child)
            }
            pageUrl = parseNavigation(doc).nextPageUrl
        }

        HtmlUtil.unescape(body)
        HtmlUtil.removeLineBreak(body)
        normalizeImg(body)
        return body.html()
    }

    // ---------- 详情页解析 ----------

    private fun parseNovel(url: String, id: String, doc: Document): Work {
        val title = doc.selectFirst(".book-title")?.text()
            ?: throw DownloaderException("详情页取不到书名: $url")
        val author = doc.selectFirst(".book-rand-a span")?.text().orEmpty()
        val cover = doc.selectFirst(".book-layout img")?.attr("src").orEmpty()
        return Work(
            id = id,
            title = title,
            siteId = SITE_ID,
            sourceUrl = url,
            author = author,
            coverUrl = fixImgSrcValue(cover),
            createdAt = nowMs(),
        )
    }

    private fun extractId(url: String): String =
        URL_REGEX.find(url)?.groupValues?.get(1)
            ?: throw DownloaderException("不支持的URL: $url")

    // ---------- 章节页 ----------

    /** 清理正文容器：去广告、插图容器、脚本，以及类名形如"字母+4位数字"的疑似注释节点 */
    private fun cleanChapterContent(content: Element) {
        val removeSelectors = listOf("div", "ins", "figure", "fig", "br", "script", ".tp", ".bd")
        for (selector in removeSelectors) {
            for (element in content.select(selector).toList()) element.remove()
        }
        HtmlUtil.removeElementsByPattern(content, "[a-z]\\d{4}")
    }

    private suspend fun restoreChapterContent(doc: Document, content: Element) {
        val params = chapterLogResolver.getShuffleParams(pipeline.baseUrl, doc)
        if (params != null) BiliNovelRestore.restore(content, params)
    }

    /** 拉取一页并解析四个导航地址（上一页/下一页/上一章/下一章） */
    private suspend fun fetchPageNavigation(url: String): PageNavigation {
        val doc = Ksoup.parse(pipeline.getText(url))
        return parseNavigation(doc)
    }

    /**
     * 取页面里的 url_previous:'…',url_next:'…'，再按 #footlink 前后链接的
     * 文字判断是页还是章（对齐 Dart 版 _getChapterNavigation）：
     * 上一页/下一页 → 页；返回目录 → 忽略；其余 → 上一章/下一章。
     */
    private fun parseNavigation(doc: Document): PageNavigation {
        val match = PAGE_URL_REGEX.find(doc.outerHtml())
        val prevUrl = match?.groupValues?.getOrNull(1)
        val nextUrl = match?.groupValues?.getOrNull(2)
        val prev = doc.selectFirst("#footlink a.prevlink")
        val next = doc.selectFirst("#footlink a.nextlink")

        var prevPage: String? = null
        var nextPage: String? = null
        var prevChapter: String? = null
        var nextChapter: String? = null

        if (prev != null && prevUrl != null) {
            if (prev.text() in PREVIOUS_PAGE_TEXTS) {
                prevPage = pipeline.baseUrl + prevUrl
            } else if (prev.text() != CATALOG_TEXT) {
                prevChapter = pipeline.baseUrl + prevUrl
            }
        }
        if (next != null && nextUrl != null) {
            if (next.text() in NEXT_PAGE_TEXTS) {
                nextPage = pipeline.baseUrl + nextUrl
            } else if (next.text() != CATALOG_TEXT) {
                nextChapter = pipeline.baseUrl + nextUrl
            }
        }
        return PageNavigation(prevPage, nextPage, prevChapter, nextChapter)
    }

    private fun normalizeImg(root: Element) {
        val allowedImageAttributes = setOf(
            "alt", "class", "dir", "height", "id", "ismap", "lang",
            "longdesc", "style", "title", "usemap", "width", "src", "xml:lang",
        )
        for (img in root.select("img").toList()) {
            val src = img.attr("data-src").ifEmpty { img.attr("src") }
            if (src.isNotEmpty()) img.attr("src", fixImgSrcValue(src))
            val attrKeys = img.attributes().map { it.attributeKey }
            for (key in attrKeys) {
                if (key !in allowedImageAttributes) img.removeAttr(key)
            }
            img.attr("alt", "")
        }
    }

    /** 补全相对地址、去协议相对 //、纠正恶意拼接，对齐 Dart 版 _fixImgSrc */
    private fun fixImgSrcValue(src: String): String {
        var value = src
        if (value.startsWith("data:image")) return value
        if (value.contains("<")) return ""
        if (value.startsWith("//")) value = "https:$value"
        if (!value.startsWith("http")) value = "${pipeline.baseUrl}/$value"
        value = value.replace("https://https://", "https://")
        value = value.replace("\uD835\uDE23", "b")
        return value
    }

    /** 目录解析期的临时卷结构（chapters 可变） */
    private class TempVolume(
        val id: String,
        val title: String,
        val order: Int,
        val chapters: MutableList<Chapter> = mutableListOf(),
    )

    /** 一页的前后导航地址 */
    private data class PageNavigation(
        val prevPageUrl: String?,
        val nextPageUrl: String?,
        val prevChapterUrl: String?,
        val nextChapterUrl: String?,
    )

    companion object {
        private const val SITE_ID = "bilinovel"
        private const val PLACEHOLDER_PREFIX = "js_"
        private const val CATALOG_TEXT = "返回目录"
        private const val MAX_URL_PROBES = 20

        private val URL_REGEX = Regex(
            "(?:https?://[^/]*?(?:linovelib\\.com|bilinovel\\.(?:com|net)))/(?:novel|download)/(\\d+)"
        )

        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        private val CONTENT_SELECTORS = listOf("#acontent", ".bcontent")

        private val PREVIOUS_PAGE_TEXTS = setOf("上一页", "上一頁")
        private val NEXT_PAGE_TEXTS = setOf("下一页", "下一頁")

        private val PAGE_URL_REGEX = Regex("url_previous:'(.*?)',url_next:'(.*?)'")

        /** 从 /novel/{bookId}/{chapterId}.html 或 …_{page}.html 里取章节 ID */
        private fun chapterIdFromUrl(url: String): String? =
            Regex("/novel/\\d+/(\\d+)(?:_\\d+)?\\.html").find(url)?.groupValues?.get(1)

        /** M0 阶段：由 书ID + 章ID 重建章节第一页 URL（分页跟着"下一页"链接走完） */
        private fun rebuildChapterUrl(chapter: Chapter): String =
            "${TextRequestPipeline.DEFAULT_BASE_URL}/novel/${chapter.workId}/${chapter.id}.html"
    }
}
