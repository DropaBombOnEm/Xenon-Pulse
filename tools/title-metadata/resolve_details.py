#!/usr/bin/env python3
"""
Phase 3 - fetch IGDB's fuller record for every already-resolved title id.

The first pass only captured the handful of fields the app model used. This pass
batches `where id = (…)` over the resolved ids and stores the rest of IGDB's record:

  screenshots, artworks, videos, websites, age ratings, collection, franchise,
  game engine, multiplayer modes, per-region release dates, similar games and the
  full rating breakdown.

Output: details.tsv keyed by igdbId (resumable - ids already present are skipped).
"""
import csv
import json
import os
import time
import urllib.request

import resolve_igdb as rig

ROOT = rig.ROOT
OUT = os.path.join(ROOT, "details.tsv")
RESOLVED = os.path.join(ROOT, "resolved.tsv")
BATCH = 40

FIELDS = (
    "fields name,slug,summary,storyline,total_rating,total_rating_count,aggregated_rating,"
    "aggregated_rating_count,rating,rating_count,category,game_type,status,hypes,follows,"
    "first_release_date,cover.image_id,genres.name,themes.name,game_modes.name,"
    "player_perspectives.name,platforms.name,keywords.name,alternative_names.name,"
    "involved_companies.developer,involved_companies.publisher,involved_companies.company.name,"
    "screenshots.image_id,artworks.image_id,videos.name,videos.video_id,"
    "websites.url,websites.category,age_ratings,"
    "collection.name,franchise.name,game_engines.name,"
    "multiplayer_modes.campaigncoop,multiplayer_modes.dropin,multiplayer_modes.lancoop,"
    "multiplayer_modes.offlinecoop,multiplayer_modes.offlinecoopmax,multiplayer_modes.offlinemax,"
    "multiplayer_modes.onlinecoop,multiplayer_modes.onlinecoopmax,multiplayer_modes.onlinemax,"
    "multiplayer_modes.splitscreen,release_dates.human,release_dates.y,release_dates.region,"
    "release_dates.platform.name,similar_games.name;"
)

COLUMNS = ["igdbId", "name", "totalRating", "totalRatingCount", "aggregatedRating",
           "aggregatedRatingCount", "gameType", "status", "hypes", "follows",
           "coverImageId", "screenshots", "artworks", "videos", "websites", "ageRatings",
           "collection", "franchise", "engine", "multiplayer", "releaseDates", "similarGames",
           "synopsis", "storyline"]

AGE_URL = "https://api.igdb.com/v4/age_ratings"
AGE_ORG_URL = "https://api.igdb.com/v4/age_rating_organizations"
AGE_CAT_URL = "https://api.igdb.com/v4/age_rating_categories"

_ORGS = {}
_CATS = {}
_LAST_CALL = [0.0]


def wait():
    """IGDB allows ~4 req/s; keep every call (batch + age lookup) inside that budget."""
    delay = 0.32 - (time.time() - _LAST_CALL[0])
    if delay > 0:
        time.sleep(delay)
    _LAST_CALL[0] = time.time()


def _fetch(tok, url, body):
    wait()
    request = urllib.request.Request(
        url, data=body.encode(),
        headers={"Client-ID": rig.CID, "Authorization": "Bearer " + tok,
                 "Content-Type": "text/plain"}, method="POST")
    return json.load(urllib.request.urlopen(request, timeout=30))


def load_age_enums(tok):
    """ESRB/PEGI etc. live in two small lookup tables; load them once."""
    if _ORGS:
        return
    for entry in _fetch(tok, AGE_ORG_URL, "fields name; limit 100;"):
        _ORGS[entry["id"]] = entry.get("name", "")
    for entry in _fetch(tok, AGE_CAT_URL, "fields rating,organization; limit 500;"):
        _CATS[entry["id"]] = (_ORGS.get(entry.get("organization"), ""), entry.get("rating", ""))


def age_rating_map(tok, ids):
    """age_ratings is a plain id list on the game, so resolve them in one extra call."""
    if not ids:
        return {}
    load_age_enums(tok)
    out = {}
    for entry in _fetch(tok, AGE_URL, "fields rating_category,synopsis; where id = (" +
                                       ",".join(str(i) for i in ids) + "); limit 500;"):
        org, rating = _CATS.get(entry.get("rating_category"), ("", ""))
        out[entry.get("id")] = (org, rating, (entry.get("synopsis") or "")[:60])
    return out


def join_ids(array, key):
    return ",".join(str(x.get(key)) for x in (array or []) if x.get(key))


def join_pairs(array, first, second):
    return " ; ".join("%s|%s" % (x.get(first, ""), x.get(second, ""))
                      for x in (array or []) if x.get(second))


def multiplayer(modes):
    if not modes:
        return ""
    mode = modes[0]
    parts = []
    for key in ("splitscreen", "onlinecoop", "campaigncoop", "lancoop", "offlinecoop", "dropin",
                "offlinecoopmax", "onlinecoopmax", "offlinemax", "onlinemax"):
        value = mode.get(key)
        if value:
            parts.append("%s=%s" % (key, value))
    return ",".join(parts)


def release_dates(array):
    rows = []
    for entry in (array or [])[:14]:
        platform = entry.get("platform")
        name = platform.get("name") if isinstance(platform, dict) else ""
        rows.append("%s|%s|%s" % (name or "", entry.get("human") or entry.get("y") or "",
                                  entry.get("region", "")))
    return " ; ".join(rows)


def post(tok, body):
    request = urllib.request.Request(rig.GAMES_URL, data=body.encode(),
                                     headers={"Client-ID": rig.CID,
                                              "Authorization": "Bearer " + tok,
                                              "Content-Type": "text/plain"}, method="POST")
    return json.load(urllib.request.urlopen(request, timeout=40))


def label(value):
    return value.get("name", "") if isinstance(value, dict) else ""


def to_row(game, ratings=None):
    ratings = ratings or {}
    rated = []
    for rating_id in (game.get("age_ratings") or []):
        info = ratings.get(rating_id)
        if info:
            rated.append("%s|%s|%s" % info)
    return {
        "igdbId": game.get("id"),
        "name": game.get("name") or "",
        "totalRating": game.get("total_rating") or "",
        "totalRatingCount": game.get("total_rating_count") or "",
        "aggregatedRating": game.get("aggregated_rating") or "",
        "aggregatedRatingCount": game.get("aggregated_rating_count") or "",
        "gameType": game.get("game_type", 0),
        "status": game.get("status", 0),
        "hypes": game.get("hypes") or "",
        "follows": game.get("follows") or "",
        "coverImageId": (game.get("cover") or {}).get("image_id") or "",
        "screenshots": join_ids(game.get("screenshots"), "image_id"),
        "artworks": join_ids(game.get("artworks"), "image_id"),
        "videos": join_ids(game.get("videos"), "video_id"),
        "websites": join_pairs(game.get("websites"), "category", "url"),
        "ageRatings": " ; ".join(rated),
        "collection": label(game.get("collection")),
        "franchise": label(game.get("franchise")),
        "engine": ", ".join(label(g) for g in (game.get("game_engines") or [])[:3]),
        "multiplayer": multiplayer(game.get("multiplayer_modes")),
        "releaseDates": release_dates(game.get("release_dates")),
        "similarGames": " ; ".join(label(g) for g in (game.get("similar_games") or [])[:6]),
        "synopsis": rig.clean(game.get("summary"), 6000),
        "storyline": rig.clean(game.get("storyline"), 12000),
    }


def main():
    seen = set()
    if os.path.exists(OUT):
        with open(OUT, encoding="utf-8") as handle:
            for row in csv.reader(handle, delimiter="\t"):
                if row and row[0].isdigit():
                    seen.add(int(row[0]))
    ids = []
    with open(RESOLVED, encoding="utf-8") as handle:
        for row in csv.reader(handle, delimiter="\t"):
            if len(row) > 1 and row[1].isdigit() and int(row[1]) not in seen:
                ids.append(int(row[1]))
    limit = int(os.environ.get("DETAIL_LIMIT", "0"))
    if limit:
        ids = ids[:limit]
    print("ids to fetch:", len(ids), "already done:", len(seen), flush=True)

    fresh = not os.path.exists(OUT) or os.path.getsize(OUT) == 0
    out = open(OUT, "a", encoding="utf-8", newline="\n")
    if fresh:
        out.write("\t".join(COLUMNS) + "\n")
    tok = rig.token()
    done = 0
    for start in range(0, len(ids), BATCH):
        chunk = ids[start:start + BATCH]
        try:
            wait()
            games = post(tok, FIELDS + " where id = (" +
                         ",".join(str(i) for i in chunk) + "); limit 500;")
        except Exception as error:
            print("batch error:", error, "| first ids:", chunk[:3], flush=True)
            time.sleep(1.5)
            continue
        rating_ids = []
        for game in games:
            rating_ids += [r for r in (game.get("age_ratings") or []) if isinstance(r, int)]
        ratings = age_rating_map(tok, rating_ids) if rating_ids else {}
        for game in games:
            row = to_row(game, ratings)
            out.write("\t".join(str(row[c]).replace("\t", " ") for c in COLUMNS) + "\n")
            done += 1
        out.flush()
        if (start // BATCH) % 20 == 0:
            print(" ...", start + len(chunk), "/", len(ids), "rows:", done, flush=True)
    print("details fetched:", done)


if __name__ == "__main__":
    main()
