package com.yisheng.app.downloader.bilinovel

import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import kotlin.math.floor

/**
 * 还原被 chapterlog.js 打乱的正文段落顺序。
 * 移植自 bili_novel_packer（MIT）lib/light_novel/bili_novel/bili_novel_restore.dart。
 *
 * 原脚本只移动"有效且非空的直接 <p> 子节点"，其它节点（空段落、文本节点等）
 * 原地不动，相当于正文槽位之间的固定分隔物。
 */
object BiliNovelRestore {

    /** 用 chapterlog.js 解析出的参数还原 [content] 内的正文段落 */
    fun restore(content: Element, params: ShuffleParams) {
        val childNodes: MutableList<Node> = content.childNodes().toMutableList()
        val paragraphSlots = mutableListOf<Int>()
        val paragraphs = mutableListOf<Element>()

        // paragraphSlots 用完整 childNodes 的索引；非正文段落不进 paragraphs，因此不会被移动
        for ((i, node) in childNodes.withIndex()) {
            if (isShuffleParagraph(node)) {
                paragraphSlots.add(i)
                paragraphs.add(node as Element)
            }
        }
        if (paragraphs.isEmpty()) return

        val restored = restoreParagraphs(paragraphs, params)
        for (i in paragraphSlots.indices) {
            childNodes[paragraphSlots[i]] = restored[i]
        }

        // 只替换了正文槽位，重建完整子节点列表
        content.empty()
        for (node in childNodes) content.appendChild(node)
    }

    /** indices[i] = 当前第 i 个段落应放到的恢复后槽位 */
    private fun restoreParagraphs(
        paragraphs: List<Element>,
        params: ShuffleParams,
    ): List<Element> {
        val indices = buildRestoreIndices(paragraphs.size, params)
        val restored = paragraphs.toMutableList()
        for (i in paragraphs.indices) {
            restored[indices[i].toInt()] = paragraphs[i]
        }
        return restored
    }

    /** 与 chapterlog.js 收集正文段落的过滤条件对齐：<p> 且去掉空白后非空 */
    private fun isShuffleParagraph(node: Node): Boolean {
        if (node !is Element) return false
        if (node.nodeName() != "p") return false
        return node.html().replace(Regex("\\s+"), "").isNotEmpty()
    }

    /** 前 fixedLength 个段落固定不动，其余按 chapterlog.js 的确定性 LCG 洗牌 */
    private fun buildRestoreIndices(paragraphCount: Int, params: ShuffleParams): List<Long> {
        if (paragraphCount <= 0) return emptyList()
        val fixed = mutableListOf<Long>()
        val shuffled = mutableListOf<Long>()
        for (i in 0 until paragraphCount) {
            if (i < params.fixedLength) fixed.add(i.toLong()) else shuffled.add(i.toLong())
        }
        if (paragraphCount > params.fixedLength) {
            shuffleIndices(shuffled, params)
            return fixed + shuffled
        }
        return fixed
    }

    /** Fisher–Yates：从尾部向前，seed = (seed*a + c) % mod，j = floor(seed/mod*(i+1)) */
    private fun shuffleIndices(indices: MutableList<Long>, params: ShuffleParams) {
        var seed = params.seed
        for (i in indices.size - 1 downTo 1) {
            seed = (seed * params.multiplier + params.increment) % params.modulus
            // 注意：必须用浮点除法再向下取整，与 JS 的 (seed / mod * (i + 1)) | 0 语义一致
            val j = floor(seed.toDouble() / params.modulus * (i + 1)).toInt()
            val tmp = indices[i]
            indices[i] = indices[j]
            indices[j] = tmp
        }
    }
}
