package dev.caraalink.link

import android.view.MotionEvent
import dev.caraalink.diagnostics.DiagnosticLogger
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Head unit's CONFIG_CAPTURE request (layout in claude/roadmap.md). */
data class CaptureConfig(
    val width: Int,
    val height: Int,
    val wantFps: Int,
    val wantEncoder: Int,
    val bitRate: Int,
    val orientation: Int,
    val displayId: Int,
    val supportExtendProtocol: Int,
    /** CarbitLink sizes go down to a multiple of 16. QDLink only rounds to even. */
    val align: Int = 16,
) {
    val encodeWidth get() = width and (align - 1).inv()
    val encodeHeight get() = height and (align - 1).inv()

    companion object {
        fun parse(b: ByteArray): CaptureConfig {
            val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            val w = bb.short.toInt() and 0xFFFF
            val h = bb.short.toInt() and 0xFFFF
            val fps = bb.int
            val enc = bb.int.let { if (it == 0) 1 else it }
            bb.int // supportCodec
            bb.short; bb.short // min/max quality
            val bitRate = bb.int
            var orientation = 0
            var displayId = 0
            var ext = 0
            if (bb.remaining() >= 8) {
                bb.get(); bb.get() // capScreenMode, touchMode
                orientation = bb.get().toInt()
                displayId = bb.get().toInt()
                bb.get() // videoType
                ext = bb.get().toInt()
            }
            return CaptureConfig(w, h, fps, enc, bitRate, orientation, displayId, ext)
        }
    }
}

/**
 * An upper bound on what we send, for car screens that cannot keep up.
 *
 * The car's own `CONFIG_CAPTURE` is a request, not a contract: a logged CarbitLink head unit asked
 * for 1920x720 at 4.1 Mbps, which is a lot to decode on the cheap SoCs these panels ship with. The
 * phone side is fine either way, so the lever is here -- send fewer pixels and fewer bits, and the
 * picture stops stuttering even though it is softer.
 */
data class StreamLimits(
    val maxWidth: Int = 1280,
    val maxHeight: Int = 720,
    val maxFps: Int = 30,
    val maxBitRate: Int = 2_500_000,
)

/**
 * Scales [this] request down to [limits], keeping the aspect ratio, or returns it unchanged when
 * [limits] is null. Pure so it can be tested without a car or a device.
 *
 * The size comes back unaligned; [CaptureConfig.encodeWidth]/[encodeHeight] do the alignment the
 * transport needs (16 for CarbitLink, 2 for QDLink).
 */
fun CaptureConfig.clampedTo(limits: StreamLimits?): CaptureConfig {
    if (limits == null || width <= 0 || height <= 0) return this
    val factor = minOf(1f, limits.maxWidth.toFloat() / width, limits.maxHeight.toFloat() / height)
    val w = (width * factor).toInt().coerceAtLeast(align)
    val h = (height * factor).toInt().coerceAtLeast(align)
    // A car that asks for 0 wants pull mode, where 0 means "however fast the car pulls".
    val fps = if (wantFps <= 0) wantFps else minOf(wantFps, limits.maxFps)
    val rate = if (bitRate <= 0) bitRate else minOf(bitRate, limits.maxBitRate)
    return if (w == width && h == height && fps == wantFps && rate == bitRate) this
    else copy(width = w, height = h, wantFps = fps, bitRate = rate)
}

/** The stricter of two caps, field by field. Null means "no cap", so it never loosens one. */
fun tightest(a: StreamLimits?, b: StreamLimits?): StreamLimits? = when {
    a == null -> b
    b == null -> a
    else -> StreamLimits(
        maxWidth = minOf(a.maxWidth, b.maxWidth),
        maxHeight = minOf(a.maxHeight, b.maxHeight),
        maxFps = minOf(a.maxFps, b.maxFps),
        maxBitRate = minOf(a.maxBitRate, b.maxBitRate),
    )
}

/**
 * What to cap the stream at when the phone is getting hot.
 *
 * A long drive under a windscreen makes the phone throttle, and the encoder is one of the first
 * things to lose frames -- which looks like the app getting worse over time rather than like
 * thermal throttling. Backing the stream off before that happens keeps the picture moving.
 *
 * Deliberately built on plain Ints, not `PowerManager` constants: this is the part worth testing,
 * and a unit test should not need an Android runtime to check an arithmetic decision.
 */
object ThermalPolicy {
    const val NONE = 0
    const val LIGHT = 1
    const val MODERATE = 2
    const val SEVERE = 3
    const val CRITICAL = 4
    const val EMERGENCY = 5
    const val SHUTDOWN = 6

    /**
     * The cap this thermal status justifies, or null when the phone is cool enough for none.
     * Over the hotspot the Wi-Fi radio transmits the whole stream and cannot sleep, on top of the
     * same encoding a cable does, so a [wireless] link already backs off at LIGHT.
     */
    fun limitsFor(thermalStatus: Int, wireless: Boolean = false): StreamLimits? = when {
        thermalStatus >= CRITICAL -> StreamLimits(maxWidth = 960, maxHeight = 540, maxFps = 20, maxBitRate = 1_000_000)
        thermalStatus >= SEVERE -> StreamLimits(maxWidth = 1280, maxHeight = 720, maxFps = 24, maxBitRate = 1_500_000)
        thermalStatus >= MODERATE || (wireless && thermalStatus >= LIGHT) ->
            StreamLimits(maxWidth = 1280, maxHeight = 720, maxFps = 30, maxBitRate = 2_500_000)
        else -> null
    }

    /**
     * A thermal status read off the battery, for ROMs that never report one: a Mi 8 on LineageOS said
     * NONE for a whole drive while its battery went from 41 to 50 °C. Null (no reading) is NONE.
     */
    fun statusFromBattery(tempC: Float?): Int = when {
        tempC == null -> NONE
        tempC >= 52f -> CRITICAL
        tempC >= 48f -> SEVERE
        tempC >= 45f -> MODERATE
        tempC >= 42f -> LIGHT
        else -> NONE
    }

    /**
     * The bitrate a running encoder should use at [thermalStatus]: [configured] (what it was built
     * with) or the thermal cap, whichever is lower. Resolution and frame rate wait for the car's next
     * `CONFIG_CAPTURE`; the bitrate can change live, and it is what the radio and encoder pay for.
     */
    fun liveBitRate(configured: Int, thermalStatus: Int, wireless: Boolean): Int {
        val cap = limitsFor(thermalStatus, wireless)?.maxBitRate ?: return configured
        return if (configured <= 0) configured else minOf(configured, cap)
    }
}

/**
 * Music and YouTube reach the head unit over Bluetooth while the video goes over the phone's
 * hotspot, and a 2.4 GHz hotspot shares one radio with Bluetooth. Two drives crackled: a Mi 8
 * whose encoder has no constant bitrate burst to 6-14 Mbps against a 4 Mbps target, and a
 * MediaTek Xiaomi crackled at a steady 2-2.5 Mbps with its own audio playing cleanly. While media
 * plays over a wireless link the video gives way.
 */
object BluetoothAudioPolicy {
    const val CAP = 1_500_000

    /** The cap while [mediaPlaying], or null when there is none: a cable carries no Wi-Fi. */
    fun maxBitRate(wireless: Boolean, mediaPlaying: Boolean): Int? = if (wireless && mediaPlaying) CAP else null

    /** [target] (already thermal-capped) under [cap] too; a non-positive target means "encoder default". */
    fun liveBitRate(target: Int, cap: Int?): Int = if (cap == null || target <= 0) target else minOf(target, cap)
}

/** Receives one car connection's bytes; each port's channel (PXC, mirror control, mirror data) is one. */
interface StreamHandler {
    fun onOpen(stream: MirrorStream) {}
    fun onData(stream: MirrorStream, data: ByteArray)
    fun onClose(stream: MirrorStream) {}
}

/**
 * What a channel needs from one car connection. [SocketTransport] implements it for the TCP
 * connections the car opens over the hotspot; `FakeStream` in the test sources is the headless one.
 */
interface MirrorStream {
    val localId: Int
    val closed: Boolean
    fun write(data: ByteArray)
    /** How long the oldest queued write has waited; 0 when nothing is queued. */
    fun backlogAgeMs(): Long
    fun clearBacklog()
}

/** A write waiting in a transport queue, stamped so [MirrorStream.backlogAgeMs] can tell how stale the link is. */
class Queued(val bytes: ByteArray, val video: Boolean = true) {
    private val at = System.nanoTime()
    fun ageMs() = (System.nanoTime() - at) / 1_000_000
}

/** Callbacks from the mirror channels into [CarSession]. */
interface MirrorHost {
    fun onCaptureConfig(config: CaptureConfig)
    fun onStartVideo(): Boolean
    fun onTouch(action: Int, x: Int, y: Int)
    fun onKey(key: Int)
    fun onDataStreamOpen(stream: MirrorStream)
    fun onDataStreamClosed(stream: MirrorStream)
    fun onFrameRequested(stream: MirrorStream)
}

private fun req(type: Int, body: ByteArray?): ByteArray {
    val len = body?.size ?: 0
    return ByteBuffer.allocate(8 + len).order(ByteOrder.LITTLE_ENDIAN)
        .putShort(type.toShort()).putShort(len.toShort()).putInt(0)
        .apply { if (body != null) put(body) }.array()
}

/** Splits a byte stream into 8-byte-head (`short type, short len, int token`) messages. */
private class ReqFramer {
    private var buf = ByteArray(0)
    fun feed(data: ByteArray, onMessage: (type: Int, body: ByteArray) -> Unit) {
        buf += data
        while (buf.size >= 8) {
            val bb = ByteBuffer.wrap(buf, 0, 8).order(ByteOrder.LITTLE_ENDIAN)
            val type = bb.getShort(0).toInt() and 0xFFFF
            val len = bb.getShort(2).toInt() and 0xFFFF
            if (buf.size < 8 + len) return
            val body = buf.copyOfRange(8, 8 + len)
            buf = buf.copyOfRange(8 + len, buf.size)
            onMessage(type, body)
        }
    }
}

/** Mirror control channel, tcp:10921. */
class MirrorControlChannel(
    private val logger: DiagnosticLogger,
    private val host: MirrorHost,
    private val context: android.content.Context? = null,
    /**
     * Applied to the car's `CONFIG_CAPTURE` before anything acts on it, so the reply we send and
     * the encoder we build always agree on one size. Identity by default.
     */
    private val clamp: (CaptureConfig) -> CaptureConfig = { it },
) : StreamHandler {

    private val framers = HashMap<Int, ReqFramer>()

    override fun onOpen(stream: MirrorStream) {
        framers[stream.localId] = ReqFramer()
    }

    override fun onClose(stream: MirrorStream) {
        framers.remove(stream.localId)
    }

    override fun onData(stream: MirrorStream, data: ByteArray) {
        val framer = framers.getOrPut(stream.localId) { ReqFramer() }
        framer.feed(data) { type, body -> handle(stream, type, body) }
    }

    private fun handle(stream: MirrorStream, type: Int, body: ByteArray) {
        // Protocol sniffer (Settings > Debug > "Verbose protocol logging"):
        // normally heartbeat/screen-event are too frequent to log, but when
        // the sniffer is on, log every message with a hex preview.
        val sniffing = context != null && dev.caraalink.settings.AppSettings.verboseLogging(context)
        if (type != REQ_SCREEN_EVENT && type != REQ_HEARTBEAT) {
            logger.log("MIRROR ctrl 0x%04X len=%d".format(type, body.size) + if (sniffing) " " + dev.caraalink.diagnostics.ProtocolSniffer.hexPreview(body) else "")
        } else if (sniffing) {
            logger.log("MIRROR ctrl 0x%04X len=%d [sniff] ".format(type, body.size) + dev.caraalink.diagnostics.ProtocolSniffer.hexPreview(body))
        }
        when (type) {
            REQ_GET_VERSION -> stream.write(req(0x31, ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(5002).putInt(1).array()))
            REQ_HEARTBEAT -> stream.write(req(0x41, null))
            REQ_CONFIG_CAPTURE -> {
                val requested = CaptureConfig.parse(body)
                val cfg = clamp(requested)
                if (cfg == requested) {
                    logger.log("CONFIG_CAPTURE $cfg")
                } else {
                    // Say both numbers: a softer picture is the intent, but a silently different
                    // size is how a picture ends up cropped or squeezed.
                    logger.log("CONFIG_CAPTURE $requested -> $cfg (lighter stream)")
                }
                host.onCaptureConfig(cfg)
                val rly = ByteBuffer.allocate(if (cfg.supportExtendProtocol != 0) 9 else 8).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(H264).putShort(cfg.encodeWidth.toShort()).putShort(cfg.encodeHeight.toShort())
                if (cfg.supportExtendProtocol != 0) rly.put(cfg.supportExtendProtocol.toByte())
                stream.write(req(0x11, rly.array()))
            }
            REQ_DATA_START -> stream.write(req(if (host.onStartVideo()) 0x71 else RLY_INIT_FAILED, null))
            REQ_SCREEN_EVENT -> {
                if (body.size < 10) return
                val bb = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
                val evType = bb.short.toInt()
                val x = bb.short.toInt()
                val y = bb.short.toInt()
                bb.short // slot
                val key = bb.short.toInt() and 0xFFFF
                // Touches are too many to log; anything else is a button, and its code is the point.
                if (evType !in 1..3) logger.log("car screen event type=$evType key=$key at $x,$y")
                when (evType) {
                    1 -> host.onTouch(MotionEvent.ACTION_UP, x, y)
                    2 -> host.onTouch(MotionEvent.ACTION_DOWN, x, y)
                    3 -> host.onTouch(MotionEvent.ACTION_MOVE, x, y)
                    4 -> host.onKey(key)
                }
            }
            else -> stream.write(req(RLY_UN_SUPPORT, null))
        }
    }

    companion object {
        const val REQ_CONFIG_CAPTURE = 0x10
        const val REQ_SCREEN_EVENT = 0x20
        const val REQ_GET_VERSION = 0x30
        const val REQ_HEARTBEAT = 0x40
        const val REQ_DATA_START = 0x70
        const val RLY_UN_SUPPORT = 0x7F02
        const val RLY_INIT_FAILED = 0x7F05
        const val H264 = 2
        const val KEY_HOME = 1042
        const val KEY_BACK = 1044
    }
}

/** Mirror data channel, tcp:10920: the car pulls (0x72) or we push H.264 frames. */
class MirrorDataChannel(
    private val logger: DiagnosticLogger,
    private val host: MirrorHost,
) : StreamHandler {

    private val framers = HashMap<Int, ReqFramer>()

    override fun onOpen(stream: MirrorStream) {
        framers[stream.localId] = ReqFramer()
        logger.log("MIRROR data stream open (local ${stream.localId})")
        host.onDataStreamOpen(stream)
    }

    override fun onClose(stream: MirrorStream) {
        framers.remove(stream.localId)
        host.onDataStreamClosed(stream)
    }

    override fun onData(stream: MirrorStream, data: ByteArray) {
        framers.getOrPut(stream.localId) { ReqFramer() }.feed(data) { type, _ ->
            if (type == REQ_DATA_NEXT) host.onFrameRequested(stream) else stream.write(req(0x7F02, null))
        }
    }

    companion object {
        const val REQ_DATA_NEXT = 0x72

        /** One frame on the wire: int32 LE length + Annex-B bytes (non-movie mode). */
        fun frame(data: ByteArray): ByteArray =
            ByteBuffer.allocate(4 + data.size).order(ByteOrder.LITTLE_ENDIAN).putInt(data.size).put(data).array()

        val NO_FRAME = ByteArray(4)
    }
}
