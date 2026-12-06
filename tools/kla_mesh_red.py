"""Kla's weapons, crimson edition: phoenix-feather winged guards, ruby orbs, lacquer-red iron, gold trim.

Same OBJ pipeline as kla_mesh_weapons.py (reuses its blade/rune/export helpers); overrides the palette
and every model. Usage: python -I tools/kla_mesh_red.py [sword|scythe|staff|knuckle ...]
"""
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import numpy as np

import kla_mesh as km
import kla_mesh_weapons as W
import weapon_kit as wk
import mesh_budget as MB

BUDGET = 400   # baked quads per weapon: the old cube Kla weapons were 228-318

C = W.C
P = W.P
R = wk.ramp
W.RAMPS.update({
    "steel": R("#2b0b12", "#591525", "#8e2236", "#c4465a", "#f3a3b0", "#fff1f3"),   # red-tinted polished steel
    "gold": R("#3a1a08", "#7a4a12", "#b87a20", "#e0a838", "#f0c048", "#ffe08a"),
    "iron": R("#14080a", "#2c0d12", "#4a141c", "#701c28", "#9a2a3a", "#c9475a"),    # crimson lacquer
    "ember": R("#9c1020", "#e02038", "#ff4a5a", "#ff9aa6", "#fff0f2"),               # ruby glow
    "leather": R("#1a0709", "#2e0e12", "#451519", "#5e1c20"),
})
W.CLOTH.update(base=wk.hexc("#a01426"), fold=wk.hexc("#c8243a"), edge_a=wk.hexc("#f8d060"), edge_b=wk.hexc("#b87a20"))
GLOW = 0.45   # ember ramp position of the plain glow colour (bright ruby red)


# ---------------------------------------------------------------- shape helpers
def sphere(m, mat, ramp, c, r, seg=10, t=0.8, amp=0.15):
    seg = min(seg, max(6, int(round(r * 6))))
    half = 1 if r < 0.8 else (2 if r < 1.6 else 3)                      # latitude bands per hemisphere, by size (quad budget)
    prof = []
    for k in range(-half, half + 1):
        a = math.radians(k * 90 / (half + 0.5))
        prof.append((max(0.01, r * math.cos(a)), c[1] + r * math.sin(a), t + 0.15 * math.sin(a)))
    m.lathe(mat, ramp, prof, seg=seg, c=(c[0], c[2]), amp=amp)


def torus(m, mat, ramp, c, R_, r_, axis="z", seg=28, tseg=6, t=0.8):
    """Ring of radius R_ round centre c with tube radius r_; axis = the axis the ring is perpendicular to."""
    seg = min(seg, max(8, int(round(R_ * 4))))      # ring detail by size (quad budget)
    tseg = min(tseg, 4 if r_ < 0.3 else 5)
    rings, ts = [], []
    for i in range(seg + 1):
        a = 2 * math.pi * (i % seg) / seg
        ring, tt = [], []
        for j in range(tseg):
            b = 2 * math.pi * j / tseg
            rr = R_ + r_ * math.cos(b)
            h = r_ * math.sin(b)
            if axis == "z":
                p = (c[0] + rr * math.cos(a), c[1] + rr * math.sin(a), c[2] + h)
            elif axis == "x":
                p = (c[0] + h, c[1] + rr * math.cos(a), c[2] + rr * math.sin(a))
            else:
                p = (c[0] + rr * math.cos(a), c[1] + h, c[2] + rr * math.sin(a))
            ring.append(p)
            tt.append(min(1.0, max(0.0, t + 0.2 * math.sin(b) + 0.1 * math.cos(a))))
        rings.append(ring)
        ts.append(tt)
    m.loft(mat, ramp, rings, ts)


def feather(m, mat, ramp, root, ang0, curl, length, w0, w1, sg=1, th0=0.5, th1=0.1, zoff=0.0, steps=4,
            cols=(0.95, 0.7, 0.35, 0.55)):
    """Flat lozenge blade sweeping from root=(x,y) (x measured from centre), heading ang0 deg above +x, curling by `curl`."""
    p = np.array([root[0], root[1]], float)
    rings, ts = [], []
    for i in range(steps + 1):
        s = i / steps
        a = math.radians(ang0 + curl * s)
        if i:
            step = length / steps
            p = p + np.array([math.cos(math.radians(ang0 + curl * (i - 0.5) / steps)), math.sin(math.radians(ang0 + curl * (i - 0.5) / steps))]) * step
        w, th = w0 + (w1 - w0) * s, th0 + (th1 - th0) * s
        nx, ny = -math.sin(a), math.cos(a)
        z = C + zoff
        sec = [(p[0] + nx * w, p[1] + ny * w, z), (p[0], p[1], z + th), (p[0] - nx * w, p[1] - ny * w, z), (p[0], p[1], z - th)]
        rings.append([(C + sg * (q[0]) if True else q[0], q[1], q[2]) for q in sec])
        ts.append(list(cols))
    end = rings[-1]
    tip = np.mean(np.array(end), axis=0) + np.array([sg * math.cos(math.radians(ang0 + curl)), math.sin(math.radians(ang0 + curl)), 0]) * 1.2
    rings.append([tuple(tip)] * 4)
    ts.append([1.0] * 4)
    m.loft(mat, ramp, rings, ts, cap_start=True)


def wings(m, y0, tiers, sg_list=(-1, 1)):
    """Layered phoenix-feather wings: tiers = [(mat/ramp, root_x, root_y, ang0, curl, length, w0, w1, zoff)]."""
    for sg in sg_list:
        for ramp, rx, ry, ang0, curl, length, w0, w1, zoff in tiers:
            feather(m, "solid", ramp, (rx, y0 + ry), ang0, curl, length, w0, w1, sg=sg, zoff=zoff)


def flame_plate(m, y0, y1, hw, tz):
    """Gold flame-shaped inlay on both faces of the blade root."""
    pts = [(-hw, y0), (-hw, y0 + (y1 - y0) * 0.35), (-hw * 0.55, y0 + (y1 - y0) * 0.62), (0, y1),
           (hw * 0.55, y0 + (y1 - y0) * 0.62), (hw, y0 + (y1 - y0) * 0.35), (hw, y0)]
    for sg in (1, -1):
        for i in range(len(pts) - 1):
            if i == len(pts) - 2:
                pass
        poly = [P(x, y, sg * tz) for x, y in pts]
        m.poly("solid", poly, [km.ramp_uv("gold", 0.55 + 0.4 * (y - y0) / (y1 - y0)) for _, y in pts], both=True)


def tassel(m, top, n=3, length=6.0, spread=1.0):
    for k in range(n):
        off = (k - (n - 1) / 2) * spread
        m.ribbon((top[0] + off, top[1], top[2]), length - abs(off) * 0.8, 0.9, off * 6, wave=0.2, z_wave_phase=k, steps=5)


# ---------------------------------------------------------------- weapons
def make_sword():
    m = km.Mesh("kla_sword")
    # blade: long straight leaf, deep fuller, razor point
    st = [(1.5, 2.3, 0.6), (6.0, 2.7, 0.66), (12.0, 2.75, 0.66), (19.0, 2.45, 0.6), (25.0, 1.9, 0.5),
          (30.0, 1.2, 0.4), (33.0, 0.6, 0.28), (34.6, 0.22, 0.18)]
    rings, ts = W.blade_rings(st, groove=0.55)
    rings.append([P(0, 36.2, 0)] * len(rings[0]))
    ts.append([1.0] * len(rings[0]))
    m.loft("solid", "steel", rings, ts, cap_start=True)
    # ruby light running in the fuller: bright runs between dark gaps
    for i in range(len(st) - 1):
        (y0, w0, t0), (y1, w1, t1) = st[i], st[i + 1]
        for sg in (1, -1):
            z0, z1 = sg * (0.55 * t0 + 0.04), sg * (0.55 * t1 + 0.04)
            for wf, hot, dz in ((0.2, GLOW, 0.0), (0.06, 0.88, 0.03)):
                m.poly("glow", [P(-wf * w0, y0, z0 + sg * dz), P(wf * w0, y0, z0 + sg * dz), P(wf * w1, y1, z1 + sg * dz), P(-wf * w1, y1, z1 + sg * dz)],
                       [km.ramp_uv("ember", hot)] * 4, both=True)
    flame_plate(m, 1.6, 9.2, 2.2, 0.66)
    m.box("solid", "gold", P(-2.9, 0.1, -1.5), P(2.9, 1.7, 1.5), t=(0.95, 0.3, 0.7, 0.6, 0.55, 0.65))
    # winged guard: three tiers of phoenix feathers each side
    wings(m, -0.9, [("iron", 1.9, -0.9, -4, 40, 13.0, 1.9, 0.25, 0.0), ("gold", 1.7, -0.3, 14, 46, 10.5, 1.6, 0.2, 0.15),
                    ("steel", 1.5, 0.3, 36, 40, 8.0, 1.3, 0.16, 0.3), ("gold", 1.4, 0.9, 58, 30, 5.5, 0.9, 0.12, 0.45)])
    m.lathe("solid", "gold", [(0.01, -2.6, 0.4), (1.6, -2.2, 0.6), (2.3, -1.2, 0.85), (2.3, -0.2, 0.95),
                              (1.6, 0.6, 0.8), (0.01, 1.0, 1.0)], seg=12)
    sphere(m, "glow", "ember", (C, -0.8, C + 1.9), 1.15, t=0.6)
    sphere(m, "glow", "ember", (C, -0.8, C - 1.9), 1.15, t=0.6)
    torus(m, "solid", "gold", (C, -0.8, C + 1.9), 1.55, 0.25, axis="z", seg=16)
    torus(m, "solid", "gold", (C, -0.8, C - 1.9), 1.55, 0.25, axis="z", seg=16)
    m.pyramid("solid", "gold", [P(-1.6, 1.7, -0.9), P(1.6, 1.7, -0.9), P(1.6, 1.7, 0.9), P(-1.6, 1.7, 0.9)], P(0, 2.9, 0), tb=0.55, ta=0.85)
    m.lathe("solid", "gold", [(1.6, -2.7, 0.4), (1.95, -2.5, 0.7), (1.95, -1.9, 0.8), (1.5, -1.8, 0.5)], seg=12)
    # grip: crimson-black leather with gold rings
    m.lathe("solid", "leather", [(1.35, -1.9, 0.6), (1.2, -4.0, 0.55), (1.1, -6.5, 0.55), (1.2, -9.0, 0.55),
                                 (1.35, -10.7, 0.6)], seg=10, amp=0.3)
    for y in (-9.6, -6.4, -3.3):
        m.lathe("solid", "gold", [(1.2, y, 0.4), (1.8, y + 0.15, 0.85), (1.8, y + 0.5, 0.95), (1.2, y + 0.65, 0.5)], seg=10, caps=False)
    # pommel: gold claw cup holding a great ruby, tassel below
    m.lathe("solid", "gold", [(1.9, -10.7, 0.5), (1.4, -11.4, 0.7), (2.3, -12.3, 0.9), (2.7, -13.2, 0.95), (2.2, -14.6, 0.75),
                              (1.0, -15.4, 0.55), (0.01, -15.7, 0.5)], seg=10)
    sphere(m, "glow", "ember", (C, -13.0, C), 2.0, seg=12, t=0.6)
    for k in range(4):  # claws clasping the ruby
        a = math.pi / 2 * k + math.pi / 4
        base = [(C + 2.6 * math.cos(a) - 0.4 * math.sin(a), -11.6, C + 2.6 * math.sin(a) + 0.4 * math.cos(a)),
                (C + 2.6 * math.cos(a) + 0.4 * math.sin(a), -11.6, C + 2.6 * math.sin(a) - 0.4 * math.cos(a)),
                (C + 2.1 * math.cos(a) + 0.3 * math.sin(a), -12.3, C + 2.1 * math.sin(a) - 0.3 * math.cos(a)),
                (C + 2.1 * math.cos(a) - 0.3 * math.sin(a), -12.3, C + 2.1 * math.sin(a) + 0.3 * math.cos(a))]
        m.pyramid("solid", "gold", base, (C + 1.3 * math.cos(a), -10.9, C + 1.3 * math.sin(a)), tb=0.7, ta=1.0)
    tassel(m, (C, -15.2, C), n=3, length=6.5, spread=0.9)
    # silk sashes tied under the wing roots
    for sg in (-1, 1):
        m.ribbon((C + sg * 2.4, -2.6, C + sg * 0.3), 9.0, 2.6, -sg * 14, z_wave_phase=0.5 * sg, steps=5)
    return m


BLACK_RAMPS = {
    "steel": R("#07070a", "#0e0e13", "#16161c", "#20202a", "#2c2c38", "#eef0fa"),   # black gloss, silver edge
    "iron": R("#040405", "#0b0b0e", "#141418", "#1e1e24", "#2c2c34", "#40404a"),
    "gold": R("#0a0305", "#1e070c", "#3a0e14", "#601820", "#8a2430", "#b8404c"),      # dark crimson trim
    "ember": R("#7a0a10", "#d01018", "#ff2a2a", "#ff6a50", "#ffc8b0"),
    "leather": R("#0a0305", "#1e070c", "#3a0e14", "#601820"),
}


def make_scythe():
    """Black reaper scythe: bowed pole with spiralling red vines, ringed socket, back horn, long broad crescent."""
    m = km.Mesh("kla_scythe")
    px, y0, y1 = 2.0, -11.6, 24.0

    def cx(y):
        s = (y - y0) / (y1 - y0)
        return px + 1.2 * s + 0.9 * math.sin(2 * math.pi * s)

    def rad(y):
        s = (y - y0) / (y1 - y0)
        r = 0.62 - 0.05 * math.sin(math.pi * s)
        return r + (0.55 * ((y - 21.0) / 3.0) ** 2 if y > 21.0 else 0.0)

    ys = [y0 + 2 * k for k in range(int((y1 - y0) / 2) + 1)] + [y1]
    rings, ts = [], []
    for y in ys:
        c, r = cx(y), rad(y)
        ring, tt = [], []
        for j in range(8):
            a = 2 * math.pi * j / 8 + math.pi / 8
            ring.append((C + (c - px) + (px - C) * 0 + r * math.cos(a) + (px - C) * 0 + (C - C), y, C + r * math.sin(a)))
            tt.append(0.28 + 0.22 * math.cos(a - 0.9))
        rings.append(ring)
        ts.append(tt)
    m.loft("solid", "iron", rings, ts, cap_start=False, cap_end=True)
    # wavy red vines: two strands that wander round the pole, with small side curls
    for k in range(2):
        for y in [y0 + k for k in range(int(y1 - y0))]:
            if y < y0 + 1.0 or y > 22.5:
                continue
            quad = []
            for yy in (y, y + 1.0):
                a = 0.55 * yy + 1.3 * math.sin(0.43 * yy + 1.7 * k) + k * math.pi
                r = rad(yy) + 0.04
                quad.append((C + cx(yy) - px + r * math.cos(a), yy, C + r * math.sin(a), a))
            (xa, ya, za, aa), (xb, yb, zb, ab) = quad
            wa = 0.08 + 0.03 * math.sin(1.3 * y + k)
            ta = (-math.sin(aa) * wa, math.cos(aa) * wa)
            tb = (-math.sin(ab) * wa, math.cos(ab) * wa)
            m.poly("glow", [(xa - ta[0], ya, za - ta[1]), (xa + ta[0], ya, za + ta[1]),
                            (xb + tb[0], yb, zb + tb[1]), (xb - tb[0], yb, zb - tb[1])], [km.ramp_uv("ember", 0.5)] * 4, both=True)
            if (int(y) * 7 + k * 3) % 5 == 0:   # side tendril leaving the strand
                d = 0.5 if (int(y) + k) % 2 else -0.5
                r = rad(y) + 0.04
                a2 = aa + d
                xc, zc = C + cx(y + 0.7) - px + r * math.cos(a2), C + r * math.sin(a2)
                m.poly("glow", [(xa - ta[0], ya, za - ta[1]), (xa + ta[0], ya, za + ta[1]), (xc, y + 0.7, zc)],
                       [km.ramp_uv("ember", 0.5)] * 3, both=True)
    # butt: collar and cone spike
    m.lathe("solid", "gold", [(0.6, y0 + 0.2, 0.4), (0.9, y0 - 0.2, 0.7), (0.9, y0 - 0.6, 0.6), (0.55, y0 - 0.8, 0.4)],
            seg=8, c=(C, C), phase=math.pi / 8, caps=False)
    m.lathe("solid", "iron", [(0.55, y0 - 0.8, 0.3), (0.38, y0 - 2.4, 0.45), (0.01, y0 - 4.4, 0.9)], seg=8, c=(C, C), phase=math.pi / 8)
    head(m, (C + cx(y1) - px, y1))
    return m


def _smooth_outline(ctrl, step=0.6, closed=True):
    """ctrl: [(x, y, sharp)] closed loop -> Catmull-Rom points; sharp points keep a corner."""
    n = len(ctrl)
    out = []
    for i in range(n if closed else n - 1):
        p1, p2 = np.array(ctrl[i][:2]), np.array(ctrl[(i + 1) % n][:2])
        p0 = p1 if ctrl[i][2] else np.array(ctrl[i - 1][:2])
        p3 = p2 if ctrl[(i + 1) % n][2] else np.array(ctrl[(i + 2) % n][:2])
        if not closed:
            p0 = p1 if i == 0 else p0
            p3 = p2 if i + 2 >= n else p3
        k = max(1, int(np.linalg.norm(p2 - p1) / step))
        for j in range(k):
            t = j / k
            q = 0.5 * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (-p0 + 3 * p1 - 3 * p2 + p3) * t ** 3)
            out.append(q)
    return out


def _earclip(pts):
    """Triangulate a simple CCW polygon; returns index triples."""
    def cross(o, a, b):
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])
    idx = list(range(len(pts)))
    tris = []
    guard = 0
    while len(idx) > 3 and guard < 10000:
        guard += 1
        for i in range(len(idx)):
            ia, ib, ic = idx[i - 1], idx[i], idx[(i + 1) % len(idx)]
            A, B, Cc = pts[ia], pts[ib], pts[ic]
            if cross(A, B, Cc) <= 1e-9:
                continue
            if any(cross(A, B, pts[j]) >= 0 and cross(B, Cc, pts[j]) >= 0 and cross(Cc, A, pts[j]) >= 0
                   for j in idx if j not in (ia, ib, ic)):
                continue
            tris.append((ia, ib, ic))
            idx.pop(i)
            break
        else:
            raise RuntimeError("earclip failed")
    tris.append(tuple(idx))
    return tris


def _arc(c, r, a0, a1, n):
    return [(c[0] + r * math.cos(math.radians(a0 + (a1 - a0) * i / n)), c[1] + r * math.sin(math.radians(a0 + (a1 - a0) * i / n)), True)
            for i in range(n + 1)]


# Head outline traced from the reference (units: model px, origin = pole top, blade sweeping to -x).
HEAD = ([(-1.0, -0.6, True), (1.0, -0.6, True), (1.7, -0.1, False), (2.4, 0.6, False), (2.9, 0.4, False), (3.3, -0.5, False),
         (3.55, -2.1, True), (4.0, -0.6, False), (4.1, 0.8, False), (3.55, 1.6, False), (2.95, 2.15, False)]
        + _arc((1.5, 2.3), 0.72, 0, -180, 6)
        + [(1.15, 3.2, False), (2.7, 4.6, True), (1.0, 6.25, False), (-2.1, 7.75, False), (-6.5, 8.9, False), (-11.0, 8.75, False),
           (-15.4, 7.1, False), (-18.4, 5.0, False), (-20.2, 3.4, True), (-16.9, 5.25, False), (-12.5, 6.55, False), (-8.0, 6.85, False),
           (-4.45, 6.15, False), (-2.45, 4.75, False), (-1.95, 3.3, False)]
        + _arc((-0.85, 2.35), 0.75, 150, -150, 7)
        + [(-1.9, 1.0, False), (-1.6, 0.0, False)])

HEAD_VINES = [
    [(0.3, -0.4), (0.15, 0.5), (0.4, 1.3), (0.25, 2.2), (0.45, 3.2), (-0.3, 4.2), (-1.5, 5.0), (-3.0, 5.8), (-4.5, 6.45), (-5.6, 6.9),
     (-6.3, 7.4), (-6.0, 7.9), (-5.5, 7.6)],
    [(0.45, 3.2), (1.3, 3.75), (2.0, 4.15)],
    [(-1.5, 5.0), (-1.8, 6.0), (-1.35, 6.75), (-0.9, 6.5)],
    [(-3.0, 5.8), (-3.4, 6.7), (-2.9, 7.2)],
    [(-0.4, 0.1), (-1.2, 0.6), (-1.35, 1.2), (-1.0, 1.35)],
    [(0.9, 0.0), (1.8, 0.6), (2.6, 1.15), (3.2, 1.0), (3.4, 0.0), (3.6, -0.9)],
    [(2.6, 1.15), (2.9, 1.8), (2.5, 2.0)],
]


def head(m, origin):
    """Blade + socket as one bevelled plate: knife rim (silver line on edge and spine), dark gloss faces, red veins."""
    ox, oy = origin
    O = _smooth_outline(HEAD, step=0.9)
    area = sum(O[i - 1][0] * O[i][1] - O[i][0] * O[i - 1][1] for i in range(len(O)))
    if area < 0:
        O = O[::-1]
    n = len(O)

    def th(x):   # half thickness: socket 0.6, blade root 0.45 tapering to 0.1 at the tip
        if x > -1.5:
            return 0.6
        f = min(1.0, (-1.5 - x) / 18.7)
        return 0.6 - 0.15 * min(1.0, (-1.5 - x) / 1.5) - 0.35 * f

    I = []
    for i in range(n):
        p0, p1, p2 = O[i - 1], O[i], O[(i + 1) % n]
        e0, e1 = (p1 - p0) / (np.linalg.norm(p1 - p0) + 1e-9), (p2 - p1) / (np.linalg.norm(p2 - p1) + 1e-9)
        nrm = np.array([-e0[1], e0[0]]) + np.array([-e1[1], e1[0]])
        nrm /= np.linalg.norm(nrm) + 1e-9
        b = 0.38 * min(1.0, max(0.12, (p1[0] + 20.2) / 5.0))
        I.append(p1 + nrm * b)
    ymin, ymax = min(p[1] for p in O), max(p[1] for p in O)

    def cap_t(p):
        return 0.12 + 0.6 * (p[1] - ymin) / (ymax - ymin)

    def W3(p, z):
        return (ox + p[0], oy + p[1], C + z)

    for i, j, k in _earclip(O):  # same topology as the inset ring
        for sg in (1, -1):
            tri = [I[i], I[j], I[k]]
            m.poly("solid", [W3(q, sg * th(q[0])) for q in tri], [km.ramp_uv("steel", cap_t(q)) for q in tri],
                   ref=W3(np.mean(tri, axis=0), 0.0))
    for i in range(n):
        j = (i + 1) % n
        rim = [1.0 if O[q][0] < -1.6 or O[q][1] > 3.0 else 0.82 for q in (i, j)]
        for sg in (1, -1):
            P4 = [W3(O[i], 0.0), W3(O[j], 0.0), W3(I[j], sg * th(I[j][0])), W3(I[i], sg * th(I[i][0]))]
            T4 = [rim[0], rim[1], 0.3, 0.3]
            ref = W3((I[i] + I[j]) / 2 * 2 - (O[i] + O[j]) / 2, 0.0)
            m.poly("solid", P4, [km.ramp_uv("steel", t) for t in T4], ref=ref)
    for path in HEAD_VINES:
        pts = _smooth_outline([(x, y, False) for x, y in path], step=0.9, closed=False) + [np.array(path[-1], float)]
        for a_, b_ in zip(pts[:-1], pts[1:]):
            d = b_ - a_
            L_ = np.linalg.norm(d)
            if L_ < 1e-6:
                continue
            nn = np.array([-d[1], d[0]]) / L_ * 0.075
            for sg in (1, -1):
                q = [a_ - nn, a_ + nn, b_ + nn, b_ - nn]
                m.poly("glow", [W3(v, sg * (th(v[0]) + 0.12)) for v in q], [km.ramp_uv("ember", 0.5)] * 4, both=True)


def _crest(m, ramp, start, heading, turn, length, w0, zoff):
    """Curved horn: loft along a short arc (xy plane), lozenge section."""
    p = np.array(start, float)
    steps = 8
    rings, ts = [], []
    th = heading
    for i in range(steps + 1):
        a = math.radians(th)
        w = w0 * (1 - i / steps) + 0.08
        nx, ny = -math.sin(a), math.cos(a)
        z = C + zoff
        rings.append([(p[0] + nx * w, p[1] + ny * w, z), (p[0], p[1], z + w * 0.7), (p[0] - nx * w, p[1] - ny * w, z), (p[0], p[1], z - w * 0.7)])
        ts.append([0.95, 0.7, 0.35, 0.55])
        mid = math.radians(th + turn / steps / 2)
        p = p + np.array([math.cos(mid), math.sin(mid)]) * (length / steps)
        th += turn / steps
    rings.append([tuple(p)] * 4 if False else [(p[0], p[1], C + zoff)] * 4)
    ts.append([1.0] * 4)
    m.loft("solid", ramp, rings, ts, cap_start=True)


def make_staff():
    m = km.Mesh("kla_mace")
    cc = (C, C)
    ph = math.pi / 8
    m.lathe("solid", "iron", [(1.05, -8.5, 0.4), (1.05, 24.5, 0.4)], seg=8, c=cc, phase=ph, amp=0.25)
    W.rune_dashes(m, cc, 1.05, -7.5, 2.5, period=3.4)
    W.rune_dashes(m, cc, 1.05, 14.0, 23.5, period=3.4)

    def crown(y_out, sign):
        prof = [(0.01, 0.0, 0.6), (0.7, 0.4, 0.75), (1.4, 1.4, 0.85), (2.1, 2.6, 0.95), (2.5, 4.0, 0.9), (2.5, 5.8, 0.75),
                (2.1, 6.2, 0.55), (3.0, 6.5, 0.9), (3.0, 7.0, 0.7), (1.0, 7.1, 0.4)]
        m.lathe("solid", "gold", [(r, y_out + sign * d, t) for r, d, t in prof], seg=8, c=cc, phase=math.pi / 8)
        for k in range(8):  # lotus petals
            a = 2 * math.pi * k / 8
            base = [(C + 2.3 * math.cos(a - 0.34), y_out + sign * 2.9, C + 2.3 * math.sin(a - 0.34)),
                    (C + 2.3 * math.cos(a + 0.34), y_out + sign * 2.9, C + 2.3 * math.sin(a + 0.34)),
                    (C + 1.9 * math.cos(a + 0.22), y_out + sign * 1.3, C + 1.9 * math.sin(a + 0.22)),
                    (C + 1.9 * math.cos(a - 0.22), y_out + sign * 1.3, C + 1.9 * math.sin(a - 0.22))]
            m.pyramid("solid", "gold", base, (C + 3.3 * math.cos(a), y_out + sign * 2.2, C + 3.3 * math.sin(a)), tb=0.75, ta=1.0)
        sphere(m, "glow", "ember", (C, y_out + sign * 0.3, C), 0.0001 + 0.1, seg=4)
        m.lathe("glow", "ember", [(2.55, y_out + sign * 6.2, 0.6), (2.55, y_out + sign * 6.4, 0.9)], seg=12, c=cc, caps=False)

    crown(-15.8, 1)
    crown(31.8, -1)
    # a flame rising from the top crown
    for k in range(4):
        a = math.pi / 2 * k + math.pi / 4
        base = [(C + 0.5 * math.cos(a), 31.8, C + 0.5 * math.sin(a)), (C + 0.5 * math.cos(a + math.pi / 2), 31.8, C + 0.5 * math.sin(a + math.pi / 2)),
                (C, 31.8, C)]
    m.pyramid("glow", "ember", [P(-0.6, 31.8, -0.6), P(0.6, 31.8, -0.6), P(0.6, 31.8, 0.6), P(-0.6, 31.8, 0.6)], P(0, 35.0, 0), tb=0.5, ta=0.95)
    for y in (3.5, 14.0):
        m.lathe("solid", "gold", [(1.0, y, 0.4), (1.55, y + 0.12, 0.85), (1.55, y + 0.5, 0.95), (1.0, y + 0.62, 0.5)],
                seg=8, c=cc, phase=ph, caps=False)
    # hub: ruby orb in a gyroscope of two gold rings, with a gold collar above and below
    m.lathe("solid", "gold", [(1.0, 5.0, 0.4), (2.0, 5.4, 0.8), (1.5, 6.0, 0.6), (1.1, 6.4, 0.5)], seg=10, c=cc)
    m.lathe("solid", "gold", [(1.1, 9.6, 0.5), (1.5, 10.0, 0.6), (2.0, 10.6, 0.8), (1.0, 11.0, 0.4)], seg=10, c=cc)
    sphere(m, "glow", "ember", (C, 8.0, C), 1.9, seg=12, t=0.6)
    torus(m, "solid", "gold", (C, 8.0, C), 3.6, 0.32, axis="z", seg=32)
    torus(m, "solid", "gold", (C, 8.0, C), 3.6, 0.32, axis="x", seg=32)
    torus(m, "solid", "gold", (C, 8.0, C), 3.0, 0.2, axis="y", seg=28, tseg=5)
    for sg in (-1, 1):
        m.ribbon((C + sg * 2.0, 5.2, C + sg * 0.4), 9.5, 2.2, -sg * 12, z_wave_phase=0.5 * sg, steps=5)
    return m


def make_knuckle():
    m = km.Mesh("kla_knuckle")
    z0, z1 = 6.9, 9.1
    dark = (0.5, 0.15, 0.3, 0.28, 0.25, 0.35)
    for wx in (0.5, 4.5, 8.5, 12.5, 16.5):
        m.box("solid", "iron", (wx - 0.5, 0.0, z0), (wx + 0.5, 3.0, z1), t=dark)
    m.box("solid", "iron", (0.0, -1.0, z0), (17.0, 0.0, z1), t=dark)
    m.box("solid", "iron", (0.0, 3.0, z0), (17.0, 5.0, z1), t=dark)
    for gx in (4.5, 8.5, 12.5):
        sphere(m, "glow", "ember", (gx, 4.0, 9.1), 0.6, seg=8, t=0.6)
        sphere(m, "glow", "ember", (gx, 4.0, 6.9), 0.6, seg=8, t=0.6)
    m.box("solid", "gold", (0.3, 5.0, z0 - 0.3), (16.7, 6.4, z1 + 0.3), t=(0.95, 0.35, 0.75, 0.65, 0.6, 0.7))
    for i in range(4):
        x = 2.5 + 4 * i
        base = [(x - 1.4, 6.4, 6.9), (x + 1.4, 6.4, 6.9), (x + 1.4, 6.4, 9.1), (x - 1.4, 6.4, 9.1)]
        m.pyramid("solid", "gold", base, (x, 8.2, 8.0), tb=0.6, ta=0.9)
        ring = [(x - 0.75, 7.7, 7.3), (x + 0.75, 7.7, 7.3), (x + 0.75, 7.7, 8.7), (x - 0.75, 7.7, 8.7)]
        m.pyramid("solid", "steel", ring, (x, 13.2, 8.0), tb=0.5, ta=1.0)
    km.cyl_x(m, "solid", "leather", 2.5, 14.5, -3.8, 8.0, 1.2, seg=10, t=0.5)
    for x in (1.8, 15.2):
        km.cyl_x(m, "solid", "gold", x - 0.7, x + 0.7, -3.8, 8.0, 1.6, seg=10, t=0.8)
    for x in (2.8, 14.2):
        m.box("solid", "iron", (x - 0.7, -2.8, 7.3), (x + 0.7, -1.0, 8.7), t=dark)
    # winged blades sweeping out of both ends: two tiers each
    for sg in (-1, 1):
        for ramp, rx, ry, ang0, curl, ln, w0, zo in (("steel", 0.0, 5.4, 18, 30, 6.5, 0.95, 0.0), ("gold", 0.0, 4.6, 0, 26, 5.0, 0.8, 0.14)):
            feather_at(m, ramp, sg, rx, ry, ang0, curl, ln, w0, zo)
    return m


def feather_at(m, ramp, sg, rx, ry, ang0, curl, ln, w0, zo):
    """Feather whose root sits at the knuckle's end (x = 8 + sg*8.6)."""
    saved = C
    feather(m, "solid", ramp, (8.6 + rx, ry), ang0, curl, ln, w0, 0.12, sg=sg, zoff=zo)


BUILDERS = {"sword": (make_sword, [8, -6, 8], 0.36, 0.27), "scythe": (make_scythe, [8.9, -6.5, 8], 0.55, 0.34),
            "staff": (make_staff, [8, -1, 8], 0.52, 0.3), "knuckle": (make_knuckle, None, 0.5, 0.42)}

if __name__ == "__main__":
    for key in (sys.argv[1:] or list(BUILDERS)):
        fn, grip, hs, fs = BUILDERS[key]
        mesh = fn()
        if not os.environ.get("MB_OFF"):
            MB.optimize(mesh)
        mesh.quads_ok = True
        MB.budget_report(mesh, BUDGET)
        saved = dict(W.RAMPS)
        if key == "scythe":
            W.RAMPS.update(BLACK_RAMPS)
        W.export(mesh, W.display_for(mesh, grip, hs, fs))
        W.RAMPS.clear()
        W.RAMPS.update(saved)
