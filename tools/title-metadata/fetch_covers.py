#!/usr/bin/env python3
"""
Phase 5b - bundle a small cover for every indexed title.

IGDB rows use the CDN's `t_cover_small` variant (90x128, ~10 KB); anything else
downloads the x360db boxart and downscales it to the same size. Files land in
app/src/main/assets/covers/<TITLEID>.jpg so the app can show every cover offline.

Resumable: existing files are skipped, so a re-run only fills the gaps.
"""
import io
import os
import urllib.request
from concurrent.futures import ThreadPoolExecutor

from PIL import Image

ROOT = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.normpath(os.path.join(ROOT, "..", "..", "app", "src", "main", "assets"))
ASSET = os.path.join(ASSETS, "title_metadata.tsv")
COVERS = os.path.join(ASSETS, "covers")
SIZE = (90, 128)
UA = "XenonPulse/1.0"

os.makedirs(COVERS, exist_ok=True)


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


def one(entry):
    tid, url = entry
    path = os.path.join(COVERS, tid + ".jpg")
    if os.path.exists(path) and os.path.getsize(path) > 0:
        return "skip"
    if not url.startswith("http"):
        return "none"
    try:
        data = fetch(small_url(url))
        # The x360db boxarts are ~150 KB; anything larger than a small IGDB cover is shrunk.
        if len(data) > 40000:
            data = shrink(data)
        if len(data) < 700:
            return "tiny"
        with open(path, "wb") as handle:
            handle.write(data)
        return "ok"
    except Exception:
        return "fail"


def main():
    rows = []
    with open(ASSET, encoding="utf-8") as handle:
        for line in handle:
            if line.startswith("#") or not line.strip():
                continue
            cols = line.rstrip("\n").split("\t")
            if len(cols) >= 37 and cols[22].strip().startswith("http"):
                rows.append((cols[0].strip().upper(), cols[22].strip()))
    print("titles with a cover url:", len(rows), flush=True)

    stats = {}
    with ThreadPoolExecutor(max_workers=16) as pool:
        for i, result in enumerate(pool.map(one, rows)):
            stats[result] = stats.get(result, 0) + 1
            if (i + 1) % 500 == 0:
                print(" ...", i + 1, stats, flush=True)

    files = [f for f in os.listdir(COVERS) if f.endswith(".jpg")]
    total = sum(os.path.getsize(os.path.join(COVERS, f)) for f in files)
    print("done", stats)
    print("cover files:", len(files), "total MB:", round(total / 1048576, 1))


if __name__ == "__main__":
    main()
