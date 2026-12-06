package com.yisheng.app.core.pipeline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 附录 B.2（v1.4 定稿）+ B.5 拼装规则 */
class SpeechAssemblerTest {
    private fun assemble(
        emotion: String = "calm", intensity: Int = 1, pace: String = "normal",
        tone: String = "", sfx: String = "", stylePrompt: String = "",
        isJapanese: Boolean = false, hasEmotionTags: Boolean = true,
    ) = SpeechAssembler.assemble("测试台词。", emotion, intensity, pace, tone, sfx, stylePrompt, isJapanese, hasEmotionTags)

    @Test
    fun 日文不加任何控制() {
        val p = assemble(emotion = "sad", intensity = 3, pace = "fast", sfx = "sighing", isJapanese = true)
        assertEquals("测试台词。", p.text)
        assertNull(p.instruction)
    }

    @Test
    fun 默认值不控制() {
        val p = assemble()
        assertEquals("测试台词。", p.text)
        assertNull(p.instruction)
    }

    @Test
    fun 有标签的情绪只贴标签不写指令() {
        val p = assemble(emotion = "sad", intensity = 2)
        assertEquals("[sad]测试台词。", p.text)
        assertNull(p.instruction)
    }

    @Test
    fun 强度三用强标签() {
        assertEquals("[crying]测试台词。", assemble(emotion = "sad", intensity = 3).text)
        assertEquals("[panicked]测试台词。", assemble(emotion = "afraid", intensity = 3).text)
        assertEquals("[trembling]测试台词。", assemble(emotion = "afraid", intensity = 2).text)
    }

    @Test
    fun 无标签情绪走指令_带程度词() {
        // calm 平读不生成指令；happy 无标签走指令；强度词：轻略、强非常
        assertNull(assemble(emotion = "calm").instruction)
        assertEquals("测试台词。", assemble(emotion = "happy").text)
        assertEquals("略轻快、开心，带点笑意地说", assemble(emotion = "happy", intensity = 1).instruction)
        assertEquals("轻快、开心，带点笑意地说", assemble(emotion = "happy", intensity = 2).instruction)
        assertEquals("非常轻快、开心，带点笑意地说", assemble(emotion = "happy", intensity = 3).instruction)
    }

    @Test
    fun excited不用标签走指令() {
        val p = assemble(emotion = "excited", intensity = 2)
        assertEquals("测试台词。", p.text) // V8：[excited] 偏嗔怪，撤下
        assertTrue(p.instruction!!.startsWith("兴奋、惊喜"))
    }

    @Test
    fun tone短语替换情绪说法() {
        // 有标签的情绪（sad）：指令完全不带情绪段（含 tone）——V8 实测叠加会含混
        val sad = assemble(emotion = "sad", intensity = 2, tone = "哽咽着")
        assertEquals("[sad]测试台词。", sad.text)
        assertNull(sad.instruction)
        // 无标签的情绪（excited）：tone 替换情绪说法
        val ex = assemble(emotion = "excited", intensity = 2, tone = "哽咽着")
        assertEquals("测试台词。", ex.text)
        assertEquals("用哽咽着的语气说", ex.instruction)
    }

    @Test
    fun 语速和拟声与语气设定() {
        val p = assemble(stylePrompt = "懒散平静的少年音", pace = "slow")
        assertEquals("测试台词。", p.text)
        assertEquals("懒散平静的少年音，语速放慢", p.instruction)
        assertEquals("[sighing]测试台词。", assemble(sfx = "sighing").text)
    }

    @Test
    fun 指令超四十字先删语气设定() {
        val long = "这是一段特别长的语气设定超过了二十个字用来测试四十字上限的裁剪逻辑是否正确"
        val p = assemble(stylePrompt = long, pace = "fast")
        assertTrue(p.instruction!!.length <= 40)
        assertFalse(p.instruction!!.contains("语气设定"))
    }

    @Test
    fun cosyvoice全部情绪走指令() {
        val p = assemble(emotion = "sad", intensity = 2, hasEmotionTags = false)
        assertEquals("测试台词。", p.text) // 无标签
        assertEquals("低落、缓慢，声音发沉地说", p.instruction)
    }
}


