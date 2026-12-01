package com.yisheng.app

import com.yisheng.app.core.bailian.BailianClient
import com.yisheng.app.core.model.Settings
import com.yisheng.app.core.pipeline.SynthOrchestrator
import com.yisheng.app.core.store.loadSettings
import com.yisheng.app.platform.SecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

/** 全局运行时：界面各处从这里拿设置、客户端、合成进度 */
object AppRuntime {
    val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val orchestrator = SynthOrchestrator(bgScope)

    @Volatile
    var settings: Settings = loadSettings()

    val booksVersion = MutableStateFlow(0) // 书架/详情刷新信号

    fun refreshSettings() {
        settings = loadSettings()
    }

    fun saveSettings(s: Settings) {
        settings = s
        com.yisheng.app.core.store.saveSettings(s)
    }

    /** 用当前 Key 与设置建一个客户端；没 Key 返回 null（界面提示先走向导） */
    fun client(): BailianClient? {
        val key = SecretStore.loadApiKey()?.takeIf { it.isNotBlank() } ?: return null
        return BailianClient(key, settings.baseUrl)
    }

    /**
     * 正文来源（开发文档 8.4：下载器只通过 NovelSource 接口对外）。
     * 这里是全工程唯一实例化实现类的地方（组合根）。
     */
    fun novelSource(): com.yisheng.app.downloader.NovelSource =
        com.yisheng.app.downloader.bilinovel.BiliNovelSource()
}
