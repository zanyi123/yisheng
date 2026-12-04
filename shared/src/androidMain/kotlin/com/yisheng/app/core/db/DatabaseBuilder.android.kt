package com.yisheng.app.core.db

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.yisheng.app.platform.OpenUrlHelper

/** Android：Room 用内置 SQLite 驱动，数据库在应用私有目录（与桌面共用同一套表结构） */
fun androidDatabaseBuilder(): RoomDatabase.Builder<AppDatabase> {
    val ctx = OpenUrlHelper.appContext
        ?: throw IllegalStateException("AndroidDatabase 需要 Context（MainActivity 里 init）")
    val dbFile = ctx.getDatabasePath("app.db")
    return Room.databaseBuilder<AppDatabase>(ctx, dbFile.absolutePath)
        .setDriver(BundledSQLiteDriver())
        .setJournalMode(androidx.room.RoomDatabase.JournalMode.TRUNCATE)
}

fun androidDatabaseBuilderForPath(path: String): RoomDatabase.Builder<AppDatabase> {
    val ctx = OpenUrlHelper.appContext
        ?: throw IllegalStateException("AndroidDatabase 需要 Context（MainActivity 里 init）")
    return Room.databaseBuilder<AppDatabase>(ctx, path)
        .setDriver(BundledSQLiteDriver())
        .setJournalMode(androidx.room.RoomDatabase.JournalMode.TRUNCATE)
}
