# Bridge Drive (iPhone, phase 1 prototype)

An iPhone app that draws its own screen and sends it to a CarbitLink head unit, using the same
protocol AA Bridge speaks (see `docs/CarbitLink-Protocol.md`). Android Auto and CarPlay cannot be
bridged from an iPhone, so the car screen shows the app's own UI. Phase 1 shows only a test pattern:
colour bars, a running clock, a moving block, and a red dot wherever the car screen is touched.
That proves picture, motion and touch over the real link before any dashboard is built.

Target car so far: Suzuki XL7, CarbitLink `HYTY47[9947].6.8`, head unit `HM5608A_634A`. It joins
the iPhone's Personal Hotspot.

## Layout

| Path | What | Ported from |
|---|---|---|
| `Sources/BridgeDriveCore/PxcChannel.swift` | PXC control, tcp:10922 | `link/PxcChannel.kt` |
| `Sources/BridgeDriveCore/MirrorChannels.swift` | Mirror control and data, tcp:10921/10920 | `link/MirrorChannels.kt` |
| `Sources/BridgeDriveCore/CarListener.swift` | The three TCP ports, LAN peers only | `link/SocketTransport.kt` |
| `Sources/BridgeDriveCore/CarFinder.swift`, `CarHello.swift` | mDNS, hotspot sweep, "connect back" hello | `wireless/HotspotDiscovery.kt`, `wireless/CarHello.kt` |
| `Sources/BridgeDriveCore/CarSession.swift` | Pull-mode frame delivery | `link/CarSession.kt` |
| `Sources/BridgeDriveCore/FrameEncoder.swift` | VideoToolbox H.264 to Annex-B | `video/CarVideoEncoder.kt` |
| `Sources/BridgeDriveCore/TestPattern.swift` | The phase 1 car screen | new |
| `App/` | The SwiftUI app: start/stop, status, log, share log | new |

## On a Mac, without Xcode

```bash
# Unit tests. Command Line Tools ship Swift Testing outside the default search path.
F=/Library/Developer/CommandLineTools/Library/Developer/Frameworks
L=/Library/Developer/CommandLineTools/Library/Developer/usr/lib
swift test -Xswiftc -F -Xswiftc $F -Xlinker -F -Xlinker $F -Xlinker -rpath -Xlinker $F -Xlinker -rpath -Xlinker $L

# The whole link against a fake head unit: the phone side runs on the Mac.
swift build --product bridgedrive-sim
.build/debug/bridgedrive-sim 20 &
python3 tools/fake_head_unit.py --seconds 8 --out /tmp/car.h264   # prints PASS/FAIL per step
```

With Xcode installed, `swift test` works without the flags.

## On the iPhone

1. Install Xcode and sign in with your Apple ID (Xcode > Settings > Accounts). A free Apple ID works,
   but the app then has to be reinstalled every 7 days.
2. `brew install xcodegen && xcodegen generate`, then open `BridgeDrive.xcodeproj`.
3. Under Signing & Capabilities, choose your team. If the bundle id is taken, change
   `PRODUCT_BUNDLE_IDENTIFIER` in `project.yml`.
4. On the iPhone, turn on Settings > Privacy & Security > Developer Mode, plug the phone in, and run.
5. Allow Local Network access when asked. Without it the app can neither find the car nor be reached.

## In the car

1. Turn on Personal Hotspot, then join it from the car (Pengaturan > Jaringan).
2. Open CarbitLink's phone-link page on the car.
3. Tap Start in Bridge Drive and keep the app open with the screen on.
4. When the test pattern shows, touch the car screen: a red dot and `touch x,y` should follow your finger.
5. Whatever happens, tap Share log and keep the file. It is the only record of what the car did.

What the log tells you:

- `mDNS found the car` or `sweep ... 1 answered`: the car is on the hotspot.
- `hello ... -> reply=0x70000011`: the car agreed to connect back.
- `car connected to tcp:10922`: it did connect back. This is the go/no-go line.
- `head unit: Carbit-...`: CLIENT_INFO arrived. Then `CONFIG_CAPTURE`, `data stream open` and `frame sent`.
- `refused tcp:` means the peer was not on a private address. Nothing at all after the hello means
  the car ignored it. Try again with "Answer as an Android phone" switched off.
