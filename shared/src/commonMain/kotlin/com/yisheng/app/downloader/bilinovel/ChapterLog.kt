package com.yisheng.app.downloader.bilinovel

import com.fleeksoft.ksoup.nodes.Document
import com.yisheng.app.downloader.DownloaderException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * chapterlog.js 的下载、缓存与参数解析。
 * 移植自 bili_novel_packer（MIT）lib/light_novel/bili_novel/bili_novel_chapterlog.dart，
 * 逻辑 1:1 对齐，含递归下降整数表达式解析器。
 */

/** 从 chapterlog.js 解析出的洗牌参数。seed 由章节 ID 算出 */
data class ShuffleParams(
    val fixedLength: Int,
    val seed: Long,
    val multiplier: Long,
    val increment: Long,
    val modulus: Long,
)

class ChapterLogResolver(
    private val loadScript: suspend (url: String) -> String,
) {
    private val mutex = Mutex()
    private val templateCache = HashMap<String, ChapterLogTemplate>()

    /**
     * 在页面所有 <script> 里找 src 文件名是 chapterlog.js 的那个；
     * 找不到说明本章没有打乱，返回 null。
     */
    suspend fun getShuffleParams(domain: String, doc: Document): ShuffleParams? {
        val script = doc.getElementsByTag("script").firstOrNull { element ->
            val src = element.attr("src")
            src.substringBefore('?').substringAfterLast('/') == "chapterlog.js"
        } ?: return null

        val chapterId = REGEX_CHAPTER_ID.find(doc.outerHtml())
            ?.groupValues?.get(1)?.toIntOrNull()
            ?: throw DownloaderException(
                "chapterlog.js 存在，但页面里取不到章节 ID（chapterid）"
            )

        val template = getTemplate(resolveUrl(domain, script.attr("src")))
        return template.toShuffleParams(chapterId)
    }

    private suspend fun getTemplate(scriptUrl: String): ChapterLogTemplate {
        mutex.withLock {
            templateCache[scriptUrl]?.let { return it }
            val js = try {
                loadScript(scriptUrl)
            } catch (e: Throwable) {
                throw DownloaderException("chapterlog.js 下载失败: $scriptUrl", e)
            }
            val template = ChapterLogTemplate.tryParse(js)
                ?: throw DownloaderException("chapterlog.js 解析失败: $scriptUrl")
            templateCache[scriptUrl] = template
            return template
        }
    }

    /** 以 base 解析相对地址（保留 query string，如 chapterlog.js?v=xxx） */
    private fun resolveUrl(base: String, spec: String): String {
        if (spec.startsWith("http")) return spec
        val origin = Regex("(https?://[^/]+)").find(base)?.value ?: base
        return if (spec.startsWith("/")) origin + spec else "$origin/" + spec.trimStart('/')
    }

    private companion object {
        /** 与 Dart 版一致：["']?chapterid["']?\s*:\s*["'](\d+)["'] */
        val REGEX_CHAPTER_ID = Regex("""["']?chapterid["']?\s*:\s*["'](\d+)["']""")
    }
}

class ChapterLogTemplate private constructor(
    val fixedLength: Int,
    val seedMultiplier: Long,
    val seedOffset: Long,
    val a: Long,
    val c: Long,
    val mod: Long,
) {
    fun toShuffleParams(chapterId: Int): ShuffleParams = ShuffleParams(
        fixedLength = fixedLength,
        seed = chapterId.toLong() * seedMultiplier + seedOffset,
        multiplier = a,
        increment = c,
        modulus = mod,
    )

    companion object {
        private const val DEFAULT_FIXED_LENGTH = 20

        // 正则与 Dart 版逐条对应（字面 $ 用 ${'$'} 转义）
        private val FIXED_LENGTH_START = Regex(
            """if\s*\(\s*[_${'$'}a-zA-Z0-9]+\s*>(?!=)\s*"""
        )
        private val SEED_EXPRESSION = Regex(
            """=\s*(.+?Number\s*\(\s*chapterId\s*\).+?)\s*;"""
        )
        private val INFIX_SEED_EXPRESSION = Regex(
            """=\s*(Number\s*\(\s*([_${'$'}a-zA-Z][_${'$'}a-zA-Z0-9]*)\s*\)[^,;]+)\s*[,;]"""
        )
        private val LCG_EXPRESSION = Regex(
            """=\s*(\(\s*[_${'$'}a-zA-Z0-9]+\s*\*.+?\)\s*%\s*.+?)\s*;"""
        )
        private val OBFUSCATED_SEED = Regex(
            """var\s+[_${'$'}a-zA-Z0-9]+\s*=\s*[^;]*?Number\s*\(\s*[_${'$'}a-zA-Z0-9]+\s*\)\s*,\s*([^,)]+?)\s*\)\s*,\s*([^,)]+?)\s*\)\s*,"""
        )
        private val OBFUSCATED_LCG = Regex(
            """([_${'$'}a-zA-Z0-9]+)\s*=\s*[^;]*?\(\s*\1\s*,\s*([^,)]+?)\s*\)\s*,\s*([^,)]+?)\s*\)\s*,\s*([^;)]+?)\s*\)\s*;"""
        )
        private val IDENTIFIER = Regex("""[_${'$'}a-zA-Z][_${'$'}a-zA-Z0-9]*""")

        fun tryParse(js: String): ChapterLogTemplate? =
            tryParsePlain(js) ?: tryParseObfuscated(js)

        private fun tryParsePlain(js: String): ChapterLogTemplate? {
            val fixedLengthExpr = extractTrailingExpression(js, FIXED_LENGTH_START, ")")
            var seedMatch = INFIX_SEED_EXPRESSION.find(js)
            val seedVariable = seedMatch?.groupValues?.get(2) ?: "chapterId"
            if (seedMatch == null) seedMatch = SEED_EXPRESSION.find(js)
            val lcgMatch = LCG_EXPRESSION.find(js)
            if (fixedLengthExpr == null || seedMatch == null || lcgMatch == null) return null

            var fixedLength: Long? = evalIntExpression(stripOuterParentheses(fixedLengthExpr))
            // 新版脚本把开头固定段落数存进了混淆变量名里
            if (fixedLength == null) {
                val variable = stripOuterParentheses(fixedLengthExpr)
                if (IDENTIFIER.matches(variable)) {
                    fixedLength = evalIntExpression(
                        extractTrailingExpression(
                            js,
                            Regex("""(?:\bvar\s+|[,;]\s*)${Regex.escape(variable)}\s*=\s*"""),
                            ",;",
                        )
                    )
                }
            }
            val seedParams = parseSeedExpression(seedMatch.groupValues[1], seedVariable)
            val lcgParams = parseLcgExpression(lcgMatch.groupValues[1])
            if (fixedLength == null || seedParams == null || lcgParams == null) return null

            return ChapterLogTemplate(
                fixedLength = fixedLength.toInt(),
                seedMultiplier = seedParams.first,
                seedOffset = seedParams.second,
                a = lcgParams.first,
                c = lcgParams.second,
                mod = lcgParams.third,
            )
        }

        private fun tryParseObfuscated(js: String): ChapterLogTemplate? {
            val seedParams = parseObfuscatedSeedExpression(js) ?: return null
            val lcgParams = parseObfuscatedLcgExpression(js) ?: return null
            return ChapterLogTemplate(
                fixedLength = DEFAULT_FIXED_LENGTH,
                seedMultiplier = seedParams.first,
                seedOffset = seedParams.second,
                a = lcgParams.first,
                c = lcgParams.second,
                mod = lcgParams.third,
            )
        }

        private fun evalIntExpression(expression: String?): Long? {
            if (expression == null) return null
            return try {
                ChapterLogExpressionParser(expression).parse()
            } catch (_: Exception) {
                null
            }
        }

        /** seed = Number(x) * m + o：代入 0 和 1 求差，得乘数与偏移 */
        private fun parseSeedExpression(
            expr: String?,
            variableName: String = "chapterId",
        ): Pair<Long, Long>? {
            if (expr == null) return null
            val zero = evalExpressionWithVariables(expr, mapOf(variableName to 0L)) ?: return null
            val one = evalExpressionWithVariables(expr, mapOf(variableName to 1L)) ?: return null
            return (one - zero) to zero
        }

        private fun parseObfuscatedSeedExpression(js: String): Pair<Long, Long>? {
            for (match in OBFUSCATED_SEED.findAll(js)) {
                val multiplier = evalIntExpression(match.groupValues[1]) ?: continue
                val offset = evalIntExpression(match.groupValues[2]) ?: continue
                if (multiplier <= 0 || offset < 0) continue
                return multiplier to offset
            }
            return null
        }

        private fun parseLcgExpression(expr: String?): Triple<Long, Long, Long>? {
            if (expr == null) return null
            val modParts = splitTopLevel(expr, "%")
            if (modParts.size != 2) return null
            val mod = evalIntExpression(modParts[1]) ?: return null
            val left = stripOuterParentheses(modParts[0])
            val variableName = IDENTIFIER.find(left)?.value ?: return null
            val c = evalExpressionWithVariables(left, mapOf(variableName to 0L)) ?: return null
            val oneValue = evalExpressionWithVariables(left, mapOf(variableName to 1L)) ?: return null
            return Triple(oneValue - c, c, mod)
        }

        private fun parseObfuscatedLcgExpression(js: String): Triple<Long, Long, Long>? {
            for (match in OBFUSCATED_LCG.findAll(js)) {
                val a = evalIntExpression(match.groupValues[2]) ?: continue
                val c = evalIntExpression(match.groupValues[3]) ?: continue
                val mod = evalIntExpression(match.groupValues[4]) ?: continue
                if (a <= 0 || c < 0 || mod <= a || mod <= c) continue
                return Triple(a, c, mod)
            }
            return null
        }

        private fun evalExpressionWithVariables(
            expression: String,
            variables: Map<String, Long>,
        ): Long? {
            var normalized = expression
            for ((name, value) in variables) {
                normalized = normalized.replace(
                    Regex("""Number\s*\(\s*${Regex.escape(name)}\s*\)"""),
                    value.toString(),
                )
                normalized = normalized.replace(
                    Regex("""(?<![_${'$'}a-zA-Z0-9])${Regex.escape(name)}(?![_${'$'}a-zA-Z0-9])"""),
                    value.toString(),
                )
            }
            return evalIntExpression(normalized)
        }

        private fun splitTopLevel(expression: String, operator: String): List<String> {
            val parts = mutableListOf<String>()
            var start = 0
            var depth = 0
            var i = 0
            while (i < expression.length) {
                when (val ch = expression[i]) {
                    '(' -> { depth++; i++; continue }
                    ')' -> { depth--; i++; continue }
                    else -> {
                        if (depth == 0 && expression.startsWith(operator, i)) {
                            parts.add(expression.substring(start, i).trim())
                            start = i + operator.length
                            i += operator.length
                            continue
                        }
                        i++
                    }
                }
            }
            parts.add(expression.substring(start).trim())
            return parts
        }

        private fun stripOuterParentheses(expression: String): String {
            var value = expression.trim()
            outer@ while (value.startsWith("(") && value.endsWith(")")) {
                var depth = 0
                var wrapsWhole = true
                for ((i, ch) in value.withIndex()) {
                    when (ch) {
                        '(' -> depth++
                        ')' -> {
                            depth--
                            if (depth == 0 && i != value.length - 1) {
                                wrapsWhole = false
                                break@outer
                            }
                        }
                    }
                }
                if (!wrapsWhole) return value
                value = value.substring(1, value.length - 1).trim()
            }
            return value
        }

        private fun extractTrailingExpression(
            source: String,
            startPattern: Regex,
            terminator: String,
        ): String? {
            val match = startPattern.find(source) ?: return null
            val start = match.range.first + match.value.length
            var depth = 0
            for (i in start until source.length) {
                val ch = source[i]
                when (ch) {
                    '(' -> { depth++; continue }
                    ')' -> {
                        if (depth == 0 && terminator == ")") {
                            return source.substring(start, i).trim()
                        }
                        depth--
                        continue
                    }
                    else -> {
                        if (depth == 0 && terminator.contains(ch)) {
                            return source.substring(start, i).trim()
                        }
                    }
                }
            }
            return null
        }
    }
}

/**
 * 整数算术表达式的递归下降解析器（只认 chapterlog.js 里出现的那部分语法）：
 * ^ | << >> >>> | + - | * / % | 一元 + - ~ | 括号 | 十进制/十六进制数字。
 * 除法和取模与 Dart 的 ~/ 与 % 对齐（截断除法，符号跟被除数）。
 */
private class ChapterLogExpressionParser(private val source: String) {
    private var index = 0

    fun parse(): Long {
        val value = parseBitwiseXor()
        skipWhitespace()
        if (index != source.length) throw IllegalStateException("Unexpected token at $index")
        return value
    }

    private fun parseBitwiseXor(): Long {
        var value = parseShift()
        while (true) {
            skipWhitespace()
            if (!match("^")) return value
            value = value xor parseShift()
        }
    }

    private fun parseShift(): Long {
        var value = parseAddSub()
        while (true) {
            skipWhitespace()
            if (match("<<")) { value = value shl parseAddSub().toInt(); continue }
            if (match(">>>") || match(">>")) { value = value shr parseAddSub().toInt(); continue }
            return value
        }
    }

    private fun parseAddSub(): Long {
        var value = parseMulDivMod()
        while (true) {
            skipWhitespace()
            if (match("+")) { value += parseMulDivMod(); continue }
            if (match("-")) { value -= parseMulDivMod(); continue }
            return value
        }
    }

    private fun parseMulDivMod(): Long {
        var value = parseUnary()
        while (true) {
            skipWhitespace()
            if (match("*")) { value *= parseUnary(); continue }
            if (match("/")) { value /= parseUnary(); continue }
            if (match("%")) { value %= parseUnary(); continue }
            return value
        }
    }

    private fun parseUnary(): Long {
        skipWhitespace()
        if (match("+")) return parseUnary()
        if (match("-")) return -parseUnary()
        if (match("~")) return parseUnary().inv()
        return parsePrimary()
    }

    private fun parsePrimary(): Long {
        skipWhitespace()
        if (match("(")) {
            val value = parseBitwiseXor()
            skipWhitespace()
            if (!match(")")) throw IllegalStateException("Missing closing parenthesis")
            return value
        }
        val start = index
        while (index < source.length && isNumberChar(source[index])) index++
        if (start == index) throw IllegalStateException("Expected number at $index")
        val token = source.substring(start, index)
        return if (token.startsWith("0x") || token.startsWith("0X")) {
            token.substring(2).toLong(16)
        } else {
            token.toLong()
        }
    }

    private fun isNumberChar(c: Char): Boolean =
        c in '0'..'9' || c in 'A'..'F' || c in 'a'..'f' || c == 'x' || c == 'X'

    private fun match(value: String): Boolean {
        if (source.startsWith(value, index)) {
            index += value.length
            return true
        }
        return false
    }

    private fun skipWhitespace() {
        while (index < source.length) {
            val c = source[index]
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') { index++; continue }
            return
        }
    }
}
