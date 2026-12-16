#!/usr/bin/env python3
"""
Remove every resolved match that points at a release not on the title's console (e.g. the
"- XBE Recomp" PC reimplementations that beat the Xbox originals on name), then re-resolve
the retail OG / XBLA / 360 ids with platform enforcement. Curated pins bypass the search.

Usage: python _fix_platforms.py
"""
import csv
import os
import sys
import time

import resolve_igdb as rig
import resolve_retry as rtry

ROOT = os.path.dirname(os.path.abspath(__file__))
OUT = rig.OUT
PINS_TSV = rig.PINS
SCORE_MIN = 55
try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

index_plat = {}
for cols in rig.read_index():
    if len(cols) >= 2:
        index_plat[cols[0].upper()] = cols[1].strip()


def load_pins_map():
    pins = {}
    with open(PINS_TSV, encoding="utf-8") as handle:
        for line in handle:
            parts = line.split("\t")
            if len(parts) >= 2 and parts[0].strip() and parts[1].strip().isdigit():
                extras = [p.strip().lower() for p in parts[2].split(",")] if len(parts) > 2 and parts[2].strip() else []
                pins[parts[0].strip().upper()] = (parts[1].strip(), extras)
    return pins


def prunable(cols):
    """A kept match must include the target console in its platform labels, or carry none."""
    labels = (cols[12] if len(cols) > 12 else "").strip()
    if not labels:
        return False
    return "xbox" not in labels.lower()


pins = load_pins_map()
kept = []
pruned = []
with open(OUT, encoding="utf-8") as handle:
    for row in csv.reader(handle, delimiter="\t"):
        if not row or not any(row):
            continue
        if row[0] == "titleId":
            kept.append(row)
            continue
        try:
            confidence = float(row[19]) if len(row) > 19 else -1
        except ValueError:
            confidence = -1
        if confidence >= SCORE_MIN and prunable(row) and row[0].upper() in index_plat:
            pruned.append(row)
        else:
            kept.append(row)

with open(OUT, "w", encoding="utf-8", newline="\n") as handle:
    for row in kept:
        handle.write("\t".join(row) + "\n")
print("pruned wrong-platform matches:", len(pruned), flush=True)

by_target = {}
for row in pruned:
    by_target.setdefault(index_plat.get(row[0].upper(), "?"), []).append(row)
for target, rows in sorted(by_target.items()):
    print("  target-platform %s: %d pruned" % (target, len(rows)), flush=True)

# Re-resolve the retail (non-Indie) pruned ids with platform enforcement + pins.
known = rtry.already_matched()
retail = [
    cols for cols in rig.read_index()
    if index_plat.get(cols[0].upper()) in ("11", "12")
    and not cols[0].startswith(("5855", "5850"))
    and known.get(cols[0].upper(), -1000) < SCORE_MIN
]
print("retail ids lacking a confident platform-correct match:", len(retail), flush=True)
if not retail:
    sys.exit(0)


def needles(names):
    import re as _re
    out, seen = [], set()

    def add(value):
        value = _re.sub(r"\s+", " ", (value or "")).strip()
        key = value.lower()
        if not value or len(value) < 4 or key in seen:
            return
        seen.add(key)
        out.append(value)

    for name in names[:1]:
        words = _re.findall(r"[a-z0-9]+", name.lower())
        if len(words) >= 2:
            add(" ".join(words[-2:]))
        add(name)
        if len(words) >= 2:
            add(" ".join(words[:2]))
        if words and len(words[-1]) >= 4:
            add(words[-1])
    return out[:4]


tok = rig.token()
last = [0.0]


def call(body, _token=None):
    delay = 0.28 - (time.time() - last[0])
    if delay > 0:
        time.sleep(delay)
    last[0] = time.time()
    for attempt in range(4):
        try:
            return rig.query(body, tok)
        except Exception as error:
            if "429" in str(error) or "Too Many" in str(error):
                time.sleep(1.5 * (attempt + 1))
                continue
            raise
    return []


def find(plat, names, want_year):
    best = None
    for needle in needles(names):
        core = needle.replace('"', "")
        body = (rig.FIELDS + " where platforms = (" + str(plat) + ") & "
                "(name ~ *\"" + core + "\"* | alternative_names.name ~ *\"" + core + "\"*)")
        body += "; limit 20;"
        try:
            pool = call(body)
        except Exception:
            continue
        pool = [game for game in pool if rig.platform_ok(game, plat)]
        for game in pool:
            score = rig.score_names(game, names, want_year)
            if best is None or score > best[0]:
                best = (score, game)
        if best and best[0] >= SCORE_MIN:
            return best
    return best


out = open(OUT, "a", encoding="utf-8", newline="\n")
recovered = 0
for row in retail:
    tid = row[0].upper()
    target = int(index_plat[tid])
    date = row[5] if len(row) > 5 else ""
    want_year = int(date[:4]) if len(date) >= 4 and date[:4].isdigit() else 0
    names = [row[2]]
    if len(row) > 9 and row[9].strip():
        names += [a.strip() for a in row[9].split(";") if a.strip() and a.strip() != row[2]]
    try:
        if tid in pins:
            pin_id, extras = pins[tid]
            pool = call(rig.FIELDS + " where id = " + pin_id + "; limit 1;")
            game = next((g for g in pool if rig.platform_ok(g, target)), None)
            if game is None:
                # A pin's extra-platform column overrides IGDB's (possibly wrong) list.
                want = "xbox" if target == 11 else "xbox 360"
                if any(ext and want.startswith(ext) for ext in extras):
                    game = next((g for g in pool), None)
            # A curated pin is authoritative: it must win regardless of name similarity.
            found = (max(rig.score_names(game, names, want_year), 95), game) if game else None
        else:
            found = find(target, names, want_year)
    except Exception as error:
        print(tid, "ERR", error, flush=True)
        time.sleep(1.0)
        continue
    if found and found[0] >= SCORE_MIN:
        recovered_row = rig.to_row(tid, found[1], found[0])
        out.write("\t".join(str(recovered_row[c]) for c in rig.COLUMNS) + "\n")
        out.flush()
        recovered += 1
        print(tid, "->", recovered_row["igdbId"], "|", recovered_row["name"][:40], "conf",
              recovered_row["confidence"], flush=True)
out.close()
print("re-resolved:", recovered, "of", len(retail), flush=True)
