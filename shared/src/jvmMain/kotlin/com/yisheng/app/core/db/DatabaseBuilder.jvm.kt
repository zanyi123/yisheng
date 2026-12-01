package com.yisheng.app.core.db

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

/** 桌面：Room 用内置 SQLite 驱动，数据库文件由调用方给定（<应用数据目录>/app.db） */
fun jvmDatabaseBuilder(dbFilePath: String): RoomDatabase.Builder<AppDatabase> =
    Room.databaseBuilder<AppDatabase>(dbFilePath)
        .setDriver(BundledSQLiteDriver())
