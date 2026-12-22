#!/usr/bin/env python3
"""
Phase 2 - resolve every indexed title id to one IGDB entry and capture all its fields.

Resumable: rows already present in resolved.tsv are skipped, so re-running continues
where it left off. Curated pins (title_igdb_pins.tsv) short-circuit the search.
Progress is written to progress.txt; anything weak lands in resolution_log.tsv.

Output: resolved.tsv (tab separated, all fields).
"""
import csv
import difflib
import json
import os
import re
import sys
import time
import urllib.request

ROOT = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.normpath(os.path.join(ROOT, "..", "..", "app", "src", "main", "assets"))
INDEX = os.path.join(ROOT, "title_index.tsv")
PINS = os.path.join(ASSETS, "title_igdb_pins.tsv")
OUT = os.path.join(ROOT, "resolved.tsv")
LOG = os.path.join(ROOT, "resolution_log.tsv")
PROGRESS = os.path.join(ROOT, "progress.txt")

CREDENTIALS = os.path.join(ROOT, "credentials.json")


def load_credentials():
    """Reads the git-ignored credentials.json next to this script; ("", "") when absent."""
    try:
        with open(CREDENTIALS, encoding="utf-8") as handle:
            data = json.load(handle)
    except (OSError, ValueError):
        return "", ""
    return str(data.get("client_id", "")).strip(), str(data.get("client_secret", "")).strip()


CID, SEC = load_credentials()
GAMES_URL = "https://api.igdb.com/v4/games"
FIELDS = ("fields slug,name,summary,storyline,rating,first_release_date,category,version_parent,"
          "genres.name,themes.name,game_modes.name,player_perspectives.name,platforms.id,"
          "platforms.name,keywords.name,alternative_names.name,cover.image_id,"
          "involved_companies.developer,involved_companies.publisher,"
          "involved_companies.company.name;")

COLUMNS = ["titleId", "igdbId", "name", "slug", "year", "developer", "publisher",
           "releaseDate", "genres", "themes", "gameModes", "perspectives", "platforms",
           "keywords", "altTitles", "rating", "coverImageId", "synopsis", "storyline",
           "confidence"]


def platform_ids(game):
    return [p.get("id") for p in (game.get("platforms") or []) if isinstance(p, dict)]


def platform_ok(game, plat):
    """A match must be for the requested console, unless IGDB carries no platform data at all
    (an incomplete record - the only acceptable ambiguity). This stops a PC recomp/port from
    winning a name match over the console original."""
    ids = platform_ids(game)
    return not ids or plat in ids


def score_candidate(game, wanted, want_year):
    cand = game.get("name", "")
    a, b = normalize(cand), normalize(wanted)
    if not a or not b:
        return -1000
    if raw_key(cand) == raw_key(wanted):
        score = 100            # the true retail spelling
    elif a == b:
        score = 85             # same once punctuation is dropped ("3++" vs "3")
    elif words(cand) == words(wanted):
        score = 75             # same words in a different order ("Club Football 2005 Arsenal")
    elif a.startswith(b) or b.startswith(a):
        score = 60
    else:
        ratio = difflib.SequenceMatcher(None, a, b).ratio()
        if ratio >= 0.9:
            score = 55
        elif ratio >= 0.75:
            score = 35
        elif b in a or a in b:
            score = 30
        else:
            score = int(ratio * 20)
    score += 10 if game.get("category", 0) == 0 else -25
    if game.get("version_parent"):
        score -= 60
    year = year_of(game)
    if want_year and year:
        delta = abs(want_year - year)
        score += 25 if delta <= 1 else (8 if delta <= 3 else -25)
    if "--" not in (game.get("slug") or ""):
        score += 2
    return score


def to_row(tid, game, confidence):
    def labels(key, take):
        return ", ".join([x.get("name", "") for x in (game.get(key) or []) if x.get("name")][:take])
    dev = pub = ""
    for comp in game.get("involved_companies") or []:
        name = ((comp.get("company") or {}).get("name") or "").strip()
        if not name:
            continue
        if not dev and comp.get("developer"):
            dev = name
        if not pub and comp.get("publisher"):
            pub = name
    date = ""
    if game.get("first_release_date"):
        date = time.strftime("%b %d, %Y", time.gmtime(game["first_release_date"]))
    return {
        "titleId": tid, "igdbId": game.get("id"), "name": game.get("name") or "",
        "slug": game.get("slug") or "", "year": year_of(game) or "",
        "developer": dev, "publisher": pub, "releaseDate": date,
        "genres": labels("genres", 3), "themes": labels("themes", 6),
        "gameModes": labels("game_modes", 6), "perspectives": labels("player_perspectives", 4),
        "platforms": labels("platforms", 8), "keywords": labels("keywords", 8),
        "altTitles": labels("alternative_names", 3), "rating": game.get("rating") or "",
        "coverImageId": (game.get("cover") or {}).get("image_id") or "",
        "synopsis": clean(game.get("summary"), 6000), "storyline": clean(game.get("storyline"), 12000),
        "confidence": confidence,
    }


def token():
    if not CID or not SEC:
        sys.exit("IGDB credentials missing. Copy credentials.example.json to credentials.json in "
                 "tools/title-metadata/ and fill in a Twitch app's Client ID and Client Secret "
                 "(see README.md).")
    url = ("https://id.twitch.tv/oauth2/token?client_id=" + CID +
           "&client_secret=" + SEC + "&grant_type=client_credentials")
    req = urllib.request.Request(url, method="POST", data=b"")
    return json.load(urllib.request.urlopen(req, timeout=30))["access_token"]


def query(body, tok):
    req = urllib.request.Request(GAMES_URL, data=body.encode(),
                                 headers={"Client-ID": CID, "Authorization": "Bearer " + tok,
                                          "Content-Type": "text/plain"}, method="POST")
    return json.load(urllib.request.urlopen(req, timeout=20))


def clean(text, limit):
    if not text:
        return ""
    out = re.sub(r"\s+", " ", text).strip()
    return out[:limit]


def normalize(value):
    s = (value or "").lower()
    if s.startswith("the "):
        s = s[4:]
    return "".join(c for c in s if c.isalnum())


def raw_key(value):
    return re.sub(r"\s+", " ", (value or "").lower()).strip()


def words(value):
    return set(re.findall(r"[a-z0-9]+", (value or "").lower()))


def year_of(game):
    ts = game.get("first_release_date")
    return time.gmtime(ts).tm_year if ts else 0


def norm(value):
    return re.sub(r"[^a-z0-9]+", "", (value or "").lower())


def known_name_hit(game, names):
    """True when the candidate's IGDB name (or one of its alternative_names) is any of the
    known names for our title id. This is what maps a Japanese/PAL release that IGDB lists under
    a regional alias onto the same entry as its USA self (e.g. the JP *Crash Bandicoot 4:
    Sakuretsu! Majin Power* rows land on *The Wrath of Cortex*)."""
    cand = norm(game.get("name") or "")
    alts = {norm(alt.get("name") or "") for alt in (game.get("alternative_names") or [])}
    for known in names:
        nk = norm(known)
        if nk and (nk == cand or nk in alts):
            return True
    return False


def score_names(game, names, want_year):
    """Best similarity against any of the title's known names; a known-name hit raises a
    regional release into the accept band so build_asset keeps it (it merges into the main
    listing there)."""
    score = max((score_candidate(game, n, want_year) for n in names), default=0)
    if score < 55 and known_name_hit(game, names):
        score = 55
    return score


def variants(name):
    out = [name]
    without_year = re.sub(r"\s+(?:19|20)\d{2}$", "", name).strip()
    if without_year and without_year != name:
        out.append(without_year)
    if ": " in name:
        out.append(name.split(": ", 1)[0].strip())
    out.append(name.replace(": ", " - ").replace(":", " - "))
    out.append(name.replace(":", " "))
    seen = []
    for v in out:
        v = re.sub(r"\s+", " ", v).strip()
        if v and v not in seen:
            seen.append(v)
    return seen[:5]


def load_pins():
    pins = {}
    with open(PINS, encoding="utf-8") as handle:
        for line in handle:
            cols = [c.strip() for c in line.split("\t")]
            if len(cols) >= 2 and len(cols[0]) == 8 and cols[1].isdigit():
                pins[cols[0].upper()] = cols[1]
    return pins


def read_index():
    rows = []
    with open(INDEX, encoding="utf-8") as handle:
        for line in handle:
            if line.startswith("#") or not line.strip():
                continue
            cols = [c.strip() for c in line.rstrip("\n").split("\t")]
            if len(cols) >= 9:
                rows.append(cols)
    return rows


def main():
    pins = load_pins()
    index = read_index()
    fresh = not os.path.exists(OUT) or os.path.getsize(OUT) == 0
    done = set()
    if not fresh:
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
    todo = [r for r in index if r[0].upper() not in done]
    only = os.environ.get("ONLY_IDS")
    if only:  # comma-separated title ids: re-resolve just these (used after pin/name fixes)
        wanted = {x.strip().upper() for x in only.split(",") if x.strip()}
        todo = [r for r in todo if r[0].upper() in wanted]
    limit = int(sys.argv[1]) if len(sys.argv) > 1 and sys.argv[1].isdigit() else 0
    if limit:
        todo = todo[:limit]
    print("index:", len(index), "done:", len(done), "todo:", len(todo))

    out = open(OUT, "a", encoding="utf-8", newline="\n")
    if fresh:
        out.write("\t".join(COLUMNS) + "\n")
    log = open(LOG, "a", encoding="utf-8", newline="\n")
    tok = token()
    last = [0.0]

    def call(body):
        wait = 0.27 - (time.time() - last[0])
        if wait > 0:
            time.sleep(wait)
        last[0] = time.time()
        return query(body, tok)

    weak = 0
    for i, cols in enumerate(todo):
        tid = cols[0].upper()
        plat = int(cols[1])
        name = cols[2]
        date = cols[5]
        want_year = int(date[:4]) if len(date) >= 4 and date[:4].isdigit() else 0
        probes = [name]
        if len(cols) > 9:
            probes += [a.strip() for a in cols[9].split(";") if a.strip() and a.strip() != name]
        row = None
        try:
            if tid in pins:
                games = call(FIELDS + " where id = " + pins[tid] + "; limit 1;")
            else:
                games = []
                for probe in probes:
                    for variant in variants(probe):
                        pool = call('search "' + variant.replace('"', "") + '"; ' + FIELDS + " limit 10;")
                        games = [g for g in pool if platform_ok(g, plat)]
                        if games:
                            break
                    if games:
                        break
                if not games:
                    # A second pass reaches entries IGDB lists under no platform at all. The
                    # platform check still applies - a different console's release never counts.
                    for probe in probes[:2]:
                        for variant in variants(probe)[:2]:
                            pool = call('search "' + variant.replace('"', "") + '"; ' + FIELDS + " limit 10;")
                            if pool:
                                games = [g for g in pool if platform_ok(g, plat)]
                                break
                        if games:
                            break
            if games:
                best = max(games, key=lambda g: score_names(g, probes, want_year))
                row = to_row(tid, best, score_names(best, probes, want_year))
                if tid in pins:
                    row["confidence"] = max(row["confidence"], 100)   # hand-picked: always trusted
        except Exception as error:
            log.write(tid + "\tERROR\t" + str(error) + "\n")
            log.flush()
            time.sleep(1.0)
            continue
        if row is None:
            weak += 1
            log.write(tid + "\tNO_MATCH\t" + str(plat) + "\t" + name + "\n")
        else:
            if row["confidence"] < 55:
                weak += 1
                log.write(tid + "\tWEAK\t" + str(row["confidence"]) + "\t" + name +
                          "\t->\t" + row["name"] + "\n")
            out.write("\t".join(str(row[c]) for c in COLUMNS) + "\n")
        out.flush()
        log.flush()
        if (i + 1) % 25 == 0 or i + 1 == len(todo):
            with open(PROGRESS, "w", encoding="utf-8") as handle:
                handle.write("done %d/%d weak %d last=%s\n" % (i + 1, len(todo), weak, name))
    print("finished; weak/no-match:", weak)


if __name__ == "__main__":
    main()
