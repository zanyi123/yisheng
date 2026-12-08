package com.yisheng.app.core.pipeline

import com.yisheng.app.core.model.Character
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.model.SegmentKind
import com.yisheng.app.core.model.SegmentStatus
import com.yisheng.app.core.model.Voice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * M2 完成标准 10 后半句：「锁定的片段在『全部重合成』时不被覆盖」。
 * 固化 resolveOutcome 的行为：锁定且已合成 → 跳过不覆盖；锁定但未合成/失败 → 照常处理；
 * 未锁定的已合成段 → 批量时照常重合成。
 */
class SynthLockedSkipTest {

    private val model = "qwen-audio-3.1-tts-flash"
    private val tags = mapOf(
        "tag1" to Character(id = "tag1", workId = "w1", displayName = "主角", voiceId = "voice1"),
    )
    private val voices = mapOf(
        "voice1" to Voice(
            id = "voice1", profileId = "p1", displayName = "Mio",
            targetModel = model, providerVoiceId = "pv1",
        ),
    )

    private fun segment(status: SegmentStatus, locked: Boolean) = Segment(
        id = "s1", chapterId = "c1", workId = "w1", order = 0,
        kind = SegmentKind.NARRATION,
        displayText = "「你好。」她说。",
        speakText = "「你好。」她说。",
        paragraphIndex = 0,
        tagId = "tag1",
        status = status,
        locked = locked,
    )

    private val orchestrator = SynthOrchestrator()

    private fun outcome(seg: Segment): SynthOrchestrator.SegmentOutcome {
        return orchestrator.resolveOutcome(
            segment = seg, tags = tags, voices = voices,
            narratorTagId = "tag1", isJapanese = false, hasEmotionTags = true, model = model,
        )
    }

    @Test
    fun `锁定且已合成的段不被批量覆盖`() {
        val o = outcome(segment(SegmentStatus.READY, locked = true))
        assertEquals(SynthOrchestrator.SegmentOutcome.LockOrDone, o)
    }

    @Test
    fun `锁定但合成失败的段仍会重试`() {
        val o = outcome(segment(SegmentStatus.FAILED, locked = true))
        assertTrue(o is SynthOrchestrator.SegmentOutcome.Synthesize, "FAILED 锁定段应进入重合成，实际 $o")
    }

    @Test
    fun `锁定但未合成的段照常处理`() {
        val o = outcome(segment(SegmentStatus.PENDING, locked = true))
        assertTrue(o is SynthOrchestrator.SegmentOutcome.Synthesize, "PENDING 锁定段应照常合成，实际 $o")
    }

    @Test
    fun `未锁定的已合成段批量时照常重合成`() {
        val o = outcome(segment(SegmentStatus.READY, locked = false))
        assertTrue(o is SynthOrchestrator.SegmentOutcome.Synthesize, "未锁定 READY 段应重合成，实际 $o")
    }

    @Test
    fun `声线模型不匹配时跳过`() {
        val mismatched = mapOf(
            "voice1" to Voice(
                id = "voice1", profileId = "p1", displayName = "Mio",
                targetModel = "cosyvoice-v3.5-flash", providerVoiceId = "pv1",
            ),
        )
        val o = orchestrator.resolveOutcome(
            segment = segment(SegmentStatus.PENDING, locked = false), tags = tags, voices = mismatched,
            narratorTagId = "tag1", isJapanese = false, hasEmotionTags = true, model = model,
        )
        assertEquals(SynthOrchestrator.SegmentOutcome.Skip, o)
    }
}
