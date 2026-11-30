import Foundation

/// The head unit's CONFIG_CAPTURE request. Port of `CaptureConfig` in link/MirrorChannels.kt.
public struct CaptureConfig: Equatable, Sendable {
    public var width: Int
    public var height: Int
    /// 0 is pull mode: the car asks for every frame on the data channel.
    public var wantFps: Int
    public var wantEncoder: Int
    public var bitRate: Int
    public var orientation: Int
    public var displayId: Int
    public var supportExtendProtocol: Int

    /// CarbitLink sizes go down to a multiple of 16.
    public var encodeWidth: Int { width & ~15 }
    public var encodeHeight: Int { height & ~15 }

    public init(width: Int, height: Int, wantFps: Int, wantEncoder: Int, bitRate: Int,
                orientation: Int = 0, displayId: Int = 0, supportExtendProtocol: Int = 0) {
        self.width = width
        self.height = height
        self.wantFps = wantFps
        self.wantEncoder = wantEncoder
        self.bitRate = bitRate
        self.orientation = orientation
        self.displayId = displayId
        self.supportExtendProtocol = supportExtendProtocol
    }

    public static func parse(_ b: Data) -> CaptureConfig? {
        guard b.count >= 24 else { return nil }
        let enc = b.i32LE(at: 8)
        // 12: supportCodec, 16/18: min/max quality -- unused.
        var config = CaptureConfig(width: b.u16LE(at: 0), height: b.u16LE(at: 2), wantFps: b.i32LE(at: 4),
                                   wantEncoder: enc == 0 ? 1 : enc, bitRate: b.i32LE(at: 20))
        if b.count >= 32 {
            // 24: capScreenMode, 25: touchMode, 28: videoType
            config.orientation = Int(Int8(bitPattern: UInt8(b.u8(at: 26))))
            config.displayId = Int(Int8(bitPattern: UInt8(b.u8(at: 27))))
            config.supportExtendProtocol = Int(Int8(bitPattern: UInt8(b.u8(at: 29))))
        }
        return config
    }

    /// Scales this request down to [limits], keeping the aspect ratio. Port of `clampedTo`.
    public func clamped(to limits: StreamLimits?) -> CaptureConfig {
        guard let limits, width > 0, height > 0 else { return self }
        let factor = min(1, Double(limits.maxWidth) / Double(width), Double(limits.maxHeight) / Double(height))
        var c = self
        c.width = max(Int(Double(width) * factor), 16)
        c.height = max(Int(Double(height) * factor), 16)
        c.wantFps = wantFps <= 0 ? wantFps : min(wantFps, limits.maxFps)
        c.bitRate = bitRate <= 0 ? bitRate : min(bitRate, limits.maxBitRate)
        return c
    }
}

/// An upper bound on what we send. The XL7's head unit is a 2020 build, so the default is the same
/// "lighter stream" AA Bridge uses for panels whose decoder can't keep up.
public struct StreamLimits: Equatable, Sendable {
    public var maxWidth = 1280
    public var maxHeight = 720
    public var maxFps = 30
    public var maxBitRate = 2_500_000
    public init() {}
}

public enum TouchAction: Sendable { case down, move, up }

/// What the mirror channels need from the session. Port of `MirrorHost`.
public protocol MirrorHost: AnyObject {
    func onCaptureConfig(_ config: CaptureConfig)
    func onStartVideo() -> Bool
    func onTouch(_ action: TouchAction, x: Int, y: Int)
    func onKey(_ key: Int)
    func onDataStreamOpen(_ stream: CarStream)
    func onDataStreamClosed(_ stream: CarStream)
    func onFrameRequested(_ stream: CarStream)
}

/// Mirror messages: 8-byte LE head `u16 type, u16 len, i32 token` + body.
public enum Mirror {
    public static let reqConfigCapture = 0x10
    public static let reqScreenEvent = 0x20
    public static let reqGetVersion = 0x30
    public static let reqHeartbeat = 0x40
    public static let reqDataStart = 0x70
    public static let reqDataNext = 0x72
    public static let rlyUnsupported = 0x7F02
    public static let rlyInitFailed = 0x7F05
    public static let h264 = 2
    public static let keyHome = 1042
    public static let keyBack = 1044

    public static func req(_ type: Int, _ body: Data? = nil) -> Data {
        var w = LEWriter()
        w.u16(type)
        w.u16(body?.count ?? 0)
        w.i32(0)
        if let body { w.bytes(body) }
        return w.data
    }

    /// One frame on the data channel: i32 LE length + Annex-B bytes.
    public static func frame(_ data: Data) -> Data {
        var w = LEWriter()
        w.i32(data.count)
        w.bytes(data)
        return w.data
    }

    /// The "nothing new" answer to a frame request.
    public static let noFrame = Data(count: 4)

    public struct Framer {
        private var buffer = Data()
        public init() {}

        public mutating func feed(_ data: Data) -> [(type: Int, body: Data)] {
            buffer.append(data)
            var out: [(Int, Data)] = []
            while buffer.count >= 8 {
                let type = buffer.u16LE(at: 0)
                let len = buffer.u16LE(at: 2)
                if buffer.count < 8 + len { break }
                out.append((type, buffer.sub(8, len)))
                buffer = buffer.sub(8 + len, buffer.count - 8 - len)
            }
            return out
        }
    }
}

/// Mirror control, tcp:10921.
public final class MirrorControlChannel: StreamHandler {
    private let log = Logger("mirror-ctrl")
    private weak var host: MirrorHost?
    private let clamp: (CaptureConfig) -> CaptureConfig
    private var framers: [Int: Mirror.Framer] = [:]

    public init(host: MirrorHost, clamp: @escaping (CaptureConfig) -> CaptureConfig = { $0 }) {
        self.host = host
        self.clamp = clamp
    }

    public func onOpen(_ stream: CarStream) { framers[stream.id] = Mirror.Framer() }
    public func onClose(_ stream: CarStream) { framers[stream.id] = nil }

    public func onData(_ stream: CarStream, _ data: Data) {
        var framer = framers[stream.id] ?? Mirror.Framer()
        let messages = framer.feed(data)
        framers[stream.id] = framer
        for (type, body) in messages { handle(stream, type, body) }
    }

    private func handle(_ stream: CarStream, _ type: Int, _ body: Data) {
        if type != Mirror.reqScreenEvent && type != Mirror.reqHeartbeat {
            log(String(format: "0x%04X len=%d ", type, body.count) + body.hexPreview)
        }
        switch type {
        case Mirror.reqGetVersion:
            var w = LEWriter()
            w.i32(5002)
            w.i32(1)
            stream.write(Mirror.req(0x31, w.data))
        case Mirror.reqHeartbeat:
            stream.write(Mirror.req(0x41))
        case Mirror.reqConfigCapture:
            guard let requested = CaptureConfig.parse(body) else {
                log("CONFIG_CAPTURE too short (\(body.count) bytes)")
                stream.write(Mirror.req(Mirror.rlyInitFailed))
                return
            }
            let cfg = clamp(requested)
            log(cfg == requested ? "CONFIG_CAPTURE \(cfg)" : "CONFIG_CAPTURE \(requested) -> \(cfg) (lighter stream)")
            host?.onCaptureConfig(cfg)
            var w = LEWriter()
            w.i32(Mirror.h264)
            w.u16(cfg.encodeWidth)
            w.u16(cfg.encodeHeight)
            if cfg.supportExtendProtocol != 0 { w.u8(cfg.supportExtendProtocol) }
            stream.write(Mirror.req(0x11, w.data))
        case Mirror.reqDataStart:
            stream.write(Mirror.req(host?.onStartVideo() == true ? 0x71 : Mirror.rlyInitFailed))
        case Mirror.reqScreenEvent:
            guard body.count >= 10 else { return }
            let x = body.i16LE(at: 2), y = body.i16LE(at: 4)
            switch body.i16LE(at: 0) {
            case 1: host?.onTouch(.up, x: x, y: y)
            case 2: host?.onTouch(.down, x: x, y: y)
            case 3: host?.onTouch(.move, x: x, y: y)
            case 4: host?.onKey(body.u16LE(at: 8))
            default: break
            }
        default:
            stream.write(Mirror.req(Mirror.rlyUnsupported))
        }
    }
}

/// Mirror data, tcp:10920: the car pulls frames with 0x72.
public final class MirrorDataChannel: StreamHandler {
    private let log = Logger("mirror-data")
    private weak var host: MirrorHost?
    private var framers: [Int: Mirror.Framer] = [:]

    public init(host: MirrorHost) { self.host = host }

    public func onOpen(_ stream: CarStream) {
        framers[stream.id] = Mirror.Framer()
        log("data stream open (\(stream.id))")
        host?.onDataStreamOpen(stream)
    }

    public func onClose(_ stream: CarStream) {
        framers[stream.id] = nil
        host?.onDataStreamClosed(stream)
    }

    public func onData(_ stream: CarStream, _ data: Data) {
        var framer = framers[stream.id] ?? Mirror.Framer()
        let messages = framer.feed(data)
        framers[stream.id] = framer
        for (type, _) in messages {
            if type == Mirror.reqDataNext { host?.onFrameRequested(stream) } else { stream.write(Mirror.req(Mirror.rlyUnsupported)) }
        }
    }
}
