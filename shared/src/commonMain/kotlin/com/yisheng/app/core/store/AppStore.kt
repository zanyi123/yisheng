package com.yisheng.app.core.store

import com.yisheng.app.core.model.Chapter
import com.yisheng.app.core.model.Settings
import com.yisheng.app.core.model.UsageRecord
import com.yisheng.app.core.model.Volume
import com.yisheng.app.core.model.Work
import com.yisheng.app.platform.appDataDir
import com.yisheng.app.platform.appSubDir
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** 所有本地 JSON 的读写：先写临时文件再改名，避免写一半崩溃损坏（开发文档 4.6） */
object AppStore {

    val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    fun writeFileAtomic(file: File, content: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(content)
        if (file.exists()) file.delete()
        tmp.renameTo(file)
    }

    inline fun <reified T> readJson(file: File): T? = runCatching {
        if (!file.isFile) null else json.decodeFromString<T>(file.readText())
    }.getOrNull()
}

// ---------- settings.json ----------

private val settingsFile: File get() = File(appDataDir(), "settings.json")

fun loadSettings(): Settings =
    AppStore.readJson<Settings>(settingsFile) ?: Settings()

fun saveSettings(settings: Settings) {
    AppStore.writeFileAtomic(settingsFile, AppStore.json.encodeToString(settings))
}

// ---------- book.json（每个作品一个） ----------

/** 一部作品的全部本地数据（开发文档 4.6 book.json：卷、章、片段、角色） */
@Serializable
data class BookData(
    val work: Work,
    val volumes: List<Volume> = emptyList(),
    /** 章内容（HTML 清理后的正文），章 ID → 正文 */
    val chapterContents: Map<String, String> = emptyMap(),
    /** 已切分的片段，章 ID → 片段列表 */
    val segments: Map<String, List<com.yisheng.app.core.model.Segment>> = emptyMap(),
    val characters: List<com.yisheng.app.core.model.Character> = emptyList(),
)

private fun bookFile(workId: String): File =
    File(appSubDir("works", workId), "book.json")

fun saveBook(book: BookData) {
    AppStore.writeFileAtomic(
        bookFile(book.work.id),
        AppStore.json.encodeToString(book)
    )
}

fun loadBook(workId: String): BookData? =
    AppStore.readJson<BookData>(bookFile(workId))

fun deleteBook(workId: String) {
    bookFile(workId).delete()
}

/** 书架：列出所有已保存的作品（读各自 book.json 的作品头） */
fun listWorks(): List<Work> {
    val dir = File(appSubDir("works"))
    if (!dir.isDirectory) return emptyList()
    return dir.listFiles { f -> f.isDirectory }
        ?.mapNotNull { loadBook(it.name)?.work }
        ?.sortedByDescending { it.createdAt }
        ?: emptyList()
}

// ---------- 音色列表 voices.json ----------

private val voicesFile: File get() = File(appDataDir(), "voices.json")

fun loadVoices(): List<com.yisheng.app.core.model.Voice> =
    AppStore.readJson<List<com.yisheng.app.core.model.Voice>>(voicesFile) ?: emptyList()

fun saveVoices(voices: List<com.yisheng.app.core.model.Voice>) {
    AppStore.writeFileAtomic(voicesFile, AppStore.json.encodeToString(voices))
}

// ---------- usage.jsonl（追加写） ----------

private val usageFile: File get() = File(appDataDir(), "usage.jsonl")

fun appendUsage(record: UsageRecord) {
    usageFile.parentFile?.mkdirs()
    usageFile.appendText(AppStore.json.encodeToString(record) + "\n")
}

fun readUsage(): List<UsageRecord> =
    if (!usageFile.isFile) emptyList()
    else usageFile.readLines().mapNotNull { line ->
        runCatching { AppStore.json.decodeFromString<UsageRecord>(line) }.getOrNull()
    }

// ---------- 音频与章节文件位置 ----------

fun chapterAudioDir(workId: String, chapterId: String): File =
    File(appSubDir("audio", workId, chapterId)).apply { mkdirs() }

fun voiceDir(voiceId: String): File =
    File(appSubDir("voices", voiceId)).apply { mkdirs() }

/** 计费估算（开发文档 5.6）：qwen 按 token 计，cosyvoice 按字符计 */
fun estimateCost(records: List<UsageRecord>): Double =
    records.sumOf { r ->
        when {
            r.model.startsWith("cosyvoice") -> r.characters * 0.8 / 10000
            else -> r.inputTokens * 1.5 / 1_000_000 + r.outputTokens * 12.0 / 1_000_000
        }
    }
