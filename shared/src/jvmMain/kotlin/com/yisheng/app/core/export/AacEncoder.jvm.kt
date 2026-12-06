package com.yisheng.app.core.export

import java.io.File

/**
 * M3 技术验证 (c) 的桌面替代：本机无纯 JVM 宽松许可的 MP3/AAC 编码库（MP3 主流编码器
 * LAME 为 LGPL，触碰许可红线），桌面端编码调用**用户自装的 ffmpeg 命令行**——
 * App 不打包、不引入它；ffmpeg 不可用时回落为 WAV 导出。
 */
actual object AacEncoder {

    actual fun encodeWavToM4a(wavFile: File, outFile: File): Boolean = try {
        val p = ProcessBuilder(
            "ffmpeg", "-y", "-v", "error",
            "-i", wavFile.absolutePath,
            "-codec:a", "aac", "-b:a", "96k",
            outFile.absolutePath,
        ).redirectErrorStream(true).start()
        p.waitFor()
        outFile.isFile && outFile.length() > 1024
    } catch (t: Throwable) {
        outFile.delete()
        false
    }
}
