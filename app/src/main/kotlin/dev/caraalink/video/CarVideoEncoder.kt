package dev.caraalink.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Surface

/**
 * Surface-input H.264 encoder. Whatever is drawn to [inputSurface] (our car
 * home screen or Android Auto) comes out as Annex-B NAL units,
 * which is what the head unit's mirror data channel carries.
 */
class CarVideoEncoder(
    val width: Int,
    val height: Int,
    private val fps: Int,
    private val bitRate: Int,
    /**
     * Seconds between keyframes. Shorter recovers faster after a dropped frame, at the cost of
     * spending more of the bitrate on intra frames -- 2 s is the compromise, down from CarbitLink's
     * own 3 s, because a lossy wireless link can drop enough to make 3 s of artefacts noticeable.
     */
    private val keyFrameIntervalSeconds: Int = 2,
    private val onFrame: (data: ByteArray, isConfig: Boolean, isKey: Boolean) -> Unit,
    /** The session log file; some phones (vivo) cut off the app's logcat seconds after launch. */
    private val log: (String) -> Unit,
) {
    private val thread = HandlerThread("CarVideoEncoder", Process.THREAD_PRIORITY_URGENT_DISPLAY).also { it.start() }
    private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    lateinit var inputSurface: Surface
        private set
    @Volatile private var released = false

    fun start() {
        val caps = runCatching { codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC) }.getOrNull()
        val cbrSupported = runCatching {
            caps!!.encoderCapabilities.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
        }.getOrDefault(false)
        // The Mi 8's Qualcomm encoder has no low-latency mode, and asking for it failed the whole
        // configure, which then dropped Baseline and CBR too: the car got bursty High-profile video
        // its decoder stuttered on. Ask only for what the encoder says it has.
        val lowLatencySupported = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R && runCatching {
            caps!!.isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)
        }.getOrDefault(false)

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, keyFrameIntervalSeconds)
            // CarbitLink repeats a still screen only after 100 ms; forcing a repeat every frame
            // interval slips copies between AA's frames and overflows the pull queue.
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            // 1920-wide frames exceed Level 3.1. QDLink 1.9.8 switches to 4.0 there too.
            val level = if (maxOf(width, height) >= 1920) MediaCodecInfo.CodecProfileLevel.AVCLevel4 else MediaCodecInfo.CodecProfileLevel.AVCLevel31
            setInteger(MediaFormat.KEY_LEVEL, level)
            if (lowLatencySupported) setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            // Constant bitrate: a variable one spends the same budget in bursts, which is exactly
            // what a cheap head-unit decoder cannot absorb. Only when the encoder says it can.
            if (cbrSupported) {
                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            }
            // No KEY_PRIORITY / KEY_OPERATING_RATE / QTI low-latency: 1.2.0 added them and two users' encoders
            // then never output a frame, so the car hung on initializing. 1.1.1 ran without them.
        }
        val callback = object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {}

            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                if (released) return
                try {
                    val buf = codec.getOutputBuffer(index)
                    if (buf != null && info.size > 0) {
                        val bytes = ByteArray(info.size)
                        buf.position(info.offset)
                        buf.get(bytes)
                        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        val isKey = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                        onFrame(bytes, isConfig, isKey)
                    }
                    codec.releaseOutputBuffer(index, false)
                } catch (e: IllegalStateException) {
                    if (!released) log("encoder output failed: $e")
                }
            }

            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                log("encoder error: $e ${e.diagnosticInfo} recoverable=${e.isRecoverable} transient=${e.isTransient}")
            }

            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
                log("encoder format: $format")
            }
        }
        val handler = Handler(thread.looper)
        codec.setCallback(callback, handler)
        // Drop one hint at a time, least important first, so a hint the encoder rejects costs only
        // itself and Baseline and CBR, the two the car's decoder cares about, stay as long as they can.
        val droppable = listOf(MediaFormat.KEY_LOW_LATENCY, MediaFormat.KEY_LEVEL, MediaFormat.KEY_BITRATE_MODE, MediaFormat.KEY_PROFILE)
        var dropped = 0
        while (true) {
            try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                break
            } catch (e: Exception) {
                val next = droppable.drop(dropped).firstOrNull { format.containsKey(it) } ?: throw e
                dropped = droppable.indexOf(next) + 1
                log("encoder configure failed ($e), retrying without $next")
                format.removeKey(next)
                codec.reset()
                codec.setCallback(callback, handler)
            }
        }
        inputSurface = codec.createInputSurface()
        codec.start()
        log(
            "encoder started: ${codec.name} ${width}x$height ${fps}fps ${bitRate}bps " +
                "gop=${keyFrameIntervalSeconds}s bitrateMode=${if (format.containsKey(MediaFormat.KEY_BITRATE_MODE)) "cbr" else "default"} " +
                "profile=${if (format.containsKey(MediaFormat.KEY_PROFILE)) "baseline" else "default"} lowLatency=${format.containsKey(MediaFormat.KEY_LOW_LATENCY)}",
        )
    }

    fun requestKeyFrame() {
        if (released) return
        runCatching { codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) }
    }

    /** Changes the bitrate of the running encoder, without rebuilding it and its input surface. */
    fun setBitRate(bps: Int) {
        if (released) return
        runCatching { codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bps) }) }
            .onFailure { log("encoder bitrate change failed: $it") }
    }

    fun release() {
        if (released) return
        released = true
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { inputSurface.release() }
        thread.quitSafely()
    }
}
