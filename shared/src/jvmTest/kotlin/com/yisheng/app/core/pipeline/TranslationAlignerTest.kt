package com.yisheng.app.core.pipeline

import com.yisheng.app.core.model.Segment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * D19 对齐规则（顺序块映射）：
 * - 第 k 个日文段落块 ↔ 第 k 个中文段落块（翻译合并なろう单行段后数字全错位，按序才稳）
 * - 块内只有第一个片段带翻译（整段翻译不重复出现）
 * - 中文连续重复行不重复显示；日文块多于中文时尾部无翻译
 */
class TranslationAlignerTest {

    private fun seg(id: String, paragraph: Int, order: Int, text: String) = Segment(
        id = id, chapterId = "c", workId = "w", order = order,
        displayText = text, speakText = text, paragraphIndex = paragraph,
    )

    @Test
    fun 段落号数字不同但顺序对应时按序对齐() {
        // 日文段落 13 的三段（なろう单行拆分）↔ 中文段落 8 的三段（翻译合并行）
        val jp = listOf(
            seg("jp19", 13, 19, "つまるところ、どうやら人生の"),
            seg("jp20", 13, 20, "『詰み』"),
            seg("jp21", 13, 21, "というやつに直面したようだ。"),
            seg("jp22", 14, 22, "理解した瞬間に急速に意識が遠のいていく。"),
        )
        val cn = listOf(
            seg("cn16", 8, 16, "换言之，现在面临了人生的"),
            seg("cn17", 8, 17, "「死局」"),
            seg("cn18", 8, 18, "。"),
            seg("cn19", 9, 19, "理解到这点的瞬间，意识急速远离。"),
        )
        val t = TranslationAligner.chapterTranslations(jp, cn)
        // 日文块 0 ↔ 中文块 0（同一段的三个片段共享，且只有第一个带翻译）
        assertEquals("换言之，现在面临了人生的", t["jp19"])
        assertFalse(t.containsKey("jp20"))
        assertFalse(t.containsKey("jp21"))
        // 日文块 1 ↔ 中文块 1
        assertEquals("理解到这点的瞬间，意识急速远离。", t["jp22"])
    }

    @Test
    fun 块内其余片段不重复显示翻译() {
        val jp = listOf(
            seg("jp1", 0, 0, "第一句上半"),
            seg("jp2", 0, 1, "第一句下半"),
        )
        val cn = listOf(seg("cn1", 0, 0, "第一句整句翻译。"))
        val t = TranslationAligner.chapterTranslations(jp, cn)
        assertEquals("第一句整句翻译。", t["jp1"])
        assertFalse(t.containsKey("jp2"))
    }

    @Test
    fun 中文连续重复行只显示一次() {
        val jp = listOf(
            seg("jp1", 0, 0, "あ"),
            seg("jp2", 1, 1, "い"),
        )
        val cn = listOf(
            seg("cn1", 0, 0, "同样的翻译"),
            seg("cn2", 1, 1, "同样的翻译"),
        )
        val t = TranslationAligner.chapterTranslations(jp, cn)
        assertEquals("同样的翻译", t["jp1"])
        assertFalse(t.containsKey("jp2"))
    }

    @Test
    fun 日文块多于中文时尾部无翻译() {
        val jp = listOf(
            seg("jp1", 0, 0, "一"),
            seg("jp2", 1, 1, "二"),
            seg("jp3", 2, 2, "三"),
        )
        val cn = listOf(seg("cn1", 0, 0, "只有一段翻译"))
        val t = TranslationAligner.chapterTranslations(jp, cn)
        assertEquals("只有一段翻译", t["jp1"])
        assertFalse(t.containsKey("jp2"))
        assertFalse(t.containsKey("jp3"))
    }

    @Test
    fun 空列表安全() {
        assertTrue(TranslationAligner.chapterTranslations(emptyList(), emptyList()).isEmpty())
        val jp = listOf(seg("jp1", 0, 0, "テキスト"))
        assertTrue(TranslationAligner.chapterTranslations(jp, emptyList()).isEmpty())
    }

    // ---- AI 对齐：解析与映射 ----

    @Test
    fun 解析AI输出_容忍代码块和杂讯() {
        val raw = """```json
[{"jp": 13, "cn": [8]}, {"jp": 14, "cn": [9]},]
```"""
        val parsed = TranslationAligner.parseAiAlignment(raw)
        assertEquals(listOf(13 to listOf(8), 14 to listOf(9)), parsed)
    }

    @Test
    fun 解析失败返回空() {
        assertTrue(TranslationAligner.parseAiAlignment("抱歉，我无法完成这个任务。").isEmpty())
        assertTrue(TranslationAligner.parseAiAlignment("").isEmpty())
    }

    @Test
    fun AI映射_合并与拆分() {
        // 日文段落 13 的两个片段 ↔ 中文段落 8 的三个片段（合并）；日文段落 14 ↔ 中文 9
        val jp = listOf(
            seg("jpA", 13, 0, "つまるところ、どうやら人生の"),
            seg("jpB", 13, 1, "『詰み』"),
            seg("jpC", 14, 2, "理解した瞬間に…"),
        )
        val cn = listOf(
            seg("cnA", 8, 0, "换言之，现在面临了人生的"),
            seg("cnB", 8, 1, "「死局」"),
            seg("cnC", 8, 2, "。"),
            seg("cnD", 9, 3, "理解到这点的瞬间，意识急速远离。"),
        )
        val t = TranslationAligner.translationsFromMapping(
            jp, cn,
            listOf(13 to listOf(8), 14 to listOf(9)),
        )
        // 块内只有第一个片段带翻译；合并块用全部中文段落拼接的整句
        assertEquals("换言之，现在面临了人生的「死局」。", t["jpA"])
        assertFalse(t.containsKey("jpB"))
        assertEquals("理解到这点的瞬间，意识急速远离。", t["jpC"])
    }

    @Test
    fun AI映射_无对应段落跳过() {
        val jp = listOf(seg("jp1", 0, 0, "テキスト"))
        val cn = listOf(seg("cn1", 0, 0, "翻译"))
        val t = TranslationAligner.translationsFromMapping(jp, cn, listOf(5 to listOf(0)))
        assertTrue(t.isEmpty()) // jp 段落 5 不存在
    }
}
