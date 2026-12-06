"""Kla's Lek Lai (living iron) weapon set: knuckles, sword, mace, scythe.

Writes .bbmodel (Blockbench source) + Java item .json + .png using the plumbing in weapon_kit.py.
Look: dark forged iron body, cold steel cutting edges with a near-white rim, molten-orange
seams/cores as the single glowing accent (faces get NeoForge full-bright light).

Usage: python tools/lek_lai_weapons.py   (paths are relative to the repo root)
"""
import json
import math
import os
import shutil
import sys

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import weapon_kit as wk  # noqa: E402
from weapon_kit import rz  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
NS = "remanaoriginssch"
wk.NS = NS
wk.PX = 2  # bold, hard texels: fine detail turns to mush at icon size
OUT_SRC = os.path.join(ROOT, "models", "weapons")
OUT_ASSETS = os.path.join(ROOT, "neoforge", "src", "main", "resources", "assets", NS)

IRON = wk.ramp("#17161c", "#2a2932", "#413f4b", "#5c5967", "#807c8c", "#b4afc0")  # lifted gunmetal, readable at icon size
MOLTEN = wk.ramp("#2a0a00", "#661b00", "#b03a05", "#ff6a00", "#ffb02e", "#fff1b8")  # ember orange
LEATHER = wk.ramp("#140d0a", "#24170f", "#382418", "#4f3322", "#6a452e")
STEEL = wk.STEEL
GLOWING = {"molten"}  # materials drawn full-bright in game


# ---------------------------------------------------------------- painters
def p_iron(w, h, face, info):
    a = wk.fill(w, h, IRON[2])
    rng = info["rng"]
    wk.speckle(a, IRON, 3, rng, 0.08)
    wk.speckle(a, IRON, 1, rng, 0.06)
    if min(w, h) >= 3 and face not in ("up", "down"):
        # hammer-forged grain: short bright/dark streaks along the long axis, one pitted scratch
        vertical = h >= w
        for _ in range(max(1, (w * h) // 14)):
            y, x = rng.randrange(h), rng.randrange(w)
            col = IRON[4] if rng.random() < 0.5 else IRON[1]
            for t in range(rng.randrange(2, 4)):
                yy, xx = (y + t, x) if vertical else (y, x + t)
                if yy < h and xx < w:
                    a[yy, xx] = col
    return wk.bevel(a, IRON, 0, 4)


def p_iron_ribbed(w, h, face, info):
    a = wk.fill(w, h, IRON[3])
    if face in ("up", "down"):
        return wk.bevel(a, IRON, 1, 5)
    for y in range(h):
        a[y, :] = (IRON[5], IRON[4], IRON[2], IRON[1])[y % 4] if h >= 4 else IRON[3 + y % 2]
    a[:, -1] = IRON[0]
    return a


def p_iron_vein(w, h, face, info):
    """Forged iron split by a molten crack that wanders along the long axis."""
    rng = info["rng"]
    a = p_iron(w, h, face, info)
    if face in ("up", "down") or min(w, h) < 3:
        return a
    vertical = h >= w
    n, span = (h, w) if vertical else (w, h)
    pos = rng.randrange(1, span - 1)
    for t in range(n):
        if rng.random() < 0.35:
            pos = min(span - 2, max(1, pos + rng.choice((-1, 1))))
        hot = MOLTEN[5] if rng.random() < 0.08 else MOLTEN[4] if rng.random() < 0.3 else MOLTEN[3]
        y, x = (t, pos) if vertical else (pos, t)
        a[y, x] = hot
        # heat halo then dark rim so the glow pops
        for dy, dx in ((0, 1), (0, -1)) if vertical else ((1, 0), (-1, 0)):
            yy, xx = y + dy, x + dx
            if 0 <= yy < h and 0 <= xx < w and tuple(a[yy, xx]) not in (MOLTEN[3], MOLTEN[4], MOLTEN[5]):
                a[yy, xx] = MOLTEN[1] if span >= 5 and rng.random() < 0.5 else IRON[0]
            yy, xx = y + 2 * dy, x + 2 * dx
            if 0 <= yy < h and 0 <= xx < w and tuple(a[yy, xx]) not in (MOLTEN[1], MOLTEN[3], MOLTEN[4], MOLTEN[5]):
                a[yy, xx] = IRON[0]
    return a


def p_molten(w, h, face, info):
    a = wk.fill(w, h, MOLTEN[3])
    wk.speckle(a, MOLTEN, 4, info["rng"], 0.25)
    if w >= 4 and h >= 4:
        a[h // 2 - 1:h // 2 + 1, w // 2 - 1:w // 2 + 1] = MOLTEN[5]  # white-hot centre
    if w >= 2 and h >= 2:
        a[-1, :] = MOLTEN[2]
        a[:, -1] = MOLTEN[2]
        a[0, 0] = MOLTEN[5]
        if w >= 3 and h >= 3:
            a[1, 1] = MOLTEN[5]
    return a


def p_wrap(w, h, face, info):
    """Grip: dark leather with fine vertical grain and a lit left edge; no busy pattern."""
    rng = info["rng"]
    a = wk.fill(w, h, IRON[1])
    for x in range(w):
        if x % 3 == 1:
            a[:, x] = IRON[2]
    wk.speckle(a, IRON, 0, rng, 0.06)
    if face in ("up", "down"):
        return wk.bevel(a, IRON, 0, 3)
    if w > 2:
        a[:, 0] = IRON[4]
        a[:, -1] = IRON[0]
    return a


def p_steel_vein(w, h, face, info):
    """Steel blade whose fuller groove runs molten."""
    a = wk.p_steel(w, h, face, info)
    if face in ("north", "south"):
        rng = info["rng"]
        mask = np.all(a == np.array(STEEL[1], np.uint8), axis=-1)
        for y, x in zip(*np.nonzero(mask)):
            a[y, x] = MOLTEN[5] if rng.random() < 0.1 else MOLTEN[4] if y % 3 == 0 else MOLTEN[3]
    return a


KS = wk.ramp("#23252d", "#434853", "#6c7280", "#9aa1b0", "#cdd3df", "#eef2f8", "#ffffff")  # neutral polished steel


def _ks_cols(w, h, side, fn):
    """Paint a (h, w) tile by column (side l/r) or row (t/b) index counted from the spine toward the edge."""
    a = wk.fill(w, h, KS[3])
    if side in ("l", "r"):
        for i in range(w):
            a[:, i if side == "r" else w - 1 - i] = fn(i, w)
    elif side in ("t", "b"):
        for i in range(h):
            a[i if side == "b" else h - 1 - i, :] = fn(i, h)
    return a


def _grain(a, rng, side, p=0.12):
    """Brushed streaks along the blade length: single pixels shifted one ramp step lighter or darker."""
    h, w = a.shape[:2]
    for y in range(h):
        for x in range(w):
            if rng.random() < p:
                cur = tuple(a[y, x])
                for k in range(1, len(KS) - 1):
                    if cur == KS[k]:
                        a[y, x] = KS[k + (1 if rng.random() < 0.5 else -1)]
                        break
    return a


def p_k_steel(w, h, face, info):
    """Blade flat: dark near the spine, lit toward the edge, brushed grain, bright bevel line."""
    side, rng = info.get("bright"), info["rng"]
    if side is None or face in ("up", "down"):
        return wk.fill(w, h, KS[2])
    def col(i, n):
        t = i / max(1, n - 1)
        return KS[1] if i == 0 else KS[3] if t < 0.5 else KS[4]
    a = _ks_cols(w, h, side, col)
    return _grain(a, rng, side, 0.035)


def p_k_edge(w, h, face, info):
    """Ground bevel: bright rim, wavy tempering line (hamon), sparse chips in the edge."""
    side, rng = info.get("bright"), info["rng"]
    if side is None:
        a = wk.fill(w, h, KS[5])
        a[::3, :] = KS[4]
        return a
    def col(i, n):
        return KS[3] if n == 1 else KS[3] if i == 0 else KS[6] if i == n - 1 else KS[5] if i == n - 2 else KS[4]
    a = _ks_cols(w, h, side, col)
    vertical = side in ("l", "r")
    length = h if vertical else w
    width = w if vertical else h
    for t in range(length):  # hamon: tempering line wanders one px in/out of the bevel
        if width >= 3 and (t // 2) % 3 == 0:
            i = 1
            y, x = (t, (i if side == "r" else width - 1 - i)) if vertical else ((i if side == "b" else width - 1 - i), t)
            a[y, x] = KS[3]
        if rng.random() < 0.015 and width >= 2:  # nick
            i = width - 1
            y, x = (t, (i if side == "r" else width - 1 - i)) if vertical else ((i if side == "b" else width - 1 - i), t)
            a[y, x] = KS[4]
    return a


def p_k_steel_vein(w, h, face, info):
    """Spine strip with the molten fuller: a hot core line flanked by a glowing then black groove."""
    a = p_k_steel(w, h, face, info)
    side = info.get("bright")
    if face in ("north", "south") and side in ("l", "r", "t", "b") and min(w, h) >= 2:
        vertical = side in ("l", "r")
        n, span = (w, h) if vertical else (h, w)
        mid = n // 2
        for t in range(span):
            hot = MOLTEN[5] if t % 7 == 3 else MOLTEN[4] if t % 2 == 0 else MOLTEN[3]
            y, x = (t, mid) if vertical else (mid, t)
            a[y, x] = hot
            for d in ((-1, 1) if n >= 5 else ()):  # halo only where the face is wide enough
                yy, xx = (t, mid + d) if vertical else (mid + d, t)
                if 0 <= yy < h and 0 <= xx < w:
                    a[yy, xx] = MOLTEN[1] if t % 4 == 0 else IRON[0]
    return a


def p_ridge(w, h, face, info):
    """Blade ridge: dark polished steel with a molten line running down the middle of the long axis."""
    rng = info["rng"]
    a = _grain(wk.fill(w, h, KS[3]), rng, None, 0.0)
    if face in ("north", "south") and min(w, h) >= 2:
        vertical = h >= w
        n, span = (w, h) if vertical else (h, w)
        mid = n // 2
        for t in range(span):
            hot = MOLTEN[5] if t % 6 == 2 else MOLTEN[4] if t % 2 == 0 else MOLTEN[3]
            y, x = (t, mid) if vertical else (mid, t)
            a[y, x] = hot
            for d in ((-1, 1) if n >= 5 else ()):  # halo only where the face is wide enough
                yy, xx = (t, mid + d) if vertical else (mid + d, t)
                if 0 <= yy < h and 0 <= xx < w:
                    a[yy, xx] = MOLTEN[1] if t % 3 == 0 else IRON[0]
    return a


def p_iron_rune(w, h, face, info):
    """Dark iron with a clean glowing inscription: dashed molten line down the middle, dark halo."""
    a = p_iron(w, h, face, info)
    if face in ("up", "down") or min(w, h) < 3:
        return a
    vertical = h >= w
    n, span = (w, h) if vertical else (h, w)
    mid = n // 2
    for t in range(span):
        k = t % 10
        if k > 6:
            continue
        hot = MOLTEN[5] if k in (0, 6) else MOLTEN[4] if k in (1, 5) else MOLTEN[3]
        y, x = (t, mid) if vertical else (mid, t)
        a[y, x] = hot
        for d in ((-1, 1) if n >= 5 else ()):
            yy, xx = (t, mid + d) if vertical else (mid + d, t)
            if 0 <= yy < h and 0 <= xx < w:
                a[yy, xx] = MOLTEN[1]
    return a


wk.MATS.update({"steel": p_k_steel, "edge": p_k_edge, "ridge": p_ridge, "iron_rune": p_iron_rune})
wk.MATS.update({"iron": p_iron, "iron_ribbed": p_iron_ribbed, "iron_vein": p_iron_vein,
                "molten": p_molten, "wrap": p_wrap, "steel_vein": p_k_steel_vein})


def p_cloth(w, h, face, info):
    """Ember silk ribbon: folds, gold selvedge on both sides, zig-zag fringe cut into the bottom (alpha)."""
    a = wk.fill(w, h, MOLTEN[2])
    for x in range(w):
        if x % 3 == 1:
            a[:, x] = MOLTEN[3]
    if w >= 3:
        a[:, 0] = BRASS[3]
        a[:, -1] = BRASS[2]
    fr = min(3, max(1, h // 6))
    for y in range(h - fr, h):
        for x in range(w):
            if (x + y) % 2 == 0:
                a[y, x] = (0, 0, 0, 0)
    a[max(0, h - fr - 1), :] = BRASS[4]
    return a


wk.MATS.update({"cloth": p_cloth})
PLANE_SKIP = ("up", "down", "east", "west")


def plane(m, name, frm, to, mat, group, **kw):
    """Zero-thickness quad (z fixed): only north/south faces, so it is razor thin edge-on."""
    assert abs(frm[2] - to[2]) < 1e-6, name
    return m.box(name, frm, to, mat, group, skip=PLANE_SKIP, **kw)


def flatten_edges(m):
    """Turn bevel cubes into planes: the cutting edge becomes a true zero-thickness sharp edge."""
    for e in m.els:
        if e["name"].startswith("blade_") and "edge" in e["name"]:
            e["frm"][2] = e["to"][2] = 8.0
            e["skip"] = set(PLANE_SKIP)


def ribbon(m, name, x, ytop, length, width, rot_deg, group, z=8.0):
    """Cloth ribbon hanging from (x, ytop), flared by rot_deg about its top centre."""
    top = [x, ytop, z]
    box = [x - width / 2, ytop - length, z], [x + width / 2, ytop, z]
    plane(m, name, box[0], box[1], "cloth", group, rot=("z", rot_deg, top) if rot_deg else None)


# ---------------------------------------------------------------- weapons
def wave_blade(m, p, plan, group="blade"):
    """Symmetric double-edged blade along a wavy centre line (kris): steel-vein ridge in the middle,
    bevelled edge each side. plan = [(theta, length, w0, w1)]; theta in 90 +- 22.5k so every cube keeps a legal angle."""
    p = np.array(p, float)
    for i, (theta, L, w0, w1) in enumerate(plan):
        d = np.array([math.cos(math.radians(theta)), math.sin(math.radians(theta)), 0])
        n = np.array([math.sin(math.radians(theta)), -math.cos(math.radians(theta)), 0])
        if -45 <= theta <= 45:
            axis_long, ang = "x", theta
        else:
            axis_long, ang = "y", theta + 90 if theta < 0 else theta - 90
        e0 = 0.0 if i == 0 else 0.5
        e1 = 0.0 if i == len(plan) - 1 else 0.5
        for k, (a0, a1, w) in enumerate(((0, L / 2, w0), (L / 2, L, (w0 + w1) / 2))):
            ln = (a1 - a0) + (e0 if k == 0 else 0.25) + (e1 if k == 1 else 0.25)
            mid = (a0 - (e0 if k == 0 else 0.25) + a1 + (e1 if k == 1 else 0.25)) / 2
            ridge = max(1.0, round(w * 0.36 * 2) / 2)
            edge_w = max(0.5, (w - ridge) / 2)
            zz = 0.03 * ((i * 2 + k) % 3)
            for part, off, t, zt, mat, sgn in (("ridge", 0.0, ridge, 1.25, "ridge", 0),
                                               ("edge_r", ridge / 2 + edge_w / 2, edge_w, 0.5, "edge", 1),
                                               ("edge_l", -(ridge / 2 + edge_w / 2), edge_w, 0.5, "edge", -1)):
                ctr = p + d * mid + n * off
                ctr[2] = 8.0
                size = [ln, t, zt + zz] if axis_long == "x" else [t, ln, zt + zz]
                loc = rz(-ang) @ (n * sgn) if sgn else None
                bright = None if sgn == 0 else (("+y" if loc[1] > 0 else "-y") if axis_long == "x"
                                                else ("+x" if loc[0] > 0 else "-x"))
                m.cbox(f"{group}_{i}_{k}_{part}", list(ctr), size, mat, group,
                       rot=("z", ang, list(ctr)) if ang else None, bright=bright)
        p = p + d * L
    return p


def make_sword():
    """ดาบเหล็กไหล, straight leaf-shaped double-edged blade with a molten ridge, winged gold guard,
    black wrapped grip with gold bands, lotus-bud pommel with an ember gem."""
    m = wk.Model("kla_sword")
    c = 8.0
    # pommel: faceted gold ball with an ember gem on each face, short foot
    wk.yomum(m, "pommel_foot", c, -15.5, -14.5, 2.0, "brass", "pommel")
    octo(m, "pommel_ball", c, c, -14.5, -11.5, 3.6, "brass", "pommel")
    for side, z0, z1 in (("s", 9.8, 9.95), ("n", 6.05, 6.2)):
        m.box(f"pommel_gem_{side}", [7.4, -13.6, z0], [8.6, -12.4, z1], "molten", "pommel")
    wk.yomum(m, "pommel_collar", c, -11.5, -10.75, 3.0, "brass_ribbed", "pommel")
    # grip: plain dark leather, three evenly spaced gold rings
    wk.yomum(m, "grip", c, -10.75, -2.0, 2.5, "wrap", "grip")
    for i, y in enumerate((-9.5, -6.4, -3.3)):
        wk.yomum(m, f"grip_ring_{i}", c, y, y + 0.6, 3.0, "brass_ribbed", "grip")
    wk.yomum(m, "grip_neck", c, -2.0, -1.5, 3.25, "brass_ribbed", "grip")
    # guard: one solid gold bar, raised centre boss with ember gems, ends curling up in three steps
    m.box("guard_bar", [3.5, -1.5, 6.75], [12.5, 0.0, 9.25], "brass", "guard")
    m.box("guard_boss", [6.5, -1.75, 6.5], [9.5, 0.5, 9.5], "brass_ribbed", "guard")
    for side, z0, z1 in (("s", 9.5, 9.65), ("n", 6.35, 6.5)):
        m.box(f"guard_gem_{side}", [7.25, -1.25, z0], [8.75, -0.25, z1], "molten", "guard")
    for side, sg in (("l", -1), ("r", 1)):
        p0 = [c + sg * 4.6, 0.3, c]
        m.cbox(f"guard_curl0_{side}", p0, [1.4, 1.8, 2.5], "brass", "guard", rot=("z", -22.5 * sg, p0))
        p1 = [c + sg * 5.3, 1.6, c]
        m.cbox(f"guard_curl1_{side}", p1, [1.0, 1.5, 2.0], "brass", "guard", rot=("z", -45 * sg, p1))
        p2 = [c + sg * 5.85, 2.6, c]
        m.cbox(f"guard_curl2_{side}", p2, [0.7, 1.2, 1.4], "edge", "guard", rot=("z", -45 * sg, p2))
    # ricasso collar (blade root)
    m.box("blade_collar", [6.25, 0.25, 7.0], [9.75, 1.5, 9.0], "brass_ribbed", "guard")
    plan = [(90, 3.0, 3.8, 3.9), (90, 4.3, 3.9, 4.0), (90, 4.3, 4.0, 3.8), (90, 4.3, 3.8, 3.5),
            (90, 4.3, 3.5, 3.0), (90, 3.5, 3.0, 2.3), (90, 3.0, 2.3, 1.5), (90, 2.5, 1.5, 0.5)]
    tip = wave_blade(m, [8.0, 1.5, 8.0], plan)
    m.cbox("blade_tip", [tip[0], tip[1] + 0.45, 8.0], [1.0, 1.0, 0.5], "edge", "blade", rot=("z", 45, [tip[0], tip[1] + 0.45, 8.0]))
    flatten_edges(m)
    for side, sg in (("l", -1), ("r", 1)):  # silk sashes tied to the guard
        ribbon(m, f"sash_{side}", c + sg * 3.9, -1.5, 8.5, 2.5, 22.5 * sg, "guard")
    disp = wk.long_weapon_display([8, -6, 8], *wk.bounds(m), hand_scale=0.42, fp_scale=0.3)
    wk.fit_long(m, disp)
    return m, disp


BRASS = wk.ramp("#3a2208", "#6e4812", "#a8741e", "#d9a232", "#f7cf62", "#fff3b8")  # antique gold

CLOUD = [  # ruyi cloud swirl, 5x5
    ".hh..",
    "h..h.",
    "h.dh.",
    ".hhdh",
    "...h.",
]


def p_brass(w, h, face, info):
    a = wk.fill(w, h, BRASS[3])
    wk.speckle(a, BRASS, 4, info["rng"], 0.04)
    return wk.bevel(a, BRASS, 1, 5)


def p_brass_engraved(w, h, face, info):
    """Gold cap engraved with ruyi clouds (the Jingu Bang look)."""
    a = p_brass(w, h, face, info)
    if face not in ("up", "down"):
        wk.motif_band(a, CLOUD, {"h": BRASS[1], "d": BRASS[5]}, gap=1)
    return a


def p_brass_ribbed(w, h, face, info):
    a = wk.fill(w, h, BRASS[3])
    if face in ("up", "down"):
        return wk.bevel(a, BRASS, 2, 5)
    for y in range(h):
        a[y, :] = (BRASS[5], BRASS[4], BRASS[2], BRASS[1])[y % 4] if h >= 4 else BRASS[3 + y % 2]
    a[:, -1] = BRASS[0]
    return a


wk.MATS.update({"brass": p_brass, "brass_engraved": p_brass_engraved, "brass_ribbed": p_brass_ribbed})


def octo(m, name, cx, cz, y0, y1, s, mat, group):
    """8-sided section: an s square plus a smaller 45deg square, so the rod reads round, not boxy."""
    m.box(name + "_a", [cx - s / 2, y0, cz - s / 2], [cx + s / 2, y1, cz + s / 2], mat, group)
    r = s * 0.72
    c = [cx, (y0 + y1) / 2, cz]
    m.cbox(name + "_r", c, [r, (y1 - y0) - 0.04, r], mat, group, rot=("y", 45, c))


def make_mace():
    """ตะบองเหล็กไหล, Jingu Bang style: a long black-iron staff veined with molten cracks,
    capped at both ends by cloud-engraved gold sleeves with glowing inscription rings."""
    m = wk.Model("kla_mace")
    c = 8.0

    def cap(tag, y_out, sign):
        """End sleeve; y_out is the outer tip, sign=+1 grows inward upward, -1 downward."""
        def seg(name, d0, d1, s, mat):
            y0, y1 = sorted((y_out + sign * d0, y_out + sign * d1))
            wk.yomum(m, f"{tag}_{name}", c, y0, y1, s, mat, tag)
        seg("tip", 0, 0.5, 2.25, "brass_ribbed")
        seg("lip", 0.5, 1.0, 2.75, "brass")
        seg("sleeve", 1.0, 6.0, 2.5, "brass_engraved")
        seg("rune", 6.0, 6.5, 2.25, "molten")
        seg("collar", 6.5, 7.0, 2.75, "brass_ribbed")
        # ruyi cloud flourishes on the sleeve corners, angled outward
        yc = y_out + sign * 6.75
        for sx in (-1, 1):
            for sz in (-1, 1):
                p = [c + sx * 1.35, yc, c + sz * 1.35]
                m.cbox(f"{tag}_cloud_{sx}{sz}", p, [0.75, 1.0, 0.75], "brass", tag, rot=("y", 45, p))

    cap("cap_low", -15.5, 1)
    cap("cap_high", 31.5, -1)
    octo(m, "rod_low", c, c, -8.5, 2.5, 2.0, "iron_rune", "rod")
    wk.yomum(m, "band_0", c, 2.5, 3.0, 2.25, "brass_ribbed", "rod")
    octo(m, "rod_mid", c, c, 3.0, 13.0, 2.0, "iron", "rod")
    wk.yomum(m, "band_1", c, 13.0, 13.5, 2.25, "brass_ribbed", "rod")
    octo(m, "rod_high", c, c, 13.5, 24.5, 2.0, "iron_rune", "rod")
    for r, (y0, y1) in enumerate(((4.0, 4.5), (11.5, 12.0))):  # glowing inscription rings round the flanges
        wk.yomum(m, f"rune_{r}", c, y0, y1, 2.5, "molten", "rod")
    for k, (sx, sz) in enumerate(((1, 0), (-1, 0), (0, 1), (0, -1))):  # four slim blade-fins, dark with a bright rim
        def fin(name, y0, y1, o0, o1, t, mat, **kw):
            lo = [c + sx * o0 - (t / 2 if sz else 0), y0, c + sz * o0 - (t / 2 if sx else 0)]
            hi = [c + sx * o1 + (t / 2 if sz else 0), y1, c + sz * o1 + (t / 2 if sx else 0)]
            m.box(name, [min(lo[0], hi[0]), y0, min(lo[2], hi[2])], [max(lo[0], hi[0]), y1, max(lo[2], hi[2])],
                  mat, "rod", **kw)
        fin(f"flange_{k}", 5.5, 10.5, 1.0, 1.75, 0.5, "iron")
        fin(f"flange_edge_{k}", 5.5, 10.5, 1.75, 2.0, 0.25, "edge", bright="+y")
        fin(f"flange_tip_{k}", 10.5, 12.0, 1.0, 1.5, 0.4, "steel", bright="+y")
        fin(f"flange_foot_{k}", 4.5, 5.5, 1.0, 1.4, 0.4, "steel", bright="+y")
    wk.yomum(m, "flange_band", c, 7.75, 8.25, 2.75, "brass_ribbed", "rod")
    for side, sg in (("l", -1), ("r", 1)):  # silk ribbons tied round the flange band
        ribbon(m, f"ribbon_{side}", c + sg * 2.6, 7.5, 8.0, 2.5, 22.5 * sg, "rod")
    disp = wk.long_weapon_display([8, -1, 8], *wk.bounds(m), hand_scale=0.6, fp_scale=0.32)
    wk.fit_long(m, disp)
    return m, disp


def make_scythe():
    """เคียวเหล็กไหล: reaper scythe. Slim veined pole, forged socket with a molten eye,
    long razor-thin crescent tapering to a needle point, hooked back spike and spur."""
    m = wk.Model("kla_scythe")
    px, c = 2.0, 8.0

    def sq(name, y0, y1, s, mat, group, **kw):
        return m.box(name, [px - s / 2, y0, c - s / 2], [px + s / 2, y1, c + s / 2], mat, group, **kw)

    sq("butt_spike", -15.5, -14, 0.5, "edge", "pole")
    sq("butt_point", -14, -13.5, 1.0, "steel", "pole")
    sq("butt_cap", -13.5, -12.5, 2.25, "brass_ribbed", "pole")
    sq("butt_core", -12.5, -12, 1.75, "molten", "pole")
    sq("grip_low", -12, -3, 2.0, "wrap", "pole")
    wk.yomum(m, "band_0", c, -3, -2.5, 3.0, "brass_ribbed", "pole", cx=px)
    octo(m, "shaft_0", px, c, -2.5, 8, 2.0, "iron_rune", "pole")
    wk.yomum(m, "band_1", c, 8, 8.5, 3.0, "brass_ribbed", "pole", cx=px)
    sq("grip_high", 8.5, 14, 2.0, "wrap", "pole")
    wk.yomum(m, "band_2", c, 14, 14.5, 3.0, "brass_ribbed", "pole", cx=px)
    octo(m, "shaft_1", px, c, 14.5, 22, 2.0, "iron_rune", "pole")
    wk.yomum(m, "collar", c, 22, 23.5, 3.0, "brass_ribbed", "socket", cx=px)
    m.box("socket", [0.5, 23.5, 7.0], [6.0, 26.5, 9.0], "iron", "socket")
    m.box("socket_cap", [0.75, 26.5, 7.25], [4.5, 27.25, 8.75], "brass_ribbed", "socket")
    m.box("socket_eye_s", [3.25, 24.5, 9.0], [4.75, 25.5, 9.25], "molten", "socket")
    m.box("socket_eye_n", [3.25, 24.5, 6.75], [4.75, 25.5, 7.0], "molten", "socket")
    wk.chain(m, "back_hook", [0.5, 25.0], [  # hooked back spike curling down
        (180, 2.0, 1.0, 0.75, "steel"),
        (202.5, 1.75, 0.75, 0.5, "steel"),
        (225, 1.5, 0.5, 0.5, "edge"),
    ], c, "socket")
    wk.chain(m, "top_spur", [1.75, 27.25], [
        (90, 1.25, 0.75, 0.75, "steel"),
        (112.5, 2.0, 0.5, 0.5, "edge"),
    ], c, "socket")
    p = np.array([5.5, 25.0, 8.0])
    plan = [(0.0, 9.0, 4.6, 4.2), (-22.5, 8.0, 4.2, 3.5), (-45.0, 6.5, 3.5, 2.5),
            (-67.5, 5.0, 2.5, 1.6), (-90.0, 3.5, 1.6, 0.5)]
    for i, (th, L, w0, w1) in enumerate(plan):
        ext = (0.0 if i == 0 else 1.0, 0.0 if i == len(plan) - 1 else 1.0)
        p = wk.blade_part(m, f"blade_{i}", p, th, L, w0, w1, "blade", first=(i == 0), ext=ext, dz=i)
    for e in m.els:  # molten fuller along the whole blade spine
        if e["name"].startswith("blade_") and "_spine_" in e["name"]:
            e["mat"] = "steel_vein"
    # needle point continuing the curve back toward the pole
    m.cbox("tip_needle", [p[0] - 0.25, p[1] - 0.75, 8.0], [0.5, 1.5, 0.5], "edge", "blade",
           rot=("z", -22.5, [p[0] - 0.25, p[1] - 0.75, 8.0]))
    m.box("spine_band", [6.0, 25.0, 7.45], [14.0, 25.5, 8.55], "iron_ribbed", "blade")
    flatten_edges(m)
    for side, z in (("s", 9.15), ("n", 6.85)):  # silk ribbons tied under the socket, clear of the pole faces
        ribbon(m, f"ribbon_{side}", px, 22.0, 9.0, 2.5, 0, "pole", z)
    disp = wk.long_weapon_display([px, -6.5, 8], *wk.bounds(m), hand_scale=0.6, fp_scale=0.36)
    wk.fit_long(m, disp)
    return m, disp


def make_knuckle():
    """สนับเหล็กไหล: forged iron knuckle duster. Four rings, a crack-veined strike bar
    with a steel spike per knuckle, molten slits between knuckles, leather palm bar,
    swept blade fins at both ends."""
    m = wk.Model("kla_knuckle")
    z0, z1 = 6.75, 9.25
    for i, wx in enumerate((0.0, 4.0, 8.0, 12.0, 16.0)):
        m.box(f"wall_{i}", [wx, 0, z0], [wx + 1, 3, z1], "iron", "rings")
    m.box("bar_bottom", [0, -1, z0], [17, 0, z1], "iron_ribbed", "rings")
    m.box("bar_top", [0, 3, z0], [17, 5.5, z1], "iron_vein", "rings")
    for i, gx in enumerate((4.5, 8.5, 12.5)):
        m.box(f"slit_s_{i}", [gx - 0.5, 3.5, 9.25], [gx + 0.5, 5.0, 9.5], "molten", "rings")
        m.box(f"slit_n_{i}", [gx - 0.5, 3.5, 6.5], [gx + 0.5, 5.0, 6.75], "molten", "rings")
    m.box("strike_plate", [0.5, 5.5, 6.5], [16.5, 6.5, 9.5], "brass_ribbed", "strike")
    m.box("inlay_s", [1.0, 5.75, 9.5], [16.0, 6.25, 9.625], "molten", "strike")
    m.box("inlay_n", [1.0, 5.75, 6.375], [16.0, 6.25, 6.5], "molten", "strike")
    for i in range(4):
        x = 2.5 + 4 * i
        m.box(f"spike_{i}_0", [x - 1.25, 6.5, 7], [x + 1.25, 7.5, 9], "brass", "strike")
        m.box(f"spike_{i}_1", [x - 0.75, 7.5, 7.25], [x + 0.75, 8.5, 8.75], "edge", "strike")
        m.box(f"spike_{i}_2", [x - 0.5, 8.5, 7.5], [x + 0.5, 9.5, 8.5], "edge", "strike")
        m.box(f"spike_{i}_3", [x - 0.25, 9.5, 7.75], [x + 0.25, 10.5, 8.25], "edge", "strike")
    m.box("strut_l", [2, -3, 7.25], [3.5, -1, 8.75], "iron", "grip")
    m.box("strut_r", [13.5, -3, 7.25], [15, -1, 8.75], "iron", "grip")
    m.box("palm_bar", [2.5, -4.5, 7], [14.5, -3, 9], "wrap", "grip")
    m.box("palm_cap_l", [1.5, -4.75, 6.75], [2.5, -2.75, 9.25], "iron_ribbed", "grip")
    m.box("palm_cap_r", [14.5, -4.75, 6.75], [15.5, -2.75, 9.25], "iron_ribbed", "grip")
    m.box("palm_core_s", [7.75, -4.5, 9], [9.25, -3, 9.5], "molten", "grip")
    m.box("palm_core_n", [7.75, -4.5, 6.5], [9.25, -3, 7], "molten", "grip")
    for side, x0, sgn in (("l", 0.5, -1), ("r", 16.5, 1)):
        p1 = [x0 + sgn * 0.6, 7.2, 8.0]
        m.cbox(f"fin_{side}_0", p1, [1.0, 2.5, 1.0], "steel", "strike", rot=("z", -22.5 * sgn, p1))
        p2 = [x0 + sgn * 1.35, 8.7, 8.0]
        m.cbox(f"fin_{side}_1", p2, [0.75, 1.5, 0.75], "edge", "strike", rot=("z", -45 * sgn, p2))
        p3 = [x0 + sgn * 1.45, 9.55, 8.0]
        m.cbox(f"fin_{side}_2", p3, [0.5, 0.75, 0.5], "molten", "strike")

    # worn on the fist: palm bar in the grip, strike plate pointing where the fist punches
    disp = wk.long_weapon_display([8.5, -3.75, 8], *wk.bounds(m), hand_scale=0.5, fp_scale=0.42)
    disp["gui"] = wk.fit_disp(m, wk.rx(15) @ wk.ry(-25), 14.5)
    disp["ground"] = wk.fit_disp(m, np.eye(3), 8.0, (0, 2, 0))
    disp["fixed"] = wk.fit_disp(m, wk.ry(180), 13.0)
    return m, disp


# ---------------------------------------------------------------- export
def finish(m, tmp):
    """Mark molten cubes emissive (Blockbench light_emission + NeoForge per-face full-bright),
    then copy files into the mod and the model source folder."""
    glow = {e["name"] for e in m.els if e["mat"] in GLOWING}
    bb_path, js_path, png_path = (os.path.join(tmp, m.name + ext) for ext in (".bbmodel", ".json", ".png"))
    bb = json.load(open(bb_path, encoding="utf-8"))
    for el in bb["elements"]:
        if el["name"] in glow:
            el["light_emission"] = 15
    bb["textures"][0]["namespace"] = NS
    json.dump(bb, open(bb_path, "w", encoding="utf-8"), indent=1)
    js = json.load(open(js_path, encoding="utf-8"))
    js["credit"] = "Kla Lek Lai weapon set - RemanaOriginsSch"
    for el in js["elements"]:
        if el["name"] in glow:
            for f in el["faces"].values():
                f["neoforge_data"] = {"block_light": 15, "sky_light": 15}
    json.dump(js, open(js_path, "w", encoding="utf-8"), indent=1)

    os.makedirs(OUT_SRC, exist_ok=True)
    shutil.copy(bb_path, OUT_SRC)
    for sub, src in (("models/item", js_path), ("textures/item", png_path)):
        d = os.path.join(OUT_ASSETS, sub)
        os.makedirs(d, exist_ok=True)
        shutil.copy(src, d)


if __name__ == "__main__":
    tmp = os.path.join(ROOT, "build", "weapons")
    for i, fn in enumerate((make_knuckle, make_sword, make_mace, make_scythe)):
        m, d = fn()
        size, n = wk.export(m, d, 100 + i, tmp)
        finish(m, tmp)
        print(f"{m.name}: {n} cubes, texture {size}x{size}")
