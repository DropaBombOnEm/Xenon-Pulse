#!/usr/bin/env python3
"""
Recovery pass - find IGDB entries for the still-unmatched titles by probing IGDB's
`alternative_names` field (and the display name), not just the search endpoint.

The catalogue spellings are often mangled ("Assassins CreedIV Black Flag", "ARMORED CORE4")
or regional, and IGDB keeps the real entries under alternative names. This pass runs
`name ~ *"needle"* | alternative_names.name ~ *"needle"*` for each title's most distinctive
word phrases, scores candidates against EVERY known name (primary + regional alternates) and
accepts a hit at >= build_asset's CONF_MIN or when the candidate's IGDB name / alternative
names match one of ours. Recovered rows are appended to resolved.tsv for the normal pipeline.

Usage: python _recover_igdb.py [include-indie]   (pass "indie" to sweep the XBLIG block too)
"""
import calendar
import os
import re
import sys
import time

import resolve_igdb as rig
import resolve_retry as rtry

ROOT = os.path.dirname(os.path.abspath(__file__))
SCORE_MIN = 55
PLATFORMS = (11, 12)

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

known = rtry.already_matched()


def needles_from_names(names):
    """Distinctive word phrases to substring-match against IGDB names + alternative names."""
    out, seen = [], set()

    def add(phrase):
        phrase = re.sub(r"\s+", " ", (phrase or "")).strip()
        key = phrase.lower()
        if not phrase or len(phrase) < 4 or key in seen:
            return
        seen.add(key)
        out.append(phrase)

    ordered = [n for n in names if n]
    for name in ordered[:1]:
        words = re.findall(r"[a-z0-9]+", name.lower())
        if len(words) >= 2:
            add(" ".join(words[-2:]))          # distinctive tail: "black flag"
        add(name)                               # the full spelling ("Madden 2002")
        if len(words) >= 2:
            add(" ".join(words[:2]))            # head: "assassins creediv" hmm - last-2 more useful
        if words and len(words[-1]) >= 4:
            add(words[-1])                      # single distinctive word: "bots", "flag"
    if not out:
        for name in ordered[1:]:
            words = re.findall(r"[a-z0-9]+", name.lower())
            if len(words) >= 2:
                add(" ".join(words[-2:]))
            if out:
                break
    return out[:4]


def find(names, want_year):
    best = None
    for needle in needles_from_names(names):
        core = needle.replace('"', '')
        body = (rig.FIELDS + " where platforms = (" + ",".join(str(p) for p in PLATFORMS) +
                ") & (name ~ *\"" + core + "\"* | " +
                "alternative_names.name ~ *\"" + core + "\"*)")
        if want_year:
            low = calendar.timegm((want_year - 3, 1, 1, 0, 0, 0, 0, 0, 0))
            high = calendar.timegm((want_year + 3, 12, 31, 0, 0, 0, 0, 0, 0))
            body += " & first_release_date >= %d & first_release_date <= %d" % (low, high)
        body += "; limit 20;"
        try:
            pool = call(body)
        except Exception:
            continue
        pool = [g for g in pool
                if not rig.platform_ids(g) or any(p in rig.platform_ids(g) for p in PLATFORMS)]
        for game in pool:
            score = rig.score_names(game, names, want_year)
            if best is None or score > best[0]:
                best = (score, game)
        if best and best[0] >= SCORE_MIN:
            return best
    return best


def main():
    include_indie = len(sys.argv) > 1 and sys.argv[1].strip().lower() == "indie"
    todo = [
        cols for cols in rig.read_index()
        if known.get(cols[0].upper(), -1000) < SCORE_MIN
        and not cols[0].startswith(("00", "FFFE", "FFFF", "C0DE"))
        and (include_indie or not cols[0].startswith(("5855", "5850")))
    ]
    print("titles to recover:", len(todo), "(indie included: %s)" % include_indie, flush=True)
    if not todo:
        return

    global call
    tok = rig.token()
    last = [0.0]
    raw = rig.query

    def call(body, _token=None):
        delay = 0.28 - (time.time() - last[0])
        if delay > 0:
            time.sleep(delay)
        last[0] = time.time()
        for attempt in range(4):
            try:
                return raw(body, tok)
            except Exception as error:
                if "429" in str(error) or "Too Many" in str(error):
                    time.sleep(1.5 * (attempt + 1))
                    continue
                raise
        return []

    out = open(rig.OUT, "a", encoding="utf-8", newline="\n")
    recovered = 0
    for i, cols in enumerate(todo):
        tid = cols[0].upper()
        date = cols[5]
        want_year = int(date[:4]) if len(date) >= 4 and date[:4].isdigit() else 0
        names = [cols[2]]
        if len(cols) > 9:
            names += [a.strip() for a in cols[9].split(";") if a.strip()]
        try:
            found = find(names, want_year)
        except Exception as error:
            print(tid, "ERR", error, flush=True)
            time.sleep(1.0)
            continue
        if found and found[0] >= SCORE_MIN:
            row = rig.to_row(tid, found[1], found[0])
            out.write("\t".join(str(row[c]) for c in rig.COLUMNS) + "\n")
            out.flush()
            recovered += 1
            print(tid, "->", row["igdbId"], "|", row["name"][:44], "conf", found[0], flush=True)
        if (i + 1) % 50 == 0:
            print(" ...", i + 1, "recovered", recovered, flush=True)
    out.close()
    print("recovery finished; recovered:", recovered, "of", len(todo), flush=True)


if __name__ == "__main__":
    main()
