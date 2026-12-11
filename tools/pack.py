#!/usr/bin/env python3
"""Generates the mod's finish data from finishes.tsv, skins.json (patterns) and guns.json (each gun's shell), for every
TaCZ release extract.py unpacked:

    python tools/extract.py      # once, and whenever a TaCZ jar in libs/ changes
    python tools/pack.py         # regions are cached in build/regions-cache; the first run takes a while

Writes (and owns) these in common/src/main/resources:

- assets/taczspray/finishes/<gun>_<cover>[_<release>]/main.bin, lod.bin: the painted texels of one gun's region, shared
  by every pattern on it. TaCZ releases with byte-identical results share one directory; otherwise each release
  gets its own and finish.json maps release family to directory. A release whose default pack lacks the gun has no
  entry: the gun cannot be held there.
- assets/taczspray/finishes/<gun>_full[_<release>]/mags.bin, where the gun has longer magazines with texture of their
  own: their texels, which only a finish painted by hand for that gun paints. Patterns leave the longer magazines
  alone, so main.bin and lod.bin do not hold them.
- assets/taczspray/finishes/<finish>/finish.json, pattern.png
- assets/taczspray/lang/en_us.json, zh_cn.json: the pattern names (taczspray.pattern.<pattern>); other keys are kept
- assets/taczspray/finishes/guns.json: the guns that have finishes, so that a client knows when to start spraying
- assets/taczspray/finishes/regions.json: each of those guns' two regions, {gun: {"shell": texels, "full": texels}}
  (texels as in finish.json), where a server owner's own finishes (config/taczspray/finishes/) are painted
- data/taczspray/finish_table.json: which finishes each gun can get, their grades and wear ranges, and the odds; the
  server rolls from it

Only our own data: the default gun pack's textures are never copied (CC BY-NC-ND).
"""
import hashlib
import json
import os
import pickle
import shutil
import struct
import subprocess
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

TOOLS = Path(__file__).resolve().parent
ROOT = TOOLS.parent
# extracted version -> the family key the client matches TaCZ's version to (ReleaseFamily: the first version it fits)
RELEASES = {"1.1.6": "1.1.6", "1.1.7": "1.1.7", "1.1.8": "1.1.8", "1.2.0": "1.2"}
ASSETS = ROOT / "common/src/main/resources/assets/taczspray"
DATA = ROOT / "common/src/main/resources/data/taczspray"
CACHE = ROOT / "build/regions-cache"
STAGE = ROOT / "build/regions-out"
TSV = TOOLS / "finishes.tsv"
CELL = 0.25
# a server owner's own finishes are named custom_<folder>; none of ours may start so
CUSTOM = "custom_"
# bump when skingen.paint_region changes what it computes: every cached region is recomputed
REGION_VERSION = 10
# the same for the longer magazines' texels (skingen.mag_region), which are cached apart from the regions
MAGS_VERSION = 1
FILES = ("main.bin", "lod.bin", "mags.bin")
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


def shell_for(shells, gun, release):
    """The gun's shell for this release: guns.json's "shell@<release>" when the models differ, else "shell"."""
    entry = shells[gun]
    return entry.get(f"shell@{release}", entry["shell"])


def extra_for(shells, gun, cover, release):
    """What a region has beyond its shell, as guns.json writes it: the shell's far-model fit ("lod", "lod@<release>",
    see regions.lod_paint) or the ammunition the whole gun leaves bare ("full": {"exclude": [...]}). {} for most."""
    import regions
    entry = shells[gun]
    if cover == "shell":
        fit = regions.lod_fit(gun, regions.for_release(entry, "lod", release))
        return {"lod": fit} if fit else {}
    return {"full": entry["full"]["exclude"]} if entry.get("full") else {}


# ---- step 1, in a process of its own per release (skingen reads TACZ_PACK when it is imported) ----

def _model_files(gun):
    import skingen
    disp = skingen.loose_json(skingen.BASE_PACK / "display/guns" / f"{gun}_display.json")
    files = [skingen.BASE_PACK / "display/guns" / f"{gun}_display.json"]
    for key in ("model", "texture"):
        files.append(skingen.resource_path(skingen.BASE_PACK, disp[key], "geo_models" if key == "model" else "textures",
                                           ".json" if key == "model" else ".png"))
    lod = disp.get("lod") or {}
    for key in ("model", "texture"):
        if lod.get(key):
            files.append(skingen.resource_path(skingen.BASE_PACK, lod[key],
                                               "geo_models" if key == "model" else "textures",
                                               ".json" if key == "model" else ".png"))
    return files


def _cache_path(gun, cover, shell, extra):
    """Keyed by the model and texture files' contents, so releases that ship the same gun share the computation."""
    import skingen
    key = [REGION_VERSION, gun, cover, shell, skingen.HIDDEN.pattern, skingen.UNPAINTED.pattern]
    if extra:
        key.append(extra)   # only when written, so that the regions cached before it existed still count
    h = hashlib.sha1(json.dumps(key, sort_keys=True).encode())
    for f in _model_files(gun):
        h.update(f.read_bytes() if f.exists() else b"-")
    return CACHE / f"{gun}_{cover}_{h.hexdigest()[:16]}.pkl"


def _mags(gun, main):
    """The longer magazines' texels for the gun's whole region, as bytes drawn up like main, or None without any."""
    import regions
    import render
    import skingen
    h = hashlib.sha1(json.dumps([MAGS_VERSION, REGION_VERSION, gun, skingen.HIDDEN.pattern, skingen.NEVER.pattern,
                                 skingen.UNPAINTED.pattern, skingen.MAG_STANDARD, skingen.MAG_LEVELS],
                                sort_keys=True).encode())
    for f in _model_files(gun):
        h.update(f.read_bytes() if f.exists() else b"-")
    h.update(main)
    path = CACHE / f"{gun}_mags_{h.hexdigest()[:16]}.pkl"
    if path.exists():
        return pickle.loads(path.read_bytes())
    geo, tex = render.load(gun)
    texels = skingen.mag_region(tex, geo, regions.root_of(geo), moving=skingen.animated_bones(gun))
    result = None
    if texels:
        # as fine as the whole region, which the client joins these to: the header's n and texel size are main's
        _, _, _, n, _, texel_size, _, _ = struct.unpack_from(">HHHBBfHI", main, 4)
        packed = skingen.pack(texels, tex.size, texel_size, tex.size[0] / geo["description"]["texture_width"])
        packed["n"] = n
        result = skingen.texels_bytes(packed)
    CACHE.mkdir(parents=True, exist_ok=True)
    path.write_bytes(pickle.dumps(result))
    print(f"  {gun} longer magazines: {len(texels)} texels", flush=True)
    return result


def _region(job):
    gun, cover = job[:2]
    sys.path.insert(0, str(TOOLS))
    main, lod = _main_and_lod(job)
    return job, (main, lod, _mags(gun, main) if cover == "full" else None)


def _main_and_lod(job):
    gun, cover, shell_json, extra_json = job
    import regions
    import render
    import skingen
    shell = json.loads(shell_json)
    extra = json.loads(extra_json)
    path = _cache_path(gun, cover, shell, extra)
    if path.exists():
        return pickle.loads(path.read_bytes())
    geo, tex = render.load(gun)
    reg = shell if cover == "shell" else regions.full_region(geo, {"full": {"exclude": extra["full"]}}
                                                             if "full" in extra else None)
    moving = skingen.animated_bones(gun)
    texels, size, rep = skingen.paint_region(tex, geo, reg["include"], reg.get("exclude", ()), moving=moving)
    main = skingen.pack(texels, tex.size, size, tex.size[0] / geo["description"]["texture_width"])
    lod = None
    try:
        lgeo, ltex = render.load(gun, lod=True)
    except (KeyError, FileNotFoundError, SystemExit):
        lgeo = None
    if lgeo is not None:
        idx, _ = regions.lod_paint(geo, lgeo, reg, extra.get("lod"))
        lt, lsize, _ = skingen.paint_region(ltex, lgeo, [], only=idx, moving=moving)
        lod = skingen.pack(lt, ltex.size, lsize, ltex.size[0] / lgeo["description"]["texture_width"])
    result = (skingen.texels_bytes(main), skingen.texels_bytes(lod) if lod else None)
    CACHE.mkdir(parents=True, exist_ok=True)
    path.write_bytes(pickle.dumps(result))
    print(f"  {gun} {cover}: {rep['painted']} texels" + ("" if lod else ", no lod"), flush=True)
    return result


def regions_for(release):
    """Computes every region this release needs into build/regions-out/<release>/<gun>_<cover>/."""
    sys.path.insert(0, str(TOOLS))
    import regions
    spec = json.loads((TOOLS / "skins.json").read_text(encoding="utf-8"))
    covers = {p["id"]: p["cover"] for p in spec["patterns"]}
    shells = regions.load_spec()
    regions.check_spec(shells, RELEASES)
    displays = ROOT / "build/tacz-pack" / release / "pack/display/guns"
    jobs = set()
    absent = set()
    for r in rows():
        if r["short"] not in shells:
            raise SystemExit(f"finishes.tsv {r['id']}: no shell for {r['short']} in guns.json")
        if r["pattern"] not in covers:
            raise SystemExit(f"finishes.tsv {r['id']}: no pattern {r['pattern']} in skins.json")
        if not (displays / f"{r['short']}_display.json").exists():
            absent.add(r["short"])
            continue
        cover = covers[r["pattern"]]
        jobs.add((r["short"], cover, json.dumps(shell_for(shells, r["short"], release), sort_keys=True),
                  json.dumps(extra_for(shells, r["short"], cover, release), sort_keys=True)))
    out = STAGE / release
    shutil.rmtree(out, ignore_errors=True)
    workers = max(1, min(len(jobs), (os.cpu_count() or 2) - 1))
    with ProcessPoolExecutor(max_workers=workers) as pool:
        for (gun, cover, _, _), blobs in pool.map(_region, sorted(jobs)):
            d = out / f"{gun}_{cover}"
            d.mkdir(parents=True, exist_ok=True)
            for f, b in zip(FILES, blobs):
                if b:
                    (d / f).write_bytes(b)
    print(f"{release}: {len(jobs)} regions -> {out.relative_to(ROOT)}"
          + (f"; not in this release: {', '.join(sorted(absent))}" if absent else ""))


# ---- step 2 and 3, in the parent ----

def run_release(release):
    env = dict(os.environ, TACZ_PACK=str(ROOT / "build/tacz-pack" / release), PYTHONIOENCODING="utf-8")
    if not (ROOT / "build/tacz-pack" / release / "pack").is_dir():
        raise SystemExit(f"build/tacz-pack/{release} is missing: run tools/extract.py first")
    subprocess.run([sys.executable, __file__, "--regions", release], check=True, env=env)


def frozen(mapping):
    """Exits when a whole-gun region directory the last run wrote would change for a family that had one: a finish
    painted by hand names that directory as its "layout". regions.json is the last run's {gun: {cover: texels}}.
    An entry that is one directory for every family does not say which families had the gun; those are taken to be
    the families whose unpacked gun pack has it, so a family that has the gun and lost its region is caught too."""
    path = ASSETS / "finishes" / "regions.json"
    if not path.exists():
        return
    for gun, covers in json.loads(path.read_text(encoding="utf-8")).items():
        old = covers["full"]
        new = mapping.get(f"{gun}_full")
        if new is None:
            raise SystemExit(f"{gun}: the whole-gun region is gone; finishes painted for {old} would have no layout")
        if isinstance(old, str):
            had = {family for rel, family in RELEASES.items()
                   if (ROOT / "build/tacz-pack" / rel / "pack/display/guns" / f"{gun}_display.json").exists()}
            lost = sorted(had - set(new))
            if lost:
                raise SystemExit(f"{gun}: the whole-gun region {old} is gone for {lost}, whose gun pack has the gun")
        moved = ({f: d for f, d in new.items() if d != old} if isinstance(old, str)
                 else {f: new.get(f) for f, d in old.items() if new.get(f) != d})
        if moved:
            raise SystemExit(f"{gun}: whole-gun region directory {old} would become {moved}; finishes painted by hand "
                             "name it as their layout. Its texels changed between releases differently than before")


def merge():
    """Region directories, shared when every release computed the same bytes. {region: {family: directory}}."""
    regions_all = sorted({d.name for rel in RELEASES for d in (STAGE / rel).iterdir()})
    mapping = {}
    used = set()
    out = []
    for region in regions_all:
        blobs = {}
        for rel, family in RELEASES.items():
            d = STAGE / rel / region
            if not d.is_dir():
                continue   # the release does not have this gun
            blobs[family] = tuple((d / f).read_bytes() if (d / f).exists() else None for f in FILES)
        # a directory's name is what a finish painted by hand says it was painted for ("layout"), so which releases
        # share one goes by the region's own two files, as it did before the longer magazines had texels
        distinct = {}
        for family, blob in blobs.items():
            distinct.setdefault(blob[:2], []).append(family)
        mapping[region] = {}
        for _, families in distinct.items():
            blob = blobs[families[0]]
            differ = [f for f in families if blobs[f] != blob]
            if differ:
                raise SystemExit(f"{region}: TaCZ {families[0]} and {differ} share the region's texels but not the "
                                 "longer magazines'; one directory cannot hold both")
            name = region if len(distinct) == 1 else f"{region}_{families[0].replace('.', '')}"
            if name in used:
                raise SystemExit(f"region directory {name} would hold two releases' texels: rename the family keys")
            used.add(name)
            out.append((name, blob))
            for family in families:
                mapping[region][family] = name
    frozen(mapping)
    # the licence notice for this data is written by hand; keep it
    notice = ASSETS / "finishes" / "NOTICE.txt"
    kept = notice.read_bytes() if notice.exists() else None
    shutil.rmtree(ASSETS / "finishes", ignore_errors=True)
    if kept is not None:
        notice.parent.mkdir(parents=True)
        notice.write_bytes(kept)
    total = 0
    for name, blob in out:
        d = ASSETS / "finishes" / name
        d.mkdir(parents=True, exist_ok=True)
        for f, b in zip(FILES, blob):
            if b is not None:
                (d / f).write_bytes(b)
                total += len(b)
    split = sum(1 for m in mapping.values() if len(set(m.values())) > 1)
    print(f"{len(mapping)} regions, {split} differ between releases, {total / 1e6:.1f} MB of texels")
    return mapping


def texels_of(mapping, region):
    """finish.json's "texels" for a region: one directory, or {family: directory} when the releases differ."""
    by_family = mapping[region]
    return next(iter(by_family.values())) if len(set(by_family.values())) == 1 else dict(sorted(by_family.items()))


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
    table = []
    for r in rows():
        pat = patterns[r["pattern"]]
        texels = texels_of(mapping, f"{r['short']}_{pat['cover']}")
        pixel = pat.get("cell", CELL)
        meta = {"v": 1, "pattern": r["pattern"], "pixel": pixel, "lod_pixel": pixel, "texels": texels}
        if pat.get("anim"):
            meta["anim"] = pat["anim"]
        if pat.get("projection", "box") != "box":
            meta["projection"] = pat["projection"]
        if pat.get("material"):
            meta["material"] = pat["material"]
        if r["id"] in {d for by_family in mapping.values() for d in by_family.values()}:
            raise SystemExit(f"finish {r['id']} has the name of a region directory")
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
    # where a server owner's own finishes are painted: every gun's two regions
    regions = {}
    for gun in guns:
        short = gun.split(":")[1]
        missing = [c for c in ("shell", "full") if f"{short}_{c}" not in mapping]
        if missing:
            raise SystemExit(f"{gun} has no {missing} region: give it a finish of that cover in finishes.tsv")
        regions[short] = {c: texels_of(mapping, f"{short}_{c}") for c in ("shell", "full")}
    (ASSETS / "finishes" / "regions.json").write_text(json.dumps(regions, indent=1, sort_keys=True) + "\n",
                                                      encoding="utf-8")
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
    if len(sys.argv) == 3 and sys.argv[1] == "--regions":
        regions_for(sys.argv[2])
        return 0
    sys.path.insert(0, str(TOOLS))
    import regions
    regions.check_spec(regions.load_spec(), RELEASES)
    for release in RELEASES:
        run_release(release)
    write(merge())
    return 0


if __name__ == "__main__":
    sys.exit(main())
