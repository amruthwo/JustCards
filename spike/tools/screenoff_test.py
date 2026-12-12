#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Phase 0 spike: hold a WebSocket to a JC Spike host and ping once a second, printing any gap.

Run from a laptop on the same network, then turn the host's screen off:
    python3 spike/tools/screenoff_test.py 192.168.1.24 600
Answers the server's keep-alive pings, so the server never drops it on purpose.
"""
import base64, json, os, select, socket, struct, sys, time

host, duration = sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 600


def connect():
    s = socket.create_connection((host, 8080), timeout=5)
    key = base64.b64encode(os.urandom(16)).decode()
    s.sendall((f"GET /ws?client=screenoff-test&name=Screen-off%20test HTTP/1.1\r\nHost: {host}\r\n"
               f"Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: {key}\r\n"
               "Sec-WebSocket-Version: 13\r\n\r\n").encode())
    head = b""
    while b"\r\n\r\n" not in head:
        head += s.recv(4096)
    s.settimeout(None)
    return s, head.split(b"\r\n\r\n", 1)[1]


def send(s, opcode, payload=b""):
    mask = os.urandom(4)
    n = len(payload)
    hdr = bytes([0x80 | opcode]) + (bytes([0x80 | n]) if n < 126 else bytes([0xFE]) + struct.pack(">H", n))
    s.sendall(hdr + mask + bytes(c ^ mask[i % 4] for i, c in enumerate(payload)))


def frames(buf):
    """Yields (opcode, payload) for each complete frame; returns the rest."""
    out = []
    while len(buf) >= 2:
        n, off = buf[1] & 127, 2
        if n == 126:
            if len(buf) < 4: break
            n, off = struct.unpack(">H", buf[2:4])[0], 4
        elif n == 127:
            if len(buf) < 10: break
            n, off = struct.unpack(">Q", buf[2:10])[0], 10
        if len(buf) < off + n: break
        out.append((buf[0] & 15, buf[off:off + n]))
        buf = buf[off + n:]
    return out, buf


def stamp():
    return time.strftime("%H:%M:%S")


start = time.time()
sock, buf = connect()
last_pong, ping_id, down_since, reconnects = time.time(), 0, None, 0
print(stamp(), "connected; turn the host's screen off now", flush=True)
while time.time() - start < duration:
    tick_end = time.time() + 1
    try:
        if sock:
            send(sock, 1, json.dumps({"t": "ping", "id": ping_id, "ts": 0}).encode())
            ping_id += 1
        while sock and time.time() < tick_end:
            if not select.select([sock], [], [], max(0, tick_end - time.time()))[0]:
                continue
            data = sock.recv(65536)
            if not data:
                raise ConnectionError("closed by host")
            got, buf = frames(buf + data)
            for op, payload in got:
                if op == 9:
                    send(sock, 10, payload)  # answer keep-alive
                elif op == 8:
                    raise ConnectionError("close frame")
                elif op == 1 and b'"pong"' in payload:
                    last_pong = time.time()
    except (OSError, ConnectionError) as e:
        print(stamp(), "connection lost:", e, flush=True)
        sock = None
    if not sock:
        time.sleep(max(0, tick_end - time.time()))
        try:
            sock, buf = connect()
            reconnects += 1
            print(stamp(), "reconnected", flush=True)
        except OSError:
            pass
    gap = time.time() - last_pong
    if gap > 3 and down_since is None:
        down_since = time.time()
        print(f"{stamp()} no answer for {gap:.0f} s (at {time.time() - start:.0f} s)", flush=True)
    elif gap <= 3 and down_since is not None:
        print(f"{stamp()} answering again after {time.time() - down_since:.0f} s", flush=True)
        down_since = None
print(stamp(), f"done: {ping_id} pings, {reconnects} reconnects, host {'DOWN' if down_since else 'up'} at the end", flush=True)
