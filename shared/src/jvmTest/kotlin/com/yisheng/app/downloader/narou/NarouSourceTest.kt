package com.yisheng.app.downloader.narou

import com.fleeksoft.ksoup.Ksoup
import com.yisheng.app.downloader.DownloaderException
import com.yisheng.app.downloader.novelSourceFor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * なろう来源离线回归：用 2026-12-04 抓的真实页面结构手工缩样，
 * 页面改版时更新这些样例（样例特征：p-eplist / js-novel-text，见 DEVLOG 12-04）。
 */
class NarouSourceTest {
    private val source = NarouSource()

    // ---- 网址识别 ----

    @Test
    fun supportsUrl_cases() {
        assertTrue(source.supportsUrl("https://ncode.syosetu.com/n2267be/"))
        assertTrue(source.supportsUrl("https://ncode.syosetu.com/N2267BE/1/"))
        assertTrue(source.supportsUrl("n2267be"))
        assertFalse(source.supportsUrl("https://www.bilinovel.net/novel/123456.html"))
        assertFalse(source.supportsUrl("随便一句话"))
    }

    @Test
    fun extractNcode_forms() {
        assertEquals("n2267be", source.extractNcode("https://ncode.syosetu.com/n2267be/"))
        assertEquals("n2267be", source.extractNcode("https://ncode.syosetu.com/n2267be/12/"))
        assertEquals("n2267be", source.extractNcode("n2267be"))
        assertFailsWith<DownloaderException> { source.extractNcode("https://www.bilinovel.net/novel/1.html") }
    }

    @Test
    fun novel18_rejected() {
        val url = "https://novel18.syosetu.com/n1234ab/"
        assertTrue(source.supportsUrl(url))
        assertFailsWith<DownloaderException> { source.checkSiteSupported(url) }
        source.checkSiteSupported("https://ncode.syosetu.com/n2267be/") // 不抛
    }

    // ---- 官方 API JSON ----

    @Test
    fun parseNovelApi_extractsFields() {
        val json = """[{"allcount":1},{"title":"Re:ゼロから始める異世界生活","ncode":"n2267be","writer":"鼠色猫","general_all_no":810,"story":"あらすじ"}]"""
        val work = source.parseNovelApi(json, "n2267be")
        check(work != null)
        assertEquals("n2267be", work.id)
        assertEquals("Re:ゼロから始める異世界生活", work.title)
        assertEquals("鼠色猫", work.author)
        assertEquals("narou", work.siteId)
        assertEquals("https://ncode.syosetu.com/n2267be/", work.sourceUrl)
    }

    @Test
    fun parseNovelApi_missingWorkReturnsNull() {
        assertNull(source.parseNovelApi("""[{"allcount":0}]""", "N0000AA"))
    }

    // ---- 目录页解析 ----

    /** 缩样：卷前散话 → 「未分卷」，两个章标题分组，带 ?p= 分页链接 */
    private val indexHtml = """
        <html><body><div class="p-eplist">
        <div class="p-eplist__sublist"><a href="/n2267be/1/" class="p-eplist__subtitle">
        プロローグ　『始まりの余熱』
        </a></div>
        <div class="p-eplist__chapter-title">第一章　『怒涛の一日目』</div>
        <div class="p-eplist__sublist"><a href="/n2267be/2/" class="p-eplist__subtitle">第一章１　『調子に乗るな、と神は言った』</a></div>
        <div class="p-eplist__sublist"><a href="/n2267be/3/" class="p-eplist__subtitle">第一章２</a></div>
        <div class="p-eplist__chapter-title">第二章　『激動の一週間』</div>
        <div class="p-eplist__sublist"><a href="/n2267be/4/" class="p-eplist__subtitle">第二章１</a></div>
        <a href="/n2267be/?p=2">次のページ</a><a href="/n2267be/?p=9">最後のページ</a>
        </div></body></html>
    """.trimIndent()

    @Test
    fun maxIndexPage_readsPagination() {
        val doc = Ksoup.parse(indexHtml)
        assertEquals(9, source.maxIndexPage(doc))
        assertEquals(1, source.maxIndexPage(Ksoup.parse("<html><body><p>単一ページ</p></body></html>")))
    }

    @Test
    fun parseIndexPage_volumesAndChapters() {
        val doc = Ksoup.parse(indexHtml)
        val volumes = mutableListOf<com.yisheng.app.core.model.Volume>()
        val chapters = mutableListOf<com.yisheng.app.core.model.Chapter>()
        source.parseIndexPage(doc, "n2267be", volumes, chapters)

        assertEquals(3, volumes.size)
        assertEquals("未分卷", volumes[0].title)
        assertEquals("第一章　『怒涛の一日目』", volumes[1].title)
        assertEquals("第二章　『激動の一週間』", volumes[2].title)

        assertEquals(4, chapters.size)
        // 散话归未分卷
        assertEquals(volumes[0].id, chapters[0].volumeId)
        assertEquals("n2267be-1", chapters[0].id)
        assertEquals("プロローグ　『始まりの余熱』", chapters[0].title)
        // 章内话归对应卷，全书顺序连续
        assertEquals(volumes[1].id, chapters[1].volumeId)
        assertEquals(volumes[1].id, chapters[2].volumeId)
        assertEquals(volumes[2].id, chapters[3].volumeId)
        assertEquals(listOf(0, 1, 2, 3), chapters.map { it.order })
    }

    // ---- 话页面解析 ----

    /** 缩样：标题、ruby 注音、空段（<br/>）、插图段 */
    private val episodeHtml = """
        <html><body>
        <h1 class="p-novel__title">プロローグ 『始まりの余熱』</h1>
        <div class="p-novel__body">
        <div class="js-novel-text p-novel__text">
        <p id="L1">　――これは本気で<ruby>雅<rt>みやび</rt></ruby>な<ruby>災厄<rt>さいやく</rt></ruby>だ。</p>
        <p id="L2"><br /></p>
        <p id="L3">　全身に力が入らず、手先の感覚はすでにない。&lt;テスト&gt; &amp; 確認。</p>
        <p id="L4"><img src="https://ic2.syosetu.com/1234/5678/illust.jpg" /></p>
        </div>
        </div>
        </body></html>
    """.trimIndent()

    @Test
    fun parseEpisodeBody_textRubyImage() {
        val html = source.parseEpisodeBody(Ksoup.parse(episodeHtml, "https://ncode.syosetu.com/n2267be/1/"))
        check(html != null)
        // ruby 解包保留被注音的字，送假名去掉
        assertTrue(html.contains("これは本気で雅な災厄だ。"), html)
        assertFalse(html.contains("みやび"))
        assertFalse(html.contains("<rt"))
        // 空段丢弃
        assertFalse(html.contains("<br"))
        // 实体已转义、ruby 之外原样保留
        assertTrue(html.contains("&lt;テスト&gt; &amp; 確認。"))
        // 插图保留
        assertTrue(html.contains("<img src=\"https://ic2.syosetu.com/1234/5678/illust.jpg\""))
        // 段落数：3 个（文本 / 文本 / 插图）
        assertEquals(3, Regex("<p>").findAll(html).count())
    }

    @Test
    fun parseEpisodeBody_missingBodyReturnsNull() {
        assertNull(source.parseEpisodeBody(Ksoup.parse("<html><body><p>no body</p></body></html>")))
    }

    // ---- 路由注册 ----

    @Test
    fun sourceRouting() {
        assertTrue(novelSourceFor("https://ncode.syosetu.com/n2267be/") is NarouSource)
        assertTrue(novelSourceFor("https://www.bilinovel.net/novel/123456.html") !is NarouSource)
        assertNull(novelSourceFor("https://example.com/novel/1"))
    }
}
