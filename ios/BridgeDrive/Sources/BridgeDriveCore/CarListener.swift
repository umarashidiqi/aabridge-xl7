import Foundation
import Network

/// The car connects to plain TCP ports on the phone, with the same framing as AA Bridge's ADB
/// streams. Port of link/SocketTransport.kt on Network.framework.
///
/// Over the iPhone's hotspot the car simply dials the phone's address, so the only gate is the
/// peer address: private (LAN) addresses only, never mobile data or the internet.
public final class CarListener: @unchecked Sendable {
    public static let pxcPort: UInt16 = 10922
    public static let ports: [UInt16] = [pxcPort, 10921, 10920]

    private let log = Logger("listener")
    private let queue: DispatchQueue
    private let handlerFor: (UInt16) -> StreamHandler?
    private let onClosed: (String) -> Void
    /// The Mac simulator's fake head unit is on 127.0.0.1, which a car never is.
    private let allowLoopback: Bool

    private var listeners: [NWListener] = []
    private var streams: [Int: SocketStream] = [:]
    private var nextId = 1
    private var running = false

    public private(set) var bytesRead = 0
    public private(set) var bytesWritten = 0
    public private(set) var lastPeer: String?

    public init(queue: DispatchQueue, allowLoopback: Bool = false,
                handlerFor: @escaping (UInt16) -> StreamHandler?, onClosed: @escaping (String) -> Void) {
        self.queue = queue
        self.allowLoopback = allowLoopback
        self.handlerFor = handlerFor
        self.onClosed = onClosed
    }

    /// Call on [queue].
    public func start() {
        guard !running else { return }
        running = true
        for port in Self.ports {
            do {
                let params = NWParameters.tcp
                params.allowLocalEndpointReuse = true
                (params.defaultProtocolStack.transportProtocol as? NWProtocolTCP.Options)?.noDelay = true
                let listener = try NWListener(using: params, on: NWEndpoint.Port(rawValue: port)!)
                listener.stateUpdateHandler = { [weak self] state in
                    switch state {
                    case .ready: self?.log("listening on \(port)")
                    case .failed(let e): self?.log("listen on \(port) failed: \(e)")
                    default: break
                    }
                }
                listener.newConnectionHandler = { [weak self] conn in self?.accept(conn, port: port) }
                listener.start(queue: queue)
                listeners.append(listener)
            } catch {
                log("listen on \(port) failed: \(error)")
            }
        }
    }

    /// Call on [queue].
    public func stop(_ reason: String) {
        guard running else { return }
        running = false
        log("stopping: \(reason)")
        listeners.forEach { $0.cancel() }
        listeners = []
        streams.values.forEach { $0.close() }
        streams = [:]
        onClosed(reason)
    }

    private func accept(_ conn: NWConnection, port: UInt16) {
        let peer = Self.host(of: conn.endpoint)
        guard let peer, Self.isPrivateIPv4(peer) || (allowLoopback && peer == "127.0.0.1") else {
            log("refused tcp:\(port) from \(peer ?? "?")")
            conn.cancel()
            return
        }
        log("car connected to tcp:\(port) from \(peer)")
        lastPeer = peer
        guard let handler = handlerFor(port) else { conn.cancel(); return }
        let stream = SocketStream(id: nextId, connection: conn, owner: self)
        nextId += 1
        streams[stream.id] = stream
        conn.stateUpdateHandler = { [weak self, weak stream] state in
            guard let self, let stream else { return }
            switch state {
            case .ready:
                handler.onOpen(stream)
                self.receive(stream, handler, port)
            case .failed(let e):
                self.closed(stream, handler, port, "tcp:\(port) failed: \(e)")
            case .cancelled:
                self.closed(stream, handler, port, "car closed tcp:\(port)")
            default: break
            }
        }
        conn.start(queue: queue)
    }

    private func receive(_ stream: SocketStream, _ handler: StreamHandler, _ port: UInt16) {
        stream.connection.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { [weak self] data, _, done, error in
            guard let self else { return }
            if let data, !data.isEmpty {
                self.bytesRead += data.count
                if stream.reads < 2 { self.log("RX tcp:\(port) \(data.hexPreview)") }
                stream.reads += 1
                handler.onData(stream, data)
            }
            if done || error != nil {
                self.closed(stream, handler, port, error.map { "read failed on tcp:\(port): \($0)" } ?? "car closed tcp:\(port)")
            } else if !stream.isClosed {
                self.receive(stream, handler, port)
            }
        }
    }

    private func closed(_ stream: SocketStream, _ handler: StreamHandler, _ port: UInt16, _ reason: String) {
        guard streams.removeValue(forKey: stream.id) != nil else { return }
        log(reason)
        stream.close()
        handler.onClose(stream)
        // The car's control connection is the session: when it goes, everything goes.
        if port == Self.pxcPort { stop(reason) }
    }

    fileprivate func didWrite(_ n: Int) { bytesWritten += n }

    final class SocketStream: CarStream {
        let id: Int
        let connection: NWConnection
        private weak var owner: CarListener?
        fileprivate var reads = 0
        private(set) var isClosed = false
        /// Send times of writes still in flight, oldest first.
        private var inFlight: [DispatchTime] = []

        init(id: Int, connection: NWConnection, owner: CarListener) {
            self.id = id
            self.connection = connection
            self.owner = owner
        }

        func write(_ data: Data) {
            guard !isClosed else { return }
            inFlight.append(.now())
            connection.send(content: data, completion: .contentProcessed { [weak self] error in
                guard let self else { return }
                if !self.inFlight.isEmpty { self.inFlight.removeFirst() }
                if error == nil { self.owner?.didWrite(data.count) }
            })
        }

        func backlogAgeMs() -> Int {
            guard let first = inFlight.first else { return 0 }
            return Int((DispatchTime.now().uptimeNanoseconds - first.uptimeNanoseconds) / 1_000_000)
        }

        func close() {
            guard !isClosed else { return }
            isClosed = true
            connection.cancel()
        }
    }

    static func host(of endpoint: NWEndpoint) -> String? {
        guard case .hostPort(let host, _) = endpoint else { return nil }
        switch host {
        case .ipv4(let a): return a.debugDescription.split(separator: "%").first.map(String.init)
        case .ipv6(let a):
            // An IPv4 peer on a dual-stack socket shows up as ::ffff:a.b.c.d.
            let text = a.debugDescription.split(separator: "%").first.map(String.init) ?? ""
            return text.hasPrefix("::ffff:") ? String(text.dropFirst(7)) : text
        case .name(let n, _): return n
        @unknown default: return nil
        }
    }

    /// RFC 1918 IPv4 plus link-local: what a hotspot or car network hands out. Port of `isPrivateAddress`.
    public static func isPrivateIPv4(_ address: String) -> Bool {
        let parts = address.split(separator: ".").compactMap { Int($0) }
        guard parts.count == 4, parts.allSatisfy({ (0...255).contains($0) }) else { return false }
        switch (parts[0], parts[1]) {
        case (10, _): return true
        case (172, 16...31): return true
        case (192, 168): return true
        case (169, 254): return true
        default: return false
        }
    }
}
