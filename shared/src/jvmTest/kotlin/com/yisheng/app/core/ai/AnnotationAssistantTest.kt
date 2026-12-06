package com.yisheng.app.core.ai

import com.yisheng.app.core.model.Character
import com.yisheng.app.core.model.Segment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 附录 A：AI 标注的纯函数部分——静音规则、输出解析校验、提示词组装、分批 */
class AnnotationAssistantTest {

    // ---- 静音规则（A.4：只有标点的台词不合成不用标注） ----

    @Test
    fun 静音判定_只有标点的台词() {
        assertTrue(AnnotationAssistant.isSilent("「……」"))
        assertTrue(AnnotationAssistant.isSilent("『……』"))
        assertTrue(AnnotationAssistant.isSilent("「……？」"))   // 标点组合仍无文字
        assertTrue(AnnotationAssistant.isSilent("「——」"))
    }

    @Test
    fun 有文字的不算静音() {
        assertFalse(AnnotationAssistant.isSilent("「……你说什么呢」"))
        assertFalse(AnnotationAssistant.isSilent("「うん…」"))    // 假名算文字
        assertFalse(AnnotationAssistant.isSilent("「嗯……」"))     // 汉字算文字
    }

    // ---- 输出解析与校验 ----

    @Test
    fun 解析_合法输出() {
        val raw = """[{"i":0,"speaker":"咲太","confidence":0.9,"reason":"下一行旁白提到咲太","emotion":"curious","intensity":1,"pace":"normal","tone":"","sfx":""},
{"i":1,"speaker":"美织","confidence":0.95,"reason":"在回答上一句","emotion":"happy","intensity":2,"pace":"normal","tone":"无奈","sfx":"laughing"}]"""
        val out = AnnotationAssistant.parseSuggestions(raw, 2)
        assertEquals(2, out.size)
        assertEquals("咲太", out[0].speaker)
        assertEquals(0.9f, out[0].confidence)
        assertEquals("curious", out[0].emotion)
        assertEquals("无奈", out[1].tone)
        assertEquals("laughing", out[1].sfx)
    }

    @Test
    fun 解析_非法值回落默认() {
        val raw = """[{"i":0,"speaker":"路人","confidence":5,"emotion":"狂喜","intensity":9,"pace":"极快","sfx":"叹气"}]"""
        val out = AnnotationAssistant.parseSuggestions(raw, 1)
        assertEquals(1, out.size)
        assertEquals(1f, out[0].confidence)       // 超界回落
        assertEquals("calm", out[0].emotion)      // 不在情绪表 → calm
        assertEquals(3, out[0].intensity)         // coerce 到 3
        assertEquals("normal", out[0].pace)       // 非法语速 → normal
        assertEquals("", out[0].sfx)              // "叹气"不在拟声表 → 空（应为 sighing，由提示词约束）
    }

    @Test
    fun 解析_越界编号与问号保留() {
        val raw = """[{"i":0,"speaker":"?","confidence":0.2,"reason":"","emotion":"calm","intensity":1,"pace":"normal","tone":"","sfx":""},
{"i":9,"speaker":"幽灵","confidence":0.9,"reason":"","emotion":"calm","intensity":1,"pace":"normal","tone":"","sfx":""}]"""
        val out = AnnotationAssistant.parseSuggestions(raw, 1)
        assertEquals(1, out.size)                 // i=9 越界丢弃
        assertEquals("?", out[0].speaker)         // "?" 保留（应用层跳过）
    }

    @Test
    fun 解析_整体格式错误返回空() {
        assertTrue(AnnotationAssistant.parseSuggestions("抱歉，无法完成", 1).isEmpty())
        assertTrue(AnnotationAssistant.parseSuggestions("[{broken", 1).isEmpty())
    }

    // ---- 提示词组装 ----

    @Test
    fun 提示词_包含标签语气设定与规则() {
        val sys = AnnotationAssistant.systemPrompt(listOf("咲太", "美织（开朗活泼的少女音）"))
        assertTrue(sys.contains("美织（开朗活泼的少女音）"))
        assertTrue(sys.contains("锚点优先"))
        assertTrue(sys.contains("情绪列表：calm"))
        val user = AnnotationAssistant.userPrompt(
            listOf("旁白：两人往赛钱箱里投了钱。"),
            listOf("旁白：美织双手合十。", "0. 「你说那一天，透子究竟许了什么愿？」"),
        )
        assertTrue(user.contains("【前文】"))
        assertTrue(user.contains("【正文】"))
        assertTrue(user.contains("旁白：美织双手合十。"))
        assertTrue(user.contains("0. 「你说那一天"))
    }

    @Test
    fun 标签匹配_名字与别名() {
        val tags = listOf(
            Character(id = "t1", workId = "w", displayName = "美织", aliases = listOf("まあお", "雏菊")),
            Character(id = "t2", workId = "w", displayName = "咲太"),
        )
        assertEquals("t1", AnnotationAssistant.matchTag(tags, "美织")?.id)
        assertEquals("t1", AnnotationAssistant.matchTag(tags, "雏菊")?.id)
        assertEquals("t2", AnnotationAssistant.matchTag(tags, "咲太")?.id)
        assertNull(AnnotationAssistant.matchTag(tags, "透子"))
    }

    // ---- 分批 ----

    @Test
    fun 分批_每批不超上限() {
        val items = (0 until 95).toList()
        val batches = AnnotationAssistant.chunkDialogues(items)
        assertEquals(3, batches.size)
        assertTrue(batches.all { it.size <= AnnotationAssistant.BATCH_SIZE })
        assertEquals(95, batches.sumOf { it.size })
    }
}
