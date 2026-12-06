package com.yisheng.app.core.pipeline

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test

/**
 * M3 技术验证（开发文档 M3）：桌面端把序章的已合成段拼成单个 wav（含段间停顿），
 * 再用 ffmpeg 转出 MP3/M4A，记录大小对比。只在 YISHENG_M3=1 时运行：
 *   YISHENG_M3=1 ./gradlew :shared:jvmTest --tests "*M3DesktopMerge*"
 * wavs 目录由拉取脚本生成（含 meta.json 与各段 wav）。
 */
class M3DesktopMergeTest {

    @Test
    fun `桌面端拼接导出与格式对比`() = runBlocking {
        if (System.getenv("YISHENG_M3") != "1") {
            println("M3: 跳过（未设置 YISHENG_M3=1）")
            return@runBlocking
        }
        val dir = File("build/m3_wavs")
        require(dir.isDirectory) { "先运行拉取步骤生成 build/m3_wavs" }

        // 从宿主目录取已拉取的段文件（脚本已按 order 命名）
        val host = File(System.getenv("M3_WAVS_DIR") ?: "C:/Users/Lenovo/AppData/Local/Temp/m3_wavs")
        require(host.isDirectory) { "宿主 wavs 目录不存在：$host" }
        val metaFile = File(host, "meta.json")
        require(metaFile.isFile) { "meta.json 不存在" }

        data class Item(val order: Int, val pidx: Int, val file: File)
        val items = Json.parseToJsonElement(metaFile.readText()).jsonArray.map { el ->
            val o = el.jsonObject
            Item(
                order = o["order"]!!.jsonPrimitive.content.toInt(),
                pidx = o["pidx"]!!.jsonPrimitive.content.toInt(),
                file = File(host, o["file"]!!.jsonPrimitive.content),
            )
        }.sortedBy { it.order }

        val parts = items.map { item ->
            val bytes = item.file.readBytes()
            WavMerger.Part(
                segmentId = item.order.toString(),
                paragraphIndex = item.pidx,
                wavBytes = bytes,
                sampleRate = 24000,
            )
        }

        val merged = WavMerger.merge(parts, gapAfterSegmentMs = 350, gapAfterParagraphMs = 900)
        val outDir = File("build/m3_out").apply { mkdirs() }
        val wavFile = File(outDir, "序章_合并.wav")
        wavFile.writeBytes(merged.wav)
        println("合并段数: ${parts.size}")
        println("WAV 大小: ${wavFile.length() / 1048576.0} MB | 时长: ${merged.durationMs / 1000.0} s")

        // 时间轴 JSON（工程 JSON 的基础）
        val timeline = File(outDir, "timeline.json")
        timeline.writeText(merged.timeline.joinToString(",", "[", "]") { t ->
            """{"segment":"${t.segmentId}","startMs":${t.startMs},"endMs":${t.endMs}}"""
        })
        println("timeline.json 已写")

        // ffmpeg 编码对比（若可用）
        val ffmpeg = "ffmpeg"
        fun enc(args: String, out: String): Double? {
            val p = ProcessBuilder(ffmpeg, *args.split(" ").toTypedArray(), "-y", wavFile.path, out)
                .redirectErrorStream(true).start()
            p.waitFor()
            val f = File(out)
            return if (f.isFile) f.length() / 1048576.0 else null
        }
        val mp3 = enc("-codec:a libmp3lame -q:a 4", "序章_合并.mp3")
        println("MP3 大小: ${mp3 ?: "ffmpeg/libmp3lame 不可用"}")
        val m4a = enc("-codec:a aac -b:a 96k", "序章_合并.m4a")
        println("M4A 大小: ${m4a ?: "ffmpeg/aac 不可用"}")
    }
}
