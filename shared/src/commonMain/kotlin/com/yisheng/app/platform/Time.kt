package com.yisheng.app.platform

/** 当前 Unix 毫秒时间戳（commonMain 里不能直接用 System.currentTimeMillis） */
expect fun nowMs(): Long
