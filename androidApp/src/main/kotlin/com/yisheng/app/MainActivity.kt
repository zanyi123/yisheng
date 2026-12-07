package com.yisheng.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.yisheng.app.platform.KeepAlive
import com.yisheng.app.platform.OpenUrlHelper
import com.yisheng.app.platform.initAppStorage
import com.yisheng.app.ui.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // 平台注入（存储目录 / 打开链接用的 Context），必须在界面之前
        OpenUrlHelper.init(applicationContext)
        KeepAlive.init(applicationContext)
        initAppStorage(filesDir.path)
        com.yisheng.app.core.db.initDatabaseProvider()

        setContent {
            App()
        }
    }
}
