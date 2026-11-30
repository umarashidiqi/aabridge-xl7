// swift-tools-version:6.0
import PackageDescription

// The car link (CarbitLink protocol, H.264 encoder, test pattern) lives in BridgeDriveCore so it
// builds and is tested on a Mac with `swift test`, and runs against tools/fake_head_unit.py through
// `swift run bridgedrive-sim`, without Xcode. The iOS app (App/, project.yml) only adds the UI.
let package = Package(
    name: "BridgeDrive",
    platforms: [.iOS(.v16), .macOS(.v13)],
    products: [
        .library(name: "BridgeDriveCore", targets: ["BridgeDriveCore"]),
    ],
    targets: [
        .target(name: "BridgeDriveCore"),
        .executableTarget(name: "bridgedrive-sim", dependencies: ["BridgeDriveCore"]),
        .testTarget(name: "BridgeDriveCoreTests", dependencies: ["BridgeDriveCore"]),
    ],
    swiftLanguageModes: [.v5]
)
