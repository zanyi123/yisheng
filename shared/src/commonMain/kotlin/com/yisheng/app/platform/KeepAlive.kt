package com.yisheng.app.platform

/**
 * 长任务保活桥（M2 反馈：后台合成/下载/导出会被系统杀）。
 * Android 实现为前台服务通知；桌面为空操作。
 */
expect object KeepAlive {
    /** 长任务开始时调用：启动前台服务常驻通知 */
    fun start()

    /** 长任务结束/取消时调用 */
    fun stop()
}
