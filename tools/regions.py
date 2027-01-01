#!/usr/bin/env python3
"""每把枪的两套上漆区域：外壳（机匣、护木、枪托、握把）与整把，近处与远处模型各一份。

    python tools/regions.py propose [枪 ...]  # 枪包里有、guns.json 里还没有的枪按骨骼名提一版外壳（不覆盖已有的）
    python tools/regions.py sheet ak47 m4a1  # 出检查图：近处的外壳、整把，远处的外壳、整把 → build/regions/<枪>.png
    python tools/regions.py sheet --all      # 全部枪
    python tools/regions.py review [枪 ...]   # 几把枪一张图：近处外壳、整把，远处外壳 → build/regions/review_N.png

远处那几格画的是 mod 的生成器导出的区域（tools/exported.py：先跑 ./gradlew :common:regionExport）。改了 guns.json、
还没 regionFreeze 时加 --trial，读按这份 guns.json 算的试验导出（先跑
./gradlew :common:regionExport -PregionSpec=common/src/main/resources/taczspray-region/guns.json）。

区域写在 common/src/main/resources/taczspray-region/guns.json（提交，随 jar 发：mod 里的生成器 GunSpec 也读它）：{"<枪>": {"shell": {"include": [...], "exclude": [...]}, "note": "..."}}。
整把是根骨骼扣掉看不见与不上漆的（skingen.HIDDEN、UNPAINTED），不用写；只有弹药露在外面的枪写
"full": {"exclude": [...]}（m320 的榴弹、左轮转轮里的子弹）。外壳先由 propose 按名字提，再逐把看图改。
某个 TaCZ 版本模型不同时写 "shell@<版本>"（版本是 build/tacz-pack 下的目录名，如 1.1.6）。

远处模型的骨骼另起名字、位置也和近处的对不齐（ak47 差好几个单位），所以不另选：mod 的生成器把两个模型按可见面的
包围盒对齐，远处的每个面看它离近处哪个面最近，那个面上不上漆，它就上不上漆。包围盒对不齐的枪，外壳写 "lod" 或
"lod@<版本>"：{"scale": "none"} 把两个模型当成同一个坐标系，不移不缩；{"facing": f} 只找法线和远处这个面夹角在
acos(f) 以内的近处面（lod_fit 查写法）；整把的远处一律按包围盒。
"""
import argparse
import json
import re
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, str(Path(__file__).parent))
import exported  # noqa: E402
import render  # noqa: E402
import skingen  # noqa: E402

# carried in the mod's jar: the generator there reads it too (GunSpec)
SPEC = Path(__file__).resolve().parents[1] / "common/src/main/resources/taczspray-region/guns.json"
OUT = skingen.ROOT / "build/regions"

PAINT = (255, 40, 200)

# 外壳不要的部件（骨骼或它的上级名字含这些）：枪管与枪口、弹匣、瞄具与导轨、枪机与拉机柄、扳机与快慢机、各种小件
NOT_SHELL = re.compile(r"barrel|muzzle|mag|sight|scope|rail|bolt|trigger|safety|selector|pull|charg|hammer|eject"
                       r"|bullet|mount|laser|flash|bipod|spring|screw|chamber|cylinder|drum|belt|rocket|grenade"
                       r"|suppress|silencer|foresight|iron|front_post|rear", re.I)


def guns():
    """The guns that have a shell in guns.json."""
    return sorted(load_spec())


def pack_guns():
    """The guns the unpacked gun pack (TACZ_PACK) has a display for, by the <gun>_display.json render.load reads."""
    return sorted(p.name[:-len("_display.json")] for p in (skingen.BASE_PACK / "display/guns").glob("*_display.json"))


def load_spec():
    return json.loads(SPEC.read_text(encoding="utf-8")) if SPEC.exists() else {}


def for_release(entry, key, release):
    """A gun's "<key>@<release>" when the models differ in that release, else its "<key>" (None without either)."""
    return entry.get(f"{key}@{release}", entry.get(key))


def check_spec(spec, releases):
    """Exits on a key or value guns.json does not know: a misspelt one would silently change nothing."""
    for gun, entry in spec.items():
        for key, value in entry.items():
            base, _, release = key.partition("@")
            if base not in ("shell", "note", "lod", "full") or (release and release not in releases) \
                    or (base == "full" and release):
                raise SystemExit(f"guns.json {gun}: unknown key {key}")
            if base == "shell" and not (isinstance(value, dict) and set(value) <= {"include", "exclude"}
                                        and "include" in value):
                raise SystemExit(f"guns.json {gun}.{key}: want {{\"include\": [...], \"exclude\": [...]}}")
            if base == "lod":
                if value is None:
                    raise SystemExit(f"guns.json {gun}.{key}: null; leave the key out for the bounding-box fit")
                lod_fit(gun, value)
            if base == "full" and not (isinstance(value, dict) and set(value) == {"exclude"}
                                       and isinstance(value["exclude"], list)
                                       and all(isinstance(b, str) for b in value["exclude"])):
                raise SystemExit(f"guns.json {gun}.full: want {{\"exclude\": [bone, ...]}}")
        if "shell" not in entry:
            raise SystemExit(f"guns.json {gun}: no shell")


def lod_fit(gun, value):
    """guns.json's "lod" for the shell's far model, checked: {"scale": "none"} takes the near and far models to be in
    one space (no moving, no scaling), {"facing": f} looks only at near faces whose normal is within acos(f) of the
    far face's. None (not written) is the bounding-box fit every gun had before."""
    if value is None:
        return None
    if not (isinstance(value, dict) and value and set(value) <= {"scale", "facing"}):
        raise SystemExit(f"guns.json {gun}: lod takes only \"scale\" and \"facing\": {value}")
    if "scale" in value and value["scale"] != "none":
        raise SystemExit(f"guns.json {gun}: lod's scale can only be \"none\": {value}")
    f = value.get("facing")
    if "facing" in value and not (isinstance(f, (int, float)) and not isinstance(f, bool) and 0 <= f <= 1):
        raise SystemExit(f"guns.json {gun}: lod's facing is a number from 0 to 1: {value}")
    return value


def full_region(geo, entry):
    """The whole-gun region: the root, less what guns.json's "full": {"exclude": [...]} takes off (ammunition only)."""
    reg = {"include": root_of(geo)}
    if entry and entry.get("full"):
        reg["exclude"] = entry["full"]["exclude"]
    return reg


def save_spec(spec):
    SPEC.write_bytes((json.dumps(dict(sorted(spec.items())), ensure_ascii=False, indent=2) + "\n").encode("utf-8"))


def propose_shell(geo):
    """从根骨骼起，扣掉名字像"不是外壳"的最上层骨骼。"""
    parent = {b["name"]: b.get("parent") for b in geo["bones"]}
    excluded = []
    for b in geo["bones"]:
        name = b["name"]
        if not NOT_SHELL.search(name):
            continue
        p = parent.get(name)
        if any(NOT_SHELL.search(a) for a in ancestors(p, parent)):
            continue   # 上级已经扣掉了
        excluded.append(name)
    root = "root" if "root" in parent else next(n for n, p in parent.items() if not p)
    return {"include": [root], "exclude": sorted(excluded)}


def ancestors(name, parent):
    out = []
    while name:
        out.append(name)
        name = parent.get(name)
    return out


def root_of(geo):
    names = {b["name"] for b in geo["bones"]}
    return ["root"] if "root" in names else [b["name"] for b in geo["bones"] if not b.get("parent")]


def painted_bones(geo, region):
    """一个区域实际上漆的骨骼（与 mod 的生成器选法一致：减去看不见、不上漆与 exclude）。只按骨骼看，不扣贴花、
    共用的 UV 这些按像素扣掉的地方。"""
    out = skingen.subtree(geo, region["include"]) - skingen.hidden_bones(geo) - skingen.hidden_bones(geo, skingen.UNPAINTED)
    if region.get("exclude"):
        out -= skingen.subtree(geo, region["exclude"])
    return out


def far_region(gun, cover, release, trial=None):
    """远处模型和它这个区域上漆的像素（exported.read，导出里的 lod.bin）：(模型, 贴图, 像素表, 提醒)；没有远处模型时
    None。trial 是试验导出所用的 guns.json（不给就读正式的导出）。读正式导出时，guns.json 里这把枪的规则改过、还没
    regionFreeze，提醒里写明：这时近处按改后的规则涂，远处却是冻结时的。导出里没有这个区域（试验算不出来、导出过期）
    抛 exported.ExportError，调用方按枪报出来、接着画别的枪。"""
    try:
        lod_geo, lod_tex = render.load(gun, lod=True)
    except (KeyError, FileNotFoundError, SystemExit):
        return None
    note = ""
    if trial is None and exported.unfrozen(gun, exported.directory(gun, cover, release)):
        note = "guns.json 改过、还没 regionFreeze：远处是冻结时的规则，看改后的加 --trial"
    return lod_geo, lod_tex, exported.read(exported.region_file(gun, cover, release, "lod.bin", trial)), note


def far_or_reason(gun, cover, release, trial=None):
    """far_region，但导出里没有这个区域时返回原因（字符串）而不是中止。"""
    try:
        return far_region(gun, cover, release, trial)
    except exported.ExportError as e:
        print(f"{gun} {cover} 远处：{e}", flush=True)
        return str(e)


def painted_texture(tex, packed, colour=PAINT):
    """贴图上这个区域的像素（exported.read 的像素表）涂成 colour，留一点原图的明暗（和 render 的 tint 一样）；
    交给 render.render 的 texture_colour，按像素看远处哪里上漆。"""
    a = np.asarray(tex.convert("RGBA"), float).copy()
    if packed["texels"]:
        xs = np.array([t["x"] for t in packed["texels"]])
        ys = np.array([t["y"] for t in packed["texels"]])
        lum = a[ys, xs, :3].mean(axis=-1, keepdims=True) / 255
        a[ys, xs, :3] = np.array(colour, float)[None, :] * (0.55 + 0.45 * lum)
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")


def sheet(gun, spec, trial=None):
    release = skingen.TACZ_PACK.name
    region = for_release(spec[gun], "shell", release)
    main_geo, main_tex = render.load(gun)
    full = full_region(main_geo, spec[gun])
    imgs, labels = [], []
    for name, reg in (("外壳", region), ("整把", full)):
        chosen = painted_bones(main_geo, reg)
        tint = (lambda c: (lambda bone: PAINT if bone in c else None))(chosen)
        imgs.append(render.render(main_geo, main_tex, "right", 7, tint))
        labels.append(f"{gun} 近处 · {name}（右）")
        imgs.append(render.render(main_geo, main_tex, "left", 7, tint))
        labels.append(f"{gun} 近处 · {name}（左）")
    source = "试验导出" if trial else "导出"
    for name, cover in (("外壳", "shell"), ("整把", "full")):
        far = far_or_reason(gun, cover, release, trial)
        if far is None:
            break
        if isinstance(far, str):
            imgs.append(Image.new("RGBA", (8, 8)))
            labels.append(f"{gun} 远处 · {name}：{far}")
            continue
        lod_geo, lod_tex, packed, note = far
        imgs.append(render.render(lod_geo, lod_tex, "right", 14, texture_colour=painted_texture(lod_tex, packed)))
        labels.append(f"{gun} 远处 · {name}（右，{source}的 lod.bin，{len(packed['texels'])} 个像素）"
                      + (f"  ！{note}" if note else ""))
    out = render.sheet(imgs, labels)
    OUT.mkdir(parents=True, exist_ok=True)
    path = OUT / f"{gun}.png"
    out.save(path)
    return path


def review(names, per=6, trial=None):
    """一张图看几把枪：每把一行，近处外壳、近处整把、远处外壳（都是右侧，远处按导出的 lod.bin），缩小拼在一起
    → build/regions/review_N.png。"""
    spec = load_spec()
    rows = []
    for gun in names:
        main_geo, main_tex = render.load(gun)
        release = skingen.TACZ_PACK.name
        shell = for_release(spec[gun], "shell", release)
        cells = []
        for reg in (shell, full_region(main_geo, spec[gun])):
            chosen = painted_bones(main_geo, reg)
            cells.append(render.render(main_geo, main_tex, "right", 5,
                                       (lambda c: (lambda bone: PAINT if bone in c else None))(chosen)))
        far = far_or_reason(gun, "shell", release, trial)
        label = gun
        if isinstance(far, tuple):
            lod_geo, lod_tex, packed, note = far
            cells.append(render.render(lod_geo, lod_tex, "right", 14,
                                       texture_colour=painted_texture(lod_tex, packed))
                         .resize((cells[0].width, cells[0].height)))
            if note:
                print(f"{gun}：{note}")
                label = f"{gun} ！"
        elif far is not None:
            label = f"{gun} ×"
        rows.append((label, cells))
        print(gun)
    font = render.label_font(12)
    paths = []
    for k in range(0, len(rows), per):
        chunk = rows[k:k + per]
        cw = max(c.width for _, cs in chunk for c in cs)
        ch = max(c.height for _, cs in chunk for c in cs)
        img = Image.new("RGB", (90 + 3 * (cw + 8), len(chunk) * (ch + 8) + 8), (36, 36, 40))
        d = ImageDraw.Draw(img)
        for r, (gun, cs) in enumerate(chunk):
            y = 8 + r * (ch + 8)
            d.text((6, y + ch // 2 - 6), gun, font=font, fill=(220, 220, 220))
            for i, c in enumerate(cs):
                img.paste(c, (90 + i * (cw + 8), y), c)
        OUT.mkdir(parents=True, exist_ok=True)
        path = OUT / f"review_{k // per + 1}.png"
        img.save(path)
        paths.append(path)
    return paths


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = ap.add_subparsers(dest="cmd", required=True)
    pr = sub.add_parser("propose")
    pr.add_argument("guns", nargs="*", help="只提这几把（默认：枪包里有、guns.json 里没有的全部）")
    trial_help = "远处读按 guns.json 现在的样子算的试验导出（改了还没 regionFreeze 时）"
    rv = sub.add_parser("review")
    rv.add_argument("guns", nargs="*")
    rv.add_argument("--trial", action="store_true", help=trial_help)
    s = sub.add_parser("sheet")
    s.add_argument("guns", nargs="*")
    s.add_argument("--all", action="store_true")
    s.add_argument("--trial", action="store_true", help=trial_help)
    args = ap.parse_args()
    spec = load_spec()
    trial = None
    if args.cmd != "propose":
        # the far model's regions come from the mod's export: refuse a missing or wrong one before drawing anything
        if args.trial:
            trial = SPEC
            exported.check_trial(trial)
        else:
            exported.check_frozen()
    if args.cmd == "propose":
        added = []
        for gun in args.guns or pack_guns():
            if gun in spec:
                if args.guns:
                    print(f"{gun}：guns.json 里已有，不动")
                continue
            geo, _ = render.load(gun)
            spec[gun] = {"shell": propose_shell(geo), "note": "按骨骼名自动提的，没看过"}
            added.append(gun)
        if added:
            save_spec(spec)
        print(f"新提 {len(added)} 把{('：' + '、'.join(added)) if added else ''}（枪包 {skingen.TACZ_PACK.name}），"
              f"共 {len(spec)} 把 → {SPEC}")
    elif args.cmd == "review":
        for path in review(args.guns or guns(), trial=trial):
            print(path)
    else:
        for gun in (guns() if args.all else args.guns):
            print(sheet(gun, spec, trial))


if __name__ == "__main__":
    main()
