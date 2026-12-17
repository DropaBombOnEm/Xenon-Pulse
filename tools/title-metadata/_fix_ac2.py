#!/usr/bin/env python3
"""One-off: re-point 5553083B to the real Assassin's Creed II IGDB record and re-fetch it.

- queries IGDB by slug assassin-s-creed-ii
- rebuilds the resolved.tsv row (confidence 100) and details.tsv row for that id
- pins 5553083B -> real id in title_igdb_pins.tsv
- deletes the stale bundled cover so fetch_covers regenerates it
"""
import csv
import os
import sys

import resolve_igdb as rig
import resolve_details as rd

TID = "5553083B"
SLUG = "assassin-s-creed-ii"


def union_fields():
    def bare(s):
        s = (s or "").strip().rstrip(";")
        if s.lower().startswith("fields "):
            s = s.split(" ", 1)[1]
        return s

    parts = []
    for tok in (bare(rig.FIELDS) + "," + bare(rd.FIELDS)).split(","):
        tok = tok.strip()
        if tok and tok not in parts:
            parts.append(tok)
    return "fields " + ",".join(parts) + ";"


def fetch_game(tok):
    rows = rig.query(union_fields() + ' where slug = "%s"; limit 1;' % SLUG, tok)
    if not rows:
        raise SystemExit("no IGDB row for slug %r" % SLUG)
    game = rows[0]
    print("matched igdb id:", game.get("id"), "name:", game.get("name"),
          "slug:", game.get("slug"), flush=True)
    return game


def rewrite(path, key_col, rows_by_key, header=True):
    out_rows = []
    with open(path, encoding="utf-8", errors="replace", newline="") as handle:
        reader = csv.reader(handle, delimiter="\t")
        for i, row in enumerate(reader):
            if header and i == 0:
                out_rows.append(row)
                continue
            if row and row[key_col]:
                if row[key_col].strip().upper() in rows_by_key:
                    continue
            out_rows.append(row)
    for row in rows_by_key.values():
        out_rows.append(row)
    with open(path, "w", encoding="utf-8", newline="", errors="replace") as handle:
        writer = csv.writer(handle, delimiter="\t", lineterminator="\n")
        writer.writerows(out_rows)


def main():
    tok = rig.token()
    game = fetch_game(tok)

    resolved = rig.to_row(TID, game, 100)
    resolved_line = [str(resolved[c]) for c in rig.COLUMNS]
    print("resolved ->", "\t".join(resolved_line)[:160], flush=True)

    rating_ids = [r for r in (game.get("age_ratings") or []) if isinstance(r, int)]
    ratings = rd.age_rating_map(tok, rating_ids) if rating_ids else {}
    detail = rd.to_row(game, ratings)
    detail_line = [str(detail[c]) for c in rd.COLUMNS]
    print("details -> id", detail.get("igdbId"), "cover", detail.get("coverImageId"),
          "rating", detail.get("totalRating"), flush=True)

    rewrite(rig.OUT, 0, {TID: resolved_line})
    print("resolved.tsv patched", flush=True)

    rewrite(rd.OUT, 0, {str(detail["igdbId"]): detail_line})
    print("details.tsv patched", flush=True)

    pin = TID + "\t" + str(game["id"])
    with open(rig.PINS, encoding="utf-8") as handle:
        pins_text = handle.read()
    if TID not in pins_text.split():
        with open(rig.PINS, "a", encoding="utf-8") as handle:
            handle.write(pin + "\n")
        print("pin added:", pin, flush=True)
    else:
        print("pin already present", flush=True)

    cover = os.path.join(rig.ASSETS, "covers", TID + ".jpg")
    if os.path.exists(cover):
        os.remove(cover)
        print("stale cover removed for regeneration", flush=True)


if __name__ == "__main__":
    main()
