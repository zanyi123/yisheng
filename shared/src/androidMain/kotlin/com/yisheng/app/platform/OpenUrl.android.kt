package com.yisheng.app.platform

import android.content.Intent
import android.net.Uri

/** 由 MainActivity 在 onCreate 时注入 ApplicationContext */
object OpenUrlHelper {
    internal var appContext: android.content.Context? = null

    fun init(context: android.content.Context) {
        appContext = context.applicationContext
    }

    fun open(url: String) {
        val ctx = appContext ?: return
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

actual fun openUrl(url: String) = OpenUrlHelper.open(url)
