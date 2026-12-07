package com.yisheng.app.platform

/** 桌面端没有后台限制：空实现 */
actual object KeepAlive {
    actual fun start() {}
    actual fun stop() {}
}
