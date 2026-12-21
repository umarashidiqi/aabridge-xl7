# CarbitLink Protocol Notes

Consolidated, evidence-sourced notes on how a CarbitLink dongle (and the
real `net.easyconn` head-unit app) talk to a phone. CarAALink impersonates
the **head unit** side of this protocol so a phone plugs straight into the
dongle (and eventually the car's own head unit) without the dongle's own
phone-side software.

Every fact below cites where it came from. Nothing here is guessed -- if
we don't have a source, it's marked `UNKNOWN`. See `CLAUDE.md` for why
that rule exists.

## Sources

- **Our own code / real captures**: CarAALink's own `AdbTransport.kt`,
  `CarSession.kt`, and real logcat captures taken from a phone running
  CarAALink talking to a real CarbitLink dongle (`CarbitDriverOversea`).
- **`net.easyconn` decompile**: `EasyConnection.apk`, pulled directly off
  a real Jancar/AutoChips head unit (2026-11-04/05), decompiled with
  `jadx`. This is CarbitLink's *own* real head-unit app -- the thing
  CarAALink is reimplementing. Package `net.easyconn.ecsdk` holds its
  public SDK type system (`ECTypes.java`); these are the IVI app's own
  internal API enums, not necessarily the literal over-the-wire byte
  values (those are confirmed separately, from real captures).
- **Head-unit logcat** (`Reverse engineering Claude/*.txt`): logcat/shell
  dumps captured on that same real head unit while it was actually
  mirroring, over both USB-AOA and `EC_TRANSPORT_ANDROID_WIFI`.
- **BLECarbitlink** (`docs/protocol.md` in that external repo, GPL-3.0):
  cross-checked for the generic ADB-over-AOA transport layer. Facts
  paraphrased here, not copied.

## Layer 1: USB transport (AOA)

The dongle enumerates as an Android Open Accessory device
(`manufacturer=Carbit`, `model=CarbitDriverOversea`). CarAALink talks to
it the same way a real phone would:

- Standard AOA handshake, then a **zero-kick**: the host writes an empty
  packet to bulk-OUT before the device will send `CNXN`. Confirmed
  required in practice (`AdbTransport.kt`'s zero-kick-then-wait loop);
  matches BLECarbitlink's documented behavior for the same dongle family.
- After `CNXN`, this is the standard ADB stream protocol: `OPEN`/`OKAY`/
  `WRTE`/`CLSE`, 24-byte headers (`command/arg0/arg1/data_length/
  data_check/magic`), `maxData` negotiated from the `CNXN` payload.
  CarAALink's own implementation already matches BLECarbitlink's
  documented header/checksum facts -- no mismatch found when compared
  directly.
- Real capture: `CNXN from head unit v=0x1000000 maxdata=16384
  'host::tX9U '`. EIO (`write failed: EIO` / `ENODEV`) on this transport
  is a real, recurring, *unresolved* instability -- confirmed independent
  of app-side encoder choice (toggled hardware vs software H.264, same
  EIO behavior either way). Not yet root-caused.

## Layer 2: ADB streams used

Once `CNXN` completes, CarbitLink opens several `OPEN` streams over that
same AOA connection, each a distinct logical channel (confirmed from a
real capture):

| Stream (destination) | Purpose |
|---|---|
| `tcp:10922` (×2 opens) | Control/handshake JSON (PXC) + a second control channel |
| `tcp:10921` | `MIRROR ctrl` -- binary control messages for the Mirror channel |
| `tcp:10920` | `MIRROR` data stream -- the actual encoded video, opened once Mirror is approved |

(Port numbers are real, taken from our own capture; CarbitLink may use
others in other configurations -- not verified beyond what we've seen.)

## Layer 3: PXC control channel (JSON)

Over the `tcp:10922` streams, CarbitLink (dongle) and CarAALink (acting
as head unit) exchange small framed JSON payloads. Real examples from a
capture, each prefixed with a message code (`0xXXXXXXXX`) we have not
fully enumerated:

```
0x00010000  PXC channel open
0x00010010  C2P {"HUID":"...", "HUName":"Android_6f01", "bluetoothPolicy":0,
             "btAddress":"", "btName":"", "btPin":"", "carBrand":"...",
             "carConfig":"...", "channel":"37204", "currentHUTime":...}
0x00010690  C2P {"usbSpeed":2048,"wifiSpeed":0}
0x000103A0  C2P {"port":11021,"pwd":"...","userName":"carbit_ec_ftp_ota"}
             -- an FTP-ish credential exchange; purpose beyond that UNKNOWN
0x000103E0  C2P {"client_set":"easy_conn","sn":"..."}
0x00010020  C2P {"autoChangeToBT":true,"music":false,"talkie":false,
             "tts":false,"vr":false}
0x00010040  C2P {"maxNaviIcon":57,"supportFunction":0}
0x00010370  C2P {"key":"content","value":"<long opaque blob>"}
             -- looks encrypted/obfuscated, not JSON; purpose UNKNOWN
0x00010400  C2P {"address":"","name":"","pin":""}       -- Bluetooth info
0x00010450  C2P (empty body)
0x00010460  C2P {"bluetooth":4130}
```

These field names line up with `net.easyconn.ecsdk.ECTypes` (decompiled):
`ECCarDescription` has `carBrand`/`carModel`/`carConfig`/`btName`/
`btAddress`/`btPin`/`dpi`; `ECBTServiceTransportType`, `ECCarStatusType`
etc. match the shapes above. The exact numeric message codes are
confirmed from our own capture; which SDK call produces which code is
**not** independently confirmed against the decompile (we matched by
field shape, not by tracing the dispatch code) -- treat that mapping as
likely, not proven.

## Layer 4: Mirror video channel

### Negotiation

The dongle sends a `MIRROR ctrl 0x0010` binary message, then a
`CONFIG_CAPTURE` describing what it wants, e.g. (real capture):

```
CaptureConfig(width=1920, height=720, wantFps=0, wantEncoder=2,
              bitRate=4194304, orientation=1, displayId=0,
              supportExtendProtocol=0)
```

- `wantFps=0` means **pull mode**: the car blocks on a frame-request
  call instead of us pushing frames on a timer. (`wantFps>0` would be
  push mode -- CarAALink supports both; real captures so far are all
  pull mode.)
- `wantEncoder` is presumably `ECVideoType` from the decompile
  (`H264=0, MPEG4=1, JPEG=2, MAX=3`) but **`wantEncoder=2` doesn't match
  `EC_VIDEO_TYPE_JPEG`'s value 2** in every capture we have, and the
  stream is H.264 either way -- so `wantEncoder` is likely a different
  enum (possibly a HW/SW encoder selector rather than codec type).
  **UNKNOWN**, not confirmed.
- `CONFIG_CAPTURE` can be resent mid-session with no actual change
  (confirmed from a real log, ~9s apart, nothing touched on either end)
  -- CarAALink must not rebuild the encoder/surface on a no-op repeat of
  this message, or it stomps the live buffer queue and looks like a
  glitch (this was a real, fixed bug).
- CarAALink replies by opening the Mirror data stream and sending codec
  config (SPS/PPS) immediately before the first real frame.

### Pull-mode frame delivery

Once the data stream is open, the car issues frame-request calls that
**block until a frame is available** -- it does not poll with "none yet"
responses (confirmed from the existing pull-queue design and matches the
observed request/response pairing in every real capture).

**Measured pull cadence** (real capture, 2026-11-06, ~134s session):
frame requests arrived at **~75-79/s**, dramatically faster than any
reasonable on-screen content rate. Over that session: `requests=9899
sent=9899 encoded=4373` -- every request got answered, but **more than
half of everything sent was a repeat of already-sent data**, not a fresh
encode, because the encoder was targeting 30fps while the car pulled far
faster than that. This is the measured, log-confirmed mechanism behind
the "TV lag / repeats motion" symptom -- not a corruption bug, a pacing
mismatch. Whether the *real* phone-side CarbitLink app also pulls at
this rate, or whether a real phone's encoder simply runs faster and
rarely needs the repeat path, is **UNKNOWN** -- we don't have a capture
of the real phone app's own encode cadence to compare against.

### Starvation fallback

If the encoder has nothing queued when a request comes in, CarAALink
waits up to 80ms before falling back to resending the most recently sent
frame, so the car never times out waiting (`CarSession.kt`,
`scheduleStarvationCheck`). This is **our own design**, not a documented
CarbitLink requirement -- we don't have confirmation of what timeout, if
any, the real protocol actually enforces before this is needed.

## Layer 5: Touch / input (not yet mapped to CarbitLink Mirror)

The decompile confirms `net.easyconn`'s own touch model:

```
ECTouchEventType: EC_TOUCH_UP(0), EC_TOUCH_DOWN(1), EC_TOUCH_MOVE(2)
ECTouchMode:      EC_TOUCH_MODE_SINGLE_TOUCH(0), EC_TOUCH_MODE_MULTI_TOUCH(1),
                  EC_TOUCH_MODE_NOT_SUPPORT_TOUCH(2)
ECTouchEventData: { pointX, pointY, slot }
```

CarAALink's own Mirror touch handling exists (see `CarSession.kt`) but
has **not** been cross-checked against these decompiled shapes in this
pass -- flagged as a follow-up, not done here.

## Layer 6: Transport enum (confirms Layer 1/2 choice)

```
ECTransportType: EC_TRANSPORT_ANDROID_USB_ADB(0), EC_TRANSPORT_ANDORID_USB_AOA(1),
                 EC_TRANSPORT_ANDROID_WIFI(2), EC_TRANSPORT_IOS_USB_EAP(3),
                 EC_TRANSPORT_IOS_USB_MUX(4), EC_TRANSPORT_IOS_USB_AIRPLAY(5),
                 EC_TRANSPORT_IOS_WIFI_APP(6), EC_TRANSPORT_IOS_WIFI_AIRPLAY(7)
```

CarAALink only implements the Android USB-AOA path (value `1`). A real
head-unit capture over `EC_TRANSPORT_ANDROID_WIFI` (value `2`) was also
observed (`Logcat car carbitlink wireless.txt`) -- a completely separate
transport (mDNS/`_EasyConn._tcp.local.` discovery, TCP sockets), **not**
relevant to CarAALink's USB-AOA implementation and not analyzed further.

## What's still genuinely unknown

- The dispatch table mapping each PXC message code (`0x000103xx` etc.) to
  a named SDK call -- we matched by JSON shape, not by tracing code.
- What `wantEncoder` in `CONFIG_CAPTURE` actually selects.
- Whether the real phone-side CarbitLink app's Mirror encoder runs at a
  pull-matching frame rate, or relies on the same starvation-style
  repeat behavior we do.
- The exact structure of the `0x00010370` "content"/"value" blob -- looks
  encrypted, not inspected further.
- Audio channel framing (not captured/analyzed this pass).

Do not fill these in from guesswork -- update this file only from a new
capture or decompile finding, same rule as everywhere else in this repo.

## Observed: Suzuki XL7 (2026-11-30)

From live logs on one car, not from decompiled code.

- Head unit `HM5608A_634A` (OS 0.19, 2020-04-09; APP 00.24.220827), MediaTek. CarbitLink
  `HYTY47[9947].6.8`, `HUName` `Carbit-36d1`, `carBrand` `test-car-brand`, Bluetooth name `SUZUKI AVX`.
- Joins a phone hotspot (Android `wlan1`, 192.168.43.x and 192.168.126.x), announces
  `_EasyConn._tcp` on 10931, answers the hello with `0x70000011` and connects back to 10922, 10921 and
  10920 within about 100 ms. The first one or two hellos after it joins can get no connection.
- After the engine is switched off mid-session (phone not disconnected first; the phone sees
  `No route to host` on 10922), the next start often advertises `_EasyConn._tcp` on 10930, accepts the
  hello's connection and never answers -- for up to 15 minutes in the logs of 2026-12-17..21 (116 silent
  hellos on 10930, 1 on 10931). The one hello that reached 10931 in that state was answered at once, so
  the phone now tries the other hello port when the advertised one is silent. Hypothesis until a drive
  log shows 10930 silent followed by 10931 answering.
- `CONFIG_CAPTURE`: 1024×600, encoder 2 (H.264), 4 194 304 bps, fps 0, orientation 1, no extended
  protocol. 600 is not a multiple of 16, so the stream is 1024×592.
- Android Auto 18.1 on Android 10 refuses to run ("This phone no longer supports Android Auto");
  18.x needs API 32 or newer. On Android 15 the first connection goes through Android Auto's
  preflight on the phone: it needs the phone unlocked, the Welcome screen accepted and notification
  access granted. A car once declined there stays on Android Auto's rejected list
  (`CarInfo authorization: REJECTED`) until "Forget all cars".

## Steering-wheel buttons (from CarbitLink-EasyConnection 6.6.2, net.easyconn.carman.wws)

Facts read from the phone app, for interoperability:

- `0x00010020` C2P is `ECP_C2P_ENABLE_DOWNLOAD_PHONE_AUDIO` (`{"tts","vr","talkie","music","autoChangeToBT"}`):
  the head unit says which phone audio it would take over the link. Not a button message.
- `0x00010350` C2P is `ECP_C2P_SEND_BTN_EVENT_TO_PHONE`, body `{"code": <key>, "type": 2|4}`
  (2 = down, 4 = up). The XL7 never sent it to us.
- `0x00020210` P2C is `ECP_P2C_ACQUIRE_BT_A2DP`, body `{"sendPlayEvent": <music playing>}`. The phone
  app sends it whenever music starts (and in split-mirror mode), only while Bluetooth A2DP is
  connected. It asks the head unit to take its audio from the phone's Bluetooth.
- Observed on the XL7: with only Bluetooth and its own BT Music app, the steering-wheel buttons
  reach the phone over AVRCP; with the CarbitLink mirror up and no `ACQUIRE_BT_A2DP`, they reach
  neither AVRCP nor the link.
- Observed on the XL7 (2026-12-02, AA Bridge 1.13 test build): with `ACQUIRE_BT_A2DP {"sendPlayEvent":true}`
  sent and acknowledged (`0x00020211`), the steering-wheel buttons still reached neither the link (no
  `0x00010350`) nor AVRCP (Uji tombol setir held the media session and saw nothing). The car reported
  `0x00010460 {"bluetooth":4129}` during that session.

### Bluetooth handshake (from EasyConnection 6.6.2 dexdump, `net.easyconn.carman.ec.b`)

- `0x00010460` C2P is `ECP_C2P_CAR_INFO` (`reversing`, `bluetooth`, `drivingMode`). For `bluetooth`,
  `4130` (`0x1022`) makes the phone app run its "Bluetooth connected" path and `4131` (`0x1023`) its
  disconnected path. `4129` (`0x1021`) is not acted on by that handler. Earlier XL7 captures showed `4130`.
- `0x00010390` C2P is `ECP_C2P_BLUETOOTH_CONNECTED`, body `{"carBtName","carBtMac","phoneBtName","phoneBtMac"}`.
  With a `carBtMac`, the phone checks whether its A2DP/headset profile is connected to that MAC.
- `0x00020430` P2C is `ECP_P2C_NOTIFY_FUNCTION_STATE`, body `{"state": <int>, "phoneBtMac": <string>}`, the
  phone's answer to that check: `4096` no Bluetooth permission, `4097` Bluetooth off, `4098` not
  connected to the car's MAC, `4099` connected to it.
- `0x00010400` C2P is `ECP_C2P_CAR_BLUETOOTH_INFO` (`name`, `address`, `pin`); `0x00010470` C2P is
  `ECP_C2P_CAR_SUPPORT_CMDS`. The XL7 sends `0x00010400` with all three empty and its CLIENT_INFO has
  `btAddress: ""`, so it never gives the phone a MAC to match.
- The phone's CLIENT_INFO reply carries `bluetoothName` (the phone's Bluetooth adapter name), and echoes
  the car's `supportFunction` and `supportFunctionEx` (the latter masked with `0xffbfffdf`), plus `package`,
  `versionCode`, `pubkey`, `encryptedHUID` and others. The XL7 sends `supportFunction: 0` and no
  `supportFunctionEx`.
- Observed on the XL7 (2026-12-02): the official EasyConnection 6.6.2 app cannot change tracks from the
  steering wheel either. With head unit CarbitLink `HYTY47[9947].6.8`, the steering-wheel media buttons do
  not reach the phone while CarbitLink is in use, whichever phone app is on the other end. Treat this as a
  head unit limitation, not something a phone-side message unlocks.
- Observed on the XL7 (2026-12-13, AA Bridge `features-1.20` debug build, Uji tombol setir open): with the
  mirror on screen, no steering-wheel button reached the phone, neither as `0x00010350` nor over AVRCP.
  With the head unit switched to its BT Music app, NEXT, PREVIOUS, PLAY and PAUSE all arrived over AVRCP.
  The switch itself made the head unit send one PLAY_PAUSE over AVRCP, so a lone pause right after
  pressing Home is the head unit, not a button.
- Observed on the XL7 (2026-12-18, `car-apps` test build, mode without Android Auto: Spotify and YouTube on
  the car's virtual display): the same. Over a whole session no `0x00010350` and no mirror key event; Uji
  tombol setir, open for a minute while NEXT, PREVIOUS and volume were pressed, saw one `PAUSE` over AVRCP
  only, and Spotify did not change songs. Android Auto mode the same. With the head unit's BT Music source,
  NEXT and PREVIOUS work. The driver's controls in this mode are the on-screen previous/play/next on the
  dashboard's now-playing card.
- `0x00010460` C2P `{"runStatus": 4177}` arrives when the head unit puts CarbitLink in the background
  (Home, BT Music) and `{"runStatus": 4176}` when CarbitLink is in front again; the mirror data stream
  closes and reopens with it. AA Bridge only logs these.
