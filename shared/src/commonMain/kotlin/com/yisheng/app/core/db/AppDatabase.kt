package com.yisheng.app.core.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.yisheng.app.core.model.Chapter
import com.yisheng.app.core.model.Character
import com.yisheng.app.core.model.Profile
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.model.Settings
import com.yisheng.app.core.model.UsageRecord
import com.yisheng.app.core.model.Voice
import com.yisheng.app.core.model.Volume
import com.yisheng.app.core.model.Work

@Database(
    entities = [
        Profile::class,
        Work::class,
        Volume::class,
        Chapter::class,
        Segment::class,
        Character::class,
        Voice::class,
        Settings::class,
        UsageRecord::class,
    ],
    version = 2,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun workDao(): WorkDao
    abstract fun volumeDao(): VolumeDao
    abstract fun chapterDao(): ChapterDao
    abstract fun characterDao(): CharacterDao
    abstract fun segmentDao(): SegmentDao
    abstract fun voiceDao(): VoiceDao
    abstract fun settingsDao(): SettingsDao
    abstract fun usageDao(): UsageDao
}
