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


def fetch_missing_covers(coverless):
    """A few matched rows have an igdb id but no cover image id. IGDB still knows the cover."""
    import json

    # Same credentials.json the resolve passes use; env vars can override it.
    from resolve_igdb import load_credentials

    file_id, file_secret = load_credentials()
    client_id = os.environ.get("IGDB_CLIENT_ID") or file_id
    secret = os.environ.get("IGDB_CLIENT_SECRET") or file_secret
    if not client_id or not secret:
        print("IGDB credentials missing (see README.md); skipping the missing-cover sweep.")
        return {}
    try:
        request = urllib.request.Request(
            "https://id.twitch.tv/oauth2/token?client_id=%s&client_secret=%s&grant_type=client_credentials"
            % (client_id, secret),
            method="POST",
            data=b"",
            headers={"User-Agent": UA},
        )
        token = json.loads(urllib.request.urlopen(request, timeout=30).read())["access_token"]
    except Exception as exc:
        print("oauth token failed:", exc)
        return {}
    swept = {}
    for tid, igdb in coverless:
        path = os.path.join(COVERS, tid + ".jpg")
        if os.path.exists(path) and os.path.getsize(path) > 0:
            continue
        try:
            request = urllib.request.Request(
                "https://api.igdb.com/v4/covers",
                data=("fields image_id; where game = %s;" % igdb).encode(),
                headers={
                    "Client-ID": client_id,
                    "Authorization": "Bearer " + token,
                    "Accept": "application/json",
                    "User-Agent": UA,
                },
            )
            with urllib.request.urlopen(request, timeout=15) as resp:
                entries = json.load(resp)
            image_id = entries[0].get("image_id") if entries else None
            if image_id:
                swept[tid] = one((tid, "https://images.igdb.com/igdb/image/upload/t_cover_small/%s.jpg" % image_id))
        except Exception as exc:
            print(tid, "sweep failed:", exc)
    return swept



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
    # Matched rows whose IGDB record carried no cover image id: ask IGDB directly for the cover.
    coverless = []
    with open(ASSET, encoding="utf-8") as handle:
        for line in handle:
            if line.startswith("#") or not line.strip():
                continue
            cols = line.rstrip("\n").split("\t")
            if len(cols) < 37 or not cols[2].strip().isdigit():
                continue
            if not cols[22].strip() or not cols[22].strip().startswith("http"):
                coverless.append((cols[0].strip().upper(), cols[2].strip()))
    print("igdb-matched rows without a cover url:", len(coverless), flush=True)



    stats = {}
    with ThreadPoolExecutor(max_workers=16) as pool:
        for i, result in enumerate(pool.map(one, rows)):
            stats[result] = stats.get(result, 0) + 1
            if (i + 1) % 500 == 0:
                print(" ...", i + 1, stats, flush=True)
    swept = fetch_missing_covers(coverless)
    if swept:
        print("cover sweep results:", swept)

    # Drop covers for ids the dedupe folded into another row, so the APK carries no orphan images.
    valid = set()
    with open(ASSET, encoding="utf-8") as handle:
        for line in handle:
            if line.startswith("#") or not line.strip():
                continue
            valid.add(line.rstrip("\n").split("\t")[0].strip().upper())
    pruned = [f for f in os.listdir(COVERS) if f.endswith(".jpg") and f[:-4] not in valid]
    for f in pruned:
        os.remove(os.path.join(COVERS, f))
    print("pruned orphan covers:", len(pruned))



    files = [f for f in os.listdir(COVERS) if f.endswith(".jpg")]
    total = sum(os.path.getsize(os.path.join(COVERS, f)) for f in files)
    print("done", stats)
    print("cover files:", len(files), "total MB:", round(total / 1048576, 1))


if __name__ == "__main__":
    main()
