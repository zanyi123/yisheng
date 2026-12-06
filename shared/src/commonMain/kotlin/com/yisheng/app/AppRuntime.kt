package com.yisheng.app

import com.yisheng.app.core.bailian.BailianClient
import com.yisheng.app.core.model.Settings
import com.yisheng.app.core.model.Voice
import com.yisheng.app.core.model.VoiceStatus
import com.yisheng.app.core.pipeline.SynthOrchestrator
import com.yisheng.app.core.store.Repos
import com.yisheng.app.platform.nowMs
import com.yisheng.app.platform.SecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * 全局运行时：界面各处从这里拿设置、客户端、合成进度。
 * init() 在 App 启动时调用一次（建默认档案、载入设置）。
 */
object AppRuntime {
    val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val orchestrator = SynthOrchestrator(bgScope)

    @Volatile
    var settings: Settings = Settings(profileId = Repos.DEFAULT_PROFILE_ID)
        private set

    /** 数据变更信号：下载/导入完成后自增，驱动界面重新读库 */
    val booksVersion = MutableStateFlow(0)

    /** 设置就绪信号：启动时 init 完成后置 true */
    val ready = MutableStateFlow(false)

    suspend fun init() {
        Repos.ensureDefaultProfile()
        settings = Repos.loadSettings()
        ready.value = true
    }

    fun saveSettings(s: Settings) {
        settings = s
        bgScope.launch { Repos.saveSettings(s) }
    }

    suspend fun reloadSettings() {
        settings = Repos.loadSettings()
    }

    /** 用当前档案的 Key 与设置建一个客户端；没 Key 返回 null（界面提示先走向导） */
    fun client(): BailianClient? {
        val key = SecretStore.loadApiKey(Repos.currentProfileId)?.takeIf { it.isNotBlank() } ?: return null
        return BailianClient(key, settings.baseUrl)
    }

    fun hasKey(): Boolean = SecretStore.hasApiKey(Repos.currentProfileId)

    /**
     * 正文来源（开发文档 8.4：下载器只通过 NovelSource 接口对外）。
     * 按网址路由到对应来源（哔哩轻小说 / なろう，D18）；没有支持的来源返回 null。
     */
    fun novelSource(url: String): com.yisheng.app.downloader.NovelSource? =
        com.yisheng.app.downloader.novelSourceFor(url)

    /**
     * 系统声线：没有提取任何声线时兜底用（文档 5.3，系统音色无需复刻）。
     * 声线库里没有当前模型对应的系统声线记录就建一条。
     */
    suspend fun ensureSystemVoice(): Voice {
        val model = settings.ttsModel
        val providerVoiceId = com.yisheng.app.core.bailian.BailianClient.systemVoiceFor(model)
        val existing = Repos.readyVoices().firstOrNull {
            it.providerVoiceId == providerVoiceId && it.targetModel == model
        }
        if (existing != null) return existing
        val voice = Voice(
            id = "system_${model}",
            profileId = Repos.currentProfileId,
            displayName = "系统音色",
            originName = "内置（无需素材）",
            targetModel = model,
            providerVoiceId = providerVoiceId,
            status = VoiceStatus.READY,
            createdAt = nowMs(),
        )
        Repos.saveVoice(voice)
        return voice
    }
}
