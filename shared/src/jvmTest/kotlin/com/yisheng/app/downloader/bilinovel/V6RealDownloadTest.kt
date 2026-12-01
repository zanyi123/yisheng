package com.yisheng.app.downloader.bilinovel

import com.yisheng.app.core.model.Work
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * M0-V6 实测：真实下载一卷、抽 3 章验证乱序还原。
 * 只在设置环境变量 YISHENG_V6=1 时运行（避免日常测试访问网站）：
 *   YISHENG_V6=1 ./gradlew :shared:jvmTest --tests "*V6*"
 * 可用 YISHENG_TEST_NOVEL_URL 指定作品网址；不指定则从首页排行榜取一部。
 * 网站限速 15 次/分钟，整个测试约 1–2 分钟。
 */
class V6RealDownloadTest {

    private val novelUrl = System.getenv("YISHENG_TEST_NOVEL_URL")

    @Test
    fun `下载一卷并抽三章验证还原`() = runBlocking {
        if (System.getenv("YISHENG_V6") != "1") {
            println("V6: 跳过（未设置 YISHENG_V6=1）")
            return@runBlocking
        }

        val source = BiliNovelSource()
        val url = novelUrl ?: discoverNovelUrl(source)
        println("V6: 作品网址 = $url")

        val work: Work = source.getNovel(url)
        println("V6: 作品 = ${work.title}（id=${work.id}, 作者=${work.author}）")
        assertTrue(work.title.isNotBlank(), "书名不应为空")

        val catalog = source.getCatalog(work)
        val volumes = catalog.volumes
        val totalChapters = catalog.chapters.size
        println("V6: 共 ${volumes.size} 卷 / $totalChapters 章")
        assertTrue(volumes.isNotEmpty(), "至少要有一卷")
        assertTrue(totalChapters >= 3, "章节至少 3 章，方便抽样")

        val targetVolume = volumes.first { catalog.chapters.count { c -> c.volumeId == it.id } >= 3 }
        val targetChapters = catalog.chapters.filter { it.volumeId == targetVolume.id }
        println("V6: 抽卷「${targetVolume.title}」（${targetChapters.size} 章）")

        val outDir = File("../devlog-assets/v6").apply { mkdirs() }
        val written = mutableListOf<File>()
        for (chapter in targetChapters.take(3)) {
            val html = source.getChapter(chapter)
            val paragraphs = Regex("<p[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL)
                .findAll(html).toList()
            println(
                "V6: 章「${chapter.title}」→ ${paragraphs.size} 段, " +
                    "${html.length} 字符 HTML"
            )
            assertTrue(paragraphs.size >= 5, "每章至少 5 段（${chapter.title} 只有 ${paragraphs.size} 段）")
            assertFalse(html.contains("<script", ignoreCase = true), "不应残留 script")
            assertFalse(html.contains("<div", ignoreCase = true), "不应残留 div（广告容器）")
            assertFalse(html.contains("<ins", ignoreCase = true), "不应残留 ins（广告）")
            // 还原是否成功的直观证据：段落文本非空占比要高
            val nonBlank = paragraphs.count { match ->
                match.groupValues[1].replace(Regex("<[^>]+>"), "").trim().isNotEmpty()
            }
            assertTrue(nonBlank >= paragraphs.size * 0.8, "非空段落占比应超 80%（实际 $nonBlank/${paragraphs.size}）")

            val textFile = File(outDir, "ch-${chapter.id}-${sanitize(chapter.title)}.txt")
            textFile.writeText(
                paragraphs.joinToString("\n") { m ->
                    m.groupValues[1].replace(Regex("<[^>]+>"), "").trim()
                }
            )
            written.add(textFile)
            println("V6: 已写出 ${textFile.path}")
        }

        assertEquals(3, written.size, "应有 3 个抽样文件")
        source.close()
        println("V6: 完成。请人工抽查 3 个 txt 与浏览器显示比对（重点：段落顺序通顺）。")
    }

    /** 从首页排行榜/最新更新里发现一部作品的网址（仅用于无指定作品时的技术验证） */
    private suspend fun discoverNovelUrl(source: BiliNovelSource): String {
        val homeHtml = source.requestPipeline.getText("https://www.bilinovel.net/")
        File("../devlog-assets/v6").apply { mkdirs() }
        File("../devlog-assets/v6/home-debug.html").writeText(homeHtml)
        val absolute = Regex("https?://[^\"'\\s]*?/novel/\\d+\\.html").findAll(homeHtml)
            .map { it.value }
        val relative = Regex("href=[\"'](/novel/\\d+\\.html)[\"']").findAll(homeHtml)
            .map { "https://www.bilinovel.net${it.groupValues[1]}" }
        val url = (absolute + relative).firstOrNull()
            ?: throw AssertionError(
                "首页里发现不了任何作品网址，网站可能已改版（已存 home-debug.html）"
            )
        return url
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\s]"), "_").take(50)
}
