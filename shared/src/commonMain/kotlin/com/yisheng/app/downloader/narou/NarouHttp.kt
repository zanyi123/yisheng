package com.yisheng.app.downloader.narou

import com.yisheng.app.downloader.DownloaderException
import com.yisheng.app.platform.nowMs
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.delay

/**
 * なろう文本请求管线：与 bilinovel 的 TextRequestPipeline 同样的规矩
 * （15 次/分钟固定间隔限速、失败延迟 3 秒重试最多 3 次）。
 * 独立实现、互不依赖（开发文档 8.4：来源包可整体移除）。
 */
class NarouHttp(
    private val rateLimiter: FixedIntervalRateLimiter = FixedIntervalRateLimiter(15, 60_000),
    private val maxRetries: Int = 3,
    private val retryDelayMs: Long = 3_000,
) {
    val client: HttpClient = HttpClient(OkHttp) {
        followRedirects = true
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            requestTimeoutMillis = 30_000
        }
    }

    suspend fun getText(url: String): String {
        var lastMessage = ""
        repeat(maxRetries) {
            rateLimiter.waitTurn()
            try {
                val resp = client.get(url) {
                    header(HttpHeaders.UserAgent, USER_AGENT)
                }
                when (resp.status) {
                    HttpStatusCode.OK -> return resp.bodyAsText()
                    HttpStatusCode.NotFound ->
                        throw DownloaderException("页面不存在（404）：$url")
                    else -> lastMessage = "HTTP ${resp.status.value}"
                }
            } catch (e: DownloaderException) {
                throw e
            } catch (e: Throwable) {
                lastMessage = e.message ?: e.toString()
            }
            delay(retryDelayMs)
        }
        throw DownloaderException("なろう请求失败（已重试 $maxRetries 次）：$url —— $lastMessage")
    }

    companion object {
        /** 站点对无 UA 的请求限得更狠；标明 App 用途 */
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) YiShengApp/0.1 (personal reader)"
    }
}

/** 固定间隔限速：每 [periodMs] 毫秒最多 [times] 次（与 bilinovel 同款，独立实现） */
class FixedIntervalRateLimiter(times: Int, periodMs: Long) {
    private val gapMs = (periodMs + times - 1) / times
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
