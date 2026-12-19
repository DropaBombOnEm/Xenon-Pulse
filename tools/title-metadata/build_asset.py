#!/usr/bin/env python3
"""
Phase 4 - merge the master index with the IGDB resolution into the bundled asset
shipped as app/src/main/assets/title_metadata.tsv.

Every indexed title id gets exactly one row. High-confidence IGDB matches supply the
display name and the full field set; everything else keeps the catalogue/index data
(x360db developer/publisher/date/genre/boxart or the bundled name). IGDB-less titles can be hand-filled via manual_entries.tsv.

Duplicate ids for the same game (retail, Platinum Hits, region SKUs - all resolving to the
same IGDB record) are merged into one canonical row; alternateTitleIds keeps every dropped
id so all of them still resolve, and the merge never crosses console or game-type lines
(OG Xbox vs Xbox 360 vs XBLA vs the XBLIG indie block).

Dates are normalised to `Month d, YYYY` (no leading zero), and the per-console label
"PC (Microsoft Windows)" becomes "PC (Windows)".

Columns (tab separated, 38):
  titleId  platform  igdbId  name  developer  publisher  releaseDate  genres  themes
  gameModes  perspectives  platforms  keywords  altTitles  rating  totalRating
  totalRatingCount  aggregatedRating  gameType  status  hypes  follows  coverUrl
  igdbUrl  synopsis  storyline  screenshots  artworks  videos  websites  ageRatings
  collection  franchise  engine  multiplayer  releaseDates  similarGames
  alternateTitleIds
"""
import csv
import os
import re

ROOT = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.normpath(os.path.join(ROOT, "..", "..", "app", "src", "main", "assets"))
INDEX = os.path.join(ROOT, "title_index.tsv")
RESOLVED = os.path.join(ROOT, "resolved.tsv")
DETAILS = os.path.join(ROOT, "details.tsv")
DESCRIPTIONS = os.path.join(ROOT, "descriptions.tsv")
MANUAL = os.path.join(ROOT, "manual_entries.tsv")
NAME_OVERRIDES = os.path.join(ROOT, "name_overrides.tsv")
OUT = os.path.join(ASSETS, "title_metadata.tsv")
CONF_MIN = 55          # matches weaker than this keep the catalogue data instead
COVER_BASE = "https://images.igdb.com/igdb/image/upload/t_cover_big_2x/"

COLUMNS = ["titleId", "platform", "igdbId", "name", "developer", "publisher", "releaseDate",
           "genres", "themes", "gameModes", "perspectives", "platforms", "keywords", "altTitles",
           "rating", "totalRating", "totalRatingCount", "aggregatedRating", "gameType", "status",
           "hypes", "follows", "coverUrl", "igdbUrl", "synopsis", "storyline", "screenshots",
           "artworks", "videos", "websites", "ageRatings", "collection", "franchise", "engine",
           "multiplayer", "releaseDates", "similarGames", "alternateTitleIds"]

DETAIL_COLUMNS = ["totalRating", "totalRatingCount", "aggregatedRating", "gameType", "status",
                  "hypes", "follows", "screenshots", "artworks", "videos", "websites",
                  "ageRatings", "collection", "franchise", "engine", "multiplayer",
                  "releaseDates", "similarGames"]

# details.tsv column index for each asset column (see resolve_details.COLUMNS)
DETAIL_SOURCE = {"totalRating": 2, "totalRatingCount": 3, "aggregatedRating": 4, "gameType": 6,
                 "status": 7, "hypes": 8, "follows": 9, "screenshots": 11, "artworks": 12,
                 "videos": 13, "websites": 14, "ageRatings": 15, "collection": 16,
                 "franchise": 17, "engine": 18, "multiplayer": 19, "releaseDates": 20,
                 "similarGames": 21, "synopsis": 22, "storyline": 23}

MONTH_NAMES = {1: "Jan", 2: "Feb", 3: "Mar", 4: "Apr", 5: "May", 6: "Jun",
               7: "Jul", 8: "Aug", 9: "Sep", 10: "Oct", 11: "Nov", 12: "Dec"}
MONTH_LOOKUP = {name.lower(): name for name in MONTH_NAMES.values()}


def read_tsv(path, skip_header=True):
    rows = []
    if not os.path.exists(path):
        return rows
    with open(path, encoding="utf-8", errors="replace") as handle:
        for i, line in enumerate(handle):
            if line.startswith("#") or not line.strip():
                continue
            if skip_header and i == 0:
                continue
            rows.append([c.strip() for c in line.rstrip("\n").split("\t")])
    return rows

def format_date(text):
    """Render every date we can parse as `Jan 3, 2003` - no leading zero on the day."""
    text = (text or "").strip()
    if not text or text.lower() in ("n/a", "na", "unknown", "none"):
        return ""
    month = re.match(r"([A-Za-z]{3,})[.]?\s+(\d{1,2})[.,]?\s+(\d{4})$", text)
    if month:
        key = month.group(1).lower()[:3]
        if key in MONTH_LOOKUP:
            return "%s %d, %s" % (MONTH_LOOKUP[key], int(month.group(2)), month.group(3))
        return text
    iso = re.match(r"(\d{4})-(\d{1,2})-(\d{1,2})$", text)
    if iso and int(iso.group(2)) in MONTH_NAMES:
        return "%s %d, %s" % (MONTH_NAMES[int(iso.group(2))], int(iso.group(3)), iso.group(1))
    year_month = re.match(r"(\d{4})-(\d{1,2})$", text)
    if year_month and int(year_month.group(2)) in MONTH_NAMES:
        return "%s %s" % (MONTH_NAMES[int(year_month.group(2))], year_month.group(1))
    return text


def clean_release_dates(text):
    """Normalise `console|date|region ; ...` entries and shorten PC's label."""
    if not text:
        return ""
    out = []
    for entry in text.split(" ; "):
        parts = entry.split("|")
        if parts:
            parts[0] = parts[0].replace("PC (Microsoft Windows)", "PC (Windows)")
        if len(parts) >= 2:
            parts[1] = format_date(parts[1])
        out.append("|".join(parts))
    return " ; ".join(out)


def title_game_type(title_id, platform):
    """XBLA (5841...) and the XBLIG/XNA indie block (5855.../5850...) are their own game types
    even though all of them are Xbox 360 entries in IGDB - they must never merge with one
    another or with retail."""
    if title_id.startswith("5841"):
        return "XBLA"
    if title_id.startswith(("5855", "5850")):
        return "INDIE"
    return "PLATFORM:" + platform


def name_key(value):
    return re.sub(r"[^a-z0-9]+", "", (value or "").lower())


def name_similarity(a, b):
    """0 = unrelated, 1 = one contains the other, 2 = identical (ignoring punctuation)."""
    na, nb = name_key(a), name_key(b)
    if na and na == nb:
        return 2
    if na and nb and (na in nb or nb in na):
        return 1
    return 0


def dedupe_key(row):
    """Same IGDB id or, for IGDB-less rows, the same normalised name + type + year."""
    if row["igdbId"]:
        return ("ig", row["igdbId"], title_game_type(row["titleId"], row["platform"]))
    name = re.sub(r"[^a-z0-9]+", " ", row["name"].lower()).strip()
    if not name:
        return None
    year = re.match(r"(\d{4})", row["releaseDate"])
    return ("name", title_game_type(row["titleId"], row["platform"]), name,
            year.group(1) if year else "")



def main():
    resolved = {}
    for cols in read_tsv(RESOLVED):
        if len(cols) >= 20:
            resolved[cols[0].upper()] = cols

    details = {}
    for cols in read_tsv(DETAILS):
        if len(cols) >= 24 and cols[0].isdigit():
            details[cols[0]] = cols

    descriptions = {}
    for cols in read_tsv(DESCRIPTIONS):
        if len(cols) >= 2:
            descriptions[cols[0].upper()] = cols
    manual = {}
    for cols in read_tsv(MANUAL):
        if cols and cols[0]:
            manual[cols[0].upper()] = cols

    overrides = {}
    for cols in read_tsv(NAME_OVERRIDES):
        if len(cols) >= 2 and cols[0]:
            overrides[cols[0].upper()] = cols[1]

    index = read_tsv(INDEX)
    out = open(OUT, "w", encoding="utf-8", newline="\n")
    out.write("# " + "\t".join(COLUMNS) + "\n")
    matched = low = detailed = merged = manual_used = 0
    canonical = {}
    order = []
    for cols in index:
        if len(cols) < 9:
            continue
        row = {"titleId": cols[0].upper(), "platform": cols[1], "igdbId": "",
               "catalogueName": cols[2], "name": cols[2],
               "developer": cols[3], "publisher": cols[4], "releaseDate": cols[5],
               "genres": cols[6], "themes": "", "gameModes": "", "perspectives": "",
               "platforms": "", "keywords": "", "altTitles": "", "rating": "", "coverUrl": cols[7],
               "igdbUrl": "", "synopsis": "", "storyline": "", "alternateTitleIds": ""}
        for column in DETAIL_COLUMNS:
            row[column] = ""
        res = resolved.get(row["titleId"])
        if res:
            try:
                confidence = int(float(res[19]))
            except ValueError:
                confidence = 0
            if confidence >= CONF_MIN:
                matched += 1
                row["igdbId"] = res[1]
                row["name"] = res[2] or row["name"]
                row["developer"] = res[5] or row["developer"]
                row["publisher"] = res[6] or row["publisher"]
                row["releaseDate"] = res[7] or row["releaseDate"]
                row["genres"] = res[8] or row["genres"]
                row["themes"] = res[9]
                row["gameModes"] = res[10]
                row["perspectives"] = res[11]
                row["platforms"] = res[12]
                row["keywords"] = res[13]
                row["altTitles"] = res[14]
                row["rating"] = res[15]
                if res[16]:
                    row["coverUrl"] = COVER_BASE + res[16] + ".jpg"
                if res[3]:
                    row["igdbUrl"] = "https://www.igdb.com/games/" + res[3]
                detail = details.get(res[1])
                if detail:
                    detailed += 1
                    for column in DETAIL_COLUMNS + ["synopsis", "storyline"]:
                        value = detail[DETAIL_SOURCE[column]]
                        if column == "synopsis":
                            row["synopsis"] = value or row["synopsis"]
                        elif column == "storyline":
                            row["storyline"] = value or row["storyline"]
                        else:
                            row[column] = value
            else:
                low += 1
        description = descriptions.get(row["titleId"])
        if description:
            if not row["synopsis"]:
                row["synopsis"] = description[1]
            if not row["storyline"] and len(description) > 2:
                row["storyline"] = description[2]
        entry = manual.get(row["titleId"])
        if entry and not row["igdbId"]:
            entry = entry + [""] * 12
            if entry[1]:
                row["name"] = entry[1]
            if entry[2]:
                row["developer"] = entry[2]
            if entry[3]:
                row["publisher"] = entry[3]
            if entry[4]:
                row["releaseDate"] = entry[4]
            if entry[5]:
                row["genres"] = entry[5]
            if entry[6]:
                row["themes"] = entry[6]
            if entry[7]:
                row["gameModes"] = entry[7]
            if entry[8]:
                row["perspectives"] = entry[8]
            if entry[9]:
                row["platforms"] = entry[9]
            if entry[10]:
                row["keywords"] = entry[10]
            if entry[11]:
                row["altTitles"] = entry[11]
            if entry[12]:
                row["synopsis"] = entry[12]
            if entry[13]:
                row["storyline"] = entry[13]
            manual_used += 1
        override = overrides.get(row["titleId"])
        if override:
            row["name"] = override
        row["releaseDate"] = format_date(row["releaseDate"])
        row["releaseDates"] = clean_release_dates(row["releaseDates"])
        row["platforms"] = row["platforms"].replace("PC (Microsoft Windows)", "PC (Windows)")
        key = dedupe_key(row)
        if key is None:
            order.append(row)
            continue
        existing = canonical.get(key)
        if existing is None:
            canonical[key] = row
            order.append(row)
            continue
        merged += 1
        # Regional id-spellings that resolve to the same IGDB game share one row; the canonical
        # one should be the id whose own name best matches IGDB (the mainstream/USA spelling), so
        # a Japanese or PAL disc folds into its USA counterpart instead of leading the listing.
        canonical_row, folded = existing, row
        if (existing["igdbId"] and row["igdbId"] == existing["igdbId"] and res and res[2] and
                name_similarity(row["catalogueName"], res[2]) >
                name_similarity(existing["catalogueName"], res[2])):
            canonical_row, folded = row, existing
            canonical[key] = canonical_row
            order[order.index(existing)] = canonical_row
        if canonical_row["alternateTitleIds"]:
            canonical_row["alternateTitleIds"] += "," + folded["titleId"]
        else:
            # A swapped-in canonical takes over the alternates the previous canonical had
            # already accumulated (the folded row may itself be one of those alternates' home).
            prior = folded["alternateTitleIds"] + "," if folded["alternateTitleIds"] else ""
            canonical_row["alternateTitleIds"] = prior + folded["titleId"]
    for row in order:
        out.write("\t".join([str(row[c]).replace("\t", " ") for c in COLUMNS]) + "\n")
    out.close()
    print("index rows:", len(index), "igdb-matched:", matched,
          "with rich details:", detailed, "kept catalogue data:", low)
    print("rows after dedupe:", len(order), "merged title ids:", merged)
    print("manual-filled rows:", manual_used)
    print("wrote", OUT, os.path.getsize(OUT), "bytes")


if __name__ == "__main__":
    main()

