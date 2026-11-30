import BridgeDriveCore
import SwiftUI
import UIKit

@main
struct BridgeDriveApp: App {
    @StateObject private var model = SessionModel()

    var body: some Scene {
        WindowGroup {
            ContentView(model: model)
        }
    }
}

/// Owns the car session and what the screen shows about it.
@MainActor
final class SessionModel: ObservableObject {
    @Published var status: SessionStatus = .stopped("not started")
    @Published var lines: [String] = []
    @Published var running = false
    /// The head unit's phone-link page only names Android, so that is what we answer as by default.
    /// Off tries "ios" instead: one of the things a drive log has to settle.
    @Published var answerAsAndroid = true

    private var session: CarSession?

    init() {
        // Both callbacks already arrive on the main queue; the Task only tells the compiler so.
        Log.shared.onLine = { [weak self] line in
            Task { @MainActor in
                guard let self else { return }
                self.lines.append(line)
                if self.lines.count > 400 { self.lines.removeFirst(self.lines.count - 400) }
            }
        }
    }

    var logURL: URL { Log.shared.fileURL }

    func start() {
        guard !running else { return }
        lines = []
        Log.shared.startNewFile()
        let device = UIDevice.current
        let id = device.identifierForVendor?.uuidString.prefix(8) ?? "0000"
        let identity = PhoneIdentity(
            uuid: "bridgedrive-\(id)", brand: "Apple", model: device.model,
            os: answerAsAndroid ? "android" : "ios",
            osVersion: answerAsAndroid ? "29" : device.systemVersion)
        Log.shared.log("app", "start: \(device.model) iOS \(device.systemVersion), answering as \(identity.os)")
        let session = CarSession(options: .init(identity: identity))
        session.onStatus = { [weak self] status in
            Task { @MainActor in
                guard let self else { return }
                self.status = status
                if case .stopped = status {
                    self.running = false
                    UIApplication.shared.isIdleTimerDisabled = false
                }
            }
        }
        self.session = session
        running = true
        // The phone has to stay awake and in front: iOS stops the encoder in the background.
        UIApplication.shared.isIdleTimerDisabled = true
        session.start()
    }

    func stop() {
        session?.stop()
    }
}
