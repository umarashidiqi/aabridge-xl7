import BridgeDriveCore
import Foundation

// Runs the phone side of the link on this Mac, so tools/fake_head_unit.py (or a real head unit on
// the same network) can connect to it. No discovery: the fake head unit dials 127.0.0.1 itself.
//
//   swift run bridgedrive-sim [seconds]

let seconds = CommandLine.arguments.dropFirst().first.flatMap(Double.init) ?? 30
Log.shared.echoToStdout = true
Log.shared.startNewFile()

var options = CarSession.Options(identity: PhoneIdentity(uuid: "bridgedrive-sim", model: "Mac"))
options.discover = false
options.allowLoopback = true
let session = CarSession(options: options)
session.onStatus = { print("STATUS \($0)") }
session.start()

DispatchQueue.main.asyncAfter(deadline: .now() + seconds) {
    session.stop("simulator time is up")
    DispatchQueue.main.asyncAfter(deadline: .now() + 1) { exit(0) }
}
dispatchMain()
