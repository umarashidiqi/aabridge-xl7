#!/usr/bin/env python3
"""Plays the car's side of CarbitLink against `swift run bridgedrive-sim` (or the app on a phone).

It does what a head unit does after the hello: opens the PXC control port (10922) twice, the
mirror control port (10921) and the mirror data port (10920), asks for a 1920x720 pull-mode stream,
taps the screen, pulls frames and writes them to an .h264 file you can play with ffplay.

    python3 tools/fake_head_unit.py [--host 127.0.0.1] [--seconds 8] [--out /tmp/car.h264]

Layouts are the ones in docs/CarbitLink-Protocol.md and app/src/main/kotlin/dev/caraalink/link/.
"""
import argparse
import json
import socket
import struct
import sys
import threading
import time


def pxc(cmd, body=b"", extra=0):
    total = 16 + len(body)
    return struct.pack("<IIII", cmd, total, cmd ^ total, extra) + body


def mirror(kind, body=b""):
    return struct.pack("<HHi", kind, len(body), 0) + body


def read_exact(sock, n):
    buf = b""
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            raise ConnectionError("phone closed the connection")
        buf += chunk
    return buf


def read_pxc(sock):
    cmd, total, check, extra = struct.unpack("<IIII", read_exact(sock, 16))
    assert cmd ^ total == check, "bad PXC head"
    return cmd, read_exact(sock, total - 16)


def read_mirror(sock):
    kind, length, _ = struct.unpack("<HHi", read_exact(sock, 8))
    return kind, read_exact(sock, length)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--seconds", type=float, default=8)
    ap.add_argument("--out", default="car.h264")
    args = ap.parse_args()
    failures = []

    def check(ok, what):
        print(("PASS " if ok else "FAIL ") + what)
        if not ok:
            failures.append(what)

    # PXC main channel: open, then CLIENT_INFO as a CarbitLink head unit sends it.
    main_ch = socket.create_connection((args.host, 10922), timeout=5)
    main_ch.sendall(pxc(0x10000))
    cmd, _ = read_pxc(main_ch)
    check(cmd == 0x10001, "PXC channel open echoed (0x%08X)" % cmd)
    info = {"HUName": "Carbit-36d1", "carBrand": "Fake XL7", "supportScreenMirroring": True, "supportScreenTouch": True}
    main_ch.sendall(pxc(0x10010, json.dumps(info).encode()))
    cmd, body = read_pxc(main_ch)
    reply = json.loads(body)
    check(cmd == 0x10011 and reply.get("phoneOs") == "android", "CLIENT_INFO answered as %s" % reply)
    main_ch.sendall(pxc(0x10750))
    cmd, body = read_pxc(main_ch)
    check(cmd == 0x10751, "CHECK_NETWORK answered %s" % body.decode())

    # PXC P2C channel: the phone must keep it alive with heartbeats.
    p2c = socket.create_connection((args.host, 10922), timeout=5)
    p2c.sendall(pxc(0x20000))
    cmd, _ = read_pxc(p2c)
    check(cmd == 0x20001, "P2C channel open echoed")
    cmd, _ = read_pxc(p2c)
    check(cmd == 0x70000000, "phone sends heartbeat on P2C")

    # Mirror control.
    ctrl = socket.create_connection((args.host, 10921), timeout=5)
    ctrl.sendall(mirror(0x30))
    kind, body = read_mirror(ctrl)
    check(kind == 0x31 and struct.unpack("<ii", body) == (5002, 1), "GET_VERSION")
    capture = struct.pack("<HHiiiHHi", 1920, 720, 0, 2, 0, 0, 0, 4194304) + bytes([0, 0, 1, 0, 0, 0, 0, 0])
    ctrl.sendall(mirror(0x10, capture))
    kind, body = read_mirror(ctrl)
    codec, width, height = struct.unpack("<iHH", body[:8])
    check(kind == 0x11 and codec == 2, "CONFIG_CAPTURE answered H.264 %dx%d" % (width, height))

    # Mirror data: open it before DATA_START, as the car does.
    data = socket.create_connection((args.host, 10920), timeout=5)
    ctrl.sendall(mirror(0x70))
    kind, _ = read_mirror(ctrl)
    check(kind == 0x71, "DATA_START accepted")

    def tap():
        time.sleep(1.5)
        for kind_, x, y in ((2, 640, 240), (3, 660, 250), (1, 660, 250)):
            ctrl.sendall(mirror(0x20, struct.pack("<hhhhH", kind_, x, y, 0, 0)))
            time.sleep(0.05)
    threading.Thread(target=tap, daemon=True).start()

    frames = empty = 0
    total_bytes = 0
    first = None
    deadline = time.time() + args.seconds
    with open(args.out, "wb") as out:
        while time.time() < deadline:
            data.sendall(mirror(0x72))
            (length,) = struct.unpack("<i", read_exact(data, 4))
            if length == 0:
                empty += 1
                continue
            payload = read_exact(data, length)
            if first is None:
                first = payload
            out.write(payload)
            frames += 1
            total_bytes += length
            # The SPS/PPS frame comes glued to the first picture: read the second length too.
            if frames == 1 and payload[4] & 0x1F == 7:
                (length,) = struct.unpack("<i", read_exact(data, 4))
                out.write(read_exact(data, length))
                total_bytes += length
            time.sleep(1 / 60)

    check(first is not None and first[:4] == b"\x00\x00\x00\x01" and first[4] & 0x1F == 7, "first frame starts with an SPS")
    fps = frames / args.seconds
    check(fps > 15, "%d frames (%.1f fps), %d empty answers, %.0f kbps" % (frames, fps, empty, total_bytes * 8 / args.seconds / 1000))
    print("wrote", args.out)
    for s in (data, ctrl, p2c, main_ch):
        s.close()
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
