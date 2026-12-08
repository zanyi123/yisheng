package com.yisheng.app.core.ai

import com.yisheng.app.core.store.Repos
import com.yisheng.app.platform.KeepAlive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * AI 预填后台化（M2 遗留）：之前预填跑在标注页自己的协程域里，切到别的页面任务就被取消，
 * 几百句的章白等。现在挂到全局单例：发起后切页/切章/锁屏都继续跑（KeepAlive 前台服务保活），
 * 进度经 StateFlow 发给任何在听的界面；一次只跑一个。
 */
object PrefillManager {

    sealed interface State {
        data object Idle : State
        data class Running(val done: Int, val total: Int, val message: String) : State
        data class Finished(val message: String, val isError: Boolean) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private var job: Job? = null

    fun start(workId: String, chapterId: String) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = State.Running(0, 0, "AI 正在判断说话人和情绪…")
            KeepAlive.start() // 后台预填保活（切后台/锁屏不被系统杀）
            try {
                val (n, silent) = Repos.aiSuggestAnnotations(workId, chapterId) { done, total ->
                    _state.value = State.Running(done, total, "AI 判断中… $done / $total 句")
                }
                _state.value = State.Finished(
                    "完成：建议 $n 条${if (silent > 0) "，静音 $silent 段" else ""}",
                    isError = false,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                _state.value = State.Finished("已取消", isError = false)
            } catch (e: Throwable) {
                _state.value = State.Finished("AI 预填失败：${e.message}", isError = true)
            } finally {
                KeepAlive.stop()
                job = null
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = State.Finished("已取消", isError = false)
    }
}
