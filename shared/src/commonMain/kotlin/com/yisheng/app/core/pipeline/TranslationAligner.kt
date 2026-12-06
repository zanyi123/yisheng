package com.yisheng.app.core.pipeline

import com.yisheng.app.core.model.Segment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 双语对齐（开发文档 D19：听日文原文、看中文翻译）。
 *
 * 三层：
 * 1. **AI 对齐**（主路径）：把两版段落列表交给大模型输出对应关系——翻译存在局部
 *    重排（把原文某段的后半挪进另一段合并），单调对齐（数字/顺序/长度）都处理不了；
 *    解析与映射是纯函数，方便离线测试。
 * 2. **顺序块对齐**（回落）：第 k 个日文段落块 ↔ 第 k 个中文段落块，块内只有第一个
 *    片段带翻译；AI 不可用时兜底。
 * 3. **手动修正**：片段 translationText 优先于一切（仓库层处理）。
 */
object TranslationAligner {

    private const val SYSTEM = "你是排版对齐助手，只输出 JSON 数组本身。"

    /** 构造发给大模型的对齐请求 */
    fun alignmentPrompt(jpParagraphs: List<String>, cnParagraphs: List<String>): String {
        val jp = jpParagraphs.mapIndexed { i, t -> "$i: $t" }.joinToString("\n")
        val cn = cnParagraphs.mapIndexed { i, t -> "$i: $t" }.joinToString("\n")
        return """下面是同一章小说的日文原文段落和中文译文段落（都已按顺序编号）。两版排版不同（有合并、拆分和语序微调），请输出段落对应关系。
输出 JSON 数组，每个元素形如 {"jp": 日文段落号, "cn": [中文段落号, ...]}，表示这个日文段落对应哪些中文段落。
要求：
- 按阅读顺序排列；
- 覆盖全部中文段落号，每个恰好出现一次；
- 一个日文段落可对应多个中文段落，多个日文段落也可对应同一个中文段落；
- 只输出 JSON 数组本身，不要代码块标记，不要解释。

【日文原文段落】
$jp

【中文译文段落】
$cn"""
    }

    /** 解析大模型输出；格式不对返回空列表（宽容尾逗号——LLM 输出常见） */
    private val LENIENT_JSON = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }

    fun parseAiAlignment(raw: String): List<Pair<Int, List<Int>>> {
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        // 去掉 } 或 ] 前面的尾逗号
        val cleaned = raw.substring(start, end + 1).replace(Regex(",\\s*([}\\]])"), "$1")
        return try {
            LENIENT_JSON.parseToJsonElement(cleaned).jsonArray.mapNotNull { el ->
                val o = el.jsonObject
                val jp = o["jp"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return@mapNotNull null
                val cn = o["cn"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull?.toIntOrNull() }.orEmpty()
                if (cn.isEmpty()) null else jp to cn
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * 按 AI 给出的映射生成翻译：键=日文片段 id（只映射到每个段落块的第一个片段）。
     * mapping 的 jp/cn 都是段落号（paragraphIndex，与提示词里的编号一致）。
     */
    fun translationsFromMapping(
        jpSegments: List<Segment>,
        cnSegments: List<Segment>,
        mapping: List<Pair<Int, List<Int>>>,
    ): Map<String, String> {
        val jpBlockByParagraph = groupByParagraph(jpSegments).associate { it.first().paragraphIndex to it }
        val cnBlockByParagraph = groupByParagraph(cnSegments).associate { it.first().paragraphIndex to it }

        val result = mutableMapOf<String, String>()
        var last: String? = null
        for ((jpParagraph, cnParagraphs) in mapping) {
            val block = jpBlockByParagraph[jpParagraph] ?: continue
            val text = cnParagraphs
                .mapNotNull { cnBlockByParagraph[it] }
                .joinToString("") { b -> b.joinToString("") { s -> s.displayText } }
            if (text.isBlank() || text == last) continue
            result[block.first().id] = text
            last = text
        }
        return result
    }

    /** 顺序块对齐（AI 不可用时的兜底） */
    fun chapterTranslations(
        jpSegments: List<Segment>,
        cnSegments: List<Segment>,
    ): Map<String, String> {
        val jp = jpSegments.sortedBy { it.order }
        val cn = cnSegments.sortedBy { it.order }
        if (jp.isEmpty() || cn.isEmpty()) return emptyMap()

        val jpBlocks = groupByParagraph(jp)
        val cnBlocks = groupByParagraph(cn)

        val result = mutableMapOf<String, String>()
        var lastAssigned: String? = null
        val n = minOf(jpBlocks.size, cnBlocks.size)
        for (k in 0 until n) {
            val text = cnBlocks[k].first().displayText
            if (text.isBlank() || text == lastAssigned) continue
            result[jpBlocks[k].first().id] = text
            lastAssigned = text
        }
        return result
    }

    /** 按段落号分块，块内按 order 排序 */
    private fun groupByParagraph(segments: List<Segment>): List<List<Segment>> {
        val blocks = mutableListOf<List<Segment>>()
        var currentParagraph: Int? = null
        var current = mutableListOf<Segment>()
        for (s in segments.sortedBy { it.order }) {
            if (s.paragraphIndex != currentParagraph) {
                if (current.isNotEmpty()) blocks.add(current)
                current = mutableListOf(s)
                currentParagraph = s.paragraphIndex
            } else {
                current.add(s)
            }
        }
        if (current.isNotEmpty()) blocks.add(current)
        return blocks
    }
}
