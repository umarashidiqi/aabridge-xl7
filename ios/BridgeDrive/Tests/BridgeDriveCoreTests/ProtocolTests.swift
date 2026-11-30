import Foundation
import Testing
@testable import BridgeDriveCore

// Byte layouts pinned the same way the Kotlin tests pin them (MirrorChannelsTest, CarHelloTest,
// SocketTransportTest), so the Swift port can't drift from what AA Bridge proved on real cars.

private func le(_ values: [(Int, Int)]) -> Data {
    var w = LEWriter()
    for (value, size) in values {
        switch size {
        case 1: w.u8(value)
        case 2: w.u16(value)
        default: w.i32(value)
        }
    }
    return w.data
}

/// The XL7-class CONFIG_CAPTURE: 1920x720 pull mode at 4 Mbps, with the 8-byte tail.
private let liveConfigCapture = le([(1920, 2), (720, 2), (0, 4), (2, 4), (0, 4), (0, 2), (0, 2), (4_194_304, 4)])
    + Data([0, 0, 1, 0, 0, 0, 0, 0])

final class FakeStream: CarStream {
    let id: Int
    var written: [Data] = []
    var isClosed = false
    init(id: Int = 1) { self.id = id }
    func write(_ data: Data) { written.append(data) }
    func backlogAgeMs() -> Int { 0 }
}

@Suite struct CaptureConfigTests {
    @Test func parsesTheLiveCarRequest() throws {
        let c = try #require(CaptureConfig.parse(liveConfigCapture))
        #expect(c.width == 1920 && c.height == 720)
        #expect(c.wantFps == 0 && c.wantEncoder == 2 && c.bitRate == 4_194_304)
        #expect(c.orientation == 1 && c.displayId == 0 && c.supportExtendProtocol == 0)
        #expect(c.encodeWidth == 1920 && c.encodeHeight == 720)
    }

    @Test func withoutTailDefaultsToZero() throws {
        let c = try #require(CaptureConfig.parse(liveConfigCapture.prefix(24)))
        #expect(c.orientation == 0 && c.displayId == 0)
    }

    @Test func tooShortIsRejected() {
        #expect(CaptureConfig.parse(Data(count: 10)) == nil)
    }

    @Test func clampKeepsAspectAndPullMode() throws {
        let c = try #require(CaptureConfig.parse(liveConfigCapture)).clamped(to: StreamLimits())
        #expect(c.width == 1280 && c.height == 480)
        #expect(c.wantFps == 0)
        #expect(c.bitRate == 2_500_000)
    }
}

@Suite struct PxcTests {
    @Test func headCarriesLengthAndXor() {
        let head = Pxc.head(0x10011, body: Data("{}".utf8))
        #expect(head.count == 18)
        #expect(head.u32LE(at: 0) == 0x10011)
        #expect(head.u32LE(at: 4) == 18)
        #expect(head.u32LE(at: 8) == 0x10011 ^ 18)
    }

    @Test func parserSplitsAndWaitsForMore() {
        var p = Pxc.Parser()
        let a = Pxc.head(0x10010, body: Data("{\"a\":1}".utf8)), b = Pxc.head(Pxc.heartbeat)
        let all = a + b
        let first = p.feed(all.prefix(20))
        #expect(first.messages.isEmpty && !first.corrupt)
        let rest = p.feed(all.dropFirst(20))
        #expect(rest.messages.map(\.cmd) == [0x10010, Pxc.heartbeat])
        #expect(rest.messages[0].body == Data("{\"a\":1}".utf8))
    }

    @Test func badXorIsCorrupt() {
        var p = Pxc.Parser()
        var bad = Pxc.head(0x10010)
        bad[8] ^= 0xFF
        #expect(p.feed(bad).corrupt)
    }

    @Test func channelOpenIsEchoedThenClientInfoAnswered() throws {
        var info: [String: Any] = [:]
        let channel = PxcChannel(queue: .main, identity: PhoneIdentity(uuid: "u"), onClientInfo: { info = $0 })
        let s = FakeStream()
        channel.onOpen(s)
        channel.onData(s, Pxc.head(0x10000))
        #expect(s.written.last?.u32LE(at: 0) == 0x10001)

        channel.onData(s, Pxc.head(Pxc.clientInfo, body: Data("{\"HUName\":\"Carbit-36d1\"}".utf8)))
        #expect(info["HUName"] as? String == "Carbit-36d1")
        let reply = try #require(s.written.last)
        #expect(reply.u32LE(at: 0) == Pxc.clientInfo + 1)
        let json = try #require(JSONSerialization.jsonObject(with: reply.sub(16, reply.count - 16)) as? [String: Any])
        #expect(json["phoneOs"] as? String == "android")
        #expect(json["supportH264IFrame"] as? Bool == true)
    }

    @Test func noReplySetStaysSilent() {
        let channel = PxcChannel(queue: .main, identity: PhoneIdentity(uuid: "u"), onClientInfo: { _ in })
        let s = FakeStream()
        channel.onOpen(s)
        channel.onData(s, Pxc.head(0x10000))
        let before = s.written.count
        channel.onData(s, Pxc.head(0x30020))
        #expect(s.written.count == before)
        channel.onData(s, Pxc.head(0x10690))
        #expect(s.written.last?.u32LE(at: 0) == 0x10691)
    }
}

final class RecordingHost: MirrorHost {
    var configs: [CaptureConfig] = []
    var touches: [(TouchAction, Int, Int)] = []
    var keys: [Int] = []
    var requests = 0
    func onCaptureConfig(_ config: CaptureConfig) { configs.append(config) }
    func onStartVideo() -> Bool { true }
    func onTouch(_ action: TouchAction, x: Int, y: Int) { touches.append((action, x, y)) }
    func onKey(_ key: Int) { keys.append(key) }
    func onDataStreamOpen(_ stream: CarStream) {}
    func onDataStreamClosed(_ stream: CarStream) {}
    func onFrameRequested(_ stream: CarStream) { requests += 1 }
}

@Suite struct MirrorTests {
    @Test func frameIsLengthPrefixed() {
        let f = Mirror.frame(Data([1, 2, 3, 4, 5]))
        #expect(f.count == 9 && f.i32LE(at: 0) == 5)
    }

    @Test func configCaptureIsAnsweredWithTheEncodeSize() {
        let host = RecordingHost()
        let ctrl = MirrorControlChannel(host: host, clamp: { $0.clamped(to: StreamLimits()) })
        let s = FakeStream()
        ctrl.onOpen(s)
        ctrl.onData(s, Mirror.req(Mirror.reqConfigCapture, liveConfigCapture))
        #expect(host.configs.first?.width == 1280)
        let reply = s.written[0]
        #expect(reply.u16LE(at: 0) == 0x11)
        #expect(reply.i32LE(at: 8) == Mirror.h264)
        #expect(reply.u16LE(at: 12) == 1280 && reply.u16LE(at: 14) == 480)
    }

    @Test func versionHeartbeatAndUnknown() {
        let ctrl = MirrorControlChannel(host: RecordingHost())
        let s = FakeStream()
        ctrl.onData(s, Mirror.req(Mirror.reqGetVersion) + Mirror.req(Mirror.reqHeartbeat) + Mirror.req(0x99))
        #expect(s.written.map { $0.u16LE(at: 0) } == [0x31, 0x41, Mirror.rlyUnsupported])
        #expect(s.written[0].i32LE(at: 8) == 5002)
    }

    @Test func screenEventsBecomeTouchesAndKeys() {
        let host = RecordingHost()
        let ctrl = MirrorControlChannel(host: host)
        let s = FakeStream()
        let down = le([(2, 2), (100, 2), (200, 2), (0, 2), (0, 2)])
        let up = le([(1, 2), (101, 2), (201, 2), (0, 2), (0, 2)])
        let key = le([(4, 2), (0, 2), (0, 2), (0, 2), (Mirror.keyHome, 2)])
        ctrl.onData(s, Mirror.req(Mirror.reqScreenEvent, down) + Mirror.req(Mirror.reqScreenEvent, up) + Mirror.req(Mirror.reqScreenEvent, key))
        #expect(host.touches.map(\.0) == [.down, .up])
        #expect(host.touches[0].1 == 100 && host.touches[0].2 == 200)
        #expect(host.keys == [Mirror.keyHome])
        #expect(s.written.isEmpty)
    }

    @Test func dataNextIsAFrameRequest() {
        let host = RecordingHost()
        let data = MirrorDataChannel(host: host)
        let s = FakeStream()
        data.onOpen(s)
        data.onData(s, Mirror.req(Mirror.reqDataNext) + Mirror.req(Mirror.reqDataNext).prefix(4))
        #expect(host.requests == 1)
        data.onData(s, Mirror.req(Mirror.reqDataNext).suffix(4))
        #expect(host.requests == 2)
    }
}

@Suite struct HelloAndNetworkTests {
    @Test func helloPacketMatchesAndroid() {
        let p = CarHello.packet()
        let body = "{\"phoneType\":\"Android\",\"packageName\":\"net.easyconn.carman.wws\"}"
        #expect(p.count == 16 + body.utf8.count)
        #expect(p.u32LE(at: 0) == CarHello.request)
        #expect(p.u32LE(at: 8) == CarHello.request ^ UInt32(p.count))
        #expect(String(data: p.sub(16, p.count - 16), encoding: .utf8) == body)
        #expect(CarHello.answerCommand(Pxc.head(CarHello.answer)) == CarHello.answer)
        #expect(CarHello.answerCommand(Data(count: 8)) == nil)
    }

    @Test func privateAddresses() {
        #expect(CarListener.isPrivateIPv4("172.20.10.2"))
        #expect(CarListener.isPrivateIPv4("192.168.1.5"))
        #expect(CarListener.isPrivateIPv4("10.0.0.1"))
        #expect(!CarListener.isPrivateIPv4("172.32.0.1"))
        #expect(!CarListener.isPrivateIPv4("8.8.8.8"))
        #expect(!CarListener.isPrivateIPv4("127.0.0.1"))
    }

    @Test func iphoneHotspotSweepsItsSlash28() {
        let hosts = CarFinder.hostsToScan(.init(iface: "bridge100", address: "172.20.10.1", netmask: "255.255.255.240"))
        #expect(hosts.count == 13, ".1 is us and .15 is broadcast")
        #expect(hosts.first == "172.20.10.2" && hosts.last == "172.20.10.14")
    }

    @Test func wideNetworksAreCappedAtSlash24() {
        let hosts = CarFinder.hostsToScan(.init(iface: "en0", address: "10.1.2.3", netmask: "255.255.0.0"))
        #expect(hosts.count == 253)
        #expect(!hosts.contains("10.1.2.3"))
    }

    @Test func avccBecomesAnnexB() {
        let avcc = Data([0, 0, 0, 2, 0x67, 0x42, 0, 0, 0, 1, 0x68])
        #expect(FrameEncoder.avccToAnnexB(avcc) == Data([0, 0, 0, 1, 0x67, 0x42, 0, 0, 0, 1, 0x68]))
        #expect(FrameEncoder.avccToAnnexB(Data([0, 0, 0, 9, 1])) == nil)
    }
}

@Suite struct VideoTests {
    @Test func patternEncodesToAKeyframeWithParameterSets() async throws {
        let pattern = try #require(TestPattern(width: 640, height: 240))
        let lock = NSLock()
        var outputs: [(Data, Bool, Bool)] = []
        let encoder = try #require(FrameEncoder(width: 640, height: 240, fps: 30, bitRate: 1_000_000) { d, c, k in
            lock.lock(); outputs.append((d, c, k)); lock.unlock()
        })
        for _ in 0..<5 {
            encoder.encode(try #require(pattern.render()))
        }
        encoder.invalidate()
        lock.lock(); defer { lock.unlock() }
        let config = try #require(outputs.first)
        #expect(config.1, "SPS/PPS come first")
        #expect(config.0.prefix(4) == FrameEncoder.startCode)
        #expect(config.0[4] & 0x1F == 7, "first NAL is an SPS")
        let firstFrame = try #require(outputs.first { !$0.1 })
        #expect(firstFrame.2, "the first frame is a keyframe")
        #expect(outputs.filter { !$0.1 }.count == 5)
    }
}
