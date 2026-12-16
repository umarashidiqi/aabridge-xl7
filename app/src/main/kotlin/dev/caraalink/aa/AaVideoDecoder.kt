package dev.caraalink.aa

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import android.view.Surface
import java.util.concurrent.LinkedBlockingQueue

/**
 * Minimal H.264 Annex-B decoder for the AA video channel's raw NAL bytes,
 * rendering straight to a [Surface]. Standard [MediaCodec] usage (not part
 * of any reverse-engineered protocol) -- each [feed] call is one AA
 * `MEDIA_MESSAGE_DATA` frame's payload after the 8-byte timestamp is
 * stripped (see [AaSessionProbe.videoSink]). A frame containing inline
 * SPS/PPS + IDR NALs (AA's first frame) initializes the decoder without
 * needing CSD buffers, same as any Annex-B keyframe.
 */
class AaVideoDecoder(private val width: Int, private val height: Int) {

    private var codec: MediaCodec? = null
    private var thread: HandlerThread? = null
    private var freeInputs = LinkedBlockingQueue<Int>()

    /** Set when a frame could not be queued; cleared by the next keyframe. */
    private var waitingForKeyframe = false

    @Synchronized
    fun start(surface: Surface) {
        stop()
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
        val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            c.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)
        ) {
            format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        }
        val inputs = LinkedBlockingQueue<Int>()
        val t = HandlerThread("AaVideoDecoder", Process.THREAD_PRIORITY_URGENT_DISPLAY).also { it.start() }
        // Async mode shows each frame as soon as it's decoded, instead of when the next frame is fed in.
        c.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
                inputs.offer(index)
            }

            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                runCatching { codec.releaseOutputBuffer(index, true) }
            }

            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                Log.w(TAG, "decoder error", e)
            }

            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {}
        }, Handler(t.looper))
        c.configure(format, surface, null, 0)
        c.start()
        codec = c
        thread = t
        freeInputs = inputs
        // A new decoder has no reference frames: live P-frames fed into it decode as green blocks.
        waitingForKeyframe = true
    }

    @Synchronized
    fun feed(timestampUs: Long, nal: ByteArray) {
        val c = codec ?: return
        // A dropped frame leaves the decoder's reference chain broken: every later P-frame then
        // paints garbage over the last good picture until an IDR arrives. Refusing to feed those
        // keeps the last good frame on screen (a freeze) instead of corrupting it, and the picture
        // comes back on the stream's next keyframe -- which AA sends on its own schedule.
        if (!shouldFeed(waitingForKeyframe, nal)) {
            dev.caraalink.diagnostics.PerfStats.aaDecoderMisses++
            return
        }
        dev.caraalink.diagnostics.PerfStats.recordAaFrame(nal.size)
        try {
            // Taken without waiting: this runs on the single media thread, so a 10 ms poll per
            // frame was 30% of a 30 fps budget spent asleep. No free buffer means the decoder is
            // behind -- treat it as a dropped frame and resync on the next keyframe.
            val index = freeInputs.poll() ?: run {
                dev.caraalink.diagnostics.PerfStats.aaDecoderMisses++
                waitingForKeyframe = true
                return
            }
            val buffer = c.getInputBuffer(index) ?: return
            buffer.clear()
            buffer.put(nal)
            c.queueInputBuffer(index, 0, nal.size, timestampUs, 0)
            if (containsIdr(nal)) waitingForKeyframe = false
        } catch (e: Exception) {
            Log.w(TAG, "feed failed", e)
            waitingForKeyframe = true
        }
    }

    /**
     * Shows the session's last keyframe as a still on a fresh decoder. That keyframe can be minutes
     * old, so the live P-frames after it reference pictures this decoder never had: hold them back
     * until the phone sends a fresh IDR, freezing on the still instead of painting green blocks.
     */
    @Synchronized
    fun feedStill(config: ByteArray?, keyframe: ByteArray?) {
        config?.let { feed(0L, it) }
        keyframe?.let { feed(0L, it) }
        waitingForKeyframe = true
    }

    @Synchronized
    fun stop() {
        codec?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        codec = null
        thread?.quitSafely()
        thread = null
        waitingForKeyframe = false
    }

    companion object {
        private const val TAG = "AaVideoDecoder"

        /**
         * True when [nal] may be handed to the decoder. While waiting for a keyframe only an IDR
         * gets through, so a broken reference chain is never fed back in.
         */
        internal fun shouldFeed(waitingForKeyframe: Boolean, nal: ByteArray): Boolean =
            !waitingForKeyframe || containsIdr(nal) || containsConfig(nal)

        /** True if [nal] (one or more Annex-B NAL units) contains an IDR slice (type 5). */
        internal fun containsIdr(nal: ByteArray): Boolean = containsNalType(nal) { it == 5 }

        /** True if [nal] carries SPS or PPS (types 7, 8): the codec config a fresh decoder needs before its IDR. */
        internal fun containsConfig(nal: ByteArray): Boolean = containsNalType(nal) { it == 7 || it == 8 }

        private inline fun containsNalType(nal: ByteArray, match: (Int) -> Boolean): Boolean {
            var i = 0
            while (i < nal.size - 4) {
                if (nal[i] == 0.toByte() && nal[i + 1] == 0.toByte() &&
                    (nal[i + 2] == 1.toByte() || (nal[i + 2] == 0.toByte() && i + 3 < nal.size && nal[i + 3] == 1.toByte()))
                ) {
                    val headerAt = if (nal[i + 2] == 1.toByte()) i + 3 else i + 4
                    if (headerAt < nal.size && match(nal[headerAt].toInt() and 0x1F)) return true
                    i = headerAt
                } else {
                    i++
                }
            }
            return false
        }
    }
}
