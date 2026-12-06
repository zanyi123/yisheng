package com.yisheng.app.core.pipeline

/**
 * 附录 B.2（v1.4 定稿）+ B.5：把片段情绪与标签语气设定拼成合成请求的 text 与 instruction。
 *
 * 规则（V8 实测定稿）：
 * - 日文原文（主场景）不加任何控制（B.5：模型自由发挥最好）；
 * - 情绪有标签时只贴标签、不写进指令（叠加会含混）；无标签时才写进指令；
 * - `calm` 等同于未设置：平读即可，不生成"平静地说"（10 字以下指令本就无效）；
 * - 指令只承载：语气设定、无标签情绪的说法、语速；总长控制在 40 字内（超长先删语气设定）；
 * - cosyvoice 系没有情绪标签，全部情绪走指令。
 */
object SpeechAssembler {

    /** 情绪 → qwen-audio 情绪标签；null = 该情绪不加标签（calm/happy/excited/shy，excited 实测偏嗔怪撤下） */
    private val EMOTION_TAGS = mapOf(
        "sad" to "sad", "angry" to "angry", "surprised" to "amazed",
        "afraid" to "trembling", "serious" to "serious", "whisper" to "whispers",
        "shout" to "shouting", "sarcastic" to "sarcastic", "reluctant" to "reluctantly",
        "tired" to "tired", "curious" to "curious",
    )

    /** 强度 3 的替代标签（附录 B.2 对照表） */
    private val STRONG_TAGS = mapOf("sad" to "crying", "afraid" to "panicked")

    /** 情绪 → 指令说法（仅无标签情绪、cosyvoice 系使用） */
    private val EMOTION_INSTRUCTIONS = mapOf(
        "calm" to "平静、沉稳，语速不急不缓地说",
        "happy" to "轻快、开心，带点笑意地说",
        "excited" to "兴奋、惊喜，语速稍快、尾音上扬地说",
        "sad" to "低落、缓慢，声音发沉地说",
        "angry" to "愤怒、加重语气，一字一句用力地说",
        "surprised" to "惊讶地、声音上扬地说",
        "afraid" to "害怕、声音发颤地说",
        "shy" to "害羞、轻柔，声音放小地说",
        "serious" to "严肃、郑重，一字一句清晰地说",
        "whisper" to "用很轻很低的声音，像怕被人听到地说",
        "shout" to "用尽全力大声喊出来",
        "sarcastic" to "带着调侃和讽刺的意味说",
        "reluctant" to "不情愿、勉为其难地说",
        "tired" to "疲倦、无奈，有气无力地说",
        "curious" to "好奇地追问，带着探究的语气",
    )

    data class Parts(val text: String, val instruction: String?)

    /**
     * @param speakText 片段合成文本
     * @param emotion 情绪（默认 calm）
     * @param intensity 1 轻 / 2 中 / 3 强
     * @param pace slow / normal / fast
     * @param tone AI 建议的语气短语（≤12 字）
     * @param sfx 句首拟声标签（sighing/laughing/giggles/gasp/clears throat/cough）
     * @param stylePrompt 标签的语气设定（≤20 字）
     * @param isJapanese 日文原文主场景（B.5：不加控制）
     * @param hasEmotionTags qwen-audio 系模型（支持情绪标签）；cosyvoice 系 false
     */
    fun assemble(
        speakText: String,
        emotion: String,
        intensity: Int,
        pace: String,
        tone: String,
        sfx: String,
        stylePrompt: String,
        isJapanese: Boolean,
        hasEmotionTags: Boolean,
    ): Parts {
        if (isJapanese) return Parts(speakText, null) // B.5：日文不加控制

        // 未设置（calm×1×normal×无tone×无拟声×无语气设定）→ 默认不控制
        val isDefault = emotion == "calm" && intensity == 1 && pace == "normal" &&
            tone.isBlank() && sfx.isBlank() && stylePrompt.isBlank()
        if (isDefault) return Parts(speakText, null)

        // 1. text：句首拟声 + 情绪标签（仅有标签的情绪）
        val sb = StringBuilder()
        if (sfx.isNotBlank()) sb.append("[$sfx]")
        if (hasEmotionTags) {
            val tag = if (intensity >= 3) STRONG_TAGS[emotion] ?: EMOTION_TAGS[emotion] else EMOTION_TAGS[emotion]
            if (tag != null) sb.append("[$tag]")
        }
        sb.append(speakText)

        // 2. instruction：语气设定 + 情绪说法（仅无标签时）+ 语速，总长 ≤40 字
        val parts = mutableListOf<String>()
        var style = stylePrompt.trim()
        if (style.isNotBlank()) parts.add(style)
        val hasTag = hasEmotionTags && (if (intensity >= 3) STRONG_TAGS[emotion] else EMOTION_TAGS[emotion]) != null
        if (!hasTag && emotion != "calm") {
            var saying = EMOTION_INSTRUCTIONS[emotion] ?: ""
            if (saying.isNotEmpty()) {
                // tone 短语替换情绪说法（附录 B.2）；whisper/shout 无程度词
                if (tone.isNotBlank()) saying = "用${tone.trim().take(12)}的语气说"
                else if (emotion != "whisper" && emotion != "shout") {
                    val prefix = when (intensity) {
                        1 -> "略"
                        3 -> "非常"
                        else -> ""
                    }
                    if (prefix.isNotEmpty()) saying = prefix + saying
                }
                parts.add(saying)
            }
        }
        when (pace) {
            "slow" -> parts.add("语速放慢")
            "fast" -> parts.add("语速加快")
        }
        var instruction = parts.joinToString("，")
        // 超 40 字：先删语气设定
        if (instruction.length > 40 && parts.isNotEmpty() && style.isNotBlank()) {
            parts.removeAt(0)
            instruction = parts.joinToString("，")
        }
        return Parts(sb.toString(), instruction.take(40).ifBlank { null })
    }
}