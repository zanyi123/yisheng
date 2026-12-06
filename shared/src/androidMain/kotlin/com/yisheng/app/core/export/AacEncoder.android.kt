package com.yisheng.app.core.export

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * M3 技术验证 (b) 的 Android 实现：MediaCodec AAC 编码 + MediaMuxer 封装 m4a。
 * 平台原生 API，无第三方许可问题。
 */
actual object AacEncoder {

    actual fun encodeWavToM4a(wavFile: File, outFile: File): Boolean = try {
        val pcm = com.yisheng.app.core.pipeline.WavMerger.extractPcm(wavFile.readBytes()) ?: return false
        encode(pcm, 24000, 1, outFile)
        outFile.isFile && outFile.length() > 1024
    } catch (t: Throwable) {
        println("[yisheng][aac] 失败: ${t::class.simpleName}: ${t.message}")
        outFile.delete()
        false
    }

    private fun encode(pcm: ByteArray, sampleRate: Int, channels: Int, outFile: File) {
        println("[yisheng][aac] 开始: pcm=${pcm.size}B sr=$sampleRate")
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65_536)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        println("[yisheng][aac] codec started（muxer 在收到格式变更后 start）")

        var trackIndex = -1
        var totalFed = 0L
        var inputDone = false
        var outputDone = false
        val bufferInfo = MediaCodec.BufferInfo()

        // PCM 16-bit little-endian → 按样本数喂入
        val samplesPerChunk = 4096
        val bytesPerChunk = samplesPerChunk * channels * 2
        var pos = 0

        while (!outputDone) {
            if (!inputDone) {
                val inIdx = codec.dequeueInputBuffer(10_000)
                if (inIdx >= 0) {
                    val buf = codec.getInputBuffer(inIdx)!!
                    buf.clear()
                    if (pos + bytesPerChunk <= pcm.size) {
                        buf.put(pcm, pos, bytesPerChunk)
                        bufferInfo.set(0, bytesPerChunk, totalFed * 1_000_000L / sampleRate, 0)
                        pos += bytesPerChunk
                    } else {
                        val remain = pcm.size - pos
                        if (remain > 0) buf.put(pcm, pos, remain)
                        bufferInfo.set(0, remain, totalFed * 1_000_000L / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    }
                    totalFed += bufferInfo.size / (channels * 2)
                    codec.queueInputBuffer(inIdx, 0, bufferInfo.size, bufferInfo.presentationTimeUs, bufferInfo.flags)
                }
            }
            val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    println("[yisheng][aac] FORMAT_CHANGED: track=$trackIndex, muxer started")
                }
                outIdx >= 0 -> {
                    val encoded = codec.getOutputBuffer(outIdx)!!
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        bufferInfo.size = 0 // AAC 头：不写进 muxer
                    }
                    if (bufferInfo.size > 0 && trackIndex >= 0) {
                        muxer.writeSampleData(trackIndex, encoded, bufferInfo)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    if (bufferInfo.size > 0) println("[yisheng][aac] out ${bufferInfo.size}B pts=${bufferInfo.presentationTimeUs}")
                }
            }
        }
        codec.stop()
        codec.release()
        muxer.stop()
        muxer.release()
    }

    /** 从 wav 字节提取 PCM data 块 */
    private fun extractPcm(wav: ByteArray): ByteArray? {
        if (wav.size < 44 || String(wav, 0, 4) != "RIFF") return null
        var pos = 12
        while (pos + 8 <= wav.size) {
            val id = String(wav, pos, 4, Charsets.US_ASCII)
            var size = leInt(wav, pos + 4)
            if (size < 0 || pos + 8 + size > wav.size) size = wav.size - pos - 8
            if (id == "data") {
                return wav.copyOfRange(pos + 8, pos + 8 + size)
            }
            pos += 8 + size + (size % 2)
        }
        return null
    }

    private fun leInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)
}
