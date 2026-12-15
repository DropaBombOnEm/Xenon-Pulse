#!/usr/bin/env python3
"""
Phase 4 - merge the master index with the IGDB resolution into the bundled asset
shipped as app/src/main/assets/title_metadata.tsv.

Every indexed title id gets exactly one row. High-confidence IGDB matches supply the
display name and the full field set; everything else keeps the catalogue/index data
(x360db developer/publisher/date/genre/boxart or the bundled name).

Columns (tab separated, 37):
  titleId  platform  igdbId  name  developer  publisher  releaseDate  genres  themes
  gameModes  perspectives  platforms  keywords  altTitles  rating  totalRating
  totalRatingCount  aggregatedRating  gameType  status  hypes  follows  coverUrl
  igdbUrl  synopsis  storyline  screenshots  artworks  videos  websites  ageRatings
  collection  franchise  engine  multiplayer  releaseDates  similarGames
"""
import csv
import os

ROOT = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.normpath(os.path.join(ROOT, "..", "..", "app", "src", "main", "assets"))
INDEX = os.path.join(ROOT, "title_index.tsv")
RESOLVED = os.path.join(ROOT, "resolved.tsv")
DETAILS = os.path.join(ROOT, "details.tsv")
OUT = os.path.join(ASSETS, "title_metadata.tsv")
CONF_MIN = 55          # matches weaker than this keep the catalogue data instead
COVER_BASE = "https://images.igdb.com/igdb/image/upload/t_cover_big_2x/"

COLUMNS = ["titleId", "platform", "igdbId", "name", "developer", "publisher", "releaseDate",
           "genres", "themes", "gameModes", "perspectives", "platforms", "keywords", "altTitles",
           "rating", "totalRating", "totalRatingCount", "aggregatedRating", "gameType", "status",
           "hypes", "follows", "coverUrl", "igdbUrl", "synopsis", "storyline", "screenshots",
           "artworks", "videos", "websites", "ageRatings", "collection", "franchise", "engine",
           "multiplayer", "releaseDates", "similarGames"]

DETAIL_COLUMNS = ["totalRating", "totalRatingCount", "aggregatedRating", "gameType", "status",
                  "hypes", "follows", "screenshots", "artworks", "videos", "websites",
                  "ageRatings", "collection", "franchise", "engine", "multiplayer",
                  "releaseDates", "similarGames"]

# details.tsv column index for each asset column (see resolve_details.COLUMNS)
DETAIL_SOURCE = {"totalRating": 2, "totalRatingCount": 3, "aggregatedRating": 4, "gameType": 6,
                 "status": 7, "hypes": 8, "follows": 9, "screenshots": 11, "artworks": 12,
                 "videos": 13, "websites": 14, "ageRatings": 15, "collection": 16,
                 "franchise": 17, "engine": 18, "multiplayer": 19, "releaseDates": 20,
                 "similarGames": 21}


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


def main():
    resolved = {}
    for cols in read_tsv(RESOLVED):
        if len(cols) >= 20:
            resolved[cols[0].upper()] = cols

    details = {}
    for cols in read_tsv(DETAILS):
        if len(cols) >= 22 and cols[0].isdigit():
            details[cols[0]] = cols

    index = read_tsv(INDEX)
    out = open(OUT, "w", encoding="utf-8", newline="\n")
    out.write("# " + "\t".join(COLUMNS) + "\n")
    matched = low = detailed = 0
    for cols in index:
        if len(cols) < 9:
            continue
        row = {"titleId": cols[0].upper(), "platform": cols[1], "igdbId": "", "name": cols[2],
               "developer": cols[3], "publisher": cols[4], "releaseDate": cols[5],
               "genres": cols[6], "themes": "", "gameModes": "", "perspectives": "",
               "platforms": "", "keywords": "", "altTitles": "", "rating": "", "coverUrl": cols[7],
               "igdbUrl": "", "synopsis": "", "storyline": ""}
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
                row["synopsis"] = res[17]
                row["storyline"] = res[18]
                detail = details.get(res[1])
                if detail:
                    detailed += 1
                    for column in DETAIL_COLUMNS:
                        row[column] = detail[DETAIL_SOURCE[column]]
            else:
                low += 1
        out.write("\t".join([str(row[c]).replace("\t", " ") for c in COLUMNS]) + "\n")
    out.close()
    print("index rows:", len(index), "igdb-matched:", matched,
          "with rich details:", detailed, "kept catalogue data:", low)
    print("wrote", OUT, os.path.getsize(OUT), "bytes")


if __name__ == "__main__":
    main()
