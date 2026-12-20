#!/usr/bin/env python3
"""Applies the approved title fixes from name_fix_plan.tsv: pins corrected IGDB ids, display-name
overrides for entries IGDB lacks, and removes stale resolved rows/covers so they are re-fetched."""
import os, re, shutil, sys
sys.stdout.reconfigure(encoding="utf8")
import resolve_igdb as R

ROOT = R.ROOT
PLAN = os.path.join(ROOT, "name_fix_plan.tsv")
PINS = R.PINS
OVERRIDES = os.path.join(ROOT, "name_overrides.tsv")
RESOLVED = R.OUT
COVERS = os.path.join(R.ASSETS, "covers")

REJECT = {"58410995", "58410896", "58410841"}          # candidate is a different/sequel entry
MANUAL_PINS = {
    "4D530819": "7237", "45410998": "2153", "454109EC": "36848", "465607E8": "22357",
    "4D53085F": "7238", "534307D4": "1161", "4E4D080B": "7061", "415607D9": "5288",
    "5454088F": "21758", "4B5807D5": "18905", "584107F4": "20878", "58550B60": "14980",
    "415607D3": "248547", "58410870": "3815",
}
# Wrong game bundled and IGDB has no entry for the real one: drop the IGDB data, fix the name.
CLEAR = {
    "415607D6": "Quake 4 Bonus Disc",
    "5553081B": "Tom Clancy's Ghost Recon Advanced Warfighter 2 - Legacy Edition Bonus Disc",
}
FORCE_NAME = {
    "4D5309C5": "Xbox Live Arcade Triple Pack: Limbo / Trials HD / 'Splosion Man",
    "4D530A0C": "Kinect Rush: A Disney Pixar Adventure - Game Demos",
}
SKIP_COSMETIC = {"58550966", "58550983", "585509CC", "58550A1E", "58550A37", "58550AB0", "58550BD6"}


def digits(s):
    return set(re.findall(r"\d+", s))


def squash(s):
    return re.sub(r"[^a-z0-9]", "", s.lower())


def main():
    pins, overrides, drop = {}, {}, set()
    for l in open(PLAN, encoding="utf8").read().splitlines()[1:]:
        dec, tid, cat, cur, igdb_cur, ref, cid, cname, score, yr, pl = (l.split("\t") + [""] * 11)[:11]
        if dec == "CHANGE" and tid not in REJECT and digits(cname) == digits(ref):
            pins[tid] = cid
        elif dec != "KEEP" and not igdb_cur and tid not in SKIP_COSMETIC and squash(cur) == squash(ref):
            overrides[tid] = ref                       # spelling/punctuation only, no IGDB entry
    pins.update(MANUAL_PINS)
    for t, n in CLEAR.items():
        overrides[t] = n; drop.add(t)
    overrides.update(FORCE_NAME)
    drop |= set(pins)

    # pins
    lines = open(PINS, encoding="utf8").read().splitlines()
    keep = [x for x in lines if x.split("\t")[0].strip().upper() not in pins]
    keep += ["%s\t%s" % (t, i) for t, i in sorted(pins.items())]
    open(PINS, "w", encoding="utf8", newline="\n").write("\n".join(keep) + "\n")
    # display-name overrides
    ol = open(OVERRIDES, encoding="utf8").read().splitlines()
    ol = [x for x in ol if x.split("\t")[0].strip().upper() not in overrides]
    ol += ["%s\t%s" % (t, n) for t, n in sorted(overrides.items())]
    open(OVERRIDES, "w", encoding="utf8", newline="\n").write("\n".join(ol) + "\n")
    # stale resolutions
    shutil.copy(RESOLVED, RESOLVED + ".bak")
    rl = open(RESOLVED, encoding="utf8").read().splitlines()
    rl = [x for x in rl if x.split("\t")[0].upper() not in drop]
    open(RESOLVED, "w", encoding="utf8", newline="\n").write("\n".join(rl) + "\n")
    # stale covers
    gone = 0
    for t in drop:
        for ext in ("jpg", "png"):
            f = os.path.join(COVERS, "%s.%s" % (t, ext))
            if os.path.exists(f):
                os.remove(f); gone += 1
    print("pins", len(pins), "overrides", len(overrides), "dropped", len(drop), "covers removed", gone)
    open(os.path.join(ROOT, "changed_ids.txt"), "w").write(",".join(sorted(drop)))


main()
