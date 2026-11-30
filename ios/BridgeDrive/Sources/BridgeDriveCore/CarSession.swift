import CoreVideo
import Foundation

/// What the app shows the driver.
public enum SessionStatus: Equatable, Sendable {
    case waitingForCar
    case carConnected(String)
    case streaming
    case stopped(String)
}

/// One connection to the head unit: listener, PXC control, mirror control/data, encoder and what is
/// on the car screen. Port of link/CarSession.kt, minus Android Auto: in Phase 1 the car screen is
/// [TestPattern]. All protocol state lives on [queue].
public final class CarSession: MirrorHost, @unchecked Sendable {
    public struct Options: Sendable {
        public var identity: PhoneIdentity
        public var limits: StreamLimits? = StreamLimits()
        /// Find the car and send the hello; off for the Mac simulator, whose fake head unit dials in by itself.
        public var discover = true
        public var allowLoopback = false
        public init(identity: PhoneIdentity) { self.identity = identity }
    }

    public var onStatus: ((SessionStatus) -> Void)?

    private let options: Options
    private let log = Logger("car-session")
    private let queue = DispatchQueue(label: "bridgedrive.session", qos: .userInteractive)
    private let renderQueue = DispatchQueue(label: "bridgedrive.render", qos: .userInteractive)
    private var listener: CarListener?
    private var running = false
    private var accepted = false

    private var config: CaptureConfig?
    private var encoder: FrameEncoder?
    private var pattern: TestPattern?
    private var renderTimer: DispatchSourceTimer?

    // Frame delivery, all on [queue].
    private var dataStream: CarStream?
    private var codecConfig: Data?
    private var configSent = false
    private var pullQueue: [Data] = []
    private var pendingRequests = 0
    private var waitingForKey = true
    private var framesSent = 0
    private var framesEncoded = 0
    private var frameRequests = 0

    private static let maxPullQueue = 2
    private static let encoderStallMs = 200
    private static let maxPushLagMs = 150

    public init(options: Options) {
        self.options = options
    }

    public func start() {
        queue.async { [self] in
            guard !running else { return }
            running = true
            accepted = false
            let pxc = PxcChannel(queue: queue, identity: options.identity,
                                 onClientInfo: { [weak self] info in self?.onClientInfo(info) },
                                 replyBody: Self.replyBody)
            let ctrl = MirrorControlChannel(host: self, clamp: { [options] in $0.clamped(to: options.limits) })
            let data = MirrorDataChannel(host: self)
            let listener = CarListener(queue: queue, allowLoopback: options.allowLoopback, handlerFor: { [weak self] port in
                self?.accepted = true
                switch port {
                case 10922: return pxc
                case 10921: return ctrl
                case 10920: return data
                default: return nil
                }
            }, onClosed: { [weak self] reason in self?.ended(reason) })
            self.listener = listener
            listener.start()
            status(.waitingForCar)
            if options.discover { discoverLoop(attempt: 1) }
        }
    }

    public func stop(_ reason: String = "stopped by the driver") {
        queue.async { [self] in
            guard running else { return }
            listener?.stop(reason)
        }
    }

    // MARK: finding the car

    /// Hello until the car opens a port, backing off from 4 s to 15 s. The car may still be bringing
    /// its phone-link page up, so a miss is never final while the session runs.
    private func discoverLoop(attempt: Int) {
        guard running, !accepted else { return }
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            guard let self else { return }
            let finder = CarFinder()
            _ = finder.findAndGreet(cancelled: { [weak self] in self?.isFinished ?? true })
            let delay = min(4 + attempt * 2, 15)
            self.queue.asyncAfter(deadline: .now() + .seconds(delay)) { [weak self] in
                self?.discoverLoop(attempt: attempt + 1)
            }
        }
    }

    /// Read from the finder's thread; a stale answer only costs one extra hello.
    private var isFinished: Bool { !running || accepted }

    private func ended(_ reason: String) {
        running = false
        renderTimer?.cancel()
        renderTimer = nil
        encoder?.invalidate()
        encoder = nil
        pattern = nil
        config = nil
        dataStream = nil
        listener = nil
        log("session ended: \(reason); requests=\(frameRequests) sent=\(framesSent) encoded=\(framesEncoded)")
        status(.stopped(reason))
    }

    private func status(_ s: SessionStatus) {
        let handler = onStatus
        DispatchQueue.main.async { handler?(s) }
    }

    private func onClientInfo(_ info: [String: Any]) {
        let name = info["HUName"] as? String ?? "?"
        log("head unit: \(name) brand=\(info["carBrand"] ?? "") screenType=\(info["screenType"] ?? "") " +
            "mirror=\(info["supportScreenMirroring"] ?? "") touch=\(info["supportScreenTouch"] ?? "")")
        status(.carConnected(name))
    }

    /// Answers to the car's own PXC queries. No GPS in Phase 1; Wi-Fi-only means "online" is a guess
    /// the car only uses to decide whether to offer online features.
    static func replyBody(_ cmd: UInt32) -> Data? {
        switch cmd {
        case Pxc.queryGps: return Data("{\"status\":false}".utf8)
        case Pxc.checkNetwork: return Data("{\"status\":1}".utf8)
        default: return nil
        }
    }

    // MARK: MirrorHost

    public func onCaptureConfig(_ config: CaptureConfig) {
        // The car repeats CONFIG_CAPTURE with nothing changed; rebuilding then glitches the picture.
        if encoder != nil, self.config == config {
            log("CONFIG_CAPTURE repeated with no change -- not rebuilding")
            return
        }
        self.config = config
        let fps = config.wantFps > 0 ? config.wantFps : 30
        let bitRate = config.bitRate > 0 ? config.bitRate : 2_000_000
        renderTimer?.cancel()
        encoder?.invalidate()
        guard let pattern = TestPattern(width: config.encodeWidth, height: config.encodeHeight),
              let encoder = FrameEncoder(width: config.encodeWidth, height: config.encodeHeight, fps: fps, bitRate: bitRate,
                                         onFrame: { [weak self] data, isConfig, isKey in
                                             self?.queue.async { self?.onEncodedFrame(data, isConfig: isConfig, isKey: isKey) }
                                         })
        else {
            log("could not build the \(config.encodeWidth)x\(config.encodeHeight) encoder")
            self.encoder = nil
            return
        }
        codecConfig = nil
        configSent = false
        pullQueue.removeAll()
        self.pattern = pattern
        self.encoder = encoder

        let timer = DispatchSource.makeTimerSource(queue: renderQueue)
        timer.schedule(deadline: .now(), repeating: .nanoseconds(1_000_000_000 / fps))
        timer.setEventHandler { [weak pattern, weak encoder] in
            guard let pattern, let encoder, let buffer = pattern.render() else { return }
            encoder.encode(buffer)
        }
        timer.resume()
        renderTimer = timer
    }

    public func onStartVideo() -> Bool {
        encoder?.requestKeyFrame()
        return encoder != nil
    }

    public func onTouch(_ action: TouchAction, x: Int, y: Int) {
        guard let config, let pattern else { return }
        // Car coordinates are in its own screen size; the encode size may be a few pixels smaller.
        let fx = Double(x) * Double(pattern.width) / Double(max(config.width, 1))
        let fy = Double(y) * Double(pattern.height) / Double(max(config.height, 1))
        if action != .move { log("touch \(action) \(x),\(y)") }
        pattern.touch(x: fx, y: fy, down: action == .down)
    }

    public func onKey(_ key: Int) {
        log("key \(key)\(key == Mirror.keyHome ? " (home)" : key == Mirror.keyBack ? " (back)" : "")")
    }

    public func onDataStreamOpen(_ stream: CarStream) {
        dataStream = stream
        configSent = false
        waitingForKey = true
        pendingRequests = 0
        pullQueue.removeAll()
        log("data stream open; encoded so far=\(framesEncoded), requesting keyframe")
        encoder?.requestKeyFrame()
        status(.streaming)
    }

    public func onDataStreamClosed(_ stream: CarStream) {
        if dataStream === stream { dataStream = nil }
        log("data stream closed; requests=\(frameRequests) sent=\(framesSent) encoded=\(framesEncoded)")
    }

    public func onFrameRequested(_ stream: CarStream) {
        frameRequests += 1
        if frameRequests <= 3 || frameRequests % 300 == 0 { log("frame request #\(frameRequests) (queued=\(pullQueue.count))") }
        // CarbitLink waits for the encoder rather than taking "none", so hold the request.
        guard !pullQueue.isEmpty else {
            pendingRequests += 1
            scheduleStarvationCheck(stream)
            return
        }
        send(stream, pullQueue.removeFirst())
    }

    /// If the encoder stalls, answer with an empty frame as CarbitLink does; replaying an old one jumps the picture back.
    private func scheduleStarvationCheck(_ stream: CarStream) {
        let sentBefore = framesSent
        queue.asyncAfter(deadline: .now() + .milliseconds(Self.encoderStallMs)) { [weak self, weak stream] in
            guard let self, let stream else { return }
            if self.framesSent == sentBefore && self.pendingRequests > 0 && self.dataStream === stream {
                self.pendingRequests -= 1
                stream.write(Mirror.noFrame)
            }
        }
    }

    /// Codec config always precedes the first frame.
    private func send(_ stream: CarStream, _ frame: Data) {
        if !configSent, let cfg = codecConfig {
            stream.write(Mirror.frame(cfg) + Mirror.frame(frame))
            configSent = true
        } else {
            stream.write(Mirror.frame(frame))
        }
        framesSent += 1
        if framesSent <= 3 || framesSent % 300 == 0 { log("frame sent #\(framesSent) (\(frame.count) bytes)") }
    }

    private func onEncodedFrame(_ data: Data, isConfig: Bool, isKey: Bool) {
        framesEncoded += 1
        if framesEncoded <= 2 { log("encoder output #\(framesEncoded) config=\(isConfig) key=\(isKey) \(data.count) bytes") }
        if isConfig {
            codecConfig = data
            configSent = false
            return
        }
        guard let stream = dataStream else { return }
        // The car's decoder has to start on a keyframe, and restart on one after a dropped frame.
        if waitingForKey {
            guard isKey else { encoder?.requestKeyFrame(); return }
            waitingForKey = false
        }
        if (config?.wantFps ?? 0) == 0 {
            if pendingRequests > 0 {
                pendingRequests -= 1
                send(stream, data)
                return
            }
            if pullQueue.count >= Self.maxPullQueue {
                // Every later P-frame references a dropped one, so hold them all until a keyframe.
                guard isKey else { waitingForKey = true; encoder?.requestKeyFrame(); return }
                pullQueue.removeAll()
            }
            pullQueue.append(data)
            return
        }
        if stream.backlogAgeMs() > Self.maxPushLagMs && !isKey {
            waitingForKey = true
            encoder?.requestKeyFrame()
            return
        }
        send(stream, data)
    }
}
