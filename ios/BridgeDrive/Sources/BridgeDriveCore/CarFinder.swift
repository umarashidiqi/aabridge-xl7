import Foundation
import Network
#if canImport(Darwin)
import Darwin
#endif

/// Finds the car on the iPhone's hotspot and asks it to connect back. Port of wireless/HotspotDiscovery.kt.
///
/// The car is a DHCP client of ours (172.20.10.x on an iPhone hotspot), and iOS lists no hotspot
/// clients, so: ask mDNS for CarbitLink's `_EasyConn._tcp` first, then sweep our own subnet for the
/// ports a phone-link client listens on, then send the hello there.
public final class CarFinder: @unchecked Sendable {
    public struct LocalNetwork: Equatable, Sendable {
        public let iface: String
        public let address: String
        public let netmask: String
    }

    public struct Endpoint: Equatable, Sendable {
        public let host: String
        public let port: UInt16
    }

    private let log = Logger("finder")
    private let mdnsTimeout: TimeInterval = 3
    private let connectTimeoutMs = 300

    public init() {}

    /// mDNS, then the sweep, then the hello. Blocking; call off the main thread. Returns the car's
    /// endpoint once it has been greeted, or nil.
    public func findAndGreet(cancelled: () -> Bool) -> Endpoint? {
        let networks = Self.localNetworks()
        if networks.isEmpty {
            log("no private IPv4 interface -- is Personal Hotspot on?")
            return nil
        }
        networks.forEach { log("local \($0.iface) \($0.address)/\($0.netmask)") }

        var target = cancelled() ? nil : mdnsLookup()
        if let target { log("mDNS found the car at \(target.host):\(target.port)") }
        if target == nil {
            for network in networks where !cancelled() {
                target = sweep(network)
                if target != nil { break }
            }
        }
        guard let target, !cancelled() else {
            if !cancelled() { log("the car did not turn up -- keep its phone-link page open") }
            return nil
        }
        greet(target)
        return target
    }

    @discardableResult
    public func greet(_ target: Endpoint, phoneType: String = "Android") -> Bool {
        let reply = Self.exchange(host: target.host, port: target.port, send: CarHello.packet(phoneType: phoneType), timeoutMs: 3000)
        let what: String
        switch reply {
        case nil: what = "no connection"
        case let data? where data.isEmpty: what = "connected, no reply"
        case let data?: what = CarHello.answerCommand(data).map { "reply=0x\(hex8($0))" } ?? "short reply \(data.hexPreview)"
        }
        log("hello (\(phoneType)) to \(target.host):\(target.port) -> \(what)")
        return reply.flatMap(CarHello.answerCommand) == CarHello.answer
    }

    // MARK: mDNS

    private func mdnsLookup() -> Endpoint? {
        let done = DispatchSemaphore(value: 0)
        let queue = DispatchQueue(label: "bridgedrive.mdns")
        var found: Endpoint?
        let lock = NSLock()
        let browser = NWBrowser(for: .bonjour(type: "_EasyConn._tcp", domain: "local."), using: .tcp)
        var resolving: [NWConnection] = []

        browser.browseResultsChangedHandler = { [log] results, _ in
            for result in results {
                log("mDNS: \(result.endpoint)")
                // Connecting to the service endpoint resolves it; the path then holds address and port.
                let conn = NWConnection(to: result.endpoint, using: .tcp)
                conn.stateUpdateHandler = { state in
                    guard case .ready = state else { return }
                    if case .hostPort(let host, let port)? = conn.currentPath?.remoteEndpoint,
                       let address = CarListener.host(of: .hostPort(host: host, port: port)) {
                        lock.lock()
                        if found == nil { found = Endpoint(host: address, port: port.rawValue); done.signal() }
                        lock.unlock()
                    }
                    conn.cancel()
                }
                resolving.append(conn)
                conn.start(queue: queue)
            }
        }
        browser.stateUpdateHandler = { [log] state in
            if case .failed(let e) = state { log("mDNS failed: \(e)"); done.signal() }
            if case .waiting(let e) = state { log("mDNS waiting: \(e) (Local Network permission?)") }
        }
        browser.start(queue: queue)
        _ = done.wait(timeout: .now() + mdnsTimeout)
        browser.cancel()
        queue.sync { resolving.forEach { $0.cancel() } }
        lock.lock(); defer { lock.unlock() }
        if found == nil { log("mDNS: no _EasyConn._tcp within \(Int(mdnsTimeout))s") }
        return found
    }

    // MARK: sweep

    /// Every host in [network], capped at a /24 window, minus our own address.
    public static func hostsToScan(_ network: LocalNetwork) -> [String] {
        guard let ip = ipv4(network.address), let mask = ipv4(network.netmask) else { return [] }
        let window = max(mask, 0xFFFF_FF00)
        let base = ip & window
        let count = Int(~window)
        guard count >= 2 else { return [] }
        return (1..<count).map { base | UInt32($0) }.filter { $0 != ip }.map(dotted)
    }

    private func sweep(_ network: LocalNetwork) -> Endpoint? {
        let hosts = Self.hostsToScan(network)
        let started = Date()
        let lock = NSLock()
        var answers: [Endpoint] = []
        DispatchQueue.concurrentPerform(iterations: hosts.count) { i in
            for port in CarHello.helloPorts where Self.isOpen(host: hosts[i], port: port, timeoutMs: connectTimeoutMs) {
                lock.lock(); answers.append(Endpoint(host: hosts[i], port: port)); lock.unlock()
                break
            }
        }
        let ms = Int(Date().timeIntervalSince(started) * 1000)
        log("sweep \(network.iface)/\(network.address): \(hosts.count) hosts, \(answers.count) answered in \(ms)ms")
        // The port order is a preference, so pick by it rather than by who answered first.
        return answers.min { a, b in
            (CarHello.helloPorts.firstIndex(of: a.port) ?? 99) < (CarHello.helloPorts.firstIndex(of: b.port) ?? 99)
        }
    }

    // MARK: interfaces

    /// Interfaces a car never appears on: loopback, cellular, VPN and Apple's peer-to-peer links.
    private static let excludedPrefixes = ["lo", "pdp_ip", "utun", "ipsec", "awdl", "llw", "anpi", "ap1"]

    /// Private IPv4 addresses we hold, the hotspot bridge (`bridge100`) first.
    public static func localNetworks() -> [LocalNetwork] {
        var out: [LocalNetwork] = []
        var list: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&list) == 0, let first = list else { return [] }
        defer { freeifaddrs(list) }
        for ptr in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let ifa = ptr.pointee
            guard let addr = ifa.ifa_addr, addr.pointee.sa_family == UInt8(AF_INET), let mask = ifa.ifa_netmask else { continue }
            let name = String(cString: ifa.ifa_name)
            if excludedPrefixes.contains(where: name.hasPrefix) { continue }
            let address = sockaddrString(addr), netmask = sockaddrString(mask)
            guard CarListener.isPrivateIPv4(address) else { continue }
            out.append(LocalNetwork(iface: name, address: address, netmask: netmask))
        }
        return out.sorted { a, b in a.iface.hasPrefix("bridge") && !b.iface.hasPrefix("bridge") }
    }

    private static func sockaddrString(_ sa: UnsafeMutablePointer<sockaddr>) -> String {
        sa.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { sin in
            var a = sin.pointee.sin_addr
            var buf = [CChar](repeating: 0, count: Int(INET_ADDRSTRLEN))
            inet_ntop(AF_INET, &a, &buf, socklen_t(INET_ADDRSTRLEN))
            return String(cString: buf)
        }
    }

    static func ipv4(_ s: String) -> UInt32? {
        let p = s.split(separator: ".").compactMap { UInt32($0) }
        guard p.count == 4, p.allSatisfy({ $0 < 256 }) else { return nil }
        return p[0] << 24 | p[1] << 16 | p[2] << 8 | p[3]
    }

    static func dotted(_ v: UInt32) -> String { "\(v >> 24).\(v >> 16 & 255).\(v >> 8 & 255).\(v & 255)" }

    // MARK: POSIX sockets (simple, bounded, and the same on iOS and the Mac)

    private static func connect(host: String, port: UInt16, timeoutMs: Int) -> Int32? {
        let fd = socket(AF_INET, SOCK_STREAM, 0)
        guard fd >= 0 else { return nil }
        var one: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &one, socklen_t(MemoryLayout<Int32>.size))
        let flags = fcntl(fd, F_GETFL, 0)
        _ = fcntl(fd, F_SETFL, flags | O_NONBLOCK)
        var sin = sockaddr_in()
        sin.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        sin.sin_family = sa_family_t(AF_INET)
        sin.sin_port = port.bigEndian
        guard inet_pton(AF_INET, host, &sin.sin_addr) == 1 else { close(fd); return nil }
        let rc = withUnsafePointer(to: &sin) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { Darwin.connect(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
        }
        if rc != 0 {
            guard errno == EINPROGRESS else { close(fd); return nil }
            var pfd = pollfd(fd: fd, events: Int16(POLLOUT), revents: 0)
            var err: Int32 = 0
            var len = socklen_t(MemoryLayout<Int32>.size)
            guard poll(&pfd, 1, Int32(timeoutMs)) == 1,
                  getsockopt(fd, SOL_SOCKET, SO_ERROR, &err, &len) == 0, err == 0 else { close(fd); return nil }
        }
        _ = fcntl(fd, F_SETFL, flags)
        return fd
    }

    static func isOpen(host: String, port: UInt16, timeoutMs: Int) -> Bool {
        guard let fd = connect(host: host, port: port, timeoutMs: timeoutMs) else { return false }
        close(fd)
        return true
    }

    /// Sends [send] and returns whatever arrives within 5 s: nil if the connection failed,
    /// empty if the car accepted but said nothing.
    static func exchange(host: String, port: UInt16, send: Data, timeoutMs: Int) -> Data? {
        guard let fd = connect(host: host, port: port, timeoutMs: timeoutMs) else { return nil }
        defer { close(fd) }
        let sent = send.withUnsafeBytes { Darwin.send(fd, $0.baseAddress, send.count, 0) }
        guard sent == send.count else { return nil }
        var pfd = pollfd(fd: fd, events: Int16(POLLIN), revents: 0)
        guard poll(&pfd, 1, 5000) == 1 else { return Data() }
        var buf = [UInt8](repeating: 0, count: 4096)
        let n = recv(fd, &buf, buf.count, 0)
        return n > 0 ? Data(buf[0..<n]) : Data()
    }
}
