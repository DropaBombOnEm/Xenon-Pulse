#!/usr/bin/env python3
"""
Phase 2a - fast batch pass: resolve titles whose name matches an IGDB entry exactly.

IGDB accepts a list on `where name = (...)`, so ~120 names are resolved per request
instead of one search per title. Matches are scored with the same rules as the
per-title resolver and written to resolved.tsv, which resolve_igdb.py then skips.
"""
import json
import os
import time
import urllib.request

import resolve_igdb as rig

CHUNK = 120
OUT = rig.OUT
COLUMNS = rig.COLUMNS


def post(tok, body):
    req = urllib.request.Request(rig.GAMES_URL, data=body.encode(),
                                 headers={"Client-ID": rig.CID,
                                          "Authorization": "Bearer " + tok,
                                          "Content-Type": "text/plain"}, method="POST")
    return json.load(urllib.request.urlopen(req, timeout=30))


def main():
    rows = rig.read_index()
    fresh = not os.path.exists(OUT) or os.path.getsize(OUT) == 0
    done = set()
    if not fresh:
        import csv
        with open(OUT, encoding="utf-8") as handle:
            for row in csv.reader(handle, delimiter="\t"):
                # Only rows the asset would actually keep count as done; a stale weak row would
                # otherwise block a later, better resolution (e.g. when regional alternates land).
                if row and len(row) >= 20:
                    try:
                        if float(row[19]) >= 55:
                            done.add(row[0].upper())
                    except ValueError:
                        pass
    pending = [r for r in rows if r[0].upper() not in done]
    print("index:", len(rows), "done:", len(done), "pending:", len(pending))

    # name (case-folded) -> candidate index rows; the original spelling is sent to IGDB
    by_name = {}
    for cols in pending:
        key = cols[2].strip().lower()
        if not key or ";" in key or '"' in key:
            continue          # un-queryable spelling; the fuzzy pass will handle it
        by_name.setdefault(key, []).append(cols)

    out = open(OUT, "a", encoding="utf-8", newline="\n")
    if fresh:
        out.write("\t".join(COLUMNS) + "\n")
    tok = rig.token()
    names = list(by_name)
    resolved = 0
    errors = 0
    for start in range(0, len(names), CHUNK):
        keys = names[start:start + CHUNK]
        batch = [by_name[k][0][2].strip() for k in keys]
        body = (rig.FIELDS + " where name = (" +
                ",".join('"' + n.replace('"', "") + '"' for n in batch) + "); limit 500;")
        try:
            games = post(tok, body)
        except Exception as error:
            errors += 1
            print("batch error:", error, "| first names:", batch[:3])
            time.sleep(1.0)
            continue
        for game in games:
            for cols in by_name.get((game.get("name") or "").lower(), []):
                tid, plat = cols[0].upper(), int(cols[1])
                if plat not in rig.platform_ids(game):
                    continue
                date = cols[5]
                want_year = int(date[:4]) if len(date) >= 4 and date[:4].isdigit() else 0
                confidence = rig.score_candidate(game, cols[2], want_year)
                if confidence >= 85:
                    out.write("\t".join(
                        str(rig.to_row(tid, game, confidence)[c]) for c in COLUMNS) + "\n")
                    resolved += 1
        out.flush()
        if (start // CHUNK) % 10 == 0:
            with open(rig.PROGRESS, "w", encoding="utf-8") as handle:
                handle.write("batch %d/%d names, resolved %d, errors %d\n"
                             % (start + len(batch), len(names), resolved, errors))
        time.sleep(0.27)
    print("batch pass resolved:", resolved, "errors:", errors)


if __name__ == "__main__":
    main()
