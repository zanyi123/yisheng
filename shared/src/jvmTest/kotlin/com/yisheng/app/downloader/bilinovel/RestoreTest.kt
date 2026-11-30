package com.yisheng.app.downloader.bilinovel

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 乱序还原正确性测试：用测试内独立实现的洗牌（对齐开发文档 8.3 的算法描述）
 * 生成"网站打乱后"的页面，再调用移植后的还原，必须完整还原回原文顺序。
 * 同时验证：非 <p> 节点与空段落不被移动、短于固定长度的章节不洗牌。
 */
class RestoreTest {

    /** 测试内独立实现：按文档 8.3 的 Fisher–Yates + LCG 描述算出 indices 数组 */
    private fun expectedIndices(paragraphCount: Int, params: ShuffleParams): List<Int> {
        val fixed = (0 until minOf(paragraphCount, params.fixedLength)).toList()
        val shuffled = (fixed.size until paragraphCount).toMutableList()
        var seed = params.seed
        for (i in shuffled.size - 1 downTo 1) {
            seed = (seed * params.multiplier + params.increment) % params.modulus
            val j = floor(seed.toDouble() / params.modulus * (i + 1)).toInt()
            val tmp = shuffled[i]
            shuffled[i] = shuffled[j]
            shuffled[j] = tmp
        }
        return fixed + shuffled
    }

    /** 网站的打乱操作：显示位置 i 放原文第 indices[i] 段 */
    private fun shuffledParagraphs(original: List<String>, indices: List<Int>): List<String> =
        List(original.size) { i -> original[indices[i]] }

    private fun buildBody(paragraphs: List<String>, extraNodes: Boolean): Element {
        val sb = StringBuilder()
        for ((i, text) in paragraphs.withIndex()) {
            if (extraNodes) {
                if (i == 3) sb.append("\n    ")
                if (i == 7) sb.append("<p></p>")
            }
            sb.append("<p>").append(text).append("</p>")
        }
        return Ksoup.parseBodyFragment(sb.toString()).body()
    }

    private fun bodyParagraphTexts(body: Element): List<String> =
        body.childNodes().filterIsInstance<Element>()
            .filter { it.nodeName() == "p" && it.text().isNotBlank() }
            .map { it.text() }

    @Test
    fun `打乱后能完整还原（长章节）`() {
        val original = (0 until 60).map { "第$it 段正文内容。" }
        val params = ShuffleParams(
            fixedLength = 20,
            seed = 123456L * 891 + 403,
            multiplier = 9302L,
            increment = 49397L,
            modulus = 233280L,
        )
        val indices = expectedIndices(original.size, params)
        val body = buildBody(shuffledParagraphs(original, indices), extraNodes = false)
        BiliNovelRestore.restore(body, params)
        assertEquals(original, bodyParagraphTexts(body), "还原结果应与原文顺序完全一致")
    }

    @Test
    fun `还原时空段落和文本节点原地不动`() {
        val original = (0 until 40).map { "段落$it 的内容。" }
        val params = ShuffleParams(
            fixedLength = 20,
            seed = 42L * 891 + 403,
            multiplier = 9302L,
            increment = 49397L,
            modulus = 233280L,
        )
        val indices = expectedIndices(original.size, params)
        val body = buildBody(shuffledParagraphs(original, indices), extraNodes = true)

        val before = body.childNodes()
        BiliNovelRestore.restore(body, params)
        val after = body.childNodes()

        assertEquals(before.size, after.size, "节点总数不应变化")
        // buildBody 里：段落0-2 占子节点0-2，段落3前有文本节点(子节点3)，
        // 段落3-6 占子节点4-7，段落7前有空<p>(子节点8)
        val textNodeAfter = after[3]
        assertEquals(false, textNodeAfter is Element, "位置3应仍是文本节点")
        val emptyPArticle = after[8] as? Element
        assertEquals("p", emptyPArticle?.nodeName(), "位置8应仍是空 <p>")
        assertEquals("", emptyPArticle?.text()?.trim(), "位置8的 <p> 应仍为空")

        assertEquals(original, bodyParagraphTexts(body))
    }

    @Test
    fun `段落少于固定长度时不洗牌`() {
        val original = (0 until 10).map { "短章节第$it 段。" }
        val params = ShuffleParams(
            fixedLength = 20,
            seed = 1L,
            multiplier = 9301L,
            increment = 49297L,
            modulus = 233280L,
        )
        val body = buildBody(original, extraNodes = false)
        BiliNovelRestore.restore(body, params)
        assertEquals(original, bodyParagraphTexts(body))
    }

    @Test
    fun `indices 数组本身是置换`() {
        val params = ShuffleParams(20, 999_999L * 891 + 403, 9302L, 49397L, 233280L)
        val indices = expectedIndices(100, params)
        assertEquals((0 until 100).toSet(), indices.toSet(), "indices 必须是 0..n-1 的置换")
    }
}
