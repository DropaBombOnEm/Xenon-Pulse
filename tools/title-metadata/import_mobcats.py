#!/usr/bin/env python3
"""
Phase 1b - import the MobCats Original Xbox title-ID database.

The MobCats DB is the most complete registry of Original Xbox title ids: one row per XBE
(2,179 total), keyed by XBE MD5, carrying the full name, XBE title, filename, region,
publisher, XDK version and certificate info. This pass:

  * groups the rows by Title_ID and picks one canonical row per id, preferring NTSC-U (USA)
    rows, then PAL, then Japan, so the bundled display name is the mainstream one;
  * collects the OTHER regional spellings as alternate names (e.g. the Japanese *Crash
    Bandicoot 4: Sakuretsu! Majin Power* rows for the disc the west knows as *The Wrath of
    Cortex*), plus the XBE title and the region-stripped filename, so the IGDB resolver can
    map every regional variant onto the same game instead of leaving them as separate, empty
    listings;
  * writes og_mobcats.tsv (titleId, name, publisher, region, certDate, xbeTitle, xdk,
    altNames) for build_index.py to merge into the master index;
  * appends any title ids the bundled xbox_original_titles.tsv does not know yet (189 of the
    1,162), so the app's running-title registry gets the same coverage, and refreshes the
    handful of existing rows whose names still carry "(NTSC)"/"(PAL)" noise.

Usage: python import_mobcats.py [path-to-MobCatsOGXboxTitleIDs.db]
"""
import os
import re
import sqlite3
import sys

ROOT = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.normpath(os.path.join(ROOT, "..", "..", "app", "src", "main", "assets"))
OG_LIST = os.path.join(ASSETS, "xbox_original_titles.tsv")
OUT = os.path.join(ROOT, "og_mobcats.tsv")

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

# Region-marker used to spot the "(NTSC)"/"(PAL)" suffix noise in the legacy bundled names.
JUNK_SUFFIX = re.compile(r"\s*\((?:NTSC(?:-[JU])?|PAL|J|USA|Japan)\)\s*$", re.IGNORECASE)


def is_title_id(value):
    v = (value or "").strip().upper()
    return len(v) == 8 and all(c in "0123456789ABCDEF" for c in v)


def region_tier(region):
    """0 = NTSC-U/USA, 1 = PAL, 2 = Japan, 3 = other/unlabelled."""
    r = (region or "").upper()
    if "USA" in r or "CANADA" in r or "NTSC-U" in r:
        return 0
    if "PAL" in r or "EUROPE" in r:
        return 1
    if "JAPAN" in r or "NTSC-J" in r:
        return 2
    return 3


def filename_base(filename):
    """'Wreckless (Europe) (En,Fr,De,Es,It)' -> 'Wreckless' (strips every trailing (…))."""
    out = (filename or "").strip()
    changed = True
    while changed:
        changed = False
        match = re.search(r"\s*\([^()]*\)\s*$", out)
        if match:
            out = out[: match.start()].strip()
            changed = True
    return out


def norm(value):
    return re.sub(r"[^a-z0-9]+", "", (value or "").lower())


def cert_year(timestamp):
    match = re.search(r"(?:19|20)\d{2}", timestamp or "")
    return match.group(0) if match else ""

def load_groups(path):
    """Title_ID -> list of row tuples for every distinct XBE that carries it."""
    con = sqlite3.connect(path)
    con.row_factory = sqlite3.Row
    cur = con.cursor()
    groups = {}
    for row in cur.execute(
            "SELECT Title_ID, Full_Name, Title_Name, Filename, AKA, Publisher, Region, "
            "Cert_Timestamp, XDK_Ver FROM TitleIDs"):
        tid = (row["Title_ID"] or "").strip().upper()
        if not is_title_id(tid):
            continue
        groups.setdefault(tid, []).append(
            (region_tier(row["Region"]),
             (row["Full_Name"] or "").strip(),
             (row["Title_Name"] or "").strip(),
             (row["Filename"] or "").strip(),
             (row["AKA"] or "").strip(),
             (row["Publisher"] or "").strip(),
             (row["Region"] or "").strip(),
             cert_year(row["Cert_Timestamp"]),
             (row["XDK_Ver"] or "").strip()))
    con.close()
    return groups


def canonical_row(rows):
    """Best-region row for an id; among ties prefer the longest, most complete name."""
    best_tier = min(tier for tier, *_ in rows)
    pool = [r for r in rows if r[0] == best_tier]
    return sorted(pool, key=lambda r: (-len(r[1]), r[1]))[0]


def collect_alts(rows, canonical_full):
    """Other spellings for the same id: regional Full_Names, XBE title, filename base, AKA."""
    seen = []
    alts = []

    def add(value):
        value = re.sub(r"\s+", " ", (value or "")).strip(" -:")
        nv = norm(value)
        if not value or len(value) < 4 or not nv or nv == norm(canonical_full):
            return
        if nv in seen:
            return
        if any(base != nv and (nv in base or base in nv) for base in seen):
            return
        seen.append(nv)
        alts.append(value)

    for row in rows:
        if norm(row[1]) != norm(canonical_full):
            add(row[1])        # another region's Full_Name for this same id
        add(row[2])            # XBE Title_Name
        add(filename_base(row[3]))
        add(row[4])            # AKA
    return alts[:8]


def main():
    db_path = sys.argv[1] if len(sys.argv) > 1 else r"D:\Downloads-D-Drive\MobCatsOGXboxTitleIDs.db"
    if not os.path.exists(db_path):
        print("db not found:", db_path)
        return 1
    groups = load_groups(db_path)
    print("MobCats distinct title ids:", len(groups))

    # --- og_mobcats.tsv: the resolver's regional-alternates source ----
    with open(OUT, "w", encoding="utf-8", newline="\n") as out:
        out.write("# titleId\tname\tpublisher\tregion\tcertDate\txbeTitle\txdk\taltNames\n")
        for tid in sorted(groups):
            rows = groups[tid]
            tier, full, title_name, filename, aka, publisher, region, year, xdk = canonical_row(rows)
            alts = collect_alts(rows, full)
            out.write("\t".join([
                tid,
                full.replace("\t", " "),
                publisher.replace("\t", " "),
                region.replace("\t", " "),
                year,
                title_name.replace("\t", " "),
                xdk,
                "; ".join(a.replace("\t", " ").replace("\n", " ") for a in alts),
            ]) + "\n")
    print("wrote", OUT)

    # --- merge the missing ids into the shipped registry --------------
    lines = open(OG_LIST, encoding="utf-8", errors="replace").read().splitlines()
    header = lines[0] if lines else "Xbox Game Title\tTitle ID (Hex)\tTitle\tXDK version"
    body = []
    existing_ids = set()
    refreshed = 0
    for line in lines[1:]:
        if not line.strip():
            continue
        cols = line.split("\t")
        tid = (cols[1] if len(cols) > 1 else "").strip().upper()
        if not is_title_id(tid):
            body.append(line)          # rows without an id: carry them through untouched
            continue
        existing_ids.add(tid)
        if JUNK_SUFFIX.search(cols[0] or "") and tid in groups:
            full = canonical_row(groups[tid])[1]
            if full and norm(full) != norm((cols[0] or "").strip()):
                cols[0] = full
                refreshed += 1
        body.append("\t".join(cols))

    added = []
    for tid in sorted(groups):
        if tid in existing_ids:
            continue
        tier, full, title_name, filename, aka, publisher, region, year, xdk = canonical_row(groups[tid])
        if not full:
            continue
        body.append("\t".join([full, tid, title_name, xdk]))
        existing_ids.add(tid)
        added.append(tid)

    with open(OG_LIST, "w", encoding="utf-8", newline="\n") as out:
        out.write(header + "\n")
        out.write("\n".join(body) + "\n")
    print("registry rows now:", len(existing_ids), "| newly added ids:", len(added),
          "| legacy names refreshed:", refreshed)
    for tid in added[:8]:
        print("   added", tid, "|", canonical_row(groups[tid])[1][:44])
    if len(added) > 8:
        print("   ... and", len(added) - 8, "more")
    return 0


if __name__ == "__main__":
    sys.exit(main())
