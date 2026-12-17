#!/usr/bin/env python3
"""Bundle non-IGDB artwork (x360db + libretro-thumbnails) so every real title ships an offline
90x128 JPEG. Also writes the working raw URL into title_metadata.tsv col22 (coverUrl) when it
was empty, so Discord presence keeps a fetchable image link. Run after build_asset.py; idempotent.
"""
import io, os, re, urllib.request, urllib.parse
from PIL import Image

ROOT = os.path.dirname(os.path.abspath(__file__))
ASSET = os.path.normpath(os.path.join(ROOT, "..", "..", "app", "src", "main", "assets", "title_metadata.tsv"))
COVERS = os.path.normpath(os.path.join(ROOT, "..", "..", "app", "src", "main", "assets", "covers"))
SIZE = (90, 128)
UA = "XenonPulse/1.0"
REGIONS = ["USA", "Europe", "World", "USA, Europe"]
ROMAN = {1: "I", 2: "II", 3: "III", 4: "IV", 5: "V", 6: "VI", 7: "VII", 8: "VIII", 9: "IX", 10: "X", 11: "XI", 12: "XII"}
ARABIC = {v: k for k, v in ROMAN.items()}
SKIP = re.compile(r"(?i)(dashboard|demo disc|^demo | update$|update|add-?on|content pack|season pass|xbox live|registration|avatar|theme|gamer pic|beta|preview disc|subscription|installer|redeem)")


def variants(title):
    raw = (title or "").strip().rstrip(".")
    out = []
    for base in dict.fromkeys([raw, raw.replace(": ", " - ").replace(":", " - "), raw.replace(":", " ")]):
        clean = re.sub(r"[\\/*?\"<>|:]", " ", base)
        clean = re.sub(r"\s+", " ", clean).strip()
        if not clean:
            continue
        out.append(clean)
        m = re.search(r"\s(\d{1,2})$", clean)
        if m:
            out.append(clean[:m.start()] + " " + ROMAN.get(int(m.group(1)), m.group(1)))
        m2 = re.search(r"\s(I{1,3}|IV|V|VI{1,3}|IX|X|XI|XII)$", clean)
        if m2:
            out.append(clean[:m2.start()] + " " + str(ARABIC.get(m2.group(1), m2.group(1))))
    seen, final = set(), []
    for v in out:
        v = re.sub(r"\s+", " ", v).strip()
        if v and v not in seen:
            seen.add(v)
            final.append(v)
    return final


def candidates(tid, name, is_og):
    urls = []
    if not is_og:
        urls.append("https://raw.githubusercontent.com/xenia-manager/x360db/main/titles/%s/artwork/boxart.jpg" % tid)
    repo = "Microsoft_-_Xbox" if is_og else "Microsoft_-_Xbox_360"
    for v in variants(name):
        for r in REGIONS:
            path = "/libretro-thumbnails/%s/master/Named_Boxarts/%s (%s).png" % (repo, v, r)
            urls.append("https://raw.githubusercontent.com" + urllib.parse.quote(path, safe="/() "))
    return urls


def fetch(url, timeout=20):
    try:
        req = urllib.request.Request(url, headers={"User-Agent": UA})
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            data = resp.read()
            if len(data) < 300 or not (resp.headers.get("Content-Type") or "").startswith("image/"):
                return None
            Image.open(io.BytesIO(data)).verify()
            return data
    except Exception:
        return None


def shrink(data):
    image = Image.open(io.BytesIO(data)).convert("RGB")
    image.thumbnail(SIZE)
    out = io.BytesIO()
    image.save(out, "JPEG", quality=82, optimize=True)
    return out.getvalue()


def main():
    os.makedirs(COVERS, exist_ok=True)
    rows = []
    with open(ASSET, encoding="utf-8", errors="replace") as h:
        for line in h:
            if line.startswith("#") or not line.strip():
                continue
            cols = line.rstrip("\n").split("\t")
            if len(cols) >= 23:
                rows.append(cols)
    picked = skipped = failed = already = 0
    new_urls = {}
    for cols in rows:
        tid = cols[0].strip().upper()
        cover = os.path.join(COVERS, tid + ".jpg")
        if os.path.exists(cover) and os.path.getsize(cover) > 0:
            already += 1
            continue
        if not re.fullmatch(r"[0-9A-F]{8}", tid) or tid in ("00000000", "FFFE07D1", "FFFE07D2"):
            skipped += 1
            continue
        name = cols[3].strip()
        if not name or SKIP.search(name):
            skipped += 1
            continue
        is_og = cols[1].strip() == "11"
        found = None
        for url in candidates(tid, name, is_og):
            data = fetch(url)
            if data:
                found = url
                break
        if not found:
            failed += 1
            continue
        try:
            with open(cover, "wb") as h:
                h.write(shrink(data))
        except Exception:
            failed += 1
            continue
        picked += 1
        if not cols[22].strip().startswith("http"):
            new_urls[tid] = found
    if new_urls:
        with open(ASSET, encoding="utf-8", errors="replace") as h:
            lines = h.readlines()
        out = []
        for line in lines:
            if line.startswith("#") or not line.strip():
                out.append(line)
                continue
            cols = line.rstrip("\n").split("\t")
            url = new_urls.get(cols[0].strip().upper())
            if url and len(cols) >= 23 and not cols[22].strip().startswith("http"):
                cols[22] = url
                out.append("\t".join(cols) + "\n")
            else:
                out.append(line)
        with open(ASSET, "w", encoding="utf-8", newline="") as h:
            h.writelines(out)
    print("bundled:", picked, "already had:", already, "skipped:", skipped,
          "no source:", failed, "links written:", len(new_urls))


if __name__ == "__main__":
    main()
