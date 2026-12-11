"""外观的图案：按规则生成一块能无缝平铺的方图（pattern.png，随 mod 下发）。一个图案铺到所有枪，不用别人的图。

每种图案是 skins.json 里 pattern 的一个 kind，参数也写在那里；生成只用整数哈希（skinalgo.h32），同一份参数永远出同一张图。
不做接近全黑、也不做迷彩——外观不能让人在夜里或草里更难被看见。

平铺：图在枪上按 3D 位置一格一格重复（skinalgo.tile_index），所以每种图案的噪声、条纹、波浪都按图的边长取周期，接缝看不出来。
"""
import math

from PIL import Image

import skinalgo as algo


def rgb(hexes):
    return [tuple(int(c[j:j + 2], 16) for j in (0, 2, 4)) for c in hexes]


def mix(a, b, t):
    t = max(0.0, min(1.0, t))
    return tuple(int(round(a[k] + (b[k] - a[k]) * t)) for k in range(3))


def ramp(colours, t):
    """在一串颜色里按 0..1 取，相邻两色之间线性插值。"""
    t = max(0.0, min(1.0, t)) * (len(colours) - 1)
    i = min(len(colours) - 2, int(t))
    return mix(colours[i], colours[i + 1], t - i)


def pnoise(seed, x, y, period, cells):
    """周期为 period 格的值噪声：一个周期里 cells×cells 个格点，格点之间平滑插值。0..1。"""
    cs = period / cells
    fx, fy = x / cs, y / cs
    ix, iy = math.floor(fx), math.floor(fy)
    tx, ty = fx - ix, fy - iy
    tx, ty = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)

    def g(i, j):
        return algo.unit(algo.h32(seed, 11, i % cells, j % cells))

    a = g(ix, iy) + (g(ix + 1, iy) - g(ix, iy)) * tx
    b = g(ix, iy + 1) + (g(ix + 1, iy + 1) - g(ix, iy + 1)) * tx
    return a + (b - a) * ty


def fbm(seed, x, y, period, cells, octaves=3):
    total, amp, norm = 0.0, 1.0, 0.0
    for o in range(octaves):
        total += amp * pnoise(seed + o * 101, x, y, period, cells * (2 ** o))
        norm += amp
        amp *= 0.5
    return total / norm


def voronoi(seed, x, y, period, cells):
    """周期 Voronoi：到最近与次近格点的距离（格为单位）。"""
    cs = period / cells
    fx, fy = x / cs, y / cs
    ix, iy = math.floor(fx), math.floor(fy)
    d1 = d2 = 9.0
    for dj in (-1, 0, 1):
        for di in (-1, 0, 1):
            i, j = ix + di, iy + dj
            h = algo.h32(seed, 13, i % cells, j % cells)
            px = i + algo.unit(h)
            py = j + algo.unit(algo.h32(h, 1))
            d = math.hypot(fx - px, fy - py)
            if d < d1:
                d1, d2 = d, d1
            elif d < d2:
                d2 = d
    return d1, d2


def jitter(seed, x, y, amount):
    """逐格的一点抖动，像原版贴图那样一格一色，不是平滑渐变。"""
    return (algo.unit(algo.h32(seed, 17, x, y)) - 0.5) * amount


# ---------- 各种图案 ----------

def leaves(spec, seed, size):
    """樱：像原版树叶那样一格一色，四档深浅按低频噪声铺开，撒少量点缀色（第 0 步的做法，结果不变）。"""
    shades = rgb(spec["shades"])
    accents = rgb(spec.get("accents", []))
    tile = Image.new("RGB", (size, size))
    px = tile.load()
    for y in range(size):
        for x in range(size):
            n = 0.65 * algo.noise(seed, (x, y, 0), 4) + 0.35 * algo.unit(algo.h32(seed, 7, x, y))
            px[x, y] = shades[min(len(shades) - 1, int(n * len(shades)))]
    for k in range(int(size * size * spec.get("accent_rate", 0.0))):
        x, y = algo.h32(seed, 8, k, 0) % size, algo.h32(seed, 8, k, 1) % size
        px[x, y] = accents[algo.h32(seed, 8, k, 2) % len(accents)]
        if algo.h32(seed, 8, k, 3) % 2:
            px[(x + 1) % size, y] = px[x, y]
    return tile


def crackle(spec, seed, size):
    """冰裂、青瓷：一层带起伏的釉色，上面一张不规则的裂纹网（Voronoi 的边）。"""
    base = rgb(spec["base"])
    crack = rgb([spec["crack"]])[0]
    cells = spec.get("cells", 5)
    width = spec.get("width", 0.07)

    def f(x, y):
        d1, d2 = voronoi(seed, x + 0.5, y + 0.5, size, cells)
        if d2 - d1 < width * cells / 5:
            return crack
        return ramp(base, fbm(seed, x, y, size, 4) + jitter(seed, x, y, 0.12))
    return draw(size, f)


def blotches(spec, seed, size):
    """锈、苔斑这类：几档颜色按分形噪声的高低分片，边缘带一点逐格的毛刺。"""
    shades = rgb(spec["shades"])
    cells = spec.get("cells", 4)

    def f(x, y):
        n = fbm(seed, x, y, size, cells) + jitter(seed, x, y, 0.1)
        return shades[max(0, min(len(shades) - 1, int(n * len(shades) * 1.1 - 0.05 * len(shades))))]
    return draw(size, f)


def veins(spec, seed, size):
    """熔岩、大理石：底色上一道道弯曲的脉络，脉络中间最亮。"""
    base = rgb(spec["base"])
    vein = rgb(spec["vein"])
    freq = spec.get("freq", 2)
    warp = spec.get("warp", 2.5)
    thin = spec.get("thin", 0.12)

    def f(x, y):
        n = fbm(seed, x, y, size, 4)
        v = abs(math.sin(math.pi * (freq * (x + y) / size + warp * (n - 0.5))))
        b = ramp(base, pnoise(seed + 5, x, y, size, 3) + jitter(seed, x, y, 0.1))
        if v < thin:
            return ramp(vein, 1 - v / thin)
        return b
    return draw(size, f)


def stripes(spec, seed, size):
    """斜条纹：霓虹、警戒、糖果。colours 按顺序排，widths 是各自的宽（格），总宽要整除边长才能无缝。"""
    colours = rgb(spec["colours"])
    widths = spec["widths"]
    period = sum(widths)
    if size % period:
        raise SystemExit(f"stripes：条纹总宽 {period} 不整除边长 {size}")
    edges = []
    acc = 0
    for w in widths:
        acc += w
        edges.append(acc)

    def f(x, y):
        t = (x + y) % period
        i = next(k for k, e in enumerate(edges) if t < e)
        c = colours[i]
        return mix(c, (255, 255, 255) if jitter(seed, x, y, 1) > 0 else (0, 0, 0), abs(jitter(seed, x, y, 0.08)))
    return draw(size, f)


def dots(spec, seed, size):
    """波点：错开的圆点，底色与点色各一，点的大小一致。"""
    base = rgb([spec["base"]])[0]
    dot = rgb([spec["dot"]])[0]
    step = spec.get("step", 8)
    radius = spec.get("radius", 2.2)
    if size % step:
        raise SystemExit(f"dots：间距 {step} 不整除边长 {size}")

    def f(x, y):
        for cx, cy in ((0, 0), (step / 2, step / 2)):
            dx = (x + 0.5 - cx) % step
            dy = (y + 0.5 - cy) % step
            dx, dy = min(dx, step - dx), min(dy, step - dy)
            if dx * dx + dy * dy <= radius * radius:
                return dot
        return mix(base, (0, 0, 0), abs(jitter(seed, x, y, 0.06)))
    return draw(size, f)


def bands(spec, seed, size):
    """晚霞、海浪：沿一个方向的色带（三角波，首尾相接），被噪声与正弦扭弯；可再加一点逐格抖动。
    across 为真时色带转 90 度：侧面投影下顺着枪身（镀铬的反光带），否则沿枪身变色。"""
    colours = rgb(spec["colours"])
    wave = spec.get("wave", 0.0)
    warp = spec.get("warp", 0.6)
    across = spec.get("across", False)

    def f(x, y):
        if across:
            x, y = y, x
        t = y / size + wave * math.sin(2 * math.pi * x / size * 2) / 8 + warp * (fbm(seed, x, y, size, 3) - 0.5) / 4
        t = 1 - abs(((t % 1) * 2) - 1)
        return ramp(colours, t + jitter(seed, x, y, 0.08))
    return draw(size, f)


def plaid(spec, seed, size):
    """格纹：横竖两套条带叠在一起，交叉处取两色的平均（苏格兰格子）。"""
    base = rgb([spec["base"]])[0]
    lines = [(rgb([c])[0], at, w) for c, at, w in spec["lines"]]

    def band(v):
        for c, at, w in lines:
            if (v - at) % size < w:
                return c
        return None

    def f(x, y):
        a, b = band(x), band(y)
        if a and b:
            return mix(a, b, 0.5)
        c = a or b
        if c:
            return mix(base, c, 0.75)
        return mix(base, (0, 0, 0), abs(jitter(seed, x, y, 0.06)))
    return draw(size, f)


def brushed(spec, seed, size):
    """拉丝金属：顺着一个方向的细纹（每列一个明暗，半个边长一段），叠一层随列缓慢起伏的明暗当反光带。
    streak 是细纹的深浅，sheen 是反光带的深浅；配 projection side 让纹顺着枪身，再配扫光（anim sweep）像反光。"""
    colours = rgb(spec["colours"])
    streak = spec.get("streak", 0.35)
    sheen = spec.get("sheen", 0.45)
    if size % 2:
        raise SystemExit(f"brushed：边长 {size} 要是偶数")

    # 侧面投影时图的第二根轴（y）是枪身方向：纹顺着 y 走，反光带随 x（枪的高度方向）起伏
    def f(x, y):
        row = algo.unit(algo.h32(seed, 21, x % size, (y // (size // 2)) % 2)) - 0.5
        band = 0.5 + 0.5 * math.cos(2 * math.pi * x / size)
        t = 0.5 + sheen * (band - 0.5) + streak * row
        return ramp(colours, t + jitter(seed, x, y, 0.04))
    return draw(size, f)


def draw(size, f):
    tile = Image.new("RGB", (size, size))
    px = tile.load()
    for y in range(size):
        for x in range(size):
            px[x, y] = f(x, y)
    return tile


# ---- 2026-12：补上 33 把枪时加的画法（胡桃木、碳纤维、孔雀石、菱格、蜂巢、回纹、烈焰、大马士革、紫鳞；虎纹用 veins） ----


def _cells(seed, x, y, size, cols, rows):
    """六角格点（cols 列、rows 行，隔行错半格，行数为偶数）上最近与次近的点：返回 (d1, d2, dx, dy)，
    dx dy 是到最近点的位移（格）。列距 size/cols 可以不是整数，周期仍是 size。"""
    best = []
    step = size / cols
    h = size / rows
    for j in range(-1, rows + 2):
        for i in range(-1, cols + 2):
            cx = i * step + (step / 2 if j % 2 else 0)
            cy = j * h
            dx = x + 0.5 - cx
            dy = y + 0.5 - cy
            if abs(dx) > step * 1.6 or abs(dy) > step * 1.6:
                continue
            best.append((math.hypot(dx, dy), dx, dy))
    best.sort()
    return best[0][0], best[1][0], best[0][1], best[0][2]


def _need(size, step, name):
    if size % step:
        raise SystemExit(f"{name}：周期 {step} 不整除边长 {size}")


def twill(spec, seed, size):
    """碳纤维：2/2 斜纹编织。每束 block 格宽，横束竖束按斜纹交替；一束中间亮、两边暗（圆的纤维束），
    顺着束的方向有一点明暗起伏。"""
    shades = rgb(spec["shades"])
    b = spec.get("block", 4)
    if size % (4 * b):
        raise SystemExit(f"twill：4×{b} 不整除边长 {size}")

    def f(x, y):
        u, v = x // b, y // b
        across = ((u + v) % 4) < 2
        a = (y % b) if across else (x % b)        # 横过束的位置
        al = (x % b) if across else (y % b)       # 顺着束的位置
        prof = 1 - abs(2 * (a + 0.5) / b - 1)     # 0 边 .. 1 中
        t = 0.18 + 0.62 * prof - 0.12 * abs(2 * (al + 0.5) / b - 1)
        if not across:
            t -= 0.08
        return ramp(shades, t + jitter(seed, x, y, 0.05))
    return draw(size, f)


def grain(spec, seed, size):
    """木纹：顺着枪身的长纹（侧面投影），纹距 spacing 格，被低频噪声扭弯；年轮中间一道深纹。"""
    cs = rgb(spec["colours"])
    spacing = spec.get("spacing", 4)
    _need(size, spacing, "grain")
    warp = spec.get("warp", 1.5)

    def f(x, y):
        w = (fbm(seed, x, y, size, 2) - 0.5) * warp + (pnoise(seed + 9, x, y, size, 4) - 0.5) * 0.6
        t = (x / spacing + w) % 1.0
        ring = 0.15 + 0.85 * (1 - abs(t * 2 - 1)) ** 1.5    # 0 深纹 .. 1 浅
        streak = pnoise(seed + 3, x, y, size, 8) * 0.25
        return ramp(cs, 0.15 + 0.6 * ring + streak - 0.1 + jitter(seed, x, y, 0.05))
    return draw(size, f)


def agate(spec, seed, size):
    """孔雀石：一团团同心的色带（围着周期 Voronoi 的格点），带距 rings 格，被噪声扭弯。"""
    cs = rgb(spec["colours"])
    cells = spec.get("cells", 3)
    ring = spec.get("ring", 2.5)

    def f(x, y):
        d1, d2 = voronoi(seed, x + 0.5, y + 0.5, size, cells)
        r = d1 * size / cells + (fbm(seed + 7, x, y, size, 4) - 0.5) * 3.0
        t = (r / ring) % 1.0
        v = 1 - abs(t * 2 - 1)
        if d2 - d1 < 0.06:
            v = 0.0
        return ramp(cs, 0.1 + 0.85 * v + jitter(seed, x, y, 0.06))
    return draw(size, f)


def argyle(spec, seed, size):
    """菱格：两色相间的菱形，穿过菱形中心的两组斜线（2 格宽）。侧面投影。"""
    a, b = rgb(spec["diamonds"])[:2]
    line = rgb([spec["line"]])[0]
    d = spec.get("step", 16)
    if size % d:
        raise SystemExit(f"argyle：菱形 {d} 不整除边长 {size}")
    h = d // 2

    def f(x, y):
        fx, fy = (x % d) + 0.5 - h, (y % d) + 0.5 - h
        inside = abs(fx) + abs(fy) < h
        c = a if inside else b
        on1 = (x + y) % d < 2
        on2 = (x - y) % d < 2
        if on1 or on2:
            return line
        return mix(c, (0, 0, 0) if jitter(seed, x, y, 1) > 0 else (255, 255, 255), abs(jitter(seed, x, y, 0.08)))
    return draw(size, f)


def hexcells(spec, seed, size):
    """六角格：错行格点的最近点分区，格与格之间 2 格宽的缝；格面上方亮、下方暗，像一块块微凸的砖。"""
    fill = rgb(spec["fill"])
    seam = rgb([spec["seam"]])[0]
    cols = spec.get("cols", 7)
    rows = spec.get("rows", 8)
    if rows % 2:
        raise SystemExit("hexcells：行数要是偶数")
    r = size / cols * 0.6

    def f(x, y):
        # 格点的行沿 x（高度方向）排，所以六角形尖朝上下
        d1, d2, dy, dx = _cells(seed, y, x, size, cols, rows)
        if d2 - d1 < spec.get("seam_width", 1.6):
            return seam
        t = 0.55 + 0.45 * (dx / r)
        return ramp(fill, t + jitter(seed, x, y, 0.06))
    return draw(size, f)


def fret(spec, seed, size):
    """回纹（雷纹）：方形螺旋，一格 unit 格宽的线，周期 8*unit；底色与线色。"""
    base = rgb([spec["base"]])[0]
    ink = rgb([spec["line"]])[0]
    u = spec.get("unit", 2)
    n = 8
    _need(size, n * u, "fret")
    # 8x8 的回纹单元（1 是线）
    cell = ["11111111",
            "10000001",
            "10111101",
            "10100101",
            "10101101",
            "10100001",
            "10111111",
            "10000000"]

    def f(x, y):
        i, j = (x // u) % n, (y // u) % n
        c = ink if cell[i][j] == "1" else base
        return mix(c, (0, 0, 0), abs(jitter(seed, x, y, 0.07)))
    return draw(size, f)


def flames(spec, seed, size):
    """火焰：从枪口往后烧的一排火舌（改装车那种），焰心黄、往外橙、红，外沿一道 2 格宽的亮描边；舌与舌之间是底色。
    侧面投影：火舌顺着枪身（y），一个边长里 tongues 条（高度方向）。"""
    base = rgb(spec["base"])
    fire = rgb(spec["fire"])
    edge = rgb([spec["edge"]])[0]
    tongues = spec.get("tongues", 2)
    length = spec.get("length", 0.55)

    def front(x):
        # 高度方向上的火舌轮廓：尖的波峰（舌尖）、圆的波谷
        p = (x / size * tongues) % 1.0
        return (1 - abs(2 * p - 1)) ** 1.6

    def f(x, y):
        # 火舌沿 y 往后（y 小的一侧是枪口方向时火往后烧）
        u = (y / size + length * front(x + 0.5)) % 1.0
        if u < 0.5:
            depth = u / 0.5           # 0 = 火舌外沿 .. 1 = 舌根
            if depth < 2.0 / (size * 0.5):
                return edge
            return ramp(fire, 1 - depth + jitter(seed, x, y, 0.05))
        return ramp(base, 0.5 + 0.4 * math.cos(2 * math.pi * x / size) * 0.5 + jitter(seed, x, y, 0.08))
    return draw(size, f)


def damascus(spec, seed, size):
    """大马士革钢：一层亮一层暗的锻层（各 2 格上下），被两层噪声和一道慢的正弦推成水波；侧面投影，层顺着枪身。"""
    shades = rgb(spec["shades"])
    layers = spec.get("layers", 8)
    warp = spec.get("warp", 2.5)
    wave = spec.get("wave", 1.0)

    def f(x, y):
        n = fbm(seed, x, y, size, spec.get("cells", 3), 3) - 0.5
        t = x / size * layers + warp * n + wave * math.sin(2 * math.pi * 2 * y / size + 2 * math.pi * x / size)
        fr = t % 1.0
        tri = 1 - abs(2 * fr - 1)                  # 层中间亮
        v = spec.get("floor", 0.12) + spec.get("span", 0.8) * (tri ** 1.3)
        return ramp(shades, v + jitter(seed, x, y, 0.04))
    return draw(size, f)


def scales(spec, seed, size):
    """鳞：一排排圆鳞，沿枪身叠压（后一排压在前一排上，露出的是每片的下半月牙）；鳞心亮、近边暗，边上一道 rim 色镶边（宽 rim_w 格）。"""
    cs = rgb(spec["colours"])
    rim = rgb([spec["rim"]])[0]
    w = spec.get("width", 8)        # 鳞宽（高度方向）
    h = spec.get("step", 4)         # 排距（枪身方向）
    rw = spec.get("rim_w", 2.0)
    _need(size, w, "scales")
    _need(size, 2 * h, "scales")
    R = w / 2 + 0.3

    def f(x, y):
        X, Y = x + 0.5, y + 0.5
        j0 = math.floor(Y / h)
        for j in (j0 + 2, j0 + 1, j0, j0 - 1, j0 - 2):   # 排号大的压在上面
            off = (j % 2) * w / 2
            i = math.floor((X - off) / w + 0.5)
            for ci in (i * w + off, i * w + off + w, i * w + off - w):
                d = math.hypot(X - ci, Y - j * h)
                if d < R:
                    if d > R - rw:
                        return mix(rim, (0, 0, 0), abs(jitter(seed, x, y, 0.06)))
                    t = 0.95 - 0.8 * (d / R)
                    return ramp(cs, t + jitter(seed, x, y, 0.05))
        return cs[0]
    return draw(size, f)


KINDS = {"leaves": leaves, "crackle": crackle, "blotches": blotches, "veins": veins, "stripes": stripes,
         "dots": dots, "bands": bands, "plaid": plaid, "brushed": brushed,
         "twill": twill, "grain": grain, "agate": agate, "argyle": argyle, "hexcells": hexcells, "fret": fret, "flames": flames, "damascus": damascus, "scales": scales}


def tile(spec, seed):
    kind = spec.get("kind", "leaves")
    if kind not in KINDS:
        raise SystemExit(f"没有这种图案：{kind}（有 {', '.join(KINDS)}）")
    return KINDS[kind](spec, seed, spec.get("size", 16))
