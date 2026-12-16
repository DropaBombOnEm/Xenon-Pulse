#!/usr/bin/env python3
"""
Phase 4b - x360db descriptions for the titles IGDB has no summary for.

IGDB carries no `summary` for roughly 300 bundled games (mostly the XBLIG/Indie block plus a
handful of retail/OG stragglers), so the detail sheet had nothing to show. x360db keeps a
`description` block for every Xbox 360 era id; this pass grabs the short and full write-ups
for exactly those ids and writes descriptions.tsv for build_asset to fold into the synopsis
and storyline columns.

Usage: python fetch_descriptions.py      (idempotent; only summary-less ids are fetched)
"""
import json
import os
import sys
import urllib.request

BASE = "https://raw.githubusercontent.com/xenia-manager/x360db/main/titles/"
ROOT = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.normpath(os.path.join(ROOT, "..", "..", "app", "src", "main", "assets"))
OUT = os.path.join(ROOT, "descriptions.tsv")

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass


def main():
    rows = []
    with open(os.path.join(ASSETS, "title_metadata.tsv"), encoding="utf-8") as handle:
        for line in handle:
            if line.startswith("#") or not line.strip():
                continue
            rows.append(line.rstrip("\n").split("\t"))
    missing = [r for r in rows if len(r) > 24 and r[2].strip() and not r[24].strip()]
    print("summary-less titles:", len(missing), flush=True)

    out = open(OUT, "w", encoding="utf-8", newline="\n")
    done = failed = 0
    for i, row in enumerate(missing):
        tid = row[0]
        try:
            request = urllib.request.Request(BASE + tid + "/info.json",
                                             headers={"User-Agent": "XenonPulse/1.0"})
            with urllib.request.urlopen(request, timeout=15) as response:
                data = json.load(response)
            description = data.get("description") or {}
            short = (description.get("short") or "").replace("\t", " ").replace("\n", " ").strip()
            full = (description.get("full") or "").replace("\t", " ").replace("\n", " ").strip()
            if short or full:
                out.write("%s\t%s\t%s\n" % (tid, short, full))
                done += 1
        except Exception:
            failed += 1
        out.flush()
        if (i + 1) % 50 == 0:
            print(" ...", i + 1, "fetched:", done, flush=True)
    out.close()
    print("descriptions fetched:", done, "of", len(missing), "(failed/skipped:", failed, ")")


if __name__ == "__main__":
    main()
