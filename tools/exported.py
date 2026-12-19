#!/usr/bin/env python3
"""Reads the regions the mod's generator exported, for the offline preview and check tools. Nothing here works a
region out: the mod does that in the game (RegionGenerator in common/), and so does

    ./gradlew :common:regionExport                          # every frozen region -> build/regions-java/
    ./gradlew :common:regionExport -PregionSpec=<guns.json>  # a trial of other shells -> build/regions-trial/

A region directory holds main.bin (the near model's texels), lod.bin (the far model's, when the gun has one) and, for a
whole gun with longer magazines, mags.bin. directory() finds a gun's directory for a TaCZ release as the mod does,
through the shipped regions.json; frozen() and trial() check the export is the one asked for before giving a path;
read() turns a file into the tables the offline compositor (skingen.bake, skinalgo) takes. The frozen export has one
directory for every release that shares it; a trial has each release's apart (<release>/<directory>), as a trial's
shells may differ by release where the frozen ones do not.

The exports hold nothing of the default gun pack's textures, but are drawn from its models: they stay on this machine.
"""
import hashlib
import json
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
REGIONS = ROOT / "build/regions-java"
TRIAL = ROOT / "build/regions-trial"
DIRECTORIES = ROOT / "common/src/main/resources/assets/taczspray/finishes/regions.json"
FROZEN = ROOT / "common/src/test/resources/regions-sha.json"
SPEC = ROOT / "common/src/main/resources/taczspray-region/guns.json"
RECORDS = ROOT / "common/src/test/resources/region-version.json"

MAGIC = b"DSK1"
FORMAT = 3
HEAD = ">4sHHHBBfHI"
FACE = ">13fB"
TEXEL = ">HHHHBB"
NONE = 65535


class ExportError(SystemExit):
    """The export is missing, partial, stale or another kind than the one asked for."""


def family_key(release):
    """The key regions.json maps a release family to: "1.2.0" -> "1.2", "1.1.8" -> "1.1.8" (Releases.regionsKey)."""
    k = release
    while k.endswith(".0") and k.count(".") > 1:
        k = k[:-2]
    return k


def directory(gun, cover, release, trial=False):
    """The region directory of a gun's cover ("shell" or "full") on a release family (a build/tacz-pack folder name,
    such as 1.2.0), as the shipped regions.json names it. A trial also has the guns regions.json does not, at
    <gun>_<cover>, as regionExport writes them."""
    names = json.loads(DIRECTORIES.read_text(encoding="utf-8"))
    entry = names.get(gun, {}).get(cover)
    if entry is None:
        if trial:
            return f"{gun}_{cover}"
        raise ExportError(f"regions.json has no {cover} region for {gun}: a gun new to guns.json needs "
                          f"./gradlew :common:regionFreeze -Pwrite first (or a trial)")
    if isinstance(entry, str):
        return entry
    key = family_key(release)
    if key not in entry:
        raise ExportError(f"regions.json has no {cover} region for {gun} on {release} (families: {sorted(entry)})")
    return entry[key]


def _meta(where, how):
    done = where / "export.json"
    if not done.exists():
        raise ExportError(f"no export in {where}: run {how} first")
    return json.loads(done.read_text(encoding="utf-8"))


def check_frozen():
    """Refuses a build/regions-java that is missing, holds only some guns (-Pguns) or is a trial; its export.json."""
    how = "./gradlew :common:regionExport"
    meta = _meta(REGIONS, how)
    if meta.get("trial"):
        raise ExportError(f"{REGIONS} is a trial (-PregionSpec): run {how} again; read a trial with trial()")
    if meta.get("partial"):
        raise ExportError(f"{REGIONS} holds only some guns (-Pguns): run {how} again")
    return meta


def frozen(directory_name, name):
    """A file (main.bin, lod.bin, mags.bin) of a frozen region in build/regions-java. The file itself may be missing
    (no far model, no longer magazines), but the export must be whole and current: check_frozen(), and one older than
    the frozen hashes is refused too, rather than reading a region the mod would not work out."""
    how = "./gradlew :common:regionExport"
    meta = check_frozen()
    hashes = json.loads(FROZEN.read_text(encoding="utf-8"))
    if directory_name not in hashes:
        raise ExportError(f"{directory_name} is not a frozen region directory (a new gun needs "
                          f"./gradlew :common:regionFreeze -Pwrite first)")
    if meta.get("files", {}).get(directory_name) != hashes[directory_name]:
        raise ExportError(f"{directory_name} in {REGIONS} is not the one frozen now (the tables were written since "
                          f"the export): run {how} again")
    return REGIONS / directory_name / name


def unfrozen(gun, directory_name):
    """True when guns.json's rules for the gun now are not the ones the frozen directory's files were made by
    (region-version.json's record under the generator's newest version, against regions-sha.json): guns.json was
    changed and regionFreeze not run yet, so the frozen export shows the old rules. FreezePlan.rulesHash and filesDigest."""
    entry = json.loads(SPEC.read_text(encoding="utf-8")).get(gun)
    if entry is None:
        return True
    rules = {k: v for k, v in entry.items() if k != "note" and not k.startswith("note@")}
    rules_hash = hashlib.sha256(json.dumps(rules, separators=(",", ":"), ensure_ascii=False).encode()).hexdigest()
    records = json.loads(RECORDS.read_text(encoding="utf-8"))
    newest = records[max(records, key=int)]["regions"]
    files = json.loads(FROZEN.read_text(encoding="utf-8")).get(directory_name, {})
    digest = hashlib.sha256("".join(f"{f} {h}\n" for f, h in sorted(files.items())).encode()).hexdigest()
    return newest.get(directory_name, {}).get(rules_hash) != digest


def _command(spec):
    """The trial export of spec, as a command to run from the repository's root."""
    if spec is None:
        return "./gradlew :common:regionExport -PregionSpec=<guns.json>"
    path = Path(spec).resolve()
    shown = path.relative_to(ROOT).as_posix() if ROOT in path.parents else path.as_posix()
    return f"./gradlew :common:regionExport -PregionSpec={shown}"


def check_trial(spec=None):
    """Refuses anything but a trial export in build/regions-trial; with spec (a guns.json's path) also a trial worked
    out from another file, so that a tool never shows the last trial's shells. Without spec any trial is taken."""
    how = _command(spec)
    meta = _meta(TRIAL, how)
    if not meta.get("trial"):
        raise ExportError(f"{TRIAL} is not a trial export: run {how}")
    if spec is not None and hashlib.sha256(Path(spec).read_bytes()).hexdigest() != meta.get("spec_sha256"):
        raise ExportError(f"{TRIAL} was not worked out from {spec} (it was from {meta.get('spec')}): run {how}")
    return meta


def trial(release, directory_name, name, spec=None):
    """A file of a region on a release family in the trial export (build/regions-trial/<release>/<directory>), to look
    at shells not frozen yet: check_trial() first. A directory the trial's shells could not be worked out for is
    refused with the generator's reason, and one the trial did not export (-Pguns) with a word on what to run."""
    meta = check_trial(spec)
    key = f"{release}/{directory_name}"
    if key in meta.get("failed", {}):
        raise ExportError(f"the trial has no {key}: {meta['failed'][key]}")
    if key not in meta.get("files", {}):
        if meta.get("partial"):
            raise ExportError(f"the trial was exported for some guns only (-Pguns) and not {key}: run "
                              f"{_command(spec)} -Pguns=<the guns to look at>")
        raise ExportError(f"the trial has no {key} (release {release} has no such gun, or it is not unpacked)")
    return TRIAL / release / directory_name / name


def region_file(gun, cover, release, name, trial_spec=None):
    """A gun's region file (main.bin, lod.bin, mags.bin) for a cover on a release family: from the frozen export, or
    with trial_spec (the trial's guns.json) from the trial export of it."""
    d = directory(gun, cover, release, trial=trial_spec is not None)
    return trial(release, d, name, trial_spec) if trial_spec is not None else frozen(d, name)


def read(path):
    """A region file as the tables the offline compositor takes (what the Python generator's pack() once returned):
    {"faces": [{"v1", "ea", "eb", "u1", "v1t", "u2", "v2t", "axis"}], "texels": [{"x", "y", "face", "owner", "shared",
    "hidden", "e"}], "n", "texel_size", "size": (w, h)}. Texels by row, then column; owner -1 for none."""
    path = Path(path)
    if not path.exists():
        raise ExportError(f"{path} is not in the export (that gun has no such region, or not on this release)")
    raw = path.read_bytes()
    magic, version, w, h, n, _, texel_size, face_count, count = struct.unpack_from(HEAD, raw, 0)
    if magic != MAGIC or version != FORMAT:
        raise ExportError(f"{path}: not a region file of format {FORMAT}")
    at = struct.calcsize(HEAD)
    faces = []
    for _ in range(face_count):
        *v, axis = struct.unpack_from(FACE, raw, at)
        at += struct.calcsize(FACE)
        faces.append({"v1": v[0:3], "ea": v[3:6], "eb": v[6:9], "u1": v[9], "v1t": v[10], "u2": v[11], "v2t": v[12],
                      "axis": axis})
    texels = []
    for _ in range(count):
        x, y, face, owner, flags, e = struct.unpack_from(TEXEL, raw, at)
        at += struct.calcsize(TEXEL)
        texels.append({"x": x, "y": y, "face": face, "owner": -1 if owner == NONE else owner,
                       "shared": bool(flags & 1), "hidden": bool(flags & 2), "e": e})
    if at != len(raw):
        raise ExportError(f"{path}: {len(raw) - at} bytes past the texels")
    return {"faces": faces, "texels": texels, "n": n, "texel_size": texel_size, "size": (w, h)}
