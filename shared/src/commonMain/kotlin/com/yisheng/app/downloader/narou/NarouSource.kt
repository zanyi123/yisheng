package com.yisheng.app.downloader.narou

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import com.yisheng.app.core.model.Chapter
import com.yisheng.app.core.model.Volume
import com.yisheng.app.core.model.Work
import com.yisheng.app.downloader.CatalogData
import com.yisheng.app.downloader.DownloaderException
import com.yisheng.app.downloader.NovelSource
import com.yisheng.app.platform.nowMs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 小説家になろう（syosetu.com）来源（开发文档 8.1 v1.5 增补、D18）。
 * 元数据用官方なろう小説API；目录和正文按 2026-12 抓样核对的页面结构解析
 * （索引 .p-eplist__*、正文 div.js-novel-text）。页面改版时更新本包。
 * 与 bilinovel 包互不依赖（8.4 隔离：可整体移除）。
 *
 * なろう没有卷，只有「章」分组（.p-eplist__chapter-title）；章之前的散话归入
 * 「未分卷」卷。话码只在作品内唯一，所以章 ID 带 ncode 前缀保证全局唯一。
 */
class NarouSource : NovelSource {

    override val name: String = "小説家になろう"

    private val pipeline = NarouHttp()

    // ---- 网址识别 ----

    private val ncodeInUrl = Regex("syosetu\\.com/([nN][0-9]{2}[a-zA-Z0-9]{3,6})")
    private val bareNcode = Regex("^([nN][0-9]{2}[a-zA-Z0-9]{3,6})$")

    override fun supportsUrl(url: String): Boolean =
        ncodeInUrl.containsMatchIn(url) || bareNcode.matches(url.trim())

    /** 从网址或裸 ncode 里提取作品编号（统一小写：なろう对大写 ncode 返回 meta-refresh 提示页，不是真页面） */
    fun extractNcode(url: String): String {
        val m = ncodeInUrl.find(url) ?: bareNcode.find(url.trim())
            ?: throw DownloaderException("网址不像なろう的作品：请给 ncode.syosetu.com/nXXXX 形式的网址，或直接给 ncode")
        return m.groupValues[1].lowercase()
    }

    /** 18 禁站（novel18.syosetu.com）第一版不支持，单独报错 */
    fun checkSiteSupported(url: String) {
        if (url.contains("novel18.")) {
            throw DownloaderException("暂不支持 18 禁作品（novel18.syosetu.com）")
        }
    }

    // ---- NovelSource ----

    override suspend fun getNovel(url: String): Work {
        checkSiteSupported(url)
        val ncode = extractNcode(url)
        val json = pipeline.getText(
            "https://api.syosetu.com/novelapi/api/?out=json&ncode=$ncode&of=t-n-w-ga-s"
        )
        return parseNovelApi(json, ncode)
            ?: throw DownloaderException("なろう上没找到作品 $ncode（检查 ncode 是否正确）")
    }

    override suspend fun getCatalog(work: Work): CatalogData {
        checkSiteSupported(work.sourceUrl)
        val ncode = work.id
        val volumes = mutableListOf<Volume>()
        val chapters = mutableListOf<Chapter>()

        var pageNo = 1
        var lastPage = 1
        while (pageNo <= lastPage) {
            val url = "https://ncode.syosetu.com/$ncode/" + if (pageNo > 1) "?p=$pageNo" else ""
            val doc = Ksoup.parse(pipeline.getText(url), url)
            if (pageNo == 1) {
                if (doc.selectFirst(".p-eplist__subtitle") == null) {
                    // 短篇：没有话列表，整篇就是一章，正文就在本页
                    val v = Volume(id = "$ncode-v1", workId = work.id, title = "未分卷", order = 0)
                    val c = Chapter(
                        id = "$ncode-top", workId = work.id, volumeId = v.id,
                        title = work.title, order = 0,
                    )
                    return CatalogData(listOf(v), listOf(c))
                }
                lastPage = maxIndexPage(doc).coerceAtMost(MAX_CATALOG_PAGES)
            }
            parseIndexPage(doc, ncode, volumes, chapters)
            pageNo++
        }
        if (chapters.isEmpty()) throw DownloaderException("目录为空：$ncode")
        return CatalogData(volumes, chapters)
    }

    override suspend fun getChapter(chapter: Chapter): String {
        val ncode = chapter.workId
        val url = if (chapter.id.endsWith("-top")) {
            "https://ncode.syosetu.com/$ncode/"
        } else {
            "https://ncode.syosetu.com/$ncode/${chapter.id.substringAfter('-')}/"
        }
        return parseEpisodeBody(Ksoup.parse(pipeline.getText(url), url))
            ?: throw DownloaderException("正文没解析出来：${chapter.title}（$url）")
    }

    // ---- 纯解析函数（离线回归用） ----

    /** 官方 API 的 JSON → 作品信息；没有这部作品时返回 null */
    fun parseNovelApi(json: String, ncode: String): Work? {
        val arr = Json.parseToJsonElement(json).jsonArray
        if (arr.size < 2) return null
        val obj = arr[1].jsonObject
        val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: return null
        return Work(
            id = ncode.lowercase(),
            title = title.trim(),
            siteId = SITE_ID,
            sourceUrl = "https://ncode.syosetu.com/${ncode.lowercase()}/",
            author = obj["writer"]?.jsonPrimitive?.contentOrNull.orEmpty().trim(),
            createdAt = nowMs(),
        )
    }

    /** 索引页的分页：?p=N 链接里的最大 N；单页返回 1 */
    fun maxIndexPage(doc: Document): Int {
        val pages = doc.select("a[href*=?p=]").mapNotNull { el ->
            Regex("p=(\\d+)").find(el.attr("href"))?.groupValues?.get(1)?.toInt()
        }
        return maxOf(1, pages.maxOrNull() ?: 1)
    }

    /**
     * 索引页 → 卷与章（追加到传入列表）。
     * 按文档顺序走：章标题（.p-eplist__chapter-title）开新卷；
     * 话链接（.p-eplist__subtitle）归入当前卷；任何章标题之前的话归入「未分卷」。
     */
    fun parseIndexPage(
        doc: Document,
        ncode: String,
        volumes: MutableList<Volume>,
        chapters: MutableList<Chapter>,
    ) {
        for (el in doc.select(".p-eplist__chapter-title, .p-eplist__subtitle")) {
            if (el.hasClass("p-eplist__chapter-title")) {
                volumes.add(
                    Volume(
                        id = "$ncode-v${volumes.size + 1}",
                        workId = ncode,
                        title = el.text().trim(),
                        order = volumes.size,
                    )
                )
            } else {
                if (volumes.isEmpty()) {
                    volumes.add(
                        Volume(id = "$ncode-v1", workId = ncode, title = "未分卷", order = 0)
                    )
                }
                val href = el.attr("href")
                val ep = Regex("/$ncode/(\\d+)/").find(href)?.groupValues?.get(1)
                    ?: continue // 非话链接（例如置顶链接），跳过
                val title = el.text().trim().replace("\n", "")
                chapters.add(
                    Chapter(
                        id = "${ncode}-$ep",
                        workId = ncode,
                        volumeId = volumes.last().id,
                        title = title,
                        order = chapters.size,
                    )
                )
            }
        }
    }

    /**
     * 话页面 → 清理后的内容 HTML（只有 <p> 正文段和 <p><img/></p> 插图）。
     * ruby 解包保留被注音的字、去掉送假名 <rt>（附录 C 去注音，日文不能整段删掉）；
     * 空段（原 <p><br/></p>，排版用）丢弃。
     */
    fun parseEpisodeBody(doc: Document): String? {
        val body = doc.selectFirst("div.js-novel-text") ?: return null
        body.select("rt, rp").remove()
        for (ruby in body.select("ruby").toList()) ruby.unwrap()
        body.select("hr").remove()

        val sb = StringBuilder()
        for (child in body.children().toList()) {
            val imgs = child.select("img")
            val text = child.text().trim()
            when {
                text.isNotEmpty() -> sb.append("<p>").append(escapeHtml(text))
                imgs.isNotEmpty() -> sb.append("<p>")
                else -> continue // 空段
            }
            for (img in imgs) {
                val src = img.absUrl("src")
                if (src.isNotEmpty()) sb.append("<img src=\"").append(escapeHtml(src)).append("\" alt=\"插图\" />")
            }
            sb.append("</p>")
        }
        return sb.toString().takeIf { it.isNotEmpty() }
    }

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    companion object {
        const val SITE_ID = "narou"
        /** 目录页数保险丝：なろう单页 100 话，超过 5000 话的作品先拒绝 */
        const val MAX_CATALOG_PAGES = 50
    }
}
