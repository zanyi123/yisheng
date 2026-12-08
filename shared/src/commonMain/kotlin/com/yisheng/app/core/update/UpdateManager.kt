package com.yisheng.app.core.update

import com.yisheng.app.platform.downloadAndOfferUpdate
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.readAvailable
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 应用内更新（D20：版本清单轮询 + 全量包，无后端）。
 * 拉更新源上的 version.json 比版本号：新版 → 应用内弹更新说明 →
 * Android 下载 APK 拉起系统安装器；桌面下载压缩包并打开所在文件夹。
 * 不做差量补丁：当前包体（APK 约 20-30MB）下差量维护成本远大于流量收益，业界侧载场景也是全量。
 */
object UpdateManager {

    /** 更新源（用户建好 Gitee 公开仓库后生效；改这两个地址需要发版，步骤见 update-source/README.md） */
    const val MANIFEST_URL = "https://gitee.com/zanyi123/yisheng-update/raw/master/version.json"
    const val RELEASE_PAGE_URL = "https://gitee.com/zanyi123/yisheng-update/releases"

    /** 当前版本；发新版时与 androidApp/build.gradle.kts 的 versionCode/versionName 一起改 */
    const val VERSION_CODE = 2
    const val VERSION_NAME = "1.1.0"

    @Serializable
    data class RemoteVersion(
        val versionName: String,
        val versionCode: Int,
        val notes: String = "",
        val apkUrl: String = "",
        val desktopUrl: String = "",
    )

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val info: RemoteVersion) : State
        data class Downloading(val progress: Float) : State
        data class Failed(val message: String) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val client = HttpClient(OkHttp) {
        followRedirects = true
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            requestTimeoutMillis = 30_000
        }
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    /** 最近一次检查是否为启动静默检查（AppRoot 只对静默检查的结果弹窗，手动检查走设置页内联提示） */
    @Volatile
    var lastCheckWasSilent = true
        private set

    /** 拉版本清单；silent=true 失败静默回 Idle（启动检查），false 失败进 Failed（手动检查，可重试） */
    suspend fun check(silent: Boolean) {
        lastCheckWasSilent = silent
        _state.value = State.Checking
        try {
            val text = client.get(MANIFEST_URL).bodyAsText()
            val info = Json { ignoreUnknownKeys = true }.decodeFromString(RemoteVersion.serializer(), text)
            _state.value = if (info.versionCode > VERSION_CODE) State.Available(info) else State.UpToDate
        } catch (e: Throwable) {
            _state.value = if (silent) State.Idle else State.Failed("检查失败：${e.message}")
        }
    }

    /** 下载新版并交给平台安装/打开（UI 在 Available 状态调用） */
    fun startDownload() {
        val info = (_state.value as? State.Available)?.info ?: return
        _state.value = State.Downloading(0f)
        scope.launch {
            try {
                downloadAndOfferUpdate(info.apkUrl, info.desktopUrl) { p ->
                    _state.value = State.Downloading(p)
                }
                // Android 已拉起安装器 / 桌面已打开下载文件夹
                _state.value = State.Idle
            } catch (e: Throwable) {
                _state.value = State.Failed("下载失败：${e.message}")
            }
        }
    }
}

/** 流式下载到文件并按 ContentLength 回调进度（两端 actual 共用） */
internal suspend fun downloadToFile(url: String, dest: File, onProgress: (Float) -> Unit) {
    val dl = HttpClient(OkHttp) {
        followRedirects = true
        install(HttpTimeout) { connectTimeoutMillis = 10_000; requestTimeoutMillis = 0 } // 0 = 不限总时长（大包）
    }
    try {
        dl.prepareGet(url).execute { response: HttpResponse ->
            val len = response.headers[HttpHeaders.ContentLength]?.toLong() ?: -1L
            val channel = response.bodyAsChannel()
            dest.parentFile?.mkdirs()
            val out = java.io.FileOutputStream(dest)
            val buf = ByteArray(64 * 1024)
            var total = 0L
            try {
                while (!channel.isClosedForRead) {
                    val read = channel.readAvailable(buf, 0, buf.size)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    total += read
                    if (len > 0) onProgress((total.toDouble() / len).toFloat().coerceIn(0f, 1f))
                }
                out.flush()
                onProgress(1f)
            } finally {
                out.close()
            }
        }
    } finally {
        dl.close()
    }
}
