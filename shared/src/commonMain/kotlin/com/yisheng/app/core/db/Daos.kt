package com.yisheng.app.core.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.yisheng.app.core.model.Chapter
import com.yisheng.app.core.model.Character
import com.yisheng.app.core.model.Profile
import com.yisheng.app.core.model.Segment
import com.yisheng.app.core.model.Settings
import com.yisheng.app.core.model.UsageRecord
import com.yisheng.app.core.model.Voice
import com.yisheng.app.core.model.Volume
import com.yisheng.app.core.model.Work
import com.yisheng.app.core.model.WorkStage
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: Profile)

    @Query("SELECT * FROM profiles ORDER BY createdAt")
    suspend fun getAll(): List<Profile>

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun get(id: String): Profile?

    @Query("SELECT COUNT(*) FROM profiles")
    suspend fun count(): Int

    @Query("DELETE FROM profiles WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface WorkDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(work: Work)

    @Query("SELECT * FROM works WHERE profileId = :profileId AND stage = :stage ORDER BY createdAt DESC")
    fun byStage(profileId: String, stage: WorkStage): Flow<List<Work>>

    /** 文本库 = 文本库阶段 + 工作台进行中（7.1） */
    @Query("SELECT * FROM works WHERE profileId = :profileId AND stage IN ('IN_TEXT_LIBRARY','IN_WORKBENCH') ORDER BY createdAt DESC")
    fun textLibraryFlow(profileId: String): Flow<List<Work>>

    @Query("SELECT * FROM works WHERE profileId = :profileId ORDER BY createdAt DESC")
    fun allFlow(profileId: String): Flow<List<Work>>

    @Query("SELECT * FROM works WHERE profileId = :profileId ORDER BY createdAt DESC")
    suspend fun all(profileId: String): List<Work>

    @Query("SELECT * FROM works WHERE id = :id")
    suspend fun get(id: String): Work?

    @Query("UPDATE works SET stage = :stage WHERE id = :id")
    suspend fun updateStage(id: String, stage: WorkStage)

    /** D19：配对翻译作品；传空串解除配对 */
    @Query("UPDATE works SET translationWorkId = :translationWorkId WHERE id = :id")
    suspend fun updateTranslationPair(id: String, translationWorkId: String)

    @Query("DELETE FROM works WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface VolumeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(volumes: List<Volume>)

    @Query("SELECT * FROM volumes WHERE workId = :workId ORDER BY `order`")
    suspend fun byWork(workId: String): List<Volume>

    @Query("DELETE FROM volumes WHERE workId = :workId")
    suspend fun deleteByWork(workId: String)
}

@Dao
interface ChapterDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(chapters: List<Chapter>)

    @Update
    suspend fun update(chapter: Chapter)

    @Query("SELECT * FROM chapters WHERE workId = :workId ORDER BY `order`")
    suspend fun byWork(workId: String): List<Chapter>

    @Query("SELECT * FROM chapters WHERE volumeId = :volumeId ORDER BY `order`")
    suspend fun byVolume(volumeId: String): List<Chapter>

    @Query("SELECT * FROM chapters WHERE id = :id")
    suspend fun get(id: String): Chapter?

    @Query("UPDATE chapters SET htmlPath = :htmlPath WHERE id = :id")
    suspend fun updateHtmlPath(id: String, htmlPath: String)

    @Query("DELETE FROM chapters WHERE workId = :workId")
    suspend fun deleteByWork(workId: String)
}

@Dao
interface CharacterDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tag: Character)

    @Query("SELECT * FROM characters WHERE workId = :workId ORDER BY sortOrder")
    fun byWorkFlow(workId: String): Flow<List<Character>>

    @Query("SELECT * FROM characters WHERE workId = :workId ORDER BY sortOrder")
    suspend fun byWork(workId: String): List<Character>

    @Query("SELECT * FROM characters WHERE id = :id")
    suspend fun get(id: String): Character?

    @Query("UPDATE characters SET voiceId = :voiceId WHERE id = :id")
    suspend fun bindVoice(id: String, voiceId: String)

    /** M2 语气设定（附录 B.1）：更新标签的语气设定 */
    @Query("UPDATE characters SET stylePrompt = :stylePrompt WHERE id = :id")
    suspend fun updateStylePrompt(id: String, stylePrompt: String)

    @Query("DELETE FROM characters WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface SegmentDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(segments: List<Segment>)

    @Update
    suspend fun update(segment: Segment)

    @Query("SELECT * FROM segments WHERE chapterId = :chapterId ORDER BY `order`")
    fun byChapterFlow(chapterId: String): Flow<List<Segment>>

    @Query("SELECT * FROM segments WHERE chapterId = :chapterId ORDER BY `order`")
    suspend fun byChapter(chapterId: String): List<Segment>

    @Query("SELECT * FROM segments WHERE id = :id")
    suspend fun get(id: String): Segment?

    @Query("UPDATE segments SET status = :status, audioPath = :audioPath, durationMs = :durationMs, voiceId = :voiceId WHERE id = :id")
    suspend fun updateSynthResult(id: String, status: String, audioPath: String, durationMs: Long, voiceId: String)

    @Query("DELETE FROM segments WHERE chapterId = :chapterId")
    suspend fun deleteByChapter(chapterId: String)

    @Query("DELETE FROM segments WHERE workId = :workId")
    suspend fun deleteByWork(workId: String)

    @Query("DELETE FROM segments WHERE tagId = :tagId")
    suspend fun clearTag(tagId: String)

    /** D19：手动修正某片段的翻译文字 */
    @Query("UPDATE segments SET translationText = :text WHERE id = :id")
    suspend fun updateTranslationText(id: String, text: String)

    /** M2 AI 标注：写入一条建议（含情绪等，tagId 保持空、tagSource=AI_SUGGESTED） */
    @Query(
        "UPDATE segments SET suggestedSpeaker = :speaker, suggestionReason = :reason, " +
            "confidence = :confidence, emotion = :emotion, intensity = :intensity, " +
            "pace = :pace, tone = :tone, sfx = :sfx, tagSource = 'AI_SUGGESTED' WHERE id = :id"
    )
    suspend fun updateSuggestion(
        id: String, speaker: String, reason: String, confidence: Float,
        emotion: String, intensity: Int, pace: String, tone: String, sfx: String,
    )

    /** M2 AI 标注：静音段（不合成、不用标注） */
    @Query("UPDATE segments SET silent = 1 WHERE id = :id")
    suspend fun markSilent(id: String)

    /** M2 情绪标注：改情绪/强度/语速并把该段重置为待合成（附录 B：只重合成这一段） */
    @Query(
        "UPDATE segments SET emotion = :emotion, intensity = :intensity, pace = :pace, " +
            "status = 'PENDING', audioPath = '', durationMs = 0 WHERE id = :id"
    )
    suspend fun updateEmotion(id: String, emotion: String, intensity: Int, pace: String)

    /** 用户确认建议：贴标签 + AI_CONFIRMED + 清空建议字段 */
    @Query(
        "UPDATE segments SET tagId = :tagId, tagSource = 'AI_CONFIRMED', " +
            "suggestedSpeaker = '', suggestionReason = '' WHERE id = :id"
    )
    suspend fun confirmSuggestion(id: String, tagId: String)

    /** 用户忽略建议：清空建议字段、回到未标注 */
    @Query(
        "UPDATE segments SET suggestedSpeaker = '', suggestionReason = '', " +
            "tagSource = NULL, confidence = NULL WHERE id = :id"
    )
    suspend fun dismissSuggestion(id: String)
}

@Dao
interface VoiceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(voice: Voice)

    @Query("SELECT * FROM voices WHERE profileId = :profileId ORDER BY createdAt DESC")
    fun byProfileFlow(profileId: String): Flow<List<Voice>>

    @Query("SELECT * FROM voices WHERE profileId = :profileId AND status = 'READY' ORDER BY createdAt DESC")
    suspend fun readyByProfile(profileId: String): List<Voice>

    @Query("SELECT * FROM voices WHERE id = :id")
    suspend fun get(id: String): Voice?

    @Query("DELETE FROM voices WHERE profileId = :profileId")
    suspend fun deleteByProfile(profileId: String)

    @Query("UPDATE voices SET displayName = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("DELETE FROM voices WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface SettingsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: Settings)

    @Query("SELECT * FROM settings WHERE profileId = :profileId")
    suspend fun get(profileId: String): Settings?

    @Query("DELETE FROM settings WHERE profileId = :profileId")
    suspend fun deleteByProfile(profileId: String)
}

@Dao
interface UsageDao {
    @Insert
    suspend fun insert(record: UsageRecord)

    @Query("SELECT * FROM usage WHERE profileId = :profileId ORDER BY time DESC")
    suspend fun byProfile(profileId: String): List<UsageRecord>

    @Query("DELETE FROM usage WHERE profileId = :profileId")
    suspend fun deleteByProfile(profileId: String)
}
