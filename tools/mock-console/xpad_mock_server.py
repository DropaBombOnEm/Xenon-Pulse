#!/usr/bin/env python3
"""Stand-in for the console plugin: speaks protocol v1 (docs/remote-control.md) so the Android app
can be tested without a console. Usage: python xpad_mock_server.py [--port 7301] [--secret S]"""
import argparse, hashlib, hmac, socket, struct

MAGIC, VERSION = b"XPAD", 1
DEFAULT_SECRET = "xenon-pulse-remote-v1"  # same built-in key as the app and plugin
FMT = "<4sBBBBIHBBhhhh"  # 24 bytes, then an 8-byte tag
BUTTONS = {0x1: "UP", 0x2: "DOWN", 0x4: "LEFT", 0x8: "RIGHT", 0x10: "START", 0x20: "BACK",
           0x40: "L3", 0x80: "R3", 0x100: "LB", 0x200: "RB", 0x400: "GUIDE",
           0x1000: "A", 0x2000: "B", 0x4000: "X", 0x8000: "Y"}

def tag(head: bytes, secret: str) -> bytes:
    return hmac.new(secret.encode(), head, hashlib.sha256).digest()[:8]

def decode(data: bytes, secret: str):
    if len(data) != 32 or data[:4] != MAGIC or data[4] != VERSION:
        return None
    head, got = data[:24], data[24:]
    if secret and not (data[7] & 1 and hmac.compare_digest(tag(head, secret), got)):
        return None
    _, _, typ, player, _, seq, buttons, lt, rt, lx, ly, rx, ry = struct.unpack(FMT, head)
    return dict(type=typ, player=player, seq=seq, buttons=buttons, lt=lt, rt=rt, lx=lx, ly=ly, rx=rx, ry=ry)

def ack(secret: str) -> bytes:
    head = struct.pack(FMT, MAGIC, VERSION, 2, 0, 1 if secret else 0, 0, 0, 0, 0, 0, 0, 0, 0)
    return head + (tag(head, secret) if secret else bytes(8))

if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=7301)
    ap.add_argument("--secret", default=DEFAULT_SECRET, help="empty string for none")
    a = ap.parse_args()
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.bind(("0.0.0.0", a.port))
    print(f"mock console listening on UDP {a.port}")
    while True:
        data, addr = s.recvfrom(64)
        p = decode(data, a.secret)
        if p is None:
            continue
        if p["type"] == 1:
            s.sendto(ack(a.secret), addr)
        else:
            held = [n for m, n in BUTTONS.items() if p["buttons"] & m]
            print(f"P{p['player']+1} {','.join(held) or '-'} LT={p['lt']} RT={p['rt']} "
                  f"L=({p['lx']},{p['ly']}) R=({p['rx']},{p['ry']})")
