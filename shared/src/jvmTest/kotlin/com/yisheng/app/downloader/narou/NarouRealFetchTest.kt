package com.yisheng.app.downloader.narou

import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test

/**
 * なろう真抓诊断（照 V6 先例：只在 YISHENG_NAROU=1 时运行）：
 *   YISHENG_NAROU=1 ./gradlew :shared:jvmTest --tests "*NarouRealFetch*"
 * 抓 Re:Zero 索引第一页 + 跑 getCatalog，把第一页 HTML 存档，打印卷章统计。
 */
class NarouRealFetchTest {

    @Test
    fun `真抓索引与目录`() = runBlocking {
        if (System.getenv("YISHENG_NAROU") != "1") {
            println("NarouRealFetch: 跳过（未设置 YISHENG_NAROU=1）")
            return@runBlocking
        }
        val source = NarouSource()
        val work = source.getNovel("https://ncode.syosetu.com/n2267be/")
        println("WORK: id=${work.id} title=${work.title} author=${work.author}")
        println("CATALOG 开始（9 页限速抓取，约 40 秒）…")
        val catalog = source.getCatalog(work)
        println("卷数=${catalog.volumes.size} 章数=${catalog.chapters.size}")
        println("前 5 卷: " + catalog.volumes.take(5).joinToString { "${it.title}(${it.order})" })
        println("前 3 章: " + catalog.chapters.take(3).joinToString { "${it.title} @${it.volumeId}" })
        File("build/narou_index_first.html").writeText(
            NarouHttp().getText("https://ncode.syosetu.com/${work.id}/")
        )
        println("第一页 HTML 已存 build/narou_index_first.html")
    }
}
