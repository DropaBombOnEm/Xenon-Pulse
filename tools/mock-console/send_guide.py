#!/usr/bin/env python3
"""Sends one protocol-v1 type 3 ("open Guide") packet to the console plugin (docs/remote-control.md).
Usage: python send_guide.py CONSOLE_IP [--port 7301] [--player 0] [--secret S]"""
import argparse, socket, struct, sys, os
sys.path.insert(0, os.path.dirname(__file__))
from xpad_mock_server import DEFAULT_SECRET, FMT, MAGIC, VERSION, tag

ap = argparse.ArgumentParser()
ap.add_argument("host")
ap.add_argument("--port", type=int, default=7301)
ap.add_argument("--player", type=int, default=0)
ap.add_argument("--secret", default=DEFAULT_SECRET, help="empty string for none")
a = ap.parse_args()
head = struct.pack(FMT, MAGIC, VERSION, 3, a.player, 1 if a.secret else 0, 1, 0, 0, 0, 0, 0, 0, 0)
pkt = head + (tag(head, a.secret) if a.secret else bytes(8))
assert len(pkt) == 32
socket.socket(socket.AF_INET, socket.SOCK_DGRAM).sendto(pkt, (a.host, a.port))
print(f"sent open-Guide packet to {a.host}:{a.port} for player {a.player}")
