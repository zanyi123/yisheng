package com.yisheng.app.core.pipeline

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.model.SegmentKind
import com.yisheng.app.core.model.SegmentStatus

/**
 * 切分：把一章的正文 HTML 切成片段（开发文档附录 C）。
 * 规则阶段只分 narration/dialogue，内心独白交给 M2 标注模型改。
 */
object Splitter {

    private const val MAX_SEGMENT_CHARS = 120

    /** 引号集合：「」『』“”‘’（成对判断用开引号→闭引号映射） */
    private val OPEN_TO_CLOSE = mapOf('「' to '」', '『' to '』', '“' to '”', '‘' to '’')

    /**
     * 章正文 HTML（下载器 getChapter 的输出）→ 片段列表。
     * 段落 = <p> 元素文本；去注音；引号内外分片段；超长叙述按句切。
     * 一行"旁白 + 台词 + 旁白"会切成多个片段（附录 C 第 9 条）。
     */
    fun split(workId: String, chapterId: String, contentHtml: String): List<Segment> {
        val body = Ksoup.parseBodyFragment(contentHtml).body()
        val paragraphs = body.childNodes()
            .filterIsInstance<Element>()
            .filter { it.nodeName() == "p" && it.text().isNotBlank() }
            .map { stripPhonetic(it.text()).trim() }
            .filter { it.isNotBlank() }
            .filter { para -> !isNonContent(para) } // 附录 C：制作组名单/站点声明/链接不进语音

        val segments = mutableListOf<Segment>()
        var order = 0
        var inOpenQuote: Char? = null // 跨段对白：记着未闭合的开引号

        for ((paraIndex, para) in paragraphs.withIndex()) {
            for ((text, isDialogue) in splitParagraph(para, inOpenQuote)) {
                // 更新跨段对白状态
                inOpenQuote = updateOpenQuote(text, inOpenQuote)
                for (piece in enforceLength(text)) {
                    val kind = if (isDialogue) SegmentKind.DIALOGUE else SegmentKind.NARRATION
                    segments.add(
                        Segment(
                            id = "${chapterId}_s$order",
                            chapterId = chapterId,
                            workId = workId,
                            order = order,
                            kind = kind,
                            displayText = piece,
                            speakText = toSpeakText(piece, isDialogue),
                            paragraphIndex = paraIndex,
                            status = SegmentStatus.PENDING,
                        )
                    )
                    order++
                }
            }
        }
        return segments
    }

    /**
     * 非正文内容（附录 C 新增）：制作组名单、站点声明、链接、转载声明等不进语音。
     * 例：录入：×××、轻之国度：www.xxx、禁止转载、仅供个人学习交流使用、本站不承担任何责任。
     */
    fun isNonContent(text: String): Boolean {
        val t = text.trim()
        if (t.contains("www.") || t.contains("http://") || t.contains("https://")) return true
        if (t.contains("禁止转载") || t.contains("仅供个人") || t.contains("本站不承担") ||
            t.contains("转载自") || t.contains("录入组") || t.contains("校对组") || t.contains("翻译组")
        ) return true
        if (Regex("^(录入|校对|修图|扫图|图源|翻译|美工|监修|制图|排版)\\s*[:：]").containsMatchIn(t)) return true
        return false
    }

    /** 去 <ruby> 式与括号式注音（附录 C 第 4 条）：文本已由 ksoup 提取，只处理括号式 */
    private fun stripPhonetic(text: String): String {
        // 形如 汉字(jiǎ) 的拼音括号注音、以及全角括号同款
        return text
            .replace(Regex("[(（][a-zA-Zǎěìǒūáèíǒúāēīōūàèìòùǎǐǒǔǔǚāáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ\\s]+[)）]"), "")
            .replace(Regex("[(（][rp][uǔ][āáǎàēéěèīíǐìōóǒòūúǔù]?[)）]"), "")
    }

    /**
     * 把一个段落切成（文本, 是否对白）序列。
     * [inOpenQuote] 表示上一段末尾还有未闭合的对白引号。
     */
    private fun splitParagraph(para: String, inOpenQuote: Char?): List<Pair<String, Boolean>> {
        val pieces = mutableListOf<Pair<String, Boolean>>()
        val narration = StringBuilder()

        fun flushNarration() {
            if (narration.isNotBlank()) {
                pieces.add(narration.toString().trim() to false)
                narration.clear()
            }
        }

        var i = 0
        var openQuote = inOpenQuote
        // 上一段遗留的未闭合对白：本段从头到闭引号都是对白
        if (openQuote != null) {
            val closeIdx = para.indexOfFirst { it == OPEN_TO_CLOSE[openQuote] }
            if (closeIdx < 0) {
                pieces.add(para to true)
                return pieces // 整段仍在引号里
            }
            pieces.add(para.substring(0, closeIdx + 1) to true)
            i = closeIdx + 1
            openQuote = null
        }

        while (i < para.length) {
            val ch = para[i]
            val closeOf = OPEN_TO_CLOSE[ch]
            if (closeOf != null) {
                flushNarration()
                val closeIdx = para.indexOf(closeOf, i + 1)
                if (closeIdx < 0) {
                    // 引号不闭合：从这里到段尾都是对白，且状态延续到下一段
                    pieces.add(para.substring(i) to true)
                    return pieces
                }
                pieces.add(para.substring(i, closeIdx + 1) to true)
                i = closeIdx + 1
            } else {
                narration.append(ch)
                i++
            }
        }
        flushNarration()
        return pieces
    }

    /** 段末未闭合引号检查：返回仍打开的开引号（无则 null） */
    private fun updateOpenQuote(text: String, previous: Char?): Char? {
        var open = previous
        for (ch in text) {
            if (OPEN_TO_CLOSE.containsKey(ch)) open = ch
            else if (open != null && ch == OPEN_TO_CLOSE[open]) open = null
        }
        return open
    }

    /** 附录 C 第 5 条：超过 120 字按 。？！ 再切，使每个片段不超长 */
    private fun enforceLength(text: String): List<String> {
        if (text.length <= MAX_SEGMENT_CHARS) return listOf(text)
        val result = mutableListOf<String>()
        val current = StringBuilder()
        for (ch in text) {
            current.append(ch)
            if (current.length >= MAX_SEGMENT_CHARS && (ch == '。' || ch == '？' || ch == '！')) {
                result.add(current.toString().trim())
                current.clear()
            }
        }
        if (current.isNotBlank()) {
            if (result.isNotEmpty() && current.length < MAX_SEGMENT_CHARS / 2) {
                // 尾巴太短就并回上一段
                result[result.size - 1] = result.last() + current
            } else {
                result.add(current.toString().trim())
            }
        }
        return result.filter { it.isNotBlank() }
    }

    /** 附录 C 第 6 条：speakText 去外层引号与装饰符号，不改写内容 */
    private fun toSpeakText(displayText: String, isDialogue: Boolean): String {
        var text = displayText
        if (isDialogue) {
            // 去掉成对的外层引号（可能一层「」再一层『』）
            for (round in 0 until 2) {
                val first = text.firstOrNull() ?: break
                val close = OPEN_TO_CLOSE[first]
                if (close != null && text.endsWith(close) && text.length >= 2) {
                    text = text.substring(1, text.length - 1)
                }
            }
        }
        return text
            .replace("——", "，")
            .replace(Regex("^[\\s　]+|[\\s　]+$"), "")
    }
}
