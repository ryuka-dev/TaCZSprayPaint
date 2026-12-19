#!/usr/bin/env python3
"""Unpacks what the generator reads from TaCZ release jars in libs/ into build/tacz-pack/<family>/, one jar per
release family: the one tools/tacz-releases.json marks "unpack", which must be the release of the family with every
gun any of its releases has. The releases of a family give the same regions for the guns they share (the default gun
packs may differ otherwise, in languages or a gun one of them adds); ./gradlew :common:regionFreeze checks both on
every jar. Each jar is checked against its SHA-256 in the list first. Run this again whenever "unpack" moves:

    pack/        the default gun pack's assets/tacz (models, textures, displays, animations)
    animations/  TaCZ's own assets/tacz/animations (the default rifle and pistol animations)

    python tools/extract.py

Nothing here is committed or shipped: the default gun pack is CC BY-NC-ND.
"""
import hashlib
import json
import shutil
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
RELEASES = ROOT / "tools/tacz-releases.json"
PACK_PREFIX = "assets/tacz/custom/tacz_default_gun/assets/tacz/"
ANIM_PREFIX = "assets/tacz/animations/"


def extract(family, jar):
    out = ROOT / "build/tacz-pack" / family
    shutil.rmtree(out, ignore_errors=True)
    counts = {"pack": 0, "animations": 0}
    with zipfile.ZipFile(jar) as z:
        for name in z.namelist():
            if name.endswith("/"):
                continue
            for prefix, sub in ((PACK_PREFIX, "pack"), (ANIM_PREFIX, "animations")):
                if name.startswith(prefix):
                    rel = name[len(prefix):]
                    if ".." in Path(rel).parts:
                        raise SystemExit(f"{jar.name}: refusing path {name}")
                    target = out / sub / rel
                    target.parent.mkdir(parents=True, exist_ok=True)
                    target.write_bytes(z.read(name))
                    counts[sub] += 1
    if not counts["pack"]:
        raise SystemExit(f"{jar.name}: no default gun pack under {PACK_PREFIX}")
    print(f"{family}: {counts['pack']} pack files, {counts['animations']} animations -> {out.relative_to(ROOT)}")


def unpacked():
    """{family: (jar file name, sha256)}: the release of each family tacz-releases.json marks to unpack, in its
    order."""
    rows = json.loads(RELEASES.read_text(encoding="utf-8"))
    jars = {}
    for row in rows:
        family = row["family"]
        if row["unpack"]:
            if family in jars:
                raise SystemExit(f"{RELEASES.name}: family {family} has more than one release to unpack")
            jars[family] = (row["jar"], row["sha256"])
    missing = sorted({row["family"] for row in rows} - set(jars))
    if missing:
        raise SystemExit(f"{RELEASES.name}: no release to unpack for family {', '.join(missing)}")
    return jars


def main():
    for family, (name, sha256) in unpacked().items():
        jar = ROOT / "libs" / name
        if not jar.exists():
            raise SystemExit(f"missing {jar} (download the unmodified release from Modrinth)")
        got = hashlib.sha256(jar.read_bytes()).hexdigest()
        if got != sha256:
            raise SystemExit(f"{jar} is not the release {RELEASES.name} lists (SHA-256 {got}, listed {sha256}): "
                             "download it again from Modrinth")
        extract(family, jar)
    return 0


if __name__ == "__main__":
    sys.exit(main())
