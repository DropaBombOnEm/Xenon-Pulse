#!/usr/bin/env python3
"""
Phase 1 - build the master title index for the bundled metadata asset.

Merges the app's bundled lists (xbox_original_titles.tsv, xbox360_titles.csv),
the x360db games.json catalogue, the curated title corrections and the curated
IGDB pins into one row per title id:

    titleId <TAB> igdbPlatform <TAB> name <TAB> developer <TAB> publisher
            <TAB> releaseDate <TAB> genres <TAB> boxartUrl <TAB> source <TAB> altNames

Output: title_index.tsv (tab separated).
"""
import csv
import json
import os
import re
import urllib.request

ROOT = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.normpath(os.path.join(ROOT, "..", "..", "app", "src", "main", "assets"))
OUT = os.path.join(ROOT, "title_index.tsv")
OG_MOBCATS = os.path.join(ROOT, "og_mobcats.tsv")
X360DB = "https://raw.githubusercontent.com/xenia-manager/x360db/main/games.json"

DISC_RE = re.compile(r"\s*\(Disc\s+[0-9A-Za-z]+\)\s*", re.IGNORECASE)
JUNK_RE = re.compile(
    r"\s*\((?:NTSC(?:-[JU])?|PAL|J|USA|EUR|KOR|Japan|Region-free|Japanese Version|"
    r"Asian Version|Updated Version|Unofficial DB Name|XGD3 beta|beta|Demo|GotY)\)\s*",
    re.IGNORECASE,
)
SPACES = re.compile(r"\s+")
SYSTEM_IDS = {"00000000", "FFFE07D1", "FFFE07D2", "FFFF0055", "F5D20000"}


def is_mostly_latin(text: str) -> bool:
    if not text:
        return False
    latin = sum(1 for c in text if ord(c) < 0x250)
    return latin / len(text) >= 0.7



def strip_junk(name: str) -> str:
    if not name:
        return ""
    out = DISC_RE.sub(" ", name)
    out = JUNK_RE.sub(" ", out)
    return SPACES.sub(" ", out).strip()


def is_title_id(value: str) -> bool:
    v = (value or "").strip().upper()
    return len(v) == 8 and all(c in "0123456789ABCDEF" for c in v)


def load_tsv(path):
    rows = []
    if not os.path.exists(path):
        return rows
    with open(path, encoding="utf-8", errors="replace") as handle:
        for line in handle:
            cols = line.split("\t")
            if cols:
                rows.append([c.strip() for c in cols])
    return rows


def main():
    index = {}  # id -> row

    def put(tid, **kw):
        tid = tid.upper()
        row = index.setdefault(tid, {"id": tid, "platform": 11, "name": "", "developer": "",
                                     "publisher": "", "date": "", "genres": "", "boxart": "",
                                     "source": "", "alts": ""})
        for key, value in kw.items():
            if value:
                row[key] = value

    # --- x360db: id, title, developer, publisher, release_date, genre, boxart
    with urllib.request.urlopen(X360DB, timeout=90) as resp:
        x360 = json.load(resp)
    x360_ids = set()
    for entry in x360:
        tid = (entry.get("id") or "").strip().upper()
        if not is_title_id(tid) or tid in SYSTEM_IDS or tid.startswith("00"):
            continue
        x360_ids.add(tid)
        put(tid, platform=12, name=strip_junk(entry.get("title") or ""),
            developer=(entry.get("developer") or "").strip(),
            publisher=(entry.get("publisher") or "").strip(),
            date=(entry.get("release_date") or "").strip(),
            genres=", ".join(entry.get("genre") or []),
            boxart=(entry.get("boxart") or "").strip(), source="x360db")

    # --- bundled 360 CSV: name + region per disc; prefer the North-America row
    US_REGIONS = ("RF", "NTSC/U", "USA", "REGION-FREE", "U")
    csv_names = {}
    csv_path = os.path.join(ASSETS, "xbox360_titles.csv")
    if os.path.exists(csv_path):
        with open(csv_path, encoding="utf-8-sig", errors="replace") as handle:
            for row in list(csv.reader(handle))[1:]:
                if len(row) < 5 or not is_title_id(row[1]):
                    continue
                tid = row[1].strip().upper()
                name = strip_junk(re.sub(r"\s*\([^)]*\)\s*$", "", strip_junk(row[0])))
                region = row[4].strip().upper()
                csv_names.setdefault(tid, []).append(
                    (0 if any(r in region for r in US_REGIONS) else 1, len(name), name))
    for tid, options in csv_names.items():
        options.sort()
        best = options[0][2]
        if tid in index:
            current = index[tid]["name"]
            # A CJK/catalogue title loses to the bundled Latin (US) name.
            if current and not is_mostly_latin(current) and is_mostly_latin(best):
                index[tid]["name"] = best
            else:
                index[tid]["name"] = current or best
        else:
            put(tid, platform=12, name=best, source="csv360")

    # --- bundled Original Xbox list: name <TAB> titleId <TAB> xbeTitle <TAB> xdk
    og_ids = set()
    for cols in load_tsv(os.path.join(ASSETS, "xbox_original_titles.tsv")):
        if len(cols) < 2 or not is_title_id(cols[1]):
            continue
        tid = cols[1].upper()
        og_ids.add(tid)
        put(tid, platform=11, name=strip_junk(cols[0]), source="oglist")

    # --- MobCats Original Xbox DB (og_mobcats.tsv from import_mobcats.py): every OG id gets its
    # mainstream (USA-priority) name, a publisher/date when nothing else supplied one, and the
    # regional alternate spellings the IGDB resolvers probe so a Japanese/PAL disc maps to the
    # same game as its USA self instead of staying an unidentified listing.
    mobcats_ids = 0
    for cols in load_tsv(OG_MOBCATS):
        if len(cols) < 2 or not is_title_id(cols[0]):
            continue
        tid = cols[0].upper()
        mobcats_ids += 1
        if tid not in index or not index[tid]["name"]:
            put(tid, platform=11, name=strip_junk(cols[1]),
                publisher=(cols[2] if len(cols) > 2 else "").strip(),
                date=(cols[4] if len(cols) > 4 else "").strip(), source="og-mobcats")
        if tid in index:
            if not index[tid]["publisher"] and len(cols) > 2:
                index[tid]["publisher"] = (cols[2] or "").strip()
            if not index[tid]["date"] and len(cols) > 4:
                index[tid]["date"] = (cols[4] or "").strip()
            if len(cols) > 7:
                index[tid]["alts"] = (cols[7] or "").strip()

    # --- D:\\Downloads-D-Drive\\xbox360.json: cleaner 360 titles + a handful of missing ids.
    extra360 = 0
    x360_json = os.environ.get("XENON_XBOX360_JSON") or r"D:\Downloads-D-Drive\xbox360.json"
    if os.path.exists(x360_json):
        try:
            with open(x360_json, encoding="utf-8") as handle:
                for entry in json.load(handle):
                    tid = (entry.get("TitleID") or "").strip().upper()
                    title = (entry.get("Title") or "").strip()
                    if not is_title_id(tid) or not title:
                        continue
                    if tid not in index or not index[tid]["name"]:
                        put(tid, platform=12, name=strip_junk(title), source="x360json")
                        extra360 += 1
                    elif index[tid]["platform"] == "12":
                        alts = {a.strip() for a in index[tid]["alts"].split(";")} if index[tid]["alts"] else set()
                        if title != index[tid]["name"]:
                            alts.add(title)
                        index[tid]["alts"] = "; ".join(sorted(alts))
        except Exception as error:
            print("xbox360.json load failed:", error)

    # --- curated corrections win over every bundled spelling
    for cols in load_tsv(os.path.join(ASSETS, "title_corrections.tsv")):
        if len(cols) >= 2 and is_title_id(cols[0]) and cols[1]:
            put(cols[0], name=cols[1])

    # --- curated pins are carried through so the resolver short-circuits them
    pins = {}
    for cols in load_tsv(os.path.join(ASSETS, "title_igdb_pins.tsv")):
        if len(cols) >= 2 and is_title_id(cols[0]) and cols[1].isdigit():
            pins[cols[0].upper()] = cols[1]

    for tid in og_ids:
        index[tid]["platform"] = 11

    with open(OUT, "w", encoding="utf-8", newline="\n") as handle:
        handle.write("# titleId\tigdbPlatform\tname\tdeveloper\tpublisher\t"
                     "releaseDate\tgenres\tboxartUrl\tsource\taltNames\n")
        for tid in sorted(index):
            row = index[tid]
            handle.write("\t".join([
                tid, str(row["platform"]), row["name"], row["developer"], row["publisher"],
                row["date"], row["genres"], row["boxart"], row["source"], row["alts"],
            ]) + "\n")

    named = sum(1 for r in index.values() if r["name"])
    rich = sum(1 for r in index.values() if r["developer"] or r["date"])
    print("total ids:", len(index))
    print("  with a name:", named)
    print("  og ids:", len(og_ids), "| mobcats-covered og ids:", mobcats_ids,
          "| x360db ids:", len(x360_ids), "| x360json-only ids:", extra360,
          "| csv-only ids:", len(set(csv_names) - x360_ids))
    print("  og/x360db overlap:", len(og_ids & x360_ids))
    print("  curated pins carried:", len(pins))
    print("  ids with rich x360db info (dev/date):", rich)
    print("wrote", OUT)


if __name__ == "__main__":
    main()

