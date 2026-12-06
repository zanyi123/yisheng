package com.yisheng.app.core.ai

import com.yisheng.app.core.model.Character
import com.yisheng.app.core.model.Segment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * AI 辅助标注（开发文档附录 A / M2）。
 * AI 只做两件事：判断台词是谁说的、给这句的情绪；切分和认台词靠规则（附录 C）。
 * 本文件是纯函数层：提示词、输出解析校验、静音规则、分批。LLM 调用在仓库层。
 */
object AnnotationAssistant {

    /** 情绪全集（附录 B 对照表） */
    val EMOTIONS = setOf(
        "calm", "happy", "excited", "sad", "angry", "surprised", "afraid", "shy",
        "serious", "whisper", "shout", "sarcastic", "reluctant", "tired", "curious",
    )
    private val PACES = setOf("slow", "normal", "fast")
    private val SFX = setOf("sighing", "laughing", "giggles", "gasp", "clears throat", "cough")

    /** 每批发给 AI 的台词句数（附录 A.4：30–50 句） */
    const val BATCH_SIZE = 40

    /** 前文带多少段已确认内容（附录 A.1：最近 20 段） */
    const val CONTEXT_LINES = 20

    private val LENIENT_JSON = Json { isLenient = true; ignoreUnknownKeys = true }

    // ---- 静音规则（附录 A.4：只有标点、没有文字的台词不合成也不用标注） ----

    /** 去掉引号、括号和标点后没有文字 → 静音段 */
    fun isSilent(displayText: String): Boolean {
        val inner = displayText.trim()
            .trimStart('「', '『').trimEnd('」', '』')
            .trim()
            .removeSurrounding("\"")
        // Unicode 字母/数字才算文字：省略号、破折号、全角问号等都是标点
        return inner.none { it.isLetterOrDigit() }
    }

    // ---- 提示词（附录 A.3） ----

    fun systemPrompt(tagLines: List<String>): String = """你是轻小说有声书的导演。任务：判断每一句台词是谁说的，并给出这句台词的情绪，供语音合成使用。
输入是按原顺序排列的一段正文：以"旁白："开头的行是叙述文字，只作线索，不用你判断；带编号的行是台词，需要你判断。

判断说话人的规则：
1. 锚点优先。紧挨着台词前后的叙述文字，如果写了"某某说 / 问 / 笑 / 回答 / 没有回答"，这是最可靠的依据。
   例：旁白写「某人没有正面回答另一人的问题」，说明它前面那句问话是“另一人”说的。
2. 分清问话的人和被问的人。"你说……""你猜……""你知道吗"这类句子，说话人是发问的一方，不是被叫作"你"的那个人。
3. 一句台词如果是在回答问题，说话人不是提问的人。
4. 连续多句台词之间没有任何叙述提示时，说话人通常轮流交替。按上下文推断，并把 confidence 调低。
5. 代词要还原成具体的人。"她只是笑着说了这么一句"里的"她"，指上下文里最近出现的那个人。
6. speaker 填标签栏里的名字。标签栏里没有的人，原样写出原文里给出的名字（原文写什么名字就填什么，不要翻译）。
   **名字必须能在原文或标签栏里找到出处，严禁编造**（包括不要借用本提示词示例里出现过的名字）。
   原文确实没给出名字时，填 "?"，或者填一个身份描述（如"银铃般声音的少女"），不要硬猜人名。
7. 情绪只能从情绪列表里选。依据是台词本身、紧邻的叙述（动作、神态，以及"小声""喊""叹了口气"这类词）和前文的情节，不要只看标点。
   强度是 1 到 3 的整数：1 略有，2 明显，3 强烈。语速是 slow、normal、fast 之一。tone 是不超过 12 个字的中文短语，用来补充列表里没有的语气，没有就留空。
   线索不明显时，情绪用 calm、强度 1、语速 normal。
8. sfx 只在叙述或台词里明确写了相应动作时才填："笑"填 laughing 或 giggles，"叹气"填 sighing，"倒吸一口气"填 gasp，"清嗓"填 clears throat，"咳嗽"填 cough。其余留空。
9. reason 用不超过 30 个字说明你是依据哪条线索判断说话人的。
10. 只输出 JSON 数组，每个带编号的台词一条，顺序不变，不要任何解释。

标签栏：${tagLines.ifEmpty { "（空）" }}
情绪列表：calm, happy, excited, sad, angry, surprised, afraid, shy, serious, whisper, shout, sarcastic, reluctant, tired, curious
拟声列表：sighing, laughing, giggles, gasp, clears throat, cough

输出格式（名字仅为格式示意，禁止照抄进结果）：
[{"i":0,"speaker":"角色A","confidence":0.9,"reason":"下一行旁白说角色B没有回答角色A的问题","emotion":"curious","intensity":1,"pace":"normal","tone":"","sfx":""}]"""

    /**
     * user 提示词：前文（最近 20 段已确认）+ 正文（旁白行 + 编号台词行）。
     * [tagLines] 形如 "咲太"、"美织（开朗活泼的少女音）"。
     */
    fun userPrompt(contextLines: List<String>, bodyLines: List<String>): String {
        val ctx = contextLines.takeLast(CONTEXT_LINES).joinToString("\n")
        val body = bodyLines.joinToString("\n")
        return """【前文】
${ctx.ifBlank { "（无）" }}

【正文】
$body"""
    }

    /** 标签栏描述行：名字（语气设定） */
    fun tagLine(tag: Character): String =
        if (tag.stylePrompt.isBlank()) tag.displayName
        else "${tag.displayName}（${tag.stylePrompt}）"

    /** 说话人名是否命中标签（displayName 或别名） */
    fun matchTag(tags: List<Character>, speaker: String): Character? =
        tags.firstOrNull { it.displayName == speaker } ?: tags.firstOrNull { speaker in it.aliases }

    // ---- 输出解析与校验（附录 A.4） ----

    data class Suggestion(
        val index: Int,          // 台词编号（输入时的序号）
        val speaker: String,     // "?" 表示 AI 判断不了（不显示建议）
        val confidence: Float,
        val reason: String,
        val emotion: String,
        val intensity: Int,
        val pace: String,
        val tone: String,
        val sfx: String,
    )

    /** 解析并校验。返回有效的建议（编号越界/字段非法的丢弃） */
    fun parseSuggestions(raw: String, expectedCount: Int): List<Suggestion> {
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        // 去尾逗号（LLM 常见）
        val cleaned = raw.substring(start, end + 1).replace(Regex(",\\s*([}\\]])"), "$1")
        return try {
            LENIENT_JSON.parseToJsonElement(cleaned).jsonArray.mapNotNull { el ->
                val o = el.jsonObject
                val i = o["i"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return@mapNotNull null
                if (i < 0 || i >= expectedCount) return@mapNotNull null
                val speaker = o["speaker"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (speaker.isEmpty()) return@mapNotNull null
                val emotion = o["emotion"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it in EMOTIONS } ?: "calm"
                val intensity = (o["intensity"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 1)
                    .coerceIn(1, 3)
                val pace = o["pace"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it in PACES } ?: "normal"
                val sfx = o["sfx"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it in SFX } ?: ""
                Suggestion(
                    index = i,
                    speaker = speaker,
                    confidence = (o["confidence"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f)
                        .coerceIn(0f, 1f),
                    reason = o["reason"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().take(40),
                    emotion = emotion,
                    intensity = intensity,
                    pace = pace,
                    tone = o["tone"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().take(12),
                    sfx = sfx,
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 台词分批（附录 A.4：每批 30–50 句） */
    fun <T> chunkDialogues(items: List<T>): List<List<T>> =
        if (items.isEmpty()) emptyList()
        else items.chunked(BATCH_SIZE)
}