"""Kla's Lek Lai weapons as true meshes (OBJ) for NeoForge's `neoforge:obj` loader.

Usage: python -I tools/kla_mesh_weapons.py [sword|scythe|staff|knuckle ...]   (default: everything built)
Writes build/weapons_mesh/*.obj|mtl|png|json and copies them into the mod assets.
"""
import json
import math
import os
import shutil
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import kla_mesh as km  # noqa: E402
import lek_lai_weapons as L  # noqa: E402  (palettes only; its main block is guarded)
import weapon_kit as wk  # noqa: E402

ROOT = os.path.dirname(HERE)
NS = "remanaoriginssch"
OUT = os.path.join(ROOT, "build", "weapons_mesh")
ASSETS = os.path.join(ROOT, "neoforge", "src", "main", "resources", "assets", NS)
RAMPS = {"steel": L.KS[1:], "gold": L.BRASS, "iron": L.IRON, "ember": L.MOLTEN[2:], "leather": L.LEATHER}
CLOTH = dict(base=L.MOLTEN[2], fold=L.MOLTEN[3], edge_a=L.BRASS[4], edge_b=L.BRASS[2])
C = 8.0  # model centre x/z


def P(x, y, z):
    return (C + x, y, C + z)


def blade_rings(stations, groove=0.62):
    """stations [(y, half_width, half_thickness)] -> rings + ramp positions for a fullered double-edged blade."""
    rings, ts = [], []
    for y, hw, t in stations:
        sec = [(-hw, 0, 1.0), (-0.6 * hw, t, 0.62), (-0.22 * hw, groove * t, 0.3), (0.22 * hw, groove * t, 0.3),
               (0.6 * hw, t, 0.62), (hw, 0, 1.0), (0.6 * hw, -t, 0.62), (0.22 * hw, -groove * t, 0.3),
               (-0.22 * hw, -groove * t, 0.3), (-0.6 * hw, -t, 0.62)]
        rings.append([P(x, y, z) for x, z, _ in sec])
        ts.append([tt for _, _, tt in sec])
    return rings, ts


def make_sword():
    m = km.Mesh("kla_sword")
    # ---- blade: straight leaf, fullered, distal taper, sharp point
    st = [(1.5, 1.95, 0.55), (5.0, 2.2, 0.6), (10.0, 2.35, 0.6), (16.0, 2.2, 0.55), (21.0, 1.8, 0.5),
          (25.0, 1.3, 0.42), (28.0, 0.75, 0.32), (30.2, 0.28, 0.2)]
    rings, ts = blade_rings(st)
    tip = [P(0, 31.7, 0)] * len(rings[0])
    rings.append(tip)
    ts.append([1.0] * len(tip))
    m.loft("solid", "steel", rings, ts, cap_start=True)
    # ember line laid in the fuller on both faces
    for i in range(len(st) - 1):
        (y0, w0, t0), (y1, w1, t1) = st[i], st[i + 1]
        for sg in (1, -1):
            z0, z1 = sg * (0.62 * t0 + 0.04), sg * (0.62 * t1 + 0.04)
            m.poly("glow", [P(-0.2 * w0, y0, z0), P(0.2 * w0, y0, z0), P(0.2 * w1, y1, z1), P(-0.2 * w1, y1, z1)],
                   [km.ramp_uv("ember", 0.42 + 0.2 * ((i + k) % 2)) for k in range(4)], both=True)
    # ---- blade root collar
    m.box("solid", "gold", P(-2.5, 0.2, -1.4), P(2.5, 1.6, 1.4))
    # ---- guard: gold bar curling up at both ends, steel tips
    xs = np.linspace(-6.6, 6.6, 15)
    rings, ts = [], []
    for x in xs:
        yc = -0.9 + 0.045 * x * x
        h = 0.95 - 0.05 * abs(x)
        d = 1.3 - 0.1 * abs(x)
        rings.append([P(x, yc + h, d), P(x, yc + h, -d), P(x, yc - h, -d), P(x, yc - h, d)])
        ts.append([0.95, 0.8, 0.3, 0.45])
    m.loft("solid", "gold", rings, ts)
    for sg in (-1, 1):
        x = sg * 6.6
        yc = -0.9 + 0.045 * x * x
        ring = [P(x, yc + 0.6, 0.55), P(x, yc + 0.6, -0.55), P(x, yc - 0.6, -0.55), P(x, yc - 0.6, 0.55)]
        m.pyramid("solid", "steel", ring, P(x + sg * 1.6, yc + 1.5, 0), tb=0.6, ta=1.0)
    # centre boss with gems
    m.lathe("solid", "gold", [(0.01, -2.2, 0.5), (1.5, -1.8, 0.5), (2.0, -1.0, 0.8), (2.0, -0.2, 0.9),
                              (1.5, 0.5, 0.8), (0.01, 0.9, 1.0)], seg=12)
    m.gem(P(0, -0.55, 2.0), axis_z=1)
    m.gem(P(0, -0.55, -2.0), axis_z=-1)
    m.lathe("solid", "gold", [(1.6, -2.4, 0.4), (1.9, -2.2, 0.7), (1.9, -1.6, 0.8), (1.5, -1.5, 0.5)], seg=12)
    # ---- grip: spindle of dark leather with three gold rings
    m.lathe("solid", "leather", [(1.35, -1.6, 0.55), (1.2, -4.0, 0.5), (1.1, -6.5, 0.5), (1.2, -9.0, 0.5),
                                 (1.35, -10.7, 0.55)], seg=10, amp=0.3)
    for y in (-9.5, -6.4, -3.3):
        m.lathe("solid", "gold", [(1.2, y, 0.4), (1.75, y + 0.15, 0.85), (1.75, y + 0.45, 0.95), (1.2, y + 0.6, 0.5)],
                seg=10, caps=False)
    # ---- pommel: faceted gold bud with gems
    m.lathe("solid", "gold", [(0.01, -15.9, 0.4), (0.9, -15.5, 0.55), (1.2, -14.7, 0.7), (2.1, -14.0, 0.85),
                              (2.45, -13.0, 0.95), (2.1, -12.1, 0.8), (1.5, -11.5, 0.6), (1.9, -11.2, 0.8),
                              (1.9, -10.7, 0.5)], seg=12)
    m.gem(P(0, -13.0, 2.45), size=(0.65, 0.8, 0.35), axis_z=1)
    m.gem(P(0, -13.0, -2.45), size=(0.65, 0.8, 0.35), axis_z=-1)
    # ---- silk sashes tied to the guard ends
    for sg in (-1, 1):
        m.ribbon(P(sg * 4.3, -0.9 + 0.045 * 4.3 * 4.3 - 0.9, 0.0), 8.5, 2.6, -sg * 16, z_wave_phase=0.6 if sg > 0 else 0)
    return m


def curve_blade(m, start, heading0, segs, hw0, hw1, th0, th1, back_glow=True):
    """Scythe blade: path = [(length, turn_deg)] segments from start heading heading0 (deg, + = ccw);
    edge on the right-hand (clockwise) side, thick back on the left. Returns end point and heading."""
    pts = []
    p, th = np.array(start, float), heading0
    total = sum(l for l, _ in segs)
    s = 0.0
    pts.append((p.copy(), th, 0.0))
    for length, turn in segs:
        n = max(1, int(length))
        for _ in range(n):
            th2 = th + turn / n
            mid = math.radians((th + th2) / 2)
            p = p + np.array([math.cos(mid), math.sin(mid)]) * (length / n)
            th = th2
            s += length / n
            pts.append((p.copy(), th, s / total))
    rings, ts, glow = [], [], []
    for p, th, f in pts:
        hw = hw0 + (hw1 - hw0) * f ** 1.6
        t = th0 + (th1 - th0) * f
        a = math.radians(th)
        nx, ny = math.sin(a), -math.cos(a)          # towards the edge (right-hand side)
        sec = [(hw, 0, 1.0), (0.78 * hw, 0.3 * t, 0.3), (0.1 * hw, t, 0.4), (-hw, 0.9 * t, 0.3), (-hw, -0.9 * t, 0.3), (0.1 * hw, -t, 0.4), (0.78 * hw, -0.3 * t, 0.3)]
        rings.append([(p[0] + nx * o, p[1] + ny * o, C + z) for o, z, _ in sec])
        ts.append([tt for *_, tt in sec])
        glow.append(((p[0] - nx * 0.8 * hw, p[1] - ny * 0.8 * hw), (p[0] - nx * 0.55 * hw, p[1] - ny * 0.55 * hw), 0.9 * t + 0.04))
    a = math.radians(pts[-1][1])
    tipp = pts[-1][0] + np.array([math.cos(a), math.sin(a)]) * 1.6
    rings.append([(tipp[0], tipp[1], C)] * len(rings[0]))
    ts.append([1.0] * len(rings[0]))
    m.loft("solid", "steel", rings, ts, cap_start=True)
    if back_glow:
        for i in range(int((len(glow) - 2) * (1.0 if back_glow is True else float(back_glow)))):
            (a0, b0, z0), (a1, b1, z1) = glow[i], glow[i + 1]
            for sg in (1, -1):
                m.poly("glow", [(a0[0], a0[1], C + sg * z0), (b0[0], b0[1], C + sg * z0),
                                (b1[0], b1[1], C + sg * z1), (a1[0], a1[1], C + sg * z1)],
                       [km.ramp_uv("ember", 0.42)] * 4, both=True)
    return pts[-1][0], pts[-1][1]


def rune_dashes(m, c, r, y0, y1, phase_faces=(0, 90, 180, 270), period=3.0, length=1.4, half=0.22, seg_r=None):
    """Glowing dashes laid on the flats of an octagonal rod (flats at 0/90/180/270 deg when phase=pi/8)."""
    d = r * math.cos(math.pi / 8) + 0.04
    y = y0
    while y + length <= y1:
        for ang in phase_faces:
            a = math.radians(ang)
            cx, cz = c[0] + d * math.cos(a), c[1] + d * math.sin(a)
            tx, tz = -math.sin(a) * half, math.cos(a) * half
            m.poly("glow", [(cx - tx, y, cz - tz), (cx + tx, y, cz + tz), (cx + tx, y + length, cz + tz),
                            (cx - tx, y + length, cz - tz)], [km.ramp_uv("ember", 0.42)] * 4, both=True)
        y += period


def make_scythe():
    m = km.Mesh("kla_scythe")
    px = 2.0
    cc = (px, C)
    # pole: octagonal dark iron with glowing rune dashes and gold bands
    m.lathe("solid", "iron", [(1.0, -12.0, 0.28), (1.0, 22.0, 0.28)], seg=8, c=cc, phase=math.pi / 8, amp=0.22)
    rune_dashes(m, cc, 1.0, -9.0, 21.0, period=3.4)
    for y in (-3.0, 8.0, 14.0):
        m.lathe("solid", "gold", [(0.95, y, 0.4), (1.45, y + 0.12, 0.85), (1.45, y + 0.5, 0.95), (0.95, y + 0.62, 0.5)],
                seg=8, c=cc, phase=math.pi / 8, caps=False)
    # butt: gold cap with a steel spike
    m.lathe("solid", "gold", [(0.01, -15.6, 0.5), (0.7, -14.0, 0.7), (1.35, -13.4, 0.9), (1.5, -12.5, 0.8), (1.0, -12.0, 0.5)],
            seg=8, c=cc, phase=math.pi / 8)
    # socket: iron block with ember eyes, gold collar and cap
    m.lathe("solid", "gold", [(1.0, 22.0, 0.4), (1.7, 22.2, 0.8), (1.8, 23.3, 0.9), (1.2, 23.6, 0.5)], seg=8, c=cc,
            phase=math.pi / 8, caps=False)
    m.box("solid", "iron", (0.4, 23.6, C - 1.6), (6.2, 26.8, C + 1.6), t=(0.5, 0.15, 0.3, 0.28, 0.25, 0.35))
    m.box("solid", "gold", (0.7, 26.8, C - 1.3), (4.8, 27.6, C + 1.3), t=(0.95, 0.3, 0.7, 0.6, 0.55, 0.65))
    m.gem((3.6, 25.2, C + 1.6), axis_z=1)
    m.gem((3.6, 25.2, C - 1.6), axis_z=-1)
    # back hook and top spur: curved steel horns
    for name, start, head, segs in (("hook", (0.4, 25.0), 180.0, [(3.0, 40.0), (2.0, 40.0)]),
                                    ("spur", (2.0, 27.6), 90.0, [(1.8, 20.0), (1.8, 20.0)])):
        hw0, hw1 = 0.7, 0.1
        pts = []
        p, th = np.array(start, float), head
        for length, turn in segs:
            for _ in range(2):
                th2 = th + turn / 2
                mid = math.radians((th + th2) / 2)
                p = p + np.array([math.cos(mid), math.sin(mid)]) * (length / 2)
                th = th2
                pts.append((p.copy(), th))
        rings, ts = [], []
        first = np.array(start, float)
        stations = [(first, head)] + pts
        for i, (q, thq) in enumerate(stations):
            f = i / (len(stations) - 1)
            r = hw0 + (hw1 - hw0) * f
            a = math.radians(thq)
            nx, ny = -math.sin(a), math.cos(a)
            rings.append([(q[0] + nx * r, q[1] + ny * r, C + r), (q[0] + nx * r, q[1] + ny * r, C - r),
                          (q[0] - nx * r, q[1] - ny * r, C - r), (q[0] - nx * r, q[1] - ny * r, C + r)])
            ts.append([0.9, 0.7, 0.45, 0.6])
        m.loft("solid", "steel", rings, ts, cap_start=True, cap_end=True)
    # blade: long crescent, concave edge
    curve_blade(m, (6.0, 25.2), 0.0, [(8.0, 0.0), (7.0, -50.0), (6.0, -55.0)], 2.2, 0.25, 0.55, 0.18)
    # silk ribbons under the socket
    for sg in (-1, 1):
        m.ribbon((px + sg * 0.4, 21.9, C + sg * 1.35), 9.0, 2.2, sg * 4, z_wave_phase=0.4 * sg)
    return m


def make_staff():
    m = km.Mesh("kla_mace")
    cc = (C, C)
    ph = math.pi / 8
    # rod: octagonal dark iron split by the flange hub
    m.lathe("solid", "iron", [(1.0, -8.5, 0.28), (1.0, 24.5, 0.28)], seg=8, c=cc, phase=ph, amp=0.22)
    rune_dashes(m, cc, 1.0, -7.5, 3.5, period=3.4)
    rune_dashes(m, cc, 1.0, 13.0, 23.5, period=3.4)

    def cap(y_out, sign):
        """Gold lotus sleeve, tip at y_out, growing inward; sign=+1 grows upward (low cap), -1 downward."""
        prof = [(0.01, 0.0, 0.6), (0.8, 0.3, 0.75), (1.5, 1.2, 0.85), (2.2, 2.3, 0.95), (2.5, 3.8, 0.9), (2.5, 5.8, 0.75),
                (2.1, 6.2, 0.55), (2.9, 6.5, 0.9), (2.9, 7.0, 0.7), (1.0, 7.1, 0.4)]
        m.lathe("solid", "gold", [(r, y_out + sign * d, t) for r, d, t in prof], seg=12, c=cc)
        for k in range(8):  # lotus petals around the sleeve shoulder
            a = 2 * math.pi * k / 8
            base = [(C + 2.35 * math.cos(a - 0.3), y_out + sign * 2.6, C + 2.35 * math.sin(a - 0.3)),
                    (C + 2.35 * math.cos(a + 0.3), y_out + sign * 2.6, C + 2.35 * math.sin(a + 0.3)),
                    (C + 2.0 * math.cos(a + 0.2), y_out + sign * 1.4, C + 2.0 * math.sin(a + 0.2)),
                    (C + 2.0 * math.cos(a - 0.2), y_out + sign * 1.4, C + 2.0 * math.sin(a - 0.2))]
            m.pyramid("solid", "gold", base, (C + 2.9 * math.cos(a), y_out + sign * 2.0, C + 2.9 * math.sin(a)), tb=0.75, ta=1.0)
        m.lathe("glow", "ember", [(2.55, y_out + sign * 6.2, 0.7), (2.55, y_out + sign * 6.35, 0.9)], seg=12, c=cc, caps=False)

    cap(-15.8, 1)
    cap(31.8, -1)
    for y in (2.5, 13.0):
        m.lathe("solid", "gold", [(0.95, y, 0.4), (1.5, y + 0.12, 0.85), (1.5, y + 0.45, 0.95), (0.95, y + 0.57, 0.5)],
                seg=8, c=cc, phase=ph, caps=False)
    # flange hub: gold band with four swept steel fins
    m.lathe("solid", "gold", [(1.0, 5.0, 0.4), (1.9, 5.2, 0.8), (1.9, 10.8, 0.9), (1.0, 11.0, 0.5)], seg=8, c=cc, phase=ph)
    for k in range(4):
        a = math.pi / 2 * k
        ux, uz = math.cos(a), math.sin(a)
        vx, vz = -uz, ux
        def pt(r, y, w):
            return (C + ux * r + vx * w, y, C + uz * r + vz * w)
        # fin: root on the hub, sweeping out and up to a point
        base = [pt(1.8, 5.5, 0.35), pt(1.8, 5.5, -0.35), pt(1.8, 10.5, -0.35), pt(1.8, 10.5, 0.35)]
        outer = [pt(3.6, 6.8, 0.0)] * 2 + [pt(3.6, 12.2, 0.0)] * 2
        m.loft("solid", "steel", [base, outer], [[0.55, 0.55, 0.55, 0.55], [1.0, 1.0, 1.0, 1.0]])
    m.gem((C, 8.0, C + 1.95), axis_z=1)
    m.gem((C, 8.0, C - 1.95), axis_z=-1)
    for sg in (-1, 1):
        m.ribbon((C + sg * 2.0, 7.4, C + sg * 0.9), 8.5, 2.2, -sg * 14, z_wave_phase=0.5 * sg)
    return m


def make_knuckle():
    m = km.Mesh("kla_knuckle")
    z0, z1 = 6.9, 9.1
    # finger loops: four rings of gunmetal between top and bottom bars
    for wx in (0.5, 4.5, 8.5, 12.5, 16.5):
        m.box("solid", "iron", (wx - 0.5, 0.0, z0), (wx + 0.5, 3.0, z1), t=(0.5, 0.15, 0.3, 0.28, 0.25, 0.35))
    m.box("solid", "iron", (0.0, -1.0, z0), (17.0, 0.0, z1), t=(0.45, 0.12, 0.3, 0.28, 0.22, 0.35))
    m.box("solid", "iron", (0.0, 3.0, z0), (17.0, 5.0, z1), t=(0.5, 0.15, 0.32, 0.28, 0.25, 0.35))
    for gx in (4.5, 8.5, 12.5):
        m.gem((gx, 4.0, 9.1), size=(0.6, 0.7, 0.3), axis_z=1)
        m.gem((gx, 4.0, 6.9), size=(0.6, 0.7, 0.3), axis_z=-1)
    # gold strike plate with four steel spikes on gold cones
    m.box("solid", "gold", (0.3, 5.0, z0 - 0.3), (16.7, 6.4, z1 + 0.3), t=(0.95, 0.35, 0.75, 0.65, 0.6, 0.7))
    for i in range(4):
        x = 2.5 + 4 * i
        base = [(x - 1.3, 6.4, 7.0), (x + 1.3, 6.4, 7.0), (x + 1.3, 6.4, 9.0), (x - 1.3, 6.4, 9.0)]
        m.pyramid("solid", "gold", base, (x, 7.9, 8.0), tb=0.6, ta=0.9)
        ring = [(x - 0.7, 7.5, 7.4), (x + 0.7, 7.5, 7.4), (x + 0.7, 7.5, 8.6), (x - 0.7, 7.5, 8.6)]
        m.pyramid("solid", "steel", ring, (x, 11.6, 8.0), tb=0.5, ta=1.0)
    # palm bar: leather cylinder with gold caps, struts to the loops
    km.cyl_x(m, "solid", "leather", 2.5, 14.5, -3.8, 8.0, 1.2, seg=10, t=0.5)
    for x in (1.8, 15.2):
        km.cyl_x(m, "solid", "gold", x - 0.7, x + 0.7, -3.8, 8.0, 1.6, seg=10, t=0.8)
    for x in (2.8, 14.2):
        m.box("solid", "iron", (x - 0.7, -2.8, 7.3), (x + 0.7, -1.0, 8.7), t=(0.45, 0.15, 0.3, 0.28, 0.25, 0.35))
    # swept blade fins at both ends
    for sg, x0 in ((-1, 0.3), (1, 16.7)):
        base = [(x0, 5.2, 7.5), (x0, 5.2, 8.5), (x0, 6.8, 8.5), (x0, 6.8, 7.5)]
        m.pyramid("solid", "steel", base, (x0 + sg * 2.8, 10.2, 8.0), tb=0.55, ta=1.0)
    return m


def display_for(m, grip, hand_scale, fp_scale):
    if grip is None:  # knuckle: reuse the hand-tuned display of the cube model
        return L.make_knuckle()[1]
    lo, hi = m.bounds()
    dummy = wk.Model(m.name + "_b")
    dummy.box("b", [max(-16, v) for v in lo], [min(32, v) for v in hi], "steel", "b")
    disp = wk.long_weapon_display(grip, *wk.bounds(dummy), hand_scale=hand_scale, fp_scale=fp_scale)
    wk.fit_long(dummy, disp)
    return disp


def export(m, disp):
    os.makedirs(OUT, exist_ok=True)
    m.write(OUT, m.name + ".png")
    km.build_atlas(RAMPS, CLOTH, os.path.join(OUT, m.name + ".png"))
    js = {"loader": "neoforge:obj", "model": f"{NS}:models/item/{m.name}.obj",
          "textures": {"particle": f"{NS}:item/{m.name}", "tex": f"{NS}:item/{m.name}"},
          "flip_v": True, "automatic_culling": False, "emissive_ambient": True, "shade_quads": True,
          "gui_light": "side", "display": disp}
    json.dump(js, open(os.path.join(OUT, m.name + ".json"), "w", encoding="utf-8"), indent=1)
    srcdir = os.path.join(ROOT, "models", "weapons", "mesh")
    os.makedirs(srcdir, exist_ok=True)
    for ext in (".obj", ".mtl", ".png", ".json"):
        shutil.copy(os.path.join(OUT, m.name + ext), srcdir)
    for sub, ext in (("models/item", ".obj"), ("models/item", ".mtl"), ("models/item", ".json"),
                     ("textures/item", ".png")):
        d = os.path.join(ASSETS, sub)
        os.makedirs(d, exist_ok=True)
        shutil.copy(os.path.join(OUT, m.name + ext), d)


BUILDERS = {"sword": (make_sword, [8, -6, 8], 0.42, 0.3), "scythe": (make_scythe, [2, -6.5, 8], 0.6, 0.36),
            "staff": (make_staff, [8, -1, 8], 0.6, 0.32), "knuckle": (make_knuckle, None, 0.5, 0.42)}

if __name__ == "__main__":
    for key in (sys.argv[1:] or list(BUILDERS)):
        fn, grip, hs, fs = BUILDERS[key]
        mesh = fn()
        export(mesh, display_for(mesh, grip, hs, fs))
        print(key, len(mesh.polys), "polys")
