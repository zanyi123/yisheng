package com.yisheng.app.core.db

import java.io.File

fun initDatabaseProvider(appDataDir: String) {
    DatabaseProvider.builderFactory = { jvmDatabaseBuilder(File(appDataDir, "app.db").path) }
    DatabaseProvider.builderFactoryForPath = { jvmDatabaseBuilder(it) }
}
