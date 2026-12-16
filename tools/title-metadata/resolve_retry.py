#!/usr/bin/env python3
"""
Phase 2c - a second chance for the ids phase 2 could not match.

Phase 2 leans on IGDB's `search` endpoint with a handful of name variants, which misses real
entries whose catalogue spelling differs a lot: "CSI-Hard Evidence" (IGDB: "CSI: Hard Evidence"),
the all-caps index names, "Madden NFL 08" (two-digit year), region/demo/tm suffixes and so on.
2,653 of the 7,150 ids ended up in resolution_log.tsv.

This pass adds:

  * a wider variant set - marks stripped, colon/dash swapped both ways, two-digit years expanded,
    ALL CAPS title-cased, parenthetical suffixes dropped, leading "The" toggled;
  * a `where platforms = (...) & name ~ *"..."*` substring probe, far more forgiving than
    `search`, narrowed by a year window when the index has a release date;
  * an exact `where name = "..."` attempt for names that differ only in punctuation.

Matches at or above the asset's CONF_MIN are appended to resolved.tsv - the file build_asset.py
and resolve_details.py already read - so the rest of the pipeline picks the recovered titles up
unchanged. Ids that still have no match are only logged.

Usage: python resolve_retry.py [limit]      (limit = resolve only the first N, a smoke test)
"""
import calendar
import csv
import os
import re
import sys
import time

import resolve_igdb as rig

# Windows consoles are cp1252 by default and several catalogue names are not printable there.
try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

SCORE_MIN = 55                 # same floor as build_asset.CONF_MIN
PROBE_MIN = 75                 # the substring probe is looser, so hold it to a near-identical name
RETRY_LOG = os.path.join(rig.ROOT, "retry_log.tsv")
RETRY_PROGRESS = os.path.join(rig.ROOT, "retry_progress.txt")
PLATFORMS = (11, 12)           # Xbox, Xbox 360


def strip_marks(name):
    return re.sub(r"[\u2122\u00ae\u00a9]|\bTM\b|\(tm\)|\(TM\)", " ", name).strip()


def titlecase(name):
    """The index has some ALL CAPS names; IGDB stores the real spelling."""
    if name and name == name.upper() and any(c.isalpha() for c in name):
        small = {"a", "an", "and", "the", "of", "in", "on", "or", "to", "vs", "with", "for"}
        parts = []
        for i, word in enumerate(re.split(r"(\s+)", name.title())):
            if i and word.strip().lower() in small:
                parts.append(word.lower())
            else:
                parts.append(word)
        return "".join(parts)
    return name


def expand_years(name):
    """Some catalogue entries use a two-digit season/series year IGDB spells out (and vice versa)."""
    if re.search(r"\b(19|20)\d{2}\b$", name):
        return name
    short = re.search(r"\s(\d{2})$", name)
    if short:
        value = int(short.group(1))
        return name[: short.start()] + " " + str(2000 + value if value < 50 else 1900 + value)
    return name


def retry_variants(name):
    out = []

    def add(value):
        value = re.sub(r"\s+", " ", strip_marks(value or "")).strip(" -:")
        if value and value not in out:
            out.append(value)

    add(name)
    add(titlecase(name))
    add(expand_years(name))
    add(re.sub(r"\s*[\(\[][^)\]]*[\)\]]\s*$", "", name))
    add(re.sub(r"\s+(?:Xbox Live Arcade|XBLA|Xbox 360|Xbox)$", "", name, flags=re.I))
    add(name[4:] if name.lower().startswith("the ") else "The " + name)
    for a, b in (("-", ": "), (":", " - "), (": ", " "), (" - ", " ")):
        if a in name:
            add(name.replace(a, b))
    for a, b in (("&", "and"), (" and ", " & "), ("_", " ")):
        add(name.replace(a, b))
    head = re.split(r"\s*[:\-]\s*", name, maxsplit=1)
    if len(head) > 1:
        add(head[0])
        add(head[1])
    add(re.sub(r"\s+(?:Ver|Version)\s*[\d.]+.*$", "", name, flags=re.I))
    return out[:7]


def probe(name, want_year, tok):
    """IGDB's `name ~ *"..."*` is a case-insensitive substring match: far more forgiving."""
    core = re.sub(r"[^\w\s]", " ", strip_marks(name))
    core = re.sub(r"\s+", " ", core).strip()
    if len(core) < 3:
        return []
    words = core.split()
    needles = [core]
    if len(words) > 3:
        needles.append(" ".join(words[:3]))
    if len(words) > 1:
        needles.append(words[0])
    seen, games = set(), []
    for needle in needles:
        body = (rig.FIELDS + " where platforms = (" + ",".join(str(p) for p in PLATFORMS) +
                ') & name ~ *"' + needle.replace('"', "") + '"*')
        if want_year:
            low = calendar.timegm((want_year - 2, 1, 1, 0, 0, 0, 0, 0, 0))
            high = calendar.timegm((want_year + 2, 12, 31, 0, 0, 0, 0, 0, 0))
            body += " & first_release_date >= %d & first_release_date <= %d" % (low, high)
        body += "; limit 15;"
        try:
            found = rig.query(body, tok)
        except Exception:
            break
        for game in found:
            if game.get("id") not in seen:
                seen.add(game.get("id"))
                games.append(game)
        if games:
            break
    return games


def best_of(pool, names, want_year, plat):
    best = None
    for game in pool:
        ids = rig.platform_ids(game)
        if ids and plat not in ids:
            continue           # different platform's release (e.g. a PC recomp) - never accept
        score = max((rig.score_candidate(game, n, want_year) for n in names), default=-20)
        if score < SCORE_MIN and rig.known_name_hit(game, names):
            score = SCORE_MIN
        if best is None or score > best[0]:
            best = (score, game)
    return best


def resolve_one(plat, names, want_year, tok):
    """Search with the wider variants, then the substring probe, then an exact name match.
    names[0] is the mainstream (USA-priority) spelling; the rest are regional alternates the
    index carries for OG ids (so a Japanese/PAL disc lands on the same entry as its USA self)."""
    best = None
    name = names[0]

    def consider(candidate):
        nonlocal best
        if candidate and (best is None or candidate[0] > best[0]):
            best = candidate

    for probe_name in names[:3]:
        for variant in retry_variants(probe_name)[:3]:
            pool = rig.query('search "' + variant.replace('"', "") + '"; ' + rig.FIELDS + " limit 10;", tok)
            candidate = best_of(pool, names, want_year, plat)
            if candidate and candidate[0] >= SCORE_MIN:
                return candidate
            consider(candidate)
        candidate = best_of(probe(probe_name, want_year, tok), names, want_year, plat)
        if candidate and candidate[0] >= PROBE_MIN:
            return candidate
    pool = rig.query(rig.FIELDS + ' where name = "' + strip_marks(name).replace('"', "") +
                     '"; limit 5;', tok)
    consider(best_of(pool, names, want_year, plat))
    if best and best[0] >= SCORE_MIN:
        return best
    if best and rig.known_name_hit(best[1], names):
        return (max(best[0], SCORE_MIN), best[1])
    return None


def already_matched():
    done = {}
    if not os.path.exists(rig.OUT):
        return done
    with open(rig.OUT, encoding="utf-8") as handle:
        for row in csv.reader(handle, delimiter="\t"):
            if len(row) >= 20 and row[0]:
                try:
                    done[row[0].upper()] = int(float(row[19]))
                except ValueError:
                    done[row[0].upper()] = 0
    return done


def main():
    limit = int(sys.argv[1]) if len(sys.argv) > 1 and sys.argv[1].isdigit() else 0
    done = already_matched()
    todo = [cols for cols in rig.read_index() if done.get(cols[0].upper(), -1000) < SCORE_MIN]
    if limit:
        todo = todo[:limit]
    print("unmatched to retry:", len(todo), flush=True)

    out = open(rig.OUT, "a", encoding="utf-8", newline="\n")
    log = open(RETRY_LOG, "w", encoding="utf-8", newline="\n")
    tok = rig.token()
    last = [0.0]
    raw_query = rig.query          # captured before the patch, so call() does not recurse

    def call(body, _token=None):
        delay = 0.28 - (time.time() - last[0])
        if delay > 0:
            time.sleep(delay)
        last[0] = time.time()
        for attempt in range(4):
            try:
                return raw_query(body, tok)
            except Exception as error:
                if "429" in str(error) or "Too Many" in str(error):
                    time.sleep(1.5 * (attempt + 1))
                    continue
                raise
        return []

    rig.query = call          # every query below goes through the rate limiter
    recovered = 0
    for i, cols in enumerate(todo):
        tid, plat, name = cols[0].upper(), int(cols[1]), cols[2]
        date = cols[5]
        want_year = int(date[:4]) if len(date) >= 4 and date[:4].isdigit() else 0
        names = [name]
        if len(cols) > 9:
            names += [a.strip() for a in cols[9].split(";") if a.strip() and a.strip() != name]
        try:
            found = resolve_one(plat, names, want_year, tok)
        except Exception as error:
            log.write("%s\tERROR\t%s\t%s\n" % (tid, error, name))
            log.flush()
            time.sleep(1.0)
            continue
        if found:
            score, game = found
            row = rig.to_row(tid, game, score)
            out.write("\t".join(str(row[c]) for c in rig.COLUMNS) + "\n")
            out.flush()
            recovered += 1
            log.write("%s\tRECOVERED\t%d\t%s\t->\t%s\n" % (tid, score, name, row["name"]))
        else:
            log.write("%s\tSTILL_UNMATCHED\t%d\t%s\n" % (tid, plat, name))
        log.flush()
        if (i + 1) % 25 == 0 or i + 1 == len(todo):
            with open(RETRY_PROGRESS, "w", encoding="utf-8") as handle:
                handle.write("done %d/%d recovered %d last=%s\n" %
                             (i + 1, len(todo), recovered, name))
            print(" ...", i + 1, "/", len(todo), "recovered:", recovered, flush=True)
    out.close()
    log.close()
    print("retry finished; recovered:", recovered, "of", len(todo))


if __name__ == "__main__":
    main()
