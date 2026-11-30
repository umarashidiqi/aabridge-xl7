import Foundation

/// Session log: a file the driver can share after a drive, plus a live feed for the app's log screen.
/// Port of diagnostics/DiagnosticLogger.kt, kept to what a remote drive test needs.
public final class Log: @unchecked Sendable {
    public static let shared = Log()

    /// Called on the main queue for every new line.
    public var onLine: ((String) -> Void)?
    public private(set) var fileURL: URL
    public var echoToStdout = false

    private let queue = DispatchQueue(label: "bridgedrive.log")
    private let stamp: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "HH:mm:ss.SSS"
        f.locale = Locale(identifier: "en_US_POSIX")
        return f
    }()

    init() {
        let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        fileURL = dir.appendingPathComponent("bridgedrive-log.txt")
    }

    /// Starts a fresh file, so a shared log holds exactly one attempt.
    public func startNewFile() {
        queue.sync {
            try? Data().write(to: fileURL)
        }
    }

    public func log(_ tag: String, _ message: String) {
        let line = "\(stamp.string(from: Date())) [\(tag)] \(message)"
        queue.async { [fileURL] in
            if let handle = try? FileHandle(forWritingTo: fileURL) {
                handle.seekToEndOfFile()
                handle.write((line + "\n").data(using: .utf8)!)
                try? handle.close()
            } else {
                try? (line + "\n").data(using: .utf8)!.write(to: fileURL)
            }
        }
        if echoToStdout { print(line) }
        if let onLine {
            DispatchQueue.main.async { onLine(line) }
        }
    }
}

/// A logger bound to one tag, like `DiagnosticLogger(context, "car-session")`.
public struct Logger: Sendable {
    let tag: String
    public init(_ tag: String) { self.tag = tag }
    public func callAsFunction(_ message: String) { Log.shared.log(tag, message) }
}
