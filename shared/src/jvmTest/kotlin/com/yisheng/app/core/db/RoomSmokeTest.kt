package com.yisheng.app.core.db

import com.yisheng.app.core.model.Chapter
import com.yisheng.app.core.model.Character
import com.yisheng.app.core.model.Profile
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.model.SegmentKind
import com.yisheng.app.core.model.SegmentStatus
import com.yisheng.app.core.model.Settings
import com.yisheng.app.core.model.UsageRecord
import com.yisheng.app.core.model.Voice
import com.yisheng.app.core.model.VoiceStatus
import com.yisheng.app.core.model.Volume
import com.yisheng.app.core.model.Work
import com.yisheng.app.core.model.WorkStage
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * 10.11 验证：Room 多平台在桌面端（JVM）的建表、写入、读取、外键关联查询。
 * Android 端编译即覆盖（同一套实体/DAO 在 androidMain 编译）。
 */
class RoomSmokeTest {

    private lateinit var db: AppDatabase
    private lateinit var tmpDir: File

    @BeforeTest
    fun setup() {
        tmpDir = File(System.getProperty("java.io.tmpdir"), "yisheng_room_test_${System.nanoTime()}")
        tmpDir.mkdirs()
        initDatabaseProvider(tmpDir.path)
        db = DatabaseProvider.createForTest(File(tmpDir, "test.db").path)
    }

    @AfterTest
    fun teardown() {
        db.close()
        tmpDir.deleteRecursively()
    }

    @Test
    fun `档案与作品全链路读写`() = runBlocking {
        val dao = db.profileDao()
        dao.upsert(Profile(id = "default", name = "我的档案", createdAt = 1L))
        assertEquals(1, dao.count())
        val profile = dao.get("default")
        assertNotNull(profile)
        assertEquals("我的档案", profile.name)

        val workDao = db.workDao()
        workDao.upsert(
            Work(
                id = "3177", profileId = "default", title = "春夏秋冬代行者",
                siteId = "bilinovel", sourceUrl = "https://www.bilinovel.net/novel/3177.html",
                author = "晓佳奈", createdAt = 2L, stage = WorkStage.IN_TEXT_LIBRARY,
            )
        )
        db.volumeDao().upsertAll(listOf(Volume("v1", "3177", "春之舞〔上〕", 0)))
        db.chapterDao().upsertAll(
            listOf(
                Chapter("c1", "3177", "v1", "序章", 0, htmlPath = "chapters/c1.html"),
                Chapter("c2", "3177", "v1", "第一章", 1),
            )
        )
        val chapters = db.chapterDao().byWork("3177")
        assertEquals(2, chapters.size)
        assertEquals("序章", chapters[0].title)
        db.chapterDao().updateHtmlPath("c2", "chapters/c2.html")
        assertEquals("chapters/c2.html", db.chapterDao().get("c2")?.htmlPath)

        db.workDao().updateStage("3177", WorkStage.IN_AUDIO_LIBRARY)
        assertEquals(WorkStage.IN_AUDIO_LIBRARY, workDao.get("3177")?.stage)
    }

    @Test
    fun `标签与片段读写`() = runBlocking {
        db.profileDao().upsert(Profile(id = "p1", name = "测试", createdAt = 1L))
        db.workDao().upsert(
            Work(id = "w1", profileId = "p1", title = "测试作品", siteId = "txt", sourceUrl = "", createdAt = 1L)
        )
        val charDao = db.characterDao()
        charDao.upsert(Character(id = "narrator", workId = "w1", displayName = "旁白", sortOrder = 0))
        charDao.upsert(
            Character(id = "tag1", workId = "w1", displayName = "美织", colorArgb = 0xFFAA0000, sortOrder = 1)
        )
        val tags = charDao.byWork("w1")
        assertEquals(listOf("旁白", "美织"), tags.map { it.displayName })

        val segDao = db.segmentDao()
        segDao.upsertAll(
            listOf(
                Segment(
                    id = "c1_s0", chapterId = "c1", workId = "w1", order = 0,
                    displayText = "美织和咲太先后往赛钱箱里投了钱。", speakText = "美织和咲太先后往赛钱箱里投了钱。",
                    paragraphIndex = 0,
                ),
                Segment(
                    id = "c1_s1", chapterId = "c1", workId = "w1", order = 1,
                    kind = SegmentKind.DIALOGUE, displayText = "「你说那一天，透子究竟许了什么愿？」",
                    speakText = "你说那一天，透子究竟许了什么愿？", paragraphIndex = 6,
                    tagId = "tag1", tagSource = com.yisheng.app.core.model.TagSource.MANUAL,
                    status = SegmentStatus.TAGGED,
                ),
            )
        )
        val segments = segDao.byChapter("c1")
        assertEquals(2, segments.size)
        assertEquals("tag1", segments[1].tagId)
        assertEquals(SegmentKind.DIALOGUE, segments[1].kind)

        // 换标签 / 拆标签 / 生成结果
        val seg1 = segDao.get("c1_s1")!!
        segDao.update(seg1.copy(tagId = "narrator", status = SegmentStatus.READY, audioPath = "a.wav", durationMs = 900))
        assertEquals("narrator", segDao.get("c1_s1")?.tagId)
        assertEquals(900L, segDao.get("c1_s1")?.durationMs)

        // 删标签后清空片段上的引用（7.3 约束）：先把标签换回 tag1 再删它
        val seg1b = segDao.get("c1_s1")!!
        segDao.update(seg1b.copy(tagId = "tag1"))
        segDao.clearTag("tag1")
        assertNull(segDao.get("c1_s1")?.tagId)
    }

    @Test
    fun `声线与设置与费用读写`() = runBlocking {
        db.profileDao().upsert(Profile(id = "p1", name = "测试", createdAt = 1L))
        val voiceDao = db.voiceDao()
        voiceDao.upsert(
            Voice(
                id = "voice_1", profileId = "p1", displayName = "女主·清冷", originName = "晓佳奈试音",
                targetModel = "qwen-audio-3.1-tts-flash", providerVoiceId = "cosyvoice-v1-xxx",
                status = VoiceStatus.READY, createdAt = 1L,
            )
        )
        val voices = voiceDao.readyByProfile("p1")
        assertEquals(1, voices.size)
        assertEquals("女主·清冷", voices[0].displayName)
        voiceDao.rename("voice_1", "女主·清冷改")
        assertEquals("女主·清冷改", voiceDao.get("voice_1")?.displayName)
        voiceDao.delete("voice_1")
        assertEquals(0, voiceDao.readyByProfile("p1").size)

        val settingsDao = db.settingsDao()
        settingsDao.upsert(Settings(profileId = "p1", ttsModel = "cosyvoice-v3.5-flash", wizardDone = true))
        val settings = settingsDao.get("p1")!!
        assertEquals("cosyvoice-v3.5-flash", settings.ttsModel)
        assertEquals(true, settings.wizardDone)

        val usageDao = db.usageDao()
        usageDao.insert(UsageRecord(profileId = "p1", time = 1L, model = "qwen-audio-3.1-tts-flash", characters = 10, inputTokens = 100, outputTokens = 5, workId = "w1", chapterId = "c1"))
        val usage = usageDao.byProfile("p1")
        assertEquals(1, usage.size)
        assertEquals(100L, usage[0].inputTokens)
    }
}
