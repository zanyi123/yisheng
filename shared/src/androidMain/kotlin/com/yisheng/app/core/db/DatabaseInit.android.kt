package com.yisheng.app.core.db

fun initDatabaseProvider() {
    DatabaseProvider.builderFactory = { androidDatabaseBuilder() }
    DatabaseProvider.builderFactoryForPath = { androidDatabaseBuilderForPath(it) }
}
