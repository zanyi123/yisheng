package com.yisheng.app.downloader.bilinovel

import com.fleeksoft.ksoup.nodes.Element

/**
 * HTML 清理工具，移植自 bili_novel_packer（MIT）lib/util/html_util.dart。
 * 只移植 BiliNovelSource 实际用到的部分。
 */
object HtmlUtil {

    /** 反转义正文里被二次转义的实体（网站原文里常见 ＆quot; 这类全角变体） */
    fun unescape(root: Element) {
        walkLeafElements(root) { e ->
            e.text(unescapeText(e.text()))
            e
        }
    }

    fun unescapeText(text: String): String {
        var result = text
        for ((key, value) in UNESCAPE_TABLE) result = result.replace(key, value)
        return result
    }

    /** 去掉叶子元素文本里的换行 */
    fun removeLineBreak(root: Element) {
        walkLeafElements(root) { e ->
            e.text(e.text().replace("\n", ""))
            e
        }
    }

    /** 删除标签名匹配 [regexPattern] 的所有后代元素（默认只匹配标签名，对齐 Dart 版默认参数） */
    fun removeElementsByPattern(element: Element, regexPattern: String) {
        val regex = Regex(regexPattern)
        if (regex.containsMatchIn(element.tagName())) {
            element.remove()
            return
        }
        for (child in element.children().toList()) {
            removeElementsByPattern(child, regexPattern)
        }
    }

    /**
     * 与 Dart 版 _walk 一致：只处理没有元素子节点的叶子元素，
     * 处理函数返回 null 则删除该元素。
     */
    private fun walkLeafElements(root: Element, handler: (Element) -> Element?) {
        val children = root.children()
        if (children.isNotEmpty()) {
            for (child in children.toList()) walkLeafElements(child, handler)
        } else {
            val replacement = handler(root)
            if (replacement == null) root.remove()
        }
    }

    private val UNESCAPE_TABLE: List<Pair<String, String>> = listOf(
        "&quot;" to "\"", "＆quot;" to "\"",
        "&amp;" to "&", "＆amp;" to "&",
        "&lt;" to "<", "＆lt;" to "<",
        "&gt;" to ">", "＆gt;" to ">",
        "&nbsp;" to " ", "＆nbsp;" to " ",
        "&middot;" to "·", "＆middot;" to "·",
        "&raquo;" to "?", "＆raquo;" to "?",
        "&frac14;" to "?", "＆frac14;" to "?",
        "&frac12;" to "?", "＆frac12;" to "?",
        "&frac34;" to "?", "＆frac34;" to "?",
        "&iquest;" to "?", "＆iquest;" to "?",
    )
}
