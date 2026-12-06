package com.yisheng.app.core.bailian

import com.yisheng.app.core.model.UsageRecord
import com.yisheng.app.platform.nowMs
import kotlinx.coroutines.delay
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.call.body
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess

/**
 * 阿里云百炼客户端（开发文档第 5 章接口速查）。
 * 只挂一个 Key（构造时传入），所有请求加 Authorization: Bearer。
 */
class BailianClient(
    private val apiKey: String,
    private val baseUrl: String = DEFAULT_BASE_URL,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = HttpClient(OkHttp) {
        engine {
            // OkHttp 默认读超时 10 秒，扛不住 LLM 长响应；统一放宽（合成/对齐都可能几十秒）
            config {
                callTimeout(180, java.util.concurrent.TimeUnit.SECONDS)
                readTimeout(180, java.util.concurrent.TimeUnit.SECONDS)
                writeTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
            }
        }
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            // 合成可能要几十秒（长文本）
            requestTimeoutMillis = 180_000
        }
    }

    // ---------- 建音色 / 查询音色（5.2） ----------

    /**
     * 创建复刻音色。audio 为 data URI（data:audio/wav;base64,...）或公网 URL。
     * 返回音色 ID。出错抛 [BailianException]。
     */
    suspend fun createVoice(targetModel: String, audio: String, prefix: String = "yisheng"): String {
        val body = json.encodeToString(
            VoiceEnrollmentRequest(
                model = "voice-enrollment",
                input = VoiceEnrollmentInput(
                    action = "create_voice",
                    targetModel = targetModel,
                    prefix = prefix,
                    audio = audio,
                )
            )
        )
        val root = postJson("$baseUrl/services/audio/tts/customization", body)
        return root["output"]?.jsonObject?.get("voice_id")?.jsonPrimitive?.content
            ?: throw BailianException(-1, "创建音色成功但响应里没有 voice_id")
    }

    /** 查询音色状态：返回 "OK" / "DEPLOYING" / 其他原始状态串 */
    suspend fun queryVoice(voiceId: String): String {
        val body = json.encodeToString(
            VoiceEnrollmentRequest(
                model = "voice-enrollment",
                input = VoiceEnrollmentInput(
                    action = "query_voice",
                    targetModel = null,
                    prefix = null,
                    audio = null,
                    voiceId = voiceId,
                )
            )
        )
        val root = postJson("$baseUrl/services/audio/tts/customization", body)
        return root["output"]?.jsonObject?.get("status")?.jsonPrimitive?.content
            ?: throw BailianException(-1, "查询音色状态失败：响应里没有 status")
    }

    /** 每秒查一次，最多 60 秒；超时返回 false（提示"稍后再试"） */
    suspend fun waitVoiceReady(voiceId: String): Boolean {
        repeat(60) {
            if (queryVoice(voiceId) == "OK") return true
            delay(1_000)
        }
        return queryVoice(voiceId) == "OK"
    }

    // ---------- 语音合成（5.3） ----------

    /**
     * 非实时合成一段文本，返回音频字节（wav）与用量。
     * HTTP 429/5xx 按 1s/2s/4s 退避重试，最多 5 次（开发文档 4.3）。
     */
    suspend fun synthesize(
        model: String,
        text: String,
        voice: String,
        instruction: String? = null,
        seed: Int = 0,
        hotFix: String? = null,
    ): SynthesisResult {
        val input = SynthesisInput(
            text = text,
            voice = voice,
            format = "wav",
            sampleRate = 24000,
            instruction = instruction,
            seed = seed.takeIf { it != 0 },
            hotFix = hotFix?.takeIf { it.isNotBlank() }?.let {
                try { json.parseToJsonElement(it).jsonObject } catch (e: Throwable) { null }
            },
        )
        val body = json.encodeToString(SynthesisRequest(model = model, input = input))

        var lastError: BailianException? = null
        for (attempt in 0 until MAX_RETRIES) {
            val response = client.post("$baseUrl/services/audio/tts/SpeechSynthesizer") {
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            val status = response.status.value
            val text2 = response.bodyAsText()
            when {
                status in 200..299 -> {
                    val root = json.parseToJsonElement(text2).jsonObject
                    val output = root["output"]?.jsonObject
                        ?: throw BailianException(status, "合成响应缺少 output：$text2")
                    val audioUrl = output["audio"]?.jsonObject?.get("url")?.jsonPrimitive?.content
                        ?: throw BailianException(status, "合成响应缺少音频地址")
                    val finishReason = output["finish_reason"]?.jsonPrimitive?.content
                    val usage = root["usage"]?.jsonObject
                    val bytes = downloadAudio(audioUrl)
                    return SynthesisResult(
                        audio = bytes,
                        finishReason = finishReason,
                        usage = usage?.let {
                            UsageRecord(
                                time = nowMs(),
                                model = model,
                                characters = it["characters"]?.jsonPrimitive?.content?.toIntOrNull() ?: text.length,
                                inputTokens = it["input_tokens"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
                                outputTokens = it["output_tokens"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
                            )
                        } ?: UsageRecord(time = nowMs(), model = model, characters = text.length),
                    )
                }

                status == 429 || status >= 500 -> {
                    lastError = BailianException(
                        status, when (status) {
                            429 -> "请求太频繁（429），稍后自动重试"
                            else -> "服务端错误（$status），稍后自动重试"
                        }
                    )
                    if (attempt < MAX_RETRIES - 1) delay((1L shl attempt) * 1_000) // 1s,2s,4s,8s
                }

                else -> throw parseError(status, text2)
            }
        }
        throw lastError ?: BailianException(-1, "合成失败（重试次数用尽）")
    }

    private suspend fun downloadAudio(url: String): ByteArray {
        val response = client.get(url)
        check(response.status.isSuccess()) { "下载合成音频失败：HTTP ${response.status.value}" }
        return response.body<ByteArray>()
    }

    /**
     * 接入向导的 Key 验证：用系统音色合成一句 10 字测试文本。
     * 成功返回朗读字节数组（可丢弃），失败抛类型化异常。
     */
    suspend fun validateKey(): ByteArray =
        synthesize(
            model = "qwen-audio-3.1-tts-flash",
            text = "你好，欢迎使用易声。",
            voice = SYSTEM_VOICE_QWEN,
        ).audio

    // ---------- 大语言模型（5.4，M2 标注用，先打通） ----------

    suspend fun chat(system: String, user: String, model: String, temperature: Double? = null): String {
        val body = json.encodeToString(
            ChatRequest(
                model = model,
                messages = listOf(
                    ChatMessage("system", system),
                    ChatMessage("user", user),
                ),
                temperature = temperature,
            )
        )
        val root = postJson("$COMPAT_HOST/compatible-mode/v1/chat/completions", body)
        return root["choices"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.content
            ?: throw BailianException(-1, "大模型响应格式异常")
    }

    // ---------- 内部 ----------

    private suspend fun postJson(url: String, body: String): JsonObject {
        val response = client.post(url) {
            header(HttpHeaders.Authorization, "Bearer $apiKey")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        val status = response.status.value
        val text = response.bodyAsText()
        if (status !in 200..299) {
            println("[yisheng][http] $status $url :: ${text.take(200)}")
            throw parseError(status, text)
        }
        return json.parseToJsonElement(text).jsonObject
    }

    /** 把百炼的错误响应转成带中文提示的类型化异常（5.5） */
    private fun parseError(status: Int, body: String): BailianException {
        val code = runCatching {
            json.parseToJsonElement(body).jsonObject["code"]?.jsonPrimitive?.content
        }.getOrNull()
        val message = when {
            status == 401 || code == "invalid_api_key" ->
                "API Key 不对，或 Key 和地域不匹配（北京地域的 Key 只能在北京用）"
            status == 403 || code?.startsWith("AllocationQuota") == true ->
                "免费额度已用完。可在设置页打开额度页查看/充值"
            status == 429 -> "请求太频繁，请稍后再试"
            body.contains("Arrearage") || body.contains("欠费") ->
                "账户余额不足，请充值后重试"
            else -> "请求失败（HTTP $status）${code?.let { "：$it" } ?: ""}"
        }
        return BailianException(status, message, code)
    }

    suspend fun close() = client.close()

    companion object {
        const val DEFAULT_BASE_URL = "https://dashscope.aliyuncs.com/api/v1"
        const val COMPAT_BASE = "https://dashscope.aliyuncs.com/api/v1"
        const val COMPAT_HOST = "https://dashscope.aliyuncs.com"
        /** 系统音色（不用复刻就能用），qwen-audio 系（5.3 示例） */
        const val SYSTEM_VOICE_QWEN = "longanhuan_v3.1"
        /** 系统音色，cosyvoice 系 */
        const val SYSTEM_VOICE_COSY = "longanyang"

        /** 按当前合成模型挑系统音色 */
        fun systemVoiceFor(model: String): String =
            if (model.startsWith("cosyvoice")) SYSTEM_VOICE_COSY else SYSTEM_VOICE_QWEN

        private const val MAX_RETRIES = 5
    }
}

/** 一次合成的结果 */
data class SynthesisResult(
    val audio: ByteArray,
    val finishReason: String?,
    val usage: UsageRecord,
)

/** 类型化的百炼错误：message 是可直接显示的中文提示 */
class BailianException(
    val httpStatus: Int,
    override val message: String,
    val code: String? = null,
) : Exception(message)

@Serializable
private data class VoiceEnrollmentRequest(
    val model: String,
    val input: VoiceEnrollmentInput,
)

@Serializable
private data class VoiceEnrollmentInput(
    val action: String,
    @SerialName("target_model") val targetModel: String?,
    val prefix: String?,
    val audio: String?,
    @SerialName("voice_id") val voiceId: String? = null,
)

@Serializable
private data class SynthesisRequest(
    val model: String,
    val input: SynthesisInput,
)

@Serializable
private data class SynthesisInput(
    val text: String,
    val voice: String,
    val format: String,
    @SerialName("sample_rate") val sampleRate: Int,
    val instruction: String?,
    val seed: Int?,
    val hotFix: JsonObject? = null,
)

@Serializable
private data class ChatRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Double? = null,
)

@Serializable
private data class ChatMessage(val role: String, val content: String)
