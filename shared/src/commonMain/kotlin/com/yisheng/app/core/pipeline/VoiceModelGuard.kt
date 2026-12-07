package com.yisheng.app.core.pipeline

import com.yisheng.app.core.model.Voice

/**
 * 声线与合成模型的匹配防护（文档 5.2：音色绑定模型，换模型必须重新注册）。
 * 防止旧模型的音色被新模型请求（百炼会报错，导致整章失败）。
 */
object VoiceModelGuard {

    /** 声线能否直接用于当前模型 */
    fun isUsable(voice: Voice, model: String): Boolean =
        voice.targetModel == model && voice.providerVoiceId.isNotBlank()

    /** 声线能否自动重新注册：需要原始素材文件还在 */
    fun canReRegister(voice: Voice): Boolean =
        voice.referenceAudioPath.isNotBlank()
}
