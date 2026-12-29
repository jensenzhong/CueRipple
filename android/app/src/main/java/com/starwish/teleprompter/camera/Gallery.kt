package com.starwish.teleprompter.camera

import android.content.Context
import android.content.ContentValues
import android.media.*
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.starwish.teleprompter.R
import java.io.File
import java.io.FileDescriptor
import java.nio.ByteBuffer

internal data class Take(val video: File, val pcm: File, val skipBytes: Long, val rate: Int, val part: Int, val volume: Int) {
    fun discard() {
        video.delete()
        pcm.delete()
    }
}

internal fun saveToGallery(context: Context, take: Take): Uri {
    val resolver = context.contentResolver
    val album = context.getString(R.string.app_name)
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "${album}_${System.currentTimeMillis()}_第${take.part}段.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/$album")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
    }
    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        ?: error("相册无法创建文件")
    try {
        checkNotNull(resolver.openFileDescriptor(uri, "rw")).use { fd -> mux(take, fd.fileDescriptor) }
        if (Build.VERSION.SDK_INT >= 29) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) > 0) { "无法发布视频" }
        }
        return uri
    } catch (error: Exception) {
        runCatching { resolver.delete(uri, null, null) }
        throw error
    }
}

private fun mux(take: Take, output: FileDescriptor) {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(take.video.absolutePath)
        val track = (0 until extractor.trackCount).first {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
        }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val origin = extractor.sampleTime
        check(origin >= 0 && take.pcm.length() > take.skipBytes) { "录制过短，没有可保存的音视频" }
        val muxer = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            if (format.containsKey(MediaFormat.KEY_ROTATION)) muxer.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION))
            val videoTrack = muxer.addTrack(format)
            val size = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
            val buffer = ByteBuffer.allocateDirect(maxOf(size, 4 * 1024 * 1024))
            val info = MediaCodec.BufferInfo()
            fun copyVideoUntil(limitUs: Long) {
                while (extractor.sampleTime >= 0 && extractor.sampleTime - origin <= limitUs) {
                    buffer.clear()
                    val bytes = extractor.readSampleData(buffer, 0)
                    check(bytes > 0) { "无法读取录像画面" }
                    val key = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    info.set(0, bytes, extractor.sampleTime - origin, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(videoTrack, buffer, info)
                    if (!extractor.advance()) break
                }
            }
            var audioTrack = -1
            var written = false
            encodeAudio(take, { audioFormat ->
                audioTrack = muxer.addTrack(audioFormat)
                muxer.start()
            }) { audio, metadata ->
                copyVideoUntil(metadata.presentationTimeUs)
                muxer.writeSampleData(audioTrack, audio, metadata)
                written = true
            }
            check(written) { "录音过短" }
            copyVideoUntil(Long.MAX_VALUE)
            muxer.stop()
        } finally {
            muxer.release()
        }
    } finally {
        extractor.release()
    }
}

// Encode the same mono PCM fed to Sherpa. Keep memory bounded for long takes.
private fun encodeAudio(take: Take, start: (MediaFormat) -> Unit, write: (ByteBuffer, MediaCodec.BufferInfo) -> Unit) {
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, take.rate, 1).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, if (take.rate >= 44100) 128000 else 48000)
    }
    val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    try {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        take.pcm.inputStream().use { input ->
            input.channel.position(take.skipBytes)
            val info = MediaCodec.BufferInfo()
            var consumed = 0L
            var end = false
            var idle = 0
            var origin: Long? = null
            while (true) {
                check(idle++ < 500) { "音频编码超时" }
                if (!end) {
                    val index = codec.dequeueInputBuffer(5000)
                    if (index >= 0) {
                        val buffer = checkNotNull(codec.getInputBuffer(index))
                        buffer.clear()
                        buffer.limit(minOf(buffer.capacity(), 4096))
                        val count = input.channel.read(buffer)
                        if (count > 0) applyVolume(buffer, count, take.volume)
                        end = count < 0
                        codec.queueInputBuffer(index, 0, maxOf(0, count), pcmTimeUs(consumed, take.rate),
                            if (end) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        consumed += maxOf(0, count)
                        idle = 0
                    }
                }
                val out = codec.dequeueOutputBuffer(info, 5000)
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) start(codec.outputFormat)
                if (out < 0) continue
                idle = 0
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    if (origin == null) origin = info.presentationTimeUs
                    info.presentationTimeUs -= origin
                    write(checkNotNull(codec.getOutputBuffer(out)), info)
                }
                codec.releaseOutputBuffer(out, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
    } finally {
        codec.release()
    }
}
