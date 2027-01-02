package app.airhand.android.controller

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Log

/**
 * 采集本机麦克风（48 kHz 单声道 16 位 PCM，每包 20 ms），经系统 Opus 编码器（32 kbps）
 * 打包为 `airhand_proto::media` 声音包交给 Rust 发送给被控端的虚拟麦克风。
 *
 * 使用 `VOICE_COMMUNICATION` 音频源并按硬件能力自动启用回声消除（AEC）与降噪（NS），
 * 防止把手机扬声器播放的远端声音再次录回去产生回声。
 */
class MicCapture(
    private val context: Context,
    private val deliver: (packet: ByteArray, len: Int) -> Unit,
    private val onFailure: (Error) -> Unit,
) {
    enum class Error { UNSUPPORTED, DENIED, FAILED }

    @Volatile
    private var running = true

    @Volatile
    private var activeRecord: AudioRecord? = null

    private val thread = Thread({ run() }, "airhand-mic-capture")

    fun start() {
        thread.start()
    }

    fun release() {
        running = false
        runCatching { activeRecord?.stop() }
        thread.interrupt()
        if (thread.isAlive) thread.join(1000)
    }

    private fun run() {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (running) onFailure(Error.DENIED)
            return
        }
        try {
            capture()
        } catch (e: UnsupportedOpusException) {
            if (running) {
                Log.w(TAG, "mic Opus encoder unavailable: ${e.cause ?: e}")
                onFailure(Error.UNSUPPORTED)
            }
        } catch (e: Exception) {
            if (running) {
                Log.w(TAG, "mic capture failed: $e")
                onFailure(Error.FAILED)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun capture() {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) throw IllegalStateException("AudioRecord.getMinBufferSize: $min")
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val rec = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(min, FRAME_BYTES * 8))
            .build()
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("AudioRecord init failed: state=${rec.state}")
        }
        activeRecord = rec

        val aec = if (AcousticEchoCanceler.isAvailable()) {
            runCatching { AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull()
        } else {
            null
        }
        val ns = if (NoiseSuppressor.isAvailable()) {
            runCatching { NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull()
        } else {
            null
        }

        val enc = try {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS).apply {
                val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, RATE, 1)
                f.setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
                configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
        } catch (e: Exception) {
            runCatching { aec?.release() }
            runCatching { ns?.release() }
            activeRecord = null
            rec.release()
            throw UnsupportedOpusException(e)
        }

        try {
            rec.startRecording()
            Log.i(TAG, "mic capture started (aec=${aec != null}, ns=${ns != null})")
            val pcm = ByteArray(FRAME_BYTES)
            val packet = ByteArray(Media.HEADER + Media.MAX_OPUS_PACKET)
            val info = MediaCodec.BufferInfo()
            var seq = 0
            var first = true
            var nextUs = System.nanoTime() / 1000L

            while (running) {
                var got = 0
                while (got < pcm.size && running) {
                    val n = rec.read(pcm, got, pcm.size - got)
                    if (n < 0) {
                        if (!running) break
                        throw IllegalStateException("AudioRecord.read: $n")
                    }
                    got += n
                }
                if (!running) break

                val inputIndex = enc.dequeueInputBuffer(10_000)
                if (inputIndex >= 0) {
                    enc.getInputBuffer(inputIndex)?.apply {
                        clear()
                        put(pcm)
                    }
                    enc.queueInputBuffer(inputIndex, 0, pcm.size, nextUs, 0)
                }
                nextUs += FRAME_US

                while (running) {
                    val outIndex = enc.dequeueOutputBuffer(info, 0)
                    if (outIndex < 0) break
                    val buf = enc.getOutputBuffer(outIndex)
                    val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (buf != null && !isConfig && info.size in 1..Media.MAX_OPUS_PACKET) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        buf.get(packet, Media.HEADER, info.size)
                        seq++
                        Media.writeAudioHeader(packet, seq, first, info.presentationTimeUs)
                        first = false
                        deliver(packet, Media.HEADER + info.size)
                    }
                    enc.releaseOutputBuffer(outIndex, false)
                }
            }
        } finally {
            activeRecord = null
            runCatching { rec.stop() }
            rec.release()
            runCatching { aec?.release() }
            runCatching { ns?.release() }
            runCatching { enc.stop() }
            enc.release()
            Log.i(TAG, "mic capture stopped")
        }
    }

    private class UnsupportedOpusException(cause: Throwable) : RuntimeException(cause)

    companion object {
        private const val TAG = "airhand"
        private const val RATE = 48_000
        private const val BITRATE = 32_000
        private const val FRAME_US = 20_000L

        /** 20 ms 的 16 位单声道 PCM（960 采样 × 2 字节） */
        private const val FRAME_BYTES = RATE / 50 * 2
    }
}
