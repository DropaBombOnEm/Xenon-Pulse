#!/usr/bin/env python3
"""Re-resolves every flagged title (see proposed_name_changes.tsv) against IGDB using the
title-id-keyed reference name, on the correct console only, and writes name_fix_plan.tsv."""
import csv, os, re, sys, time
sys.stdout.reconfigure(encoding="utf8")
import resolve_igdb as R

ROOT = R.ROOT
PROPOSED = os.path.join(ROOT, "proposed_name_changes.tsv")
META = os.path.join(R.ASSETS, "title_metadata.tsv")
OUT = os.path.join(ROOT, "name_fix_plan.tsv")
BAD_CATEGORIES = set()          # recompilation/port filtering is done by platform + name below
# IGDB platform ids: 11 = Xbox, 12 = Xbox 360


def target_ok(game, plat):
    ids = R.platform_ids(game)
    if not ids or plat not in ids:        # the IGDB page must list the right console
        return False
    name = (game.get("name") or "").lower()
    if "recomp" in name:                   # fan recompilations / PC ports are never accepted
        return False
    return True


def main():
    index = {r[0].upper(): r for r in R.read_index()}
    cur = {}
    with open(META, encoding="utf8") as f:
        for l in f:
            c = l.rstrip("\n").split("\t")
            if len(c) > 3 and not l.startswith("#"):
                cur[c[0].upper()] = (c[2], c[3])
    rows = [l.rstrip("\n").split("\t") for l in open(PROPOSED, encoding="utf8") if not l.startswith("#")]
    tok = R.token()
    last = [0.0]

    def call(body):
        wait = 0.27 - (time.time() - last[0])
        if wait > 0:
            time.sleep(wait)
        last[0] = time.time()
        return R.query(body, tok)

    out = open(OUT, "w", encoding="utf8", newline="\n")
    out.write("decision\ttitleId\tcategory\tcurrent name\tcurrent igdb\treference name\tcandidate igdb\tcandidate name\tscore\tyear\tplatforms\n")
    stats = {}
    for i, (cat, tid, name, ref, src) in enumerate(rows):
        plat = 11 if src == "OG" else 12
        if tid in index:
            plat = int(index[tid][1])
        date = index[tid][5] if tid in index else ""
        want_year = int(date[:4]) if date[:4].isdigit() else 0
        igdb_cur, name_cur = cur.get(tid, ("", name))
        best = None
        try:
            for variant in R.variants(ref):
                pool = call('search "' + variant.replace('"', "") + '"; ' + R.FIELDS + " limit 10;")
                games = [g for g in pool if target_ok(g, plat)]
                if games:
                    best = max(games, key=lambda g: R.score_candidate(g, ref, want_year))
                    break
        except Exception as e:
            print("ERR", tid, e)
            time.sleep(1)
        if best is None:
            dec, cid, cname, score, yr, pl = "UNVERIFIED", "", "", "", "", ""
        else:
            score = R.score_candidate(best, ref, want_year)
            cid, cname = str(best["id"]), best["name"]
            yr = R.year_of(best)
            pl = ",".join(p["name"] for p in best.get("platforms", []) if p.get("id") in (11, 12))
            if cid == igdb_cur:
                dec = "KEEP"
            elif score >= 85:
                dec = "CHANGE"
            else:
                dec = "UNVERIFIED"
        stats[dec] = stats.get(dec, 0) + 1
        out.write("\t".join(map(str, [dec, tid, cat, name_cur, igdb_cur, ref, cid, cname, score, yr, pl])) + "\n")
        out.flush()
        if i % 50 == 0:
            print(i, len(rows), stats, flush=True)
    print(stats)


if __name__ == "__main__":
    main()
