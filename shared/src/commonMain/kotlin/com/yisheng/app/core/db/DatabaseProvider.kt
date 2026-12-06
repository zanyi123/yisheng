package com.yisheng.app.core.db

import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import kotlinx.coroutines.runBlocking

/**
 * 数据库单例入口。commonMain 里持有 Builder（平台 actual 负责构造）。
 * 开发文档 4.6：数据库文件在 <应用数据目录>/app.db。
 */
object DatabaseProvider {
    @Volatile
    private var database: AppDatabase? = null

    /** 平台 actual 提供的 Builder 工厂（Android 需 Context，桌面需文件路径） */
    lateinit var builderFactory: () -> RoomDatabase.Builder<AppDatabase>

    /** 手写迁移（D19 双语对齐：作品配翻译源、片段存修正翻译） */
    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(connection: SQLiteConnection) {
            for (sql in listOf(
                "ALTER TABLE works ADD COLUMN translationWorkId TEXT NOT NULL DEFAULT ''",
                "ALTER TABLE segments ADD COLUMN translationText TEXT NOT NULL DEFAULT ''",
            )) {
                connection.prepare(sql).use { it.step() }
            }
        }
    }

    private val MIGRATIONS = arrayOf<Migration>(MIGRATION_1_2)

    fun get(): AppDatabase {
        return database ?: synchronized(this) {
            database ?: builderFactory().addMigrations(*MIGRATIONS).build().also { database = it }
        }
    }

    /** 供测试使用：传入临时路径的独立实例 */
    fun createForTest(path: String): AppDatabase = builderFactoryForPath(path).build()

    lateinit var builderFactoryForPath: (String) -> RoomDatabase.Builder<AppDatabase>
}
