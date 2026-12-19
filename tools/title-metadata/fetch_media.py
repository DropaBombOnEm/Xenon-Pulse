#!/usr/bin/env python3
"""
Phase X - bundle every IGDB screenshot and YouTube video thumbnail into the Play Asset
Delivery media pack (media_asset_pack/src/main/assets).

Screenshots land at `screenshots/<TITLEID>/<SCREENSHOTID>.jpg` (IGDB `t_screenshot_med`) and video
thumbnails at `videos/<TITLEID>/<VIDEOID>.jpg` (YouTube `hqdefault`). `media_index.tsv` lists, per
title id, the exact screenshot/video ids that shipped, so the app can map a metadata id straight to
a local file without scanning the asset tree.

Resumable: existing files are skipped, so re-runs only fill gaps left by a previous batch.
"""
import os
import urllib.request
from concurrent.futures import ThreadPoolExecutor

ROOT = os.path.dirname(os.path.abspath(__file__))
ASSET = os.path.normpath(os.path.join(ROOT, "..", "..", "app", "src", "main", "assets", "title_metadata.tsv"))
PACK = os.path.normpath(os.path.join(ROOT, "..", "..", "media_asset_pack", "src", "main", "assets"))
SHOTS_DIR = os.path.join(PACK, "screenshots")
VIDS_DIR = os.path.join(PACK, "videos")
UA = "XenonPulse/1.0"

SIZE_MIN = 700  # anything smaller is a placeholder/error page


def fetch(url, timeout=25):
    request = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(request, timeout=timeout) as resp:
        return resp.read()


def one(item):
    kind, tid, media_id = item
    if kind == "screenshot":
        url = "https://images.igdb.com/igdb/image/upload/t_screenshot_med/%s.jpg" % media_id
        path = os.path.join(SHOTS_DIR, tid, media_id + ".jpg")
    else:
        url = "https://img.youtube.com/vi/%s/hqdefault.jpg" % media_id
        path = os.path.join(VIDS_DIR, tid, media_id + ".jpg")
    if os.path.exists(path) and os.path.getsize(path) > 0:
        return kind, tid, media_id, "skip"
    try:
        data = fetch(url)
        if len(data) < SIZE_MIN:
            return kind, tid, media_id, "tiny"
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as handle:
            handle.write(data)
        return kind, tid, media_id, "ok"
    except Exception:
        return kind, tid, media_id, "fail"


def main():
    os.makedirs(SHOTS_DIR, exist_ok=True)
    os.makedirs(VIDS_DIR, exist_ok=True)
    jobs = []
    with open(ASSET, encoding="utf-8", errors="replace") as handle:
        for line in handle:
            if line.startswith("#") or not line.strip():
                continue
            cols = line.rstrip("\n").split("\t")
            if len(cols) < 29:
                continue
            tid = cols[0].strip().upper()
            if not tid or len(tid) != 8:
                continue
            for sid in cols[26].strip().split(","):
                sid = sid.strip()
                if sid:
                    jobs.append(("screenshot", tid, sid))
            for vid in cols[28].strip().split(","):
                vid = vid.strip()
                if vid:
                    jobs.append(("video", tid, vid))
    print("download jobs:", len(jobs), flush=True)

    stats = {}
    successes = {}  # tid -> {"screenshots": set, "videos": set}
    with ThreadPoolExecutor(max_workers=12) as pool:
        for i, (kind, tid, media_id, result) in enumerate(pool.map(one, jobs)):
            stats[result] = stats.get(result, 0) + 1
            # "skip" means the file is already on disk, so it is part of the manifest too.
            if result in ("ok", "skip"):
                entry = successes.setdefault(tid, {"screenshots": set(), "videos": set()})
                entry[kind + "s"].add(media_id)
            if (i + 1) % 1000 == 0:
                print(" ...", i + 1, stats, flush=True)
    print("done", stats, flush=True)

    with open(os.path.join(PACK, "media_index.tsv"), "w", encoding="utf-8", newline="\n") as handle:
        handle.write("# titleId\tscreenshots\tvideos\n")
        for tid in sorted(successes):
            entry = successes[tid]
            handle.write("%s\t%s\t%s\n" % (tid, ",".join(sorted(entry["screenshots"])), ",".join(sorted(entry["videos"]))))
    print("wrote media_index.tsv for", len(successes), "titles")


if __name__ == "__main__":
    main()
