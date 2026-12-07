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

    /** 手写迁移（M2 AI 标注：静音段、说话人建议、依据、句首拟声；标签语气设定） */
    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(connection: SQLiteConnection) {
            for (sql in listOf(
                "ALTER TABLE segments ADD COLUMN silent INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE segments ADD COLUMN suggestedSpeaker TEXT NOT NULL DEFAULT ''",
                "ALTER TABLE segments ADD COLUMN suggestionReason TEXT NOT NULL DEFAULT ''",
                "ALTER TABLE segments ADD COLUMN sfx TEXT NOT NULL DEFAULT ''",
                "ALTER TABLE characters ADD COLUMN stylePrompt TEXT NOT NULL DEFAULT ''",
            )) {
                connection.prepare(sql).use { it.step() }
            }
        }
    }

    /** 手写迁移（播放音量：应用内音量控制，用户实测反馈） */
    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(connection: SQLiteConnection) {
            connection.prepare("ALTER TABLE settings ADD COLUMN playerVolume REAL NOT NULL DEFAULT 1.0").use { it.step() }
        }
    }

    private val MIGRATIONS = arrayOf<Migration>(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)

    fun get(): AppDatabase {
        return database ?: synchronized(this) {
            database ?: builderFactory().addMigrations(*MIGRATIONS).build().also { database = it }
        }
    }

    /** 供测试使用：传入临时路径的独立实例 */
    fun createForTest(path: String): AppDatabase = builderFactoryForPath(path).build()

    lateinit var builderFactoryForPath: (String) -> RoomDatabase.Builder<AppDatabase>
}
