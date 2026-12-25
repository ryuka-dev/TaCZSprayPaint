#!/usr/bin/env python3
"""Generates the mod's finish data from finishes.tsv and skins.json (patterns):

    python tools/pack.py

Writes (and owns) these in common/src/main/resources:

- assets/taczspray/finishes/<finish>/finish.json, pattern.png; finish.json's "texels" names the gun's region (one
  directory, or {family: directory} where TaCZ releases differ), as regions.json has it
- assets/taczspray/lang/en_us.json, zh_cn.json: the pattern names (taczspray.pattern.<pattern>); other keys are kept
- assets/taczspray/finishes/guns.json: the guns that have finishes, so that a client knows when to start spraying
- assets/taczspray/finishes/patterns.json: each pattern, the finish whose files it is read from on a gun of another gun
  pack (a pattern's files are the same on every gun but for the region), and how much of a gun it covers
- data/taczspray/finish_table.json: which finishes each gun can get, their grades and wear ranges, and the odds; the
  server rolls from it

The regions themselves (which texels of a gun a finish paints) are worked out by the mod, in the game, from the
gun's model (RegionGenerator in common/); nothing here computes them or reads a gun pack. Their directory names
are frozen in assets/taczspray/finishes/regions.json ({gun: {"shell": texels, "full": texels}}), which this reads
and never writes: a painted finish names its gun's "full" directory as its layout. A gun new to finishes.tsv, or a
change to a gun's shell, needs its directory names there first: add or change the gun in
common/src/main/resources/taczspray-region/guns.json, run ./gradlew :common:regionFreeze to see what changes in
regions.json, layouts.json and the regions' hashes (common/src/test/resources/regions-sha.json, which
./gradlew :common:regionParity and :common:regionExport hold the generator to), and -Pwrite to write them; a changed
shell also needs -Paccept=<gun>. Names only grow: one directory for a region alike on every release family, one per
family where they differ, and a directory once named keeps its name.

Only our own data: the default gun pack's textures are never copied (CC BY-NC-ND).
"""
import json
import shutil
import sys
from pathlib import Path

TOOLS = Path(__file__).resolve().parent
ROOT = TOOLS.parent
ASSETS = ROOT / "common/src/main/resources/assets/taczspray"
DATA = ROOT / "common/src/main/resources/data/taczspray"
TSV = TOOLS / "finishes.tsv"
CELL = 0.25
# a server owner's own finishes are named custom_<folder>; none of ours may start so
CUSTOM = "custom_"
ENGLISH = {"sakura": "Sakura", "celadon": "Celadon", "ice": "Ice Crackle", "rust": "Rust", "lava": "Lava", "neon": "Neon",
           "hazard": "Hazard", "candy": "Candy", "marble": "Marble", "brass": "Brass", "dots": "Polka Dots",
           "sunset": "Sunset", "waves": "Waves", "tartan": "Tartan", "brushed": "Brushed Steel", "chrome": "Chrome",
           "anodized": "Anodized Blue", "gold": "Gold", "titanium": "Heat-Tinted Titanium",
           "walnut": "Walnut", "carbon": "Carbon Fiber", "malachite": "Malachite", "argyle": "Argyle",
           "hexgrid": "Hexgrid", "fret": "Fret", "tiger": "Tiger", "flames": "Flames", "damascus": "Damascus",
           "violetscale": "Violet Scale"}


def rows():
    out = []
    for line in TSV.read_text(encoding="utf-8").splitlines():
        cols = line.split("\t")
        if line.startswith("#") or cols[0] == "finish" or len(cols) < 5:
            continue
        fid, gun_rl, grade, wmin, wmax = cols[:5]
        gun = gun_rl.split(":")[1]
        if not fid.startswith(gun + "_"):
            raise SystemExit(f"finishes.tsv: {fid} is not <gun>_<pattern> (gun {gun})")
        out.append({"id": fid, "gun": gun_rl, "short": gun, "pattern": fid[len(gun) + 1:], "grade": int(grade),
                    "wear_min": float(wmin), "wear_max": float(wmax)})
    return out


def frozen_regions():
    """{"<gun>_<cover>": texels} as regions.json has it: the directory names finish.json's "texels" give."""
    path = ASSETS / "finishes" / "regions.json"
    if not path.exists():
        raise SystemExit(f"{path.relative_to(ROOT)} is missing: the region directory names are frozen there")
    return {f"{gun}_{cover}": texels for gun, covers in json.loads(path.read_text(encoding="utf-8")).items()
            for cover, texels in covers.items()}


def clear_finishes():
    """Removes the finish folders the last run wrote (each has a finish.json), and nothing else under finishes/:
    regions.json, layouts.json, guns.json, patterns.json and the hand-written NOTICE.txt stay."""
    for d in (ASSETS / "finishes").iterdir():
        if d.is_dir() and (d / "finish.json").exists():
            shutil.rmtree(d)


def texels_of(mapping, region):
    """finish.json's "texels" for a region, as regions.json has it."""
    if region not in mapping:
        gun, cover = region.rsplit("_", 1)
        raise SystemExit(f"no {cover} region for {gun} in regions.json: a gun new to finishes.tsv needs its region "
                         "directory names there first: add it to taczspray-region/guns.json and run "
                         "./gradlew :common:regionFreeze -Pwrite (see this script's notes)")
    texels = mapping[region]
    return dict(sorted(texels.items())) if isinstance(texels, dict) else texels


def write(mapping):
    sys.path.insert(0, str(TOOLS))
    import skinalgo as algo
    import skingen
    spec = json.loads((TOOLS / "skins.json").read_text(encoding="utf-8"))
    patterns = {p["id"]: p for p in spec["patterns"]}
    for pid in patterns:
        if pid.startswith(CUSTOM):
            raise SystemExit(f"skins.json: {pid}: {CUSTOM}* is kept for server owners' own finishes")
    unnamed = [pid for pid in patterns if pid not in ENGLISH]
    if unnamed:
        raise SystemExit(f"skins.json: no English name for {unnamed}: add them to ENGLISH in tools/pack.py")
    tiles = {pid: skingen.pattern_tile(p["pattern"], algo.str_hash(pid)) for pid, p in patterns.items()}
    directories = {d for t in mapping.values() for d in ([t] if isinstance(t, str) else t.values())}
    every = rows()
    # every row is checked before anything is cleared, so that a mistake leaves the finishes as they were
    texels = {}
    for r in every:
        if r["pattern"] not in patterns:
            raise SystemExit(f"finishes.tsv: {r['id']}: no pattern {r['pattern']} in skins.json")
        if r["id"] in directories:
            raise SystemExit(f"finish {r['id']} has the name of a region directory")
        texels[r["id"]] = texels_of(mapping, f"{r['short']}_{patterns[r['pattern']]['cover']}")
    clear_finishes()
    table = []
    for r in every:
        pat = patterns[r["pattern"]]
        pixel = pat.get("cell", CELL)
        meta = {"v": 1, "pattern": r["pattern"], "pixel": pixel, "lod_pixel": pixel, "texels": texels[r["id"]]}
        if pat.get("anim"):
            meta["anim"] = pat["anim"]
        if pat.get("projection", "box") != "box":
            meta["projection"] = pat["projection"]
        if pat.get("material"):
            meta["material"] = pat["material"]
        out = ASSETS / "finishes" / r["id"]
        out.mkdir(parents=True, exist_ok=True)
        (out / "finish.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        tiles[r["pattern"]].save(out / "pattern.png", optimize=True)
        table.append({"id": r["id"], "gun": r["gun"], "look": r["pattern"], "grade": r["grade"],
                      "wear_min": r["wear_min"], "wear_max": r["wear_max"]})
    odds = json.loads((TOOLS / "odds.json").read_text(encoding="utf-8"))
    DATA.mkdir(parents=True, exist_ok=True)
    (DATA / "finish_table.json").write_text(json.dumps(
        {"v": 1, "grades": [g["weight"] for g in odds["grades"]],
         "bands": [{"upper": b["upper"], "weight": b["weight"]} for b in odds["bands"]],
         "finishes": table}, indent=1) + "\n", encoding="utf-8")
    # the guns a spray can works on, for the client to decide whether to start spraying; the server's table decides
    guns = sorted({r["gun"] for r in table})
    (ASSETS / "finishes" / "guns.json").write_text(json.dumps(guns, indent=1) + "\n", encoding="utf-8")
    # a pattern on a gun with no finishes of its own is read from the first gun's that has it
    first = {}
    for r in sorted(table, key=lambda r: r["id"]):
        first.setdefault(r["look"], r["id"])
    (ASSETS / "finishes" / "patterns.json").write_text(json.dumps(
        {p: {"files": f, "cover": patterns[p]["cover"]} for p, f in sorted(first.items())}, indent=1) + "\n",
        encoding="utf-8")
    # regions.json (frozen, not written here) is where a server owner's own finishes are painted: every gun with
    # finishes has its two regions there, and no other gun
    named = {key.rsplit("_", 1)[0] for key in mapping}
    for gun in guns:
        short = gun.split(":")[1]
        missing = [c for c in ("shell", "full") if f"{short}_{c}" not in mapping]
        if missing:
            raise SystemExit(f"{gun} has no {missing} region in regions.json (./gradlew :common:regionFreeze -Pwrite "
                             "writes it once the gun is in taczspray-region/guns.json)")
    extra = sorted(named - {g.split(":")[1] for g in guns})
    if extra:
        raise SystemExit(f"regions.json has regions for {extra}, which finishes.tsv gives no finish")
    painted = {d.name for d in (ASSETS / "painted").iterdir() if d.is_dir()} if (ASSETS / "painted").is_dir() else set()
    clash = painted & set(patterns)
    if clash:
        raise SystemExit(f"patterns {sorted(clash)} are named as finishes in assets/taczspray/painted are")
    for lang, names in (("zh_cn", {p: patterns[p]["name"] for p in patterns}),
                        ("en_us", {p: ENGLISH[p] for p in patterns})):
        path = ASSETS / "lang" / f"{lang}.json"
        cur = json.loads(path.read_text(encoding="utf-8")) if path.exists() else {}
        # the names of the finishes painted by hand (assets/taczspray/painted/<look>/, not made here) are kept
        cur = {k: v for k, v in cur.items()
               if not k.startswith("taczspray.pattern.") or k.removeprefix("taczspray.pattern.") in painted}
        cur.update({f"taczspray.pattern.{p}": n for p, n in names.items()})
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(dict(sorted(cur.items())), ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"{len(table)} finishes on {len({r['gun'] for r in table})} guns written")


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    write(frozen_regions())
    return 0


if __name__ == "__main__":
    sys.exit(main())
