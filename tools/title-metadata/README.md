# Bundled title metadata pipeline

Generates `app/src/main/assets/title_metadata.tsv` — the pre-resolved IGDB information for every
Xbox / Xbox 360 / XBLA title id the app knows about (the bundled `xbox_original_titles.tsv` and
`xbox360_titles.csv`, plus the x360db catalogue). The app reads it as its primary metadata source,
so the catalogue is fully populated offline, without IGDB credentials.

Run in order (Python 3, no third-party packages):

```
python import_mobcats.py  # Phase 1a: og_mobcats.tsv + xbox_original_titles.tsv (MobCats DB: USA-priority OG list)
python build_index.py     # Phase 1: title_index.tsv   (titleId -> platform, name, catalogue fields)
python resolve_batch.py   # Phase 2a: resolved.tsv     (fast batched exact-name pass)
python resolve_igdb.py    # Phase 2b: resolved.tsv     (per-title fuzzy pass; resumable)
python resolve_retry.py   # Phase 2c: resolved.tsv     (second chance: wider variants + substring probe)
python resolve_details.py # Phase 3:  details.tsv      (ratings, videos, age ratings, screenshots, ...)
python build_asset.py     # Phase 4: writes app/src/main/assets/title_metadata.tsv (deduped, 38 columns)
python fetch_descriptions.py  # Phase 4b: x360db write-ups for titles IGDB has no summary for
python fetch_covers.py    # Phase 5: writes app/src/main/assets/covers/<TITLEID>.jpg (~10 KB each)
```

- `import_mobcats.py` reads the author's `MobCatsOGXboxTitleIDs.db` (Original Xbox XBE registry)
  and makes it the canonical OG source: it merges the unknown title ids into the bundled
  `xbox_original_titles.tsv`, refreshes the legacy `(NTSC)`-suffixed names with the USA-priority
  spelling, and writes `og_mobcats.tsv` with every OG id's **regional alternate names**. The IGDB
  resolvers search those alternates and accept a hit whose IGDB `alternative_names` match, so a
  Japanese/PAL disc resolves to the same game as its USA self (and folds into the same row at
  build time) instead of showing as a separate unidentified listing.
- `build_asset.py` folds ids that resolve to the same IGDB game into one canonical row (retail,
  Platinum Hits and region SKUs). The merged ids stay in that row's `alternateTitleIds` column so
  every id still resolves, and the merge never crosses console or game-type lines (OG / 360 / XBLA /
  the 5855/5850 Indie block).
- `_recover_igdb.py [indie]` is the last-chance pass for the unmatched retail titles: it probes
  IGDB's `name` **and** `alternative_names` with the catalogue's distinctive word phrases, so
  mangled spellings ("Assassins CreedIV Black Flag") and regional titles resolve to their real
  entry (148 of 436 found on the first sweep). Recovered rows append to `resolved.tsv`.

- `resolve_retry.py` picks up the ids phase 2 left in `resolution_log.tsv` (2,653 of them) and tries
  harder: name variants with the marks stripped, colon/dash swapped both ways, two-digit years
  expanded and ALL CAPS title-cased, plus a `name ~ *"..."*` substring probe narrowed by a year
  window, plus an exact-name attempt. It appends to the same `resolved.tsv`, so
  `resolve_details.py`, `build_asset.py` and `fetch_covers.py` pick the recovered titles up unchanged.
  Its own log is `retry_log.tsv` (`RECOVERED` / `STILL_UNMATCHED`); progress in `retry_progress.txt`.

- `resolve_igdb.py` is rate-limited to the IGDB free tier (4 requests/second) and resumable: it
  skips ids already present in `resolved.tsv`, so it can be re-run after an interruption. Progress
  lands in `progress.txt`; anything weak, unmatched or errored lands in `resolution_log.tsv`.
- Pass a number as the first argument to resolve only that many rows (a smoke test).
- Curated overrides win everywhere:
  - `app/src/main/assets/title_corrections.tsv` — hand-checked display names.
  - `app/src/main/assets/title_igdb_pins.tsv` — hand-picked IGDB ids (skip the name search).
- `build_asset.py` only accepts matches at or above `CONF_MIN`; everything else keeps the catalogue
  data (x360db developer/publisher/date/genre/boxart or the bundled name).

## IGDB credentials

The resolve and detail scripts need your own IGDB credentials (IGDB is free, via a Twitch app):

1. Create a Twitch developer app at <https://dev.twitch.tv/console> (the Twitch account needs 2FA on).
   Set the OAuth redirect to `http://localhost` and the category to "Application Integration".
2. Copy `credentials.example.json` to `credentials.json` and paste in the app's Client ID and
   Client Secret. `credentials.json` is git-ignored; never commit it.

`fetch_covers.py` also accepts the `IGDB_CLIENT_ID` / `IGDB_CLIENT_SECRET` environment variables.

The app never needs them: its catalogue is the bundled asset, so the device requires no credentials or network.
