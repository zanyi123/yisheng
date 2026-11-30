package com.yisheng.app.downloader.bilinovel

import com.yisheng.app.downloader.DownloaderException
import com.yisheng.app.platform.nowMs
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.delay

/**
 * 移植自 bili_novel_packer（MIT）的四个拦截器：
 * rate_limit（固定间隔限速）、retry（延迟重试）、redirect（手动跟随）、
 * bili_novel_redirect（域名变更时更新 baseUrl）。
 * Dio 拦截器链在这里改写成"限速 → 重试包住 → 手动跟重定向"的单个请求函数。
 */

/** 固定间隔限速：每 [periodMs] 毫秒最多 [times] 次，移植自 RateLimitInterceptor.fixedInterval */
class FixedIntervalRateLimiter(times: Int, periodMs: Long) {
    private val gapMs = (periodMs + times - 1) / times // 向上取整
    private var lastRequestAt = Long.MIN_VALUE

    suspend fun waitTurn() {
        val now = nowMs()
        if (lastRequestAt == Long.MIN_VALUE) {
            lastRequestAt = now
            return
        }
        val wait = gapMs - (now - lastRequestAt)
        if (wait > 0) delay(wait)
        lastRequestAt = nowMs()
    }
}

/**
 * 网站文本请求管线：限速 15 次/分钟、失败延迟 3 秒重试（最多 3 次）、
 * 301/302 手动跟随并在域名变化时回调。
 */
class TextRequestPipeline(
    private val userAgent: String,
    private val rateLimiter: FixedIntervalRateLimiter = FixedIntervalRateLimiter(15, 60_000),
    private val maxRetries: Int = 3,
    private val retryDelayMs: Long = 3_000,
) {
    var baseUrl: String = DEFAULT_BASE_URL
        private set

    val client: HttpClient = HttpClient(OkHttp) {
        followRedirects = false
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            requestTimeoutMillis = 30_000
        }
    }

    fun updateBaseUrl(domain: String) {
        baseUrl = if (domain.startsWith("http")) domain else "https://$domain"
    }

    /** GET 一个网页/脚本，成功返回文本；4xx/5xx 与网络错误都会先重试再抛错 */
    suspend fun getText(url: String): String {
        var lastError: Throwable? = null
        repeat(maxRetries + 1) { attempt ->
            try {
                return executeWithRedirects(url)
            } catch (e: Throwable) {
                lastError = e
                if (attempt < maxRetries) delay(retryDelayMs)
            }
        }
        throw DownloaderException("请求失败（已重试 $maxRetries 次）: $url", lastError)
    }

    private suspend fun executeWithRedirects(url: String): String {
        var current = url
        repeat(MAX_REDIRECTS) {
            rateLimiter.waitTurn()
            val response = client.get(current) {
                header(HttpHeaders.Accept, "*/*")
                header(HttpHeaders.AcceptLanguage, "zh-CN,zh;q=0.9")
                header(HttpHeaders.Cookie, "night=0")
                header("Referer", baseUrl)
                header(HttpHeaders.UserAgent, userAgent)
            }
            val status = response.status.value
            if (status == 301 || status == 302) {
                val location = response.headers[HttpHeaders.Location]
                    ?: throw DownloaderException("重定向缺少 Location: $url")
                current = resolveRedirect(current, location)
                val host = Regex("(https?://[^/]+)").find(current)?.value
                if (host != null && !baseUrl.startsWith(host)) updateBaseUrl(host)
                return@repeat
            }
            if (status in 200..299) return response.bodyAsText()
            throw HttpStatusException(status, current)
        }
        throw DownloaderException("重定向次数超限: $url")
    }

    private fun resolveRedirect(current: String, location: String): String {
        if (location.startsWith("http")) return location
        val origin = Regex("(https?://[^/]+)").find(current)?.value
            ?: throw DownloaderException("无法解析重定向地址: $location")
        return if (location.startsWith("/")) origin + location
        else origin + "/" + location.trimStart('/')
    }

    suspend fun close() {
        client.close()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://www.bilinovel.net"
        private const val MAX_REDIRECTS = 10
    }
}

/** 4xx/5xx 状态错误（不继承 Error，走统一重试逻辑） */
class HttpStatusException(val status: Int, val url: String) :
    Exception("HTTP $status: $url")
