package com.yisheng.app.downloader.bilinovel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 与原 Dart 仓库 test/light_novel/bili_novel_chapterlog_test.dart 对齐的离线回归测试。
 * fixture 是从线上保存的真实混淆版 chapterlog.js，防止网站更新悄悄改坏解析。
 */
class ChapterLogTest {

    private fun fixture(): String {
        val stream = ChapterLogTest::class.java.classLoader
            .getResourceAsStream("downloader/chapterlog_ab_891eca5.js")
        assertNotNull(stream, "fixture 不存在")
        return stream.readBytes().decodeToString()
    }

    @Test
    fun `解析真实混淆版脚本`() {
        val template = ChapterLogTemplate.tryParse(fixture())
        assertNotNull(template)
        assertEquals(20, template.fixedLength)
        assertEquals(891L, template.seedMultiplier)
        assertEquals(403L, template.seedOffset)
        assertEquals(9302L, template.a)
        assertEquals(49397L, template.c)
        assertEquals(233280L, template.mod)
    }

    @Test
    fun `解析带版本号的脚本地址并缓存模板`() = kotlinx.coroutines.runBlocking {
        val script = fixture()
        val requested = mutableListOf<String>()
        val resolver = ChapterLogResolver(loadScript = { url ->
            requested.add(url)
            script
        })
        val src = "/themes/zhmb/js/chapterlog.js?v=ab-891eca5e62af3514b6852aeb"
        for (chapterId in listOf(12345, 67890)) {
            val html = """
                <script>var ReadParams={chapterid:"$chapterId"};</script>
                <script src="$src"></script>
            """.trimIndent()
            val doc = com.fleeksoft.ksoup.Ksoup.parse(html)
            val params = resolver.getShuffleParams("https://www.bilinovel.net", doc)
            assertNotNull(params)
            assertEquals(20, params.fixedLength)
            assertEquals(chapterId.toLong() * 891 + 403, params.seed)
            assertEquals(9302L, params.multiplier)
            assertEquals(49397L, params.increment)
            assertEquals(233280L, params.modulus)
        }
        assertEquals(listOf("https://www.bilinovel.net$src"), requested, "同一脚本只应下载一次")
    }

    @Test
    fun `页面里没有 chapterlog_js 时返回 null`() = kotlinx.coroutines.runBlocking {
        val doc = com.fleeksoft.ksoup.Ksoup.parse("<p>正文</p>")
        val resolver = ChapterLogResolver(loadScript = { "" })
        assertNull(resolver.getShuffleParams("https://www.bilinovel.net", doc))
    }

    @Test
    fun `解析普通算术写法`() {
        val template = ChapterLogTemplate.tryParse(
            """
            if (historyIndex >= 0) { history.splice(historyIndex, 1); }
            var seed = Number(chapterId) * 23 + 403;
            if (length > (10 + 10)) {
              seed = (seed * 9301 + 49297) % 233280;
            }
            """.trimIndent()
        )
        assertNotNull(template)
        val params = template.toShuffleParams(123)
        assertEquals(20, params.fixedLength)
        assertEquals(3232L, params.seed)
        assertEquals(9301L, params.multiplier)
        assertEquals(49297L, params.increment)
        assertEquals(233280L, params.modulus)
    }

    @Test
    fun `解析包在混淆辅助函数里的算术写法`() {
        val template = ChapterLogTemplate.tryParse(
            """
            var seed = ops.add(ops.multiply(Number(id), 23), 403), indices = [];
            seed = ops.mod(ops.add(ops.multiply(seed, 9301), 49297), 233280);
            """.trimIndent()
        )
        assertNotNull(template)
        val params = template.toShuffleParams(123)
        assertEquals(20, params.fixedLength)
        assertEquals(3232L, params.seed)
        assertEquals(9301L, params.multiplier)
        assertEquals(49297L, params.increment)
        assertEquals(233280L, params.modulus)
    }

    @Test
    fun `固定段落数不一定总是20`() {
        val template = ChapterLogTemplate.tryParse(
            """
            var ${'$'}fixed = (7 + 5), ${'$'}seed = Number(${'$'}chapter) * 3 + 4, indices = [];
            if (length > ${'$'}fixed) {
              ${'$'}seed = (${'$'}seed * 9301 + 49297) % 233280;
            }
            """.trimIndent()
        )
        assertNotNull(template)
        val params = template.toShuffleParams(10)
        assertEquals(12, params.fixedLength)
        assertEquals(34L, params.seed)
        assertEquals(9301L, params.multiplier)
        assertEquals(49297L, params.increment)
        assertEquals(233280L, params.modulus)
    }

    @Test
    fun `不完整的脚本解析失败`() {
        assertNull(ChapterLogTemplate.tryParse("var seed = Number(id) * 23;"))
    }

    @Test
    fun `表达式解析器支持十六进制与位运算`() {
        val template = ChapterLogTemplate.tryParse(
            """
            var seed = Number(chapterId) * 0x10 + 2;
            if (length > 8) {
              seed = (seed * 1103515245 + 12345) % 2147483648;
            }
            """.trimIndent()
        )
        assertNotNull(template)
        assertEquals(16L, template.seedMultiplier)
        assertEquals(2L, template.seedOffset)
        val params = template.toShuffleParams(5)
        assertEquals(82L, params.seed)
    }

    @Test
    fun `网址识别`() {
        val source = BiliNovelSource()
        assertTrue(source.supportsUrl("https://www.bilinovel.net/novel/12345.html"))
        assertTrue(source.supportsUrl("https://www.linovelib.com/novel/12345/catalog"))
        assertTrue(source.supportsUrl("http://m.bilinovel.com/download/999"))
        assertTrue(!source.supportsUrl("https://example.com/novel/12345.html"))
    }
}
