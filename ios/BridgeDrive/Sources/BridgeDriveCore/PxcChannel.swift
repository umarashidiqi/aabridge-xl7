import Foundation

/// What the phone tells the car about itself in the CLIENT_INFO reply.
///
/// This head unit's CarbitLink build only offers itself to Android phones, so by default we answer
/// as one -- the same keys and values AA Bridge sends. Whether the car would also accept "ios" is
/// one of the things a drive log has to settle; it is a field here so that test is a one-line change.
public struct PhoneIdentity: Sendable {
    public var uuid: String
    public var brand: String
    public var model: String
    public var os: String
    public var osVersion: String

    public init(uuid: String, brand: String = "Apple", model: String = "iPhone", os: String = "android", osVersion: String = "29") {
        self.uuid = uuid
        self.brand = brand
        self.model = model
        self.os = os
        self.osVersion = osVersion
    }
}

/// PXC framing: 16-byte LE head `cmd, totalLen, cmd^totalLen, extra` + body. Port of link/PxcChannel.kt.
public enum Pxc {
    public static let clientInfo: UInt32 = 0x10010
    public static let p2cChannel: UInt32 = 0x20000
    public static let heartbeat: UInt32 = 0x7000_0000
    public static let queryGps: UInt32 = 0x10430
    public static let checkNetwork: UInt32 = 0x10750

    public static func head(_ cmd: UInt32, body: Data = Data(), extra: UInt32 = 0) -> Data {
        let total = UInt32(16 + body.count)
        var w = LEWriter()
        w.u32(cmd)
        w.u32(total)
        w.u32(cmd ^ total)
        w.u32(extra)
        w.bytes(body)
        return w.data
    }

    /// Car requests that are acknowledged by silence rather than `cmd+1`.
    static func needsReply(_ cmd: UInt32) -> Bool {
        !(cmd == 0x40010 || cmd == 0x30030 || cmd == 0x30020 || cmd == 0x30040 || cmd == 0x102B0 ||
            (cmd & 0xFF00_0000) == 0x6000_0000)
    }

    public struct Message: Equatable {
        public let cmd: UInt32
        public let extra: UInt32
        public let body: Data
    }

    /// Splits a byte stream into PXC messages. A head that fails its XOR check drops the buffer,
    /// as the Kotlin parser does: there is no way to resynchronise inside a corrupt stream.
    public struct Parser {
        private var buffer = Data()
        public init() {}

        public mutating func feed(_ data: Data) -> (messages: [Message], corrupt: Bool) {
            buffer.append(data)
            var out: [Message] = []
            while buffer.count >= 16 {
                let cmd = buffer.u32LE(at: 0)
                let total = buffer.u32LE(at: 4)
                if cmd ^ total != buffer.u32LE(at: 8) || total < 16 {
                    buffer = Data()
                    return (out, true)
                }
                if buffer.count < Int(total) { break }
                out.append(Message(cmd: cmd, extra: buffer.u32LE(at: 12), body: buffer.sub(16, Int(total) - 16)))
                buffer = buffer.sub(Int(total), buffer.count - Int(total))
            }
            return (out, false)
        }
    }
}

/// PXC control on tcp:10922. The first head on a stream opens a channel and is echoed with cmd+1;
/// later requests get cmd+1 unless they are in the no-reply set. Channel 0x20000 is ours to send on
/// and carries the 1 s heartbeat, without which the car drops the session ~5 s in.
public final class PxcChannel: StreamHandler {
    private let log = Logger("pxc")
    private let queue: DispatchQueue
    private let identity: PhoneIdentity
    private let onClientInfo: ([String: Any]) -> Void
    private let replyBody: (UInt32) -> Data?

    private var parsers: [Int: Pxc.Parser] = [:]
    private var channelOf: [Int: UInt32] = [:]
    private var heartbeat: DispatchSourceTimer?

    public init(queue: DispatchQueue, identity: PhoneIdentity,
                onClientInfo: @escaping ([String: Any]) -> Void,
                replyBody: @escaping (UInt32) -> Data? = { _ in nil }) {
        self.queue = queue
        self.identity = identity
        self.onClientInfo = onClientInfo
        self.replyBody = replyBody
    }

    public func onOpen(_ stream: CarStream) {
        parsers[stream.id] = Pxc.Parser()
    }

    public func onClose(_ stream: CarStream) {
        parsers[stream.id] = nil
        if channelOf.removeValue(forKey: stream.id) == Pxc.p2cChannel { stopHeartbeat() }
    }

    public func onData(_ stream: CarStream, _ data: Data) {
        var parser = parsers[stream.id] ?? Pxc.Parser()
        let (messages, corrupt) = parser.feed(data)
        parsers[stream.id] = parser
        if corrupt { log("bad head on \(stream.id), dropped buffer") }
        for m in messages { handle(stream, m) }
    }

    private func handle(_ stream: CarStream, _ m: Pxc.Message) {
        guard let channel = channelOf[stream.id] else {
            channelOf[stream.id] = m.cmd
            log("channel open 0x\(hex8(m.cmd)) on stream \(stream.id)")
            stream.write(Pxc.head(m.cmd + 1, extra: m.extra))
            if m.cmd == Pxc.p2cChannel { startHeartbeat(stream) }
            return
        }
        if channel == Pxc.p2cChannel {
            // Replies to our own requests; never answered.
            if m.cmd != Pxc.heartbeat + 1 { log("P2C reply 0x\(hex8(m.cmd)) len=\(m.body.count)\(preview(m.body))") }
            return
        }
        if m.cmd != Pxc.heartbeat && m.cmd != Pxc.checkNetwork && m.cmd != Pxc.queryGps {
            log("C2P 0x\(hex8(m.cmd)) len=\(m.body.count)\(preview(m.body))")
        }
        if m.cmd == Pxc.clientInfo {
            if let json = try? JSONSerialization.jsonObject(with: m.body) as? [String: Any] { onClientInfo(json) }
            stream.write(Pxc.head(m.cmd + 1, body: clientInfoReply()))
        } else if Pxc.needsReply(m.cmd) {
            stream.write(Pxc.head(m.cmd + 1, body: replyBody(m.cmd) ?? Data()))
        }
    }

    /// Key names from CarbitLink's CLIENT_INFO reply builder; RSA fields omitted, as in AA Bridge.
    func clientInfoReply() -> Data {
        let reply: [String: Any] = [
            "pxcVersion": "1.0.2",
            "phoneUUID": identity.uuid,
            "phoneBrand": identity.brand,
            "phoneModel": identity.model,
            "phoneOsVersion": identity.osVersion,
            "phoneOs": identity.os,
            "token": 0,
            "supportH264IFrame": true,
        ]
        return (try? JSONSerialization.data(withJSONObject: reply, options: [.sortedKeys])) ?? Data()
    }

    private func startHeartbeat(_ stream: CarStream) {
        stopHeartbeat()
        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now(), repeating: 1.0)
        timer.setEventHandler { [weak self, weak stream] in
            guard let stream, !stream.isClosed else { self?.stopHeartbeat(); return }
            stream.write(Pxc.head(Pxc.heartbeat))
        }
        timer.resume()
        heartbeat = timer
    }

    private func stopHeartbeat() {
        heartbeat?.cancel()
        heartbeat = nil
    }

    private func preview(_ body: Data) -> String {
        guard !body.isEmpty else { return "" }
        if let text = String(data: body.prefix(300), encoding: .utf8), text.first == "{" { return " " + text }
        return " " + body.hexPreview
    }
}
