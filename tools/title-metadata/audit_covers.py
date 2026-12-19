#!/usr/bin/env python3
"""
Audit the bundled covers against the metadata's cover source.

Every title_metadata.tsv row carries a coverUrl (IGDB t_cover_big_2x, or an x360db/libretro
boxart URL). The bundler stores a small JPEG per title at covers/<TITLEID>.jpg. Rows that were
fetched from an older source (e.g. libretro during a pre-IGDB era) can carry artwork that no
longer matches the metadata's own cover URL - exactly what happened to the Original Xbox 007
titles. This script downloads each expected small image, compares it byte-for-byte with the
local file, and deletes every mismatch/missing file so fetch_covers.py re-bundles the correct
art. Idempotent and resumable.
"""
import hashlib
import io
import os
import urllib.request
from concurrent.futures import ThreadPoolExecutor

from PIL import Image

ROOT = os.path.dirname(os.path.abspath(__file__))
ASSET = os.path.normpath(os.path.join(ROOT, "..", "..", "app", "src", "main", "assets", "title_metadata.tsv"))
COVERS = os.path.normpath(os.path.join(ROOT, "..", "..", "app", "src", "main", "assets", "covers"))
SIZE = (90, 128)
UA = "XenonPulse/1.0"


def small_url(url):
    for token in ("/t_cover_big_2x/", "/t_cover_big/", "/t_1080p/"):
        if token in url:
            return url.replace(token, "/t_cover_small/")
    return url


def fetch(url, timeout=25):
    request = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(request, timeout=timeout) as resp:
        return resp.read()


def shrink(data):
    image = Image.open(io.BytesIO(data)).convert("RGB")
    image.thumbnail(SIZE)
    out = io.BytesIO()
    image.save(out, "JPEG", quality=82, optimize=True)
    return out.getvalue()


def expected_bytes(url):
    """The exact bytes fetch_covers.py stores for a cover URL (None if the source is not usable)."""
    data = fetch(small_url(url))
    if len(data) > 40000:
        data = shrink(data)
    if len(data) < 700:
        return None
    return data


def sha(data):
    return hashlib.sha256(data).hexdigest()


def one(entry):
    tid, url = entry
    path = os.path.join(COVERS, tid + ".jpg")
    if not os.path.exists(path) or os.path.getsize(path) == 0:
        return tid, "missing"
    try:
        expected = expected_bytes(url)
    except Exception:
        return tid, "unreachable"  # network hiccup: keep the file, it may be correct
    if expected is None:
        return tid, "dead-source"
    if sha(expected) == sha(open(path, "rb").read()):
        return tid, "ok"
    try:
        os.remove(path)
        return tid, "mismatch-removed"
    except Exception:
        return tid, "mismatch-could-not-remove"


def main():
    rows = []
    with open(ASSET, encoding="utf-8", errors="replace") as handle:
        for line in handle:
            if line.startswith("#") or not line.strip():
                continue
            cols = line.rstrip("\n").split("\t")
            if len(cols) >= 23 and cols[22].strip().startswith("http"):
                rows.append((cols[0].strip().upper(), cols[22].strip()))
    print("rows with a coverUrl:", len(rows), flush=True)

    stats = {}
    removed = []
    with ThreadPoolExecutor(max_workers=16) as pool:
        for i, (tid, result) in enumerate(pool.map(one, rows)):
            stats[result] = stats.get(result, 0) + 1
            if result in ("mismatch-removed", "missing"):
                removed.append((tid, result))
            if (i + 1) % 500 == 0:
                print(" ...", i + 1, stats, flush=True)
    print("audit done:", stats)
    print("needing a re-fetch:", len(removed))
    for tid, result in removed[:200]:
        print("  ", tid, result)


if __name__ == "__main__":
    main()
