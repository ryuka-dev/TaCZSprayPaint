#!/usr/bin/env python3
"""Finish generator library for the offline tools: reads TaCZ's default gun pack's models in 3D exactly as TaCZ does
(BedrockModel, BedrockPart, BedrockCubePerFace, BedrockPolygon, FaceUVsItem), makes the pattern tiles pack.py ships,
and composites a finish onto a texture for local previews (bake). It works no region out: which texels of a gun a
finish paints is the mod's to say (RegionGenerator in common/, which works them out in the game); the offline tools
read its export (tools/exported.py, ./gradlew :common:regionExport).

Only our own data is written (pattern tiles). The default gun pack's textures are CC BY-NC-ND and are never
redistributed: the client composites a finish onto the texture already installed with TaCZ.

Which TaCZ release's default pack is read: the directory in the TACZ_PACK environment variable (the preview and paint tools set
it; extract.py fills build/tacz-pack/<version>/ from the TaCZ jars in libs/).
"""
import json
import math
import os
import re
from pathlib import Path

import numpy as np
from PIL import Image

import skinalgo as algo
import patterns

ROOT = Path(__file__).resolve().parents[1]
TACZ_PACK = Path(os.environ.get("TACZ_PACK", ROOT / "build/tacz-pack/1.2.0"))
BASE_PACK = TACZ_PACK / "pack"                   # the default gun pack's assets/tacz
INTERNAL_ANIMATIONS = TACZ_PACK / "animations"   # TaCZ's own assets/tacz/animations, inside the mod jar

# 默认状态下看不到、永不上漆的骨骼（连子骨骼）：手、定位点、加长弹匣、子弹、枪口火焰、抛壳。TaCZ 靠动画与配件决定它们
# 显不显示；"整把漆"选的是枪的根骨骼，这些要扣掉，否则枪口火焰也会被染色（mod 的生成器照这条，common 的 BoneRules）。
# 手只认 lefthand / righthand 本身（gun_and_righthand、mag_and_lefthand 是整把枪、弹匣的父骨骼）；mag_and_bullet 是
# 弹匣的父骨骼，子弹只认 bullet 开头
# 画板导出给模型编辑器的模型也按这条规则去掉骨骼（common 的 StudioFiles.NOT_THE_GUN），两处要一起改
HIDDEN = re.compile(r"^(lefthand|righthand)$|_pos$|^positioning|mag_extended|extended_mag|extend_magazine"
                    r"|additional_magazine|^bullet|muzzle_flash|^shell|^drum|^extdmb", re.I)
# 装了配件才显示的（TaCZ BedrockGunModel 的 attachmentAdapterNodeRender、scopeHiddenRender、handguardTacticalRender）：
# 转接口下的枪托、瞄具座、折叠瞄具、战术护木。上漆时照样上（装上配件时要跟着外观），但默认看不见
WITH_ATTACHMENT = re.compile(r"^(attachment_adapter|mount|sight_folded|handguard_tactical)$", re.I)
# 看得见、但不上漆的：夜光瞄点（TaCZ 按名字里的 illuminated 全亮画），和贴花一样保留原色；装着的火箭弹是弹药，
# 打出去就没了（rpg7 的 rocket）
UNPAINTED = re.compile(r"illuminated|^rocket", re.I)


# ---------- 读枪包的 json ----------

def loose_json(path):
    """读默认枪包的 json：TaCZ 用宽松的 GSON 读，有的文件带 // 与 /* */ 注释、末尾多逗号（ak47 的显示）。"""
    text = Path(path).read_text(encoding="utf-8-sig")
    out, i, n, in_str = [], 0, len(text), False
    while i < n:
        c = text[i]
        if in_str:
            out.append(c)
            if c == "\\":
                out.append(text[i + 1])
                i += 1
            elif c == '"':
                in_str = False
        elif c == '"':
            in_str = True
            out.append(c)
        elif text.startswith("//", i):
            while i < n and text[i] != "\n":
                i += 1
            continue
        elif text.startswith("/*", i):
            i = text.index("*/", i) + 2
            continue
        else:
            out.append(c)
        i += 1
    return json.loads(re.sub(r",(\s*[}\]])", r"\1", "".join(out)))


# ---------- 模型：照 TaCZ 的读法还原成 3D ----------

def rot(axis, rad):
    c, s = math.cos(rad), math.sin(rad)
    m = np.eye(4)
    i, j = {"x": (1, 2), "y": (2, 0), "z": (0, 1)}[axis]
    m[i, i], m[i, j], m[j, i], m[j, j] = c, -s, s, c
    return m


def part_matrix(pos, rotation):
    """BedrockPart.translateAndRotateAndScale：先平移到旋转点，再依次绕 Z、Y、X 转（弧度，不改符号）。"""
    m = np.eye(4)
    m[:3, 3] = pos
    if rotation:
        rx, ry, rz = (math.radians(a) for a in rotation)
        m = m @ rot("z", rz) @ rot("y", ry) @ rot("x", rx)
    return m


# BedrockCubePerFace 的八个顶点与六个面；面的 UV 取 JSON 里的哪一个由 FaceUVsItem.getFace 决定（东西、上下对调）
CORNERS = {1: (0, 0, 0), 2: (1, 0, 0), 3: (1, 1, 0), 4: (0, 1, 0), 5: (0, 0, 1), 6: (1, 0, 1), 7: (1, 1, 1), 8: (0, 1, 1)}
POLYGONS = [((6, 5, 1, 2), "up"), ((3, 4, 8, 7), "down"), ((1, 5, 8, 4), "east"),
            ((2, 1, 4, 3), "north"), ((6, 2, 3, 7), "west"), ((5, 6, 7, 8), "south")]


class Face:
    """模型上的一个面：四个顶点（BedrockPolygon 的顺序）与贴图上的 UV。顶点 1 是 (u1, v1)，顶点 0 方向 u 到 u2，顶点 2 方向 v 到 v2。"""

    def __init__(self, bone, verts, u1, v1, u2, v2):
        self.bone = bone
        self.v = verts
        self.u1, self.v1, self.u2, self.v2 = u1, v1, u2, v2
        self.ea = verts[0] - verts[1]
        self.eb = verts[2] - verts[1]
        n = np.cross(self.ea, self.eb)
        self.n = n / (np.linalg.norm(n) or 1)
        self.d = float(self.n @ verts[1])
        self.la, self.lb = float(np.linalg.norm(self.ea)), float(np.linalg.norm(self.eb))
        self.painted = False

    def point(self, a, b):
        return self.v[1] + a * self.ea + b * self.eb

    def params(self, p):
        """p 在这个面上的 (a, b)，最小二乘。"""
        m = np.stack([self.ea, self.eb], axis=1)
        ab, *_ = np.linalg.lstsq(m, p - self.v[1], rcond=None)
        return ab

    def uv_rect(self):
        return min(self.u1, self.u2), min(self.v1, self.v2), max(self.u1, self.u2), max(self.v1, self.v2)


def depth_nudge(cube):
    """给模型里第 cube 个方块额外加的 inflate（client.DepthNudge）：0 到 0.0009 像素分 16 档，
    同一平面上叠着的面有了固定的前后，不再闪。"""
    return (((cube * 0x9E3779B1) & 0xFFFFFFFF) >> 28) * 6.0e-5


def load_faces(geo, nudge=False):
    """全部方块的全部非空面，位置在 TaCZ 的模型空间（单位 1/16 格），带所属骨骼。nudge：照游戏里那样加上
    depth_nudge（模拟深度用；算区域不用，差不到 0.001）。"""
    bones = {b["name"]: b for b in geo["bones"]}
    world = {}

    def bone_matrix(name):
        if name in world:
            return world[name]
        b = bones[name]
        p = b.get("pivot", [0, 0, 0])
        parent = b.get("parent")
        if parent:
            pp = bones[parent].get("pivot", [0, 0, 0])
            pos = (p[0] - pp[0], pp[1] - p[1], p[2] - pp[2])          # BedrockModel.convertPivot
            m = bone_matrix(parent) @ part_matrix(pos, b.get("rotation"))
        else:
            m = part_matrix((p[0], 24 - p[1], p[2]), b.get("rotation"))
        world[name] = m
        return m

    faces = []
    index = 0
    for b in geo["bones"]:
        bp = b.get("pivot", [0, 0, 0])
        for cube in b.get("cubes", []):
            extra = depth_nudge(index) if nudge else 0.0
            index += 1
            uv = cube.get("uv")
            if not isinstance(uv, dict):
                raise SystemExit(f"{b['name']} 用的是箱式 UV，生成器还不支持")
            o, s, inflate = cube["origin"], cube["size"], cube.get("inflate", 0) + extra
            if cube.get("rotation"):
                cp = cube["pivot"]
                m = bone_matrix(b["name"]) @ part_matrix((cp[0] - bp[0], bp[1] - cp[1], cp[2] - bp[2]), cube["rotation"])
                start = (o[0] - cp[0], cp[1] - o[1] - s[1], o[2] - cp[2])   # convertOrigin(cube)
            else:
                m = bone_matrix(b["name"])
                start = (o[0] - bp[0], bp[1] - o[1] - s[1], o[2] - bp[2])   # convertOrigin(bone, cube)
            lo = np.array(start, float) - inflate
            hi = np.array(start, float) + np.array(s, float) + inflate
            corner = {k: (m @ np.append(lo + (hi - lo) * np.array(c), 1.0))[:3] for k, c in CORNERS.items()}
            for order, key in POLYGONS:
                fuv = uv.get(key)
                if not fuv or fuv["uv_size"][0] == 0 or fuv["uv_size"][1] == 0:
                    continue
                (u, v), (w, h) = fuv["uv"], fuv["uv_size"]
                face = Face(b["name"], [corner[k] for k in order], u, v, u + w, v + h)
                if face.la > 1e-6 and face.lb > 1e-6:
                    faces.append(face)
    return faces


def subtree(geo, roots):
    children = {}
    for b in geo["bones"]:
        children.setdefault(b.get("parent"), []).append(b["name"])
    missing = set(roots) - {b["name"] for b in geo["bones"]}
    if missing:
        raise SystemExit(f"模型里没有这些骨骼：{sorted(missing)}")
    wanted, stack = set(), list(roots)
    while stack:
        name = stack.pop()
        if name not in wanted:
            wanted.add(name)
            stack.extend(children.get(name, []))
    return wanted


# ---------- 图案：按规则生成，不用别人的图 ----------

def pattern_tile(spec, seed):
    """一块能无缝平铺的方图（patterns.py，按 kind 选画法；没写 kind 的是第 0 步的樱叶）。随 mod 下发（pattern.png）。"""
    return patterns.tile(spec, seed)


# ---------- 骨骼 ----------

def hidden_bones(geo, rule=HIDDEN):
    roots = [b["name"] for b in geo["bones"] if rule.search(b["name"])]
    return subtree(geo, roots) if roots else set()


def animated_bones(gun):
    """这把枪的动画里会动的骨骼（自己的动画文件、display 指的默认动画、TaCZ 自带的步枪或手枪默认动画）。
    GunDB 运行时并进来的排除卡壳动画不在这里，它动的是枪栓、套筒这些本来就会动的骨骼。"""
    disp = loose_json(BASE_PACK / "display/guns" / f"{gun}_display.json")
    paths = [resource_path(BASE_PACK, rl, "animations", ".animation.json")
             for rl in (disp.get("animation"), disp.get("default_animation")) if rl]
    if disp.get("use_default_animation"):
        paths.append(INTERNAL_ANIMATIONS / f"{disp['use_default_animation']}_default.animation.json")
    names = set()
    for path in paths:
        if not path.exists():
            raise SystemExit(f"{gun} 的动画文件不在：{path}")
        for anim in loose_json(path).get("animations", {}).values():
            names.update(anim.get("bones", {}).keys())
    return names


def bake(base, model, tile, skin_hash, item):
    """按一把枪的四个数合成整张贴图（只用于本机样张；正式的由客户端合成）。model 是 (区域的像素表, 图案一格多大)，
    像素表是 exported.read 读出的 mod 的区域（main.bin）；
    返回放大 n 倍的贴图：原贴图按最近邻放大，上漆的样本换成合成的颜色。"""
    packed, pixel = model
    n = packed["n"]
    samples = algo.expand(packed["texels"], packed["faces"], n)
    bp = base.load()
    tp = tile.load()
    painted = algo.compose(lambda x, y: bp[x, y], samples, packed["texel_size"] / n, lambda i, j: tp[i, j],
                           tile.size[0], pixel, skin_hash, item["f"], item.get("pattern", 0), item.get("wear", 0),
                           item.get("anim", ()), item.get("t", 0.0), item.get("projection", "box"))
    out = base.resize((base.width * n, base.height * n), Image.NEAREST)
    op = out.load()
    for xy, c in painted.items():
        op[xy] = c
    return out


# ---------- 外观 json ----------

def resource_path(pack, rl, folder, ext):
    ns, path = rl.split(":")
    if ns != "tacz":
        raise SystemExit(f"只支持默认枪包的枪：{rl}")
    return pack / folder / f"{path}{ext}"
