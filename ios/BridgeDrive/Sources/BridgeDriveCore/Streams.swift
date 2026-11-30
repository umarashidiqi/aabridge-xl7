import Foundation

/// One TCP connection the car opened to us. Port of `MirrorStream` in link/MirrorChannels.kt.
public protocol CarStream: AnyObject {
    var id: Int { get }
    var isClosed: Bool { get }
    func write(_ data: Data)
    /// Milliseconds the oldest unsent write has been waiting; 0 when nothing is queued.
    func backlogAgeMs() -> Int
}

/// Port of `AdbTransport.StreamHandler`. Every call arrives on the session's one serial queue,
/// so handlers see the same single-threaded order the Android transports give them.
public protocol StreamHandler: AnyObject {
    func onOpen(_ stream: CarStream)
    func onData(_ stream: CarStream, _ data: Data)
    func onClose(_ stream: CarStream)
}
