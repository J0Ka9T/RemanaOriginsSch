"""Kla weapons rebuilt from the user's reference pictures (2026-12-06), plus per-view LOD.

  sword   : black scimitar, silver bevels, red crack, red flames at the root, ornate guard with red cross gem,
            ribbed grip, two ram-horn curls.
  staff   : Ruyi Jingu Bang (mesh name kla_mace): red lacquer rod, gold glyphs, gold dragon-wrapped ends, collars.
  knuckle : bronze four-ring knuckle duster topped by foo-dog heads with red eyes and red flames, curved palm bar.
  scythe  : reused from kla_mesh_red.make_scythe.

Cost (see mesh_budget.py): NeoForge bakes one quad per OBJ face. Each item json is a
`neoforge:separate_transforms` model: the full OBJ mesh only for hand/head views, a flat `neoforge:item_layers`
sprite (rendered here from the mesh) for gui / ground / fixed, which are the views drawn many times per frame.

Usage: python -I tools/kla_ref_weapons.py [sword staff knuckle scythe]
"""
import json
import math
import os
import shutil
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import numpy as np
from PIL import Image, ImageDraw, ImageFont

import kla_mesh as km
import kla_mesh_red as R
import kla_mesh_weapons as W
import mesh_budget as MB
import weapon_kit as wk

C = W.C
hx = wk.ramp
ICON = 32
km.ATLAS = 256          # room for painted faces (glow lines live in the texture, not in geometry); texture size costs no quads
SC_ATLAS = 320                  # scythe atlas: the bigger head needs ~8 px per unit; texture size costs no quads
R_POLE = (288, 24, 32, 232)     # scythe pole, cylindrical (~8 px per unit both ways)

# 2026-12-07 scythe head, bigger and sharper: the old outline (kla_mesh_red.HEAD, shared with the Figura build) is
# remapped, never edited. Length x1.32, belly 1.55x wider, a needle tip (width ~ distance^1.2 from the tip) that
# hooks down, thin honed inner edge. sc_lo/sc_w are the cutting-edge and width curves in the new space.
SC_K, SC_W, SC_HOOK, SC_TIP_LEN = 1.32, 1.55, 2.4, 10.0
_IN_OLD = ([-20.2, -16.9, -12.5, -8.0, -4.45, -2.45], [3.4, 5.25, 6.55, 6.85, 6.15, 4.75])
_OUT_OLD = ([-20.2, -18.4, -15.4, -11.0, -6.5, -2.1, 1.0], [3.4, 5.0, 7.1, 8.75, 8.9, 7.75, 6.25])
SC_XTIP = -2.0 + SC_K * (-20.2 + 2.0)


def _sstep(t):
    t = min(1.0, max(0.0, t))
    return t * t * (3 - 2 * t)


def sc_lo(x):
    xo = -2.0 + (x + 2.0) / SC_K
    hook = -SC_HOOK * min(1.0, max(0.0, (-2.0 - x) / (-2.0 - SC_XTIP))) ** 2.2
    return float(np.interp(xo, *_IN_OLD)) + hook


def sc_w(x):
    xo = -2.0 + (x + 2.0) / SC_K
    w = float(np.interp(xo, *_OUT_OLD) - np.interp(xo, *_IN_OLD))
    wide = 1.0 + (SC_W - 1.0) * _sstep((-2.0 - x) / 6.0)
    return w * wide * min(1.0, max(0.0, (x - SC_XTIP) / SC_TIP_LEN)) ** 1.2


def sc_pt(p):
    """Old head coordinates -> new (blade points only; the socket stays where it was)."""
    x, y = p
    if x > -2.0:
        return (x, y)
    lo, hi = np.interp(x, *_IN_OLD), np.interp(x, *_OUT_OLD)
    d = min(1.0, max(0.0, (y - lo) / max(0.05, hi - lo)))
    x2 = -2.0 + SC_K * (x + 2.0)
    return (x2, sc_lo(x2) + d * sc_w(x2))


HEAD_N = [sc_pt((x, y)) + (c,) for x, y, c in R.HEAD]
_O = R._smooth_outline(HEAD_N, step=0.9)
_lo, _hi = np.min(_O, axis=0), np.max(_O, axis=0)
R_HEAD = (0, 128, int(round((_hi[0] - _lo[0]) * 8.2)), int(round((_hi[1] - _lo[1]) * 8.2)))   # ~8.2 px per unit


# ------------------------------------------------------------------ palettes (one atlas per weapon)
PAL = {
    "sword": {   # crimson toothed cleaver: red blade, black horned guard with silver edges, black wrap
        "steel": hx("#16030a", "#32060e", "#5c0a14", "#8c121e", "#c2222c", "#e8626a", "#f2c4be"),
        "iron": hx("#050505", "#0d0e0e", "#181a1a", "#2a2d2d", "#4a5050", "#8c9696"),
        "gold": hx("#14030a", "#30060c", "#5a0a12", "#8e1220", "#c41c2c", "#f04050"),
        "ember": hx("#5a0508", "#a80c14", "#e81c20", "#ff4c3c", "#ffb8a0"),
        "leather": hx("#030303", "#090909", "#121313", "#1e2020"),
    },
    "staff": {
        "iron": hx("#260806", "#43100b", "#641b13", "#86281c", "#a8402c", "#cc6448"),     # red lacquer
        "gold": hx("#1e1204", "#3e280a", "#664616", "#94702a", "#c49c48", "#ecd08a"),     # antique gold
        "steel": hx("#2a1a06", "#563810", "#86601e", "#b48a32", "#dab454", "#f6de90"),
        "ember": hx("#7a0a10", "#d01018", "#ff2a2a", "#ff6a50", "#ffd0c0"),
        "leather": hx("#1a0604", "#2e0d08", "#46140c", "#5e1c10"),
    },
    "knuckle": {   # polished antique gold over dark bronze: strong value steps so it reads at 0.3 scale
        "gold": hx("#1a1006", "#3c2a0c", "#74541a", "#b08428", "#e0b040", "#fae27e"),
        "iron": hx("#0a0604", "#1a1008", "#2e1e0e", "#47311a", "#664a26", "#8e6c3a"),
        "steel": hx("#1a1006", "#3c2a0c", "#74541a", "#b08428", "#e0b040", "#fae27e"),
        "ember": hx("#7a0a10", "#d01018", "#ff2a2a", "#ff6a50", "#ffd0c0"),
        "leather": hx("#0a0604", "#1a1008", "#2e1e0e", "#47311a"),
    },
}
GLYPHS = (32, 24, 8, 8)      # x, y, cell w, cell h; 5 cells down the atlas
FLAME = (40, 24, 16, 32)     # flame sprite rect


def auv(px, py):
    return (px / km.ATLAS, py / km.ATLAS)


# ------------------------------------------------------------------ atlas extras
def paint_flame(img):
    """Red flame tongue with a dark rim, transparent outside (cutout), into FLAME rect."""
    x0, y0, w, h = FLAME
    rng = np.random.default_rng(7)
    tongues = [(0.5, 1.0, 0.0), (0.26, 0.78, 1.3), (0.76, 0.7, 2.4), (0.38, 0.5, 3.1), (0.64, 0.55, 4.0)]   # centre x, height, phase
    a = np.zeros((h, w))
    for cx, ht, ph in tongues:
        for yy in range(h):
            s = (yy + 0.5) / h                # 0 top .. 1 bottom
            up = 1 - s
            if up > ht:
                continue
            k = up / ht
            half = 0.2 * w * (1 - k) ** 0.9 * (0.7 + 0.3 * s)
            cxx = cx * w + 2.6 * math.sin(5 * k + ph) * k
            for xx in range(w):
                d = abs(xx + 0.5 - cxx)
                if d < half:
                    a[yy, xx] = max(a[yy, xx], 1 - d / max(half, 1e-6) * 0.5 - 0.5 * k)
    for yy in range(h):
        for xx in range(w):
            v = a[yy, xx]
            if v <= 0.12:
                c = (0, 0, 0, 0)
            elif v < 0.25:
                c = (70, 4, 10, 255)
            elif v < 0.5:
                c = (196, 18, 30, 255)
            elif v < 0.8:
                c = (255, 52, 44, 255)
            else:
                c = (255, 120, 96, 255)
            img[y0 + yy, x0 + xx] = c


def paint_glyphs(img, text="如意金箍棒", colour=(240, 200, 96, 255)):
    x0, y0, w, h = GLYPHS
    font = None
    for f in ("simsun.ttc", "msyh.ttc"):
        try:
            font = ImageFont.truetype(os.path.join(r"C:\Windows\Fonts", f), 32)
            break
        except OSError:
            pass
    for i, ch in enumerate(text):
        big = Image.new("L", (32, 32), 0)
        ImageDraw.Draw(big).text((0, -2), ch, font=font, fill=255)
        small = np.array(big.resize((w, h), Image.BOX)) > 60
        for yy in range(h):
            for xx in range(w):
                img[y0 + i * h + yy, x0 + xx] = colour if small[yy, xx] else (0, 0, 0, 0)


def face_painter(ramp_cols, t_of, lines, width=1.0):
    """Paint a plate face: metal colour from a ramp by t_of(p) per texel, then glowing polylines (local coords)."""
    def paint(img, rect, to_px, outline):
        rx, ry, rw, rh = rect
        lo, hi = np.min(outline, axis=0), np.max(outline, axis=0)
        for yy in range(rh):
            for xx in range(rw):
                p = (lo[0] + (xx + 0.5) / rw * (hi[0] - lo[0]), hi[1] - (yy + 0.5) / rh * (hi[1] - lo[1]))
                t = min(1.0, max(0.0, t_of(p)))
                img[ry + yy, rx + xx] = ramp_cols[min(len(ramp_cols) - 1, int(t * len(ramp_cols)))]
        layer = Image.new("RGBA", (rw, rh), (0, 0, 0, 0))
        dr = ImageDraw.Draw(layer)
        for path in lines:
            pts = R._smooth_outline([(x, y, False) for x, y in path], step=0.4, closed=False) + [np.array(path[-1], float)]
            px = [(to_px(q)[0] - rx, to_px(q)[1] - ry) for q in pts]
            dr.line(px, fill=(110, 8, 14, 255), width=int(round(width * 2)) + 1, joint="curve")
            dr.line(px, fill=(255, 44, 40, 255), width=max(1, int(round(width))), joint="curve")
        la = np.array(layer)
        sub = img[ry:ry + rh, rx:rx + rw]
        sub[la[..., 3] > 0] = la[la[..., 3] > 0]
    return paint


def aa_strokes(layer_size, strokes, ss=4, wrap_x=False):
    """Anti-aliased tapered glow strokes. strokes: [(pixel points, w0, w1)], widths in output px.
    Drawn at ss x, rim (dark crimson) under core (red) under a thin hot centre, then downsampled; returns RGBA array."""
    w, h = layer_size
    big = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
    dr = ImageDraw.Draw(big)
    shifts = (-w, 0, w) if wrap_x else (0,)
    for pass_, (col, k) in enumerate((((110, 8, 14, 255), 2.2), ((255, 44, 40, 255), 1.0), ((255, 176, 150, 255), 0.34))):
        for pts, w0, w1 in strokes:
            L = [0.0]
            for a, b in zip(pts[:-1], pts[1:]):
                L.append(L[-1] + math.dist(a, b))
            tot = max(L[-1], 1e-6)
            for i, (a, b) in enumerate(zip(pts[:-1], pts[1:])):
                if wrap_x and abs(b[0] - a[0]) > w / 2:
                    continue
                wd = (w0 + (w1 - w0) * L[i] / tot) * k * ss
                if pass_ == 2 and w0 * k < 0.5:
                    continue
                for sx in shifts:
                    A, B = ((a[0] + sx) * ss, a[1] * ss), ((b[0] + sx) * ss, b[1] * ss)
                    dr.line([A, B], fill=col, width=max(1, int(round(wd))))
                    r = wd / 2
                    dr.ellipse((B[0] - r, B[1] - r, B[0] + r, B[1] + r), fill=col)  # round joints
    return np.array(big.resize((w, h), Image.LANCZOS))


def over(dst, src):
    """Alpha-composite src (RGBA uint8) over an opaque dst region in place."""
    a = src[..., 3:4].astype(np.float32) / 255
    dst[..., :3] = (src[..., :3] * a + dst[..., :3] * (1 - a)).astype(np.uint8)


def face_painter_aa(ramp_cols, t_of, strokes, ss=4):
    """Like face_painter, but strokes are [(local path, w0, w1)] drawn smooth and tapered (widths in rect px)."""
    def paint(img, rect, to_px, outline):
        rx, ry, rw, rh = rect
        lo, hi = np.min(outline, axis=0), np.max(outline, axis=0)
        for yy in range(rh):
            for xx in range(rw):
                p = (lo[0] + (xx + 0.5) / rw * (hi[0] - lo[0]), hi[1] - (yy + 0.5) / rh * (hi[1] - lo[1]))
                t = min(1.0, max(0.0, t_of(p)))
                img[ry + yy, rx + xx] = ramp_cols[min(len(ramp_cols) - 1, int(t * len(ramp_cols)))]
        px = []
        for path, w0, w1 in strokes:
            pts = R._smooth_outline([(x, y, False) for x, y in path], step=0.3, closed=False) + [np.array(path[-1], float)]
            px.append(([(to_px(q)[0] - rx, to_px(q)[1] - ry) for q in pts], w0, w1))
        over(img[ry:ry + rh, rx:rx + rw], aa_strokes((rw, rh), px, ss))
    return paint


# ------------------------------------------------------------------ shape helpers
def plate(m, ctrl, origin, th, bevel, ramp, cap_t, rim=(1.0, 0.3), step=0.9, mat="solid", cap_tex=None):
    """Bevelled plate from a 2D outline (x right, y up, model px): caps at z=+-th(p), knife rim at z=0.
    cap_tex=(rect, paint): caps use the full-bright material with planar UVs into `rect`; paint(img_rect, to_px)
    draws the face there (dark metal + glowing lines cost no extra quads)."""
    ox, oy = origin
    O = R._smooth_outline(ctrl, step=step)
    area = sum(O[i - 1][0] * O[i][1] - O[i][0] * O[i - 1][1] for i in range(len(O)))
    if area < 0:
        O = O[::-1]
    n = len(O)
    I = []
    for i in range(n):
        p0, p1, p2 = O[i - 1], O[i], O[(i + 1) % n]
        e0 = (p1 - p0) / (np.linalg.norm(p1 - p0) + 1e-9)
        e1 = (p2 - p1) / (np.linalg.norm(p2 - p1) + 1e-9)
        nrm = np.array([-e0[1], e0[0]]) + np.array([-e1[1], e1[0]])
        nrm /= np.linalg.norm(nrm) + 1e-9
        I.append(p1 + nrm * bevel(p1))

    def W3(p, z):
        return (ox + p[0], oy + p[1], C + z)

    cap_uv = lambda q: km.ramp_uv(ramp, cap_t(q))
    cap_mat = mat
    if cap_tex:
        rect, paint = cap_tex
        lo, hi = np.min(O, axis=0), np.max(O, axis=0)
        rx, ry, rw, rh = rect

        def to_px(q):
            return (rx + (q[0] - lo[0]) / (hi[0] - lo[0]) * rw, ry + (hi[1] - q[1]) / (hi[1] - lo[1]) * rh)
        cap_uv = lambda q: auv(*to_px(q))
        cap_mat = "glow"
        m.paints.append(lambda img: paint(img, rect, to_px, O))
    for i, j, k in R._earclip(O):
        tri = [I[i], I[j], I[k]]
        for sg in (1, -1):
            m.poly(cap_mat, [W3(q, sg * th(q)) for q in tri], [cap_uv(q) for q in tri],
                   ref=W3(np.mean(tri, axis=0), 0.0))
    rim_t = rim if callable(rim) else (lambda p: rim)
    for i in range(n):
        j = (i + 1) % n
        hi_ = [rim_t(O[i])[0], rim_t(O[j])[0]]
        t_in = rim_t(O[i])[1]
        for sg in (1, -1):
            P4 = [W3(O[i], 0.0), W3(O[j], 0.0), W3(I[j], sg * th(I[j])), W3(I[i], sg * th(I[i]))]
            ref = W3((I[i] + I[j]) / 2 * 2 - (O[i] + O[j]) / 2, 0.0)
            m.poly(mat, P4, [km.ramp_uv(ramp, t) for t in (hi_[0], hi_[1], t_in, t_in)], ref=ref)
    return W3


def veins(m, W3, th, paths, width=0.075, t=0.5, lift=0.12, step=0.6):
    for path in paths:
        pts = R._smooth_outline([(x, y, False) for x, y in path], step=step, closed=False) + [np.array(path[-1], float)]
        for a_, b_ in zip(pts[:-1], pts[1:]):
            d = b_ - a_
            L_ = np.linalg.norm(d)
            if L_ < 1e-6:
                continue
            nn = np.array([-d[1], d[0]]) / L_ * width
            for sg in (1, -1):
                q = [a_ - nn, a_ + nn, b_ + nn, b_ - nn]
                m.poly("glow", [W3(v, sg * (th(v) + lift)) for v in q], [km.ramp_uv("ember", t)] * 4, both=True)


def tube(m, ramp, pts, radii, seg=6, t=0.55, amp=0.3, cap=True):
    """Tube through 3D points with per-point radius (parallel-transport frames); last radius ~0 = point."""
    pts = [np.array(p, float) for p in pts]
    tan = []
    for i in range(len(pts)):
        d = pts[min(i + 1, len(pts) - 1)] - pts[max(i - 1, 0)]
        tan.append(d / (np.linalg.norm(d) + 1e-9))
    up = np.array([0, 0, 1.0]) if abs(tan[0][2]) < 0.9 else np.array([1.0, 0, 0])
    nrm = np.cross(tan[0], up)
    nrm /= np.linalg.norm(nrm)
    rings, ts = [], []
    for i, (p, tg) in enumerate(zip(pts, tan)):
        nrm = nrm - tg * np.dot(nrm, tg)
        nrm /= np.linalg.norm(nrm) + 1e-9
        bi = np.cross(tg, nrm)
        r = radii[i]
        ring, tt = [], []
        for s in range(seg):
            a = 2 * math.pi * s / seg
            ring.append(tuple(p + r * (math.cos(a) * nrm + math.sin(a) * bi)))
            light = math.cos(a) * nrm[1] + math.sin(a) * bi[1] + 0.5 * (math.cos(a) * nrm[2] + math.sin(a) * bi[2])
            tt.append(min(1.0, max(0.0, t + amp * light)))
        rings.append(ring)
        ts.append(tt)
    m.loft("solid", ramp, rings, ts, cap_start=cap and radii[0] > 0.05, cap_end=cap and radii[-1] > 0.05)


def flame_card(m, base, w, h, ang=0.0, yaw=0.0):
    """Upright double-sided flame sprite quad: base=(x,y,z) bottom centre, leaning `ang` deg, rotated `yaw` about y."""
    x0, y0, fw, fh = FLAME
    a, yw = math.radians(ang), math.radians(yaw)
    up = np.array([-math.sin(a), math.cos(a), 0.0])
    side = np.array([math.cos(a) * math.cos(yw), math.sin(a), math.cos(a) * math.sin(yw)])
    b = np.array(base, float)
    P = [b - side * w / 2, b + side * w / 2, b + side * w / 2 + up * h, b - side * w / 2 + up * h]
    UV = [auv(x0 + 0.01, y0 + fh - 0.01), auv(x0 + fw - 0.01, y0 + fh - 0.01), auv(x0 + fw - 0.01, y0 + 0.01), auv(x0 + 0.01, y0 + 0.01)]
    m.poly("glow", P, UV, both=True)


# ------------------------------------------------------------------ sword (crimson toothed cleaver, from the user's picture)
# 2026-12-07: traced from the picture on gridded crops (image px, y down). S = model units per picture px.
SW_S, SW_Y0, SW_CX = 0.07, 3.0, 180.0


def sw(px, py):
    """Picture px -> model units (x relative to the centre line, y up; blade root at SW_Y0)."""
    return ((px - SW_CX) * SW_S, (480.0 - py) * SW_S + SW_Y0)


def _sw_pts(lst):
    return [sw(x, y) + ((c == "T"),) for x, y, c in lst]


# left edge bottom -> tip, then right edge tip -> root; "T" = sharp tooth tip or corner
_BLADE_L = [(160, 492, "T"), (151, 478, 0), (139, 464, 0), (126, 455, 0), (117, 449, "T"), (121, 440, 0), (129, 428, 0),
            (137, 414, 0), (143, 404, 0), (140, 398, "T"), (144, 390, 0), (145, 370, 0), (144, 330, 0), (144, 290, 0),
            (141, 272, 0), (139, 265, "T"), (143, 258, 0), (142, 245, 0), (141, 236, 0), (135, 229, 0), (127, 222, "T"),
            (136, 214, 0), (142, 205, 0), (141, 199, 0), (130, 194, "T"), (140, 186, 0), (146, 174, 0), (144, 158, 0),
            (138, 146, 0), (130, 137, "T"), (137, 122, 0), (152, 105, 0), (172, 82, 0), (198, 55, 0), (225, 34, 0),
            (260, 18, 0), (292, 12, "T")]
_BLADE_R = [(262, 22, 0), (238, 38, 0), (222, 60, 0), (212, 90, 0), (207, 118, 0), (207, 148, 0), (212, 170, 0),
            (222, 188, 0), (233, 206, "T"), (224, 212, 0), (217, 226, 0), (219, 238, 0), (223, 246, "T"), (212, 253, 0),
            (206, 266, 0), (205, 300, 0), (208, 340, 0), (214, 380, 0), (218, 400, 0), (226, 413, "T"), (218, 420, 0),
            (217, 432, 0), (221, 446, 0), (222, 452, "T"), (212, 470, 0), (204, 484, 0), (202, 492, "T")]
BLADE_CTRL = _sw_pts(_BLADE_L + _BLADE_R)
# centre line (picture y -> x) and half width, for the face shading and the ridge
_CL_Y = [12, 25, 40, 60, 80, 100, 120, 150, 200, 300, 400, 480]
_CL_X = [292, 265, 238, 215, 200, 193, 185, 180, 179, 178, 179, 181]
_HW_X = [0, 10, 22, 32, 36, 36, 38, 37, 36, 36, 34, 22]
_BO = R._smooth_outline(BLADE_CTRL, step=1.5)
_blo, _bhi = np.min(_BO, axis=0), np.max(_BO, axis=0)
SW_PX = 7.5                                                  # texture px per model unit on the blade face
R_BLADE = (64, 24, int(round((_bhi[0] - _blo[0]) * SW_PX)), int(round((_bhi[1] - _blo[1]) * SW_PX)))


def _cl(y):
    """(centre x, half width) in model units at model height y."""
    py = 480.0 - (y - SW_Y0) / SW_S
    return ((np.interp(py, _CL_Y, _CL_X) - SW_CX) * SW_S, np.interp(py, _CL_Y, _HW_X) * SW_S)


def _noise(x, y):
    return 0.5 + 0.22 * math.sin(2.7 * x + 1.3 * math.sin(1.9 * y)) + 0.16 * math.sin(5.3 * x + 3.1 * y) \
        + 0.12 * math.sin(9.1 * y + 2.0 * x)


def thin(ctrl):
    """Far tier: keep every corner, drop every second smooth control point."""
    if not FAR:
        return ctrl
    out, k = [], 0
    for p in ctrl:
        if p[2]:
            out.append(p)
        else:
            k += 1
            if k % 2:
                out.append(p)
    return out


def make_sword():
    m = km.Mesh("kla_sword")
    o = (C, 0.0)
    ymax = sw(0, 12)[1]
    th_b = lambda p: max(0.14, 0.5 - 0.34 * max(0.0, p[1] - SW_Y0) / (ymax - SW_Y0))

    def bev_b(p):  # honed right edge wide, dark spine side narrower, both thinning to the tip
        cx_, _ = _cl(p[1])
        base = 0.95 if p[0] > cx_ else 0.6
        return base * min(1.0, max(0.3, (ymax - p[1]) / 6.0))

    def t_face(p):  # left (spine) half pale and scuffed, right half deep crimson, dark centre trough
        cx_, hw = _cl(p[1])
        u = (p[0] - cx_) / max(0.3, hw)
        n = _noise(p[0], p[1])
        if u < -0.78:   # spine band: worn crimson with sparse pale scuffs
            return 0.9 if n > 0.86 and _noise(p[1], p[0]) > 0.5 else 0.36 + 0.26 * n
        if u < -0.1:
            return 0.22 + 0.3 * n * (0.65 - 0.4 * u)
        if u < 0.1:
            return 0.08 + 0.1 * n
        return 0.1 + 0.22 * n - 0.08 * max(0.0, u - 0.7)
    # thin red lines parallel to the centre, plus short cracks leaving it (all painted into the face)
    cl_pt = lambda y, du: (_cl(y)[0] + du * _cl(y)[1], y)
    ys_ = np.linspace(SW_Y0 + 1.5, ymax - 5.5, 30)
    strokes = [([cl_pt(y, -0.34) for y in ys_], 1.1, 0.4), ([cl_pt(y, 0.4) for y in ys_], 1.1, 0.4)]
    for k, y in enumerate(np.arange(SW_Y0 + 4.0, ymax - 7.0, 3.1)):
        s_ = -1 if k % 2 else 1
        strokes.append(([cl_pt(y, 0.1 * s_), cl_pt(y + 0.9, 0.45 * s_), cl_pt(y + 1.3, 0.7 * s_), cl_pt(y + 2.2, 0.8 * s_)], 1.0, 0.3))
    face = face_painter_aa(PAL["sword"]["steel"], t_face, strokes)
    plate(m, thin(BLADE_CTRL), o, th_b, bev_b, "steel", cap_t=lambda p: 0.3, rim=lambda p: (0.95, 0.5) if p[0] < _cl(p[1])[0] else (0.7, 0.3),
          cap_tex=(R_BLADE, face), step=1.5)
    # glowing ridge down the middle of both faces (real relief, not a decal), thinning to the ends
    rp = [(181, 468), (179, 400), (178, 330), (178, 260), (178, 200), (179, 150), (185, 120), (193, 100), (200, 80),
          (215, 62), (238, 42), (258, 29)]
    spts = R._smooth_outline([sw(x, y) + (False,) for x, y in rp], step=8.0 if FAR else 4.0, closed=False)
    spts = [np.array(q, float) for q in spts] + [np.array(sw(*rp[-1]), float)]
    n_ = len(spts)
    for sg in (1, -1):
        rings, ts = [], []
        for i, q in enumerate(spts):
            d = spts[min(i + 1, n_ - 1)] - spts[max(i - 1, 0)]
            d /= np.linalg.norm(d) + 1e-9
            nn = np.array([-d[1], d[0]])
            f = min(1.0, i / 2.0, (n_ - 1 - i) / 2.5)           # taper in and out
            h0 = th_b(q) - 0.03
            wd = 0.3 * f + 0.03
            c = np.array([C + q[0], q[1], C + sg * h0])
            rings.append([c + np.array([nn[0], nn[1], 0.0]) * wd, c + np.array([0, 0, sg * (0.16 * f + 0.01)]),
                          c - np.array([nn[0], nn[1], 0.0]) * wd])
            ts.append([0.45, 0.8, 0.45])
        m.loft("glow", "ember", rings, ts, closed=False)

    # guard: black winged crescent, horns rising on both sides, shoulder prongs flanking the blade root
    def gp(px, py):
        return ((px) * SW_S, (480.0 - py) * SW_S + SW_Y0)
    half = [(0, 497, 0), (20, 497, 0), (27, 488, 0), (34, 470, "T"), (40, 490, 0), (46, 512, 0), (50, 530, 0), (66, 548, 0),
            (92, 548, 0), (108, 532, 0), (110, 508, 0), (98, 482, "T"), (110, 494, 0), (124, 514, 0), (130, 540, 0), (124, 564, 0),
            (108, 590, "T"), (82, 580, 0), (56, 568, 0), (36, 578, 0), (18, 590, 0), (0, 600, "T")]
    right = [gp(x, y) + (c == "T",) for x, y, c in half]
    left = [gp(-x, y) + (c == "T",) for x, y, c in half[1:-1]][::-1]
    guard = thin(right + left)
    th_g = lambda p: 0.9
    Wg = plate(m, guard, o, th_g, lambda p: 0.34, "iron", cap_t=lambda p: 0.2 + 0.05 * abs(p[0]) / 3.0, rim=(0.85, 0.3), step=1.5)
    # red teardrop gem on both faces
    gem = [(0, 488, "T"), (10, 500, 0), (17, 520, 0), (18, 538, 0), (10, 552, 0), (0, 558, 0), (-10, 552, 0), (-18, 538, 0),
           (-17, 520, 0), (-10, 500, 0)]
    gem_o = [gp(x * 1.25, 523 + (y - 523) * 1.25) + (c == "T",) for x, y, c in gem]
    plate(m, gem_o, o, lambda p: 1.4, lambda p: 0.5, "ember", cap_t=lambda p: 0.55 + 0.3 * (p[1] + 0.3) / 2.4 - 0.15 * p[0] / 1.2,
          rim=(0.4, 0.55), step=1.0, mat="glow")
    # wrapped grip (alternating ribs read as the binding), collar and claw pommel
    prof = []
    y = -4.7
    k = 0
    while y > -15.2:
        swell = 1.0 + 0.06 * math.sin((y + 4.7) / 10.5 * math.pi)
        prof.append(((1.32 if k % 2 else 1.14) * swell, y, 0.35 if k % 2 else 0.6))
        y -= 0.75 * (2 if FAR else 1)
        k += 1
    m.lathe("solid", "leather", prof, seg=6, c=(C, C), amp=0.35)
    m.lathe("solid", "iron", [(1.5, -15.0, 0.55), (1.7, -15.3, 0.8), (1.5, -15.9, 0.6), (0.9, -16.3, 0.4)], seg=6, c=(C, C))
    pom = [(0, 815, "T"), (9, 794, 0), (22, 782, 0), (34, 768, 0), (43, 744, "T"), (33, 756, 0), (22, 758, 0), (14, 747, 0), (0, 745, 0)]
    pr = [gp(x, y) + (c == "T",) for x, y, c in pom]
    pl = [gp(-x, y) + (c == "T",) for x, y, c in pom[1:-1]][::-1]
    plate(m, thin(pr + pl), o, lambda p: 0.9, lambda p: 0.3, "iron", cap_t=lambda p: 0.2, rim=(0.8, 0.3), step=1.3)
    return m


# ------------------------------------------------------------------ staff (Ruyi Jingu Bang)
def make_staff():
    m = km.Mesh("kla_mace")
    cc = (C, C)
    y_lo, y_hi = -16.0, 32.0
    m.lathe("solid", "iron", [(0.78, -6.0, 0.45), (0.78, 22.0, 0.45)], seg=8, c=cc, phase=math.pi / 8, amp=0.32)
    # gold glyphs down both faces
    gx, gy, gw, gh = GLYPHS
    for sg in (1, -1):
        for i in range(5):
            yb = 14.4 - i * 2.6
            z = C + sg * 0.8
            P = [(C - 0.75 * sg, yb, z), (C + 0.75 * sg, yb, z), (C + 0.75 * sg, yb + 1.5, z), (C - 0.75 * sg, yb + 1.5, z)]
            UV = [auv(gx + 0.01, gy + (i + 1) * gh - 0.01), auv(gx + gw - 0.01, gy + (i + 1) * gh - 0.01),
                  auv(gx + gw - 0.01, gy + i * gh + 0.01), auv(gx + 0.01, gy + i * gh + 0.01)]
            m.poly("solid", P, UV, ref=(C, yb + 0.5, C))
    for end, sgn in ((y_lo, 1), (y_hi, -1)):
        def Y(d):
            return end + sgn * d
        prof = [(0.01, Y(0.0), 0.55), (1.25, Y(0.0), 0.65), (1.45, Y(0.3), 0.85), (1.45, Y(0.9), 0.7), (1.15, Y(1.1), 0.35),
                (1.15, Y(9.2), 0.35), (1.45, Y(9.4), 0.8), (1.45, Y(9.9), 0.65), (0.95, Y(10.1), 0.4)]
        if sgn < 0:
            prof = prof[::-1]
        m.lathe("solid", "gold", prof, seg=8, c=cc, phase=math.pi / 8)
        # lotus collar flaring onto the rod
        cup = [(1.2, Y(10.1), 0.6), (1.5, Y(10.5), 0.95), (1.0, Y(11.1), 0.7), (0.82, Y(11.4), 0.5)]
        m.lathe("solid", "gold", cup if sgn > 0 else cup[::-1], seg=8, c=cc, phase=math.pi / 8, caps=False)
        for k in range(8):
            a = 2 * math.pi * k / 8
            ca, sa = math.cos(a), math.sin(a)
            base = [(C + 1.15 * math.cos(a - 0.3), Y(10.2), C + 1.15 * math.sin(a - 0.3)),
                    (C + 1.15 * math.cos(a + 0.3), Y(10.2), C + 1.15 * math.sin(a + 0.3)),
                    (C + 0.9 * ca, Y(10.2) - sgn * 0.5, C + 0.9 * sa)]
            m.pyramid("solid", "gold", base, (C + 1.7 * ca, Y(11.2), C + 1.7 * sa), tb=0.7, ta=1.0)
        m.lathe("solid", "gold", [(0.78, Y(12.6), 0.5), (1.0, Y(12.75), 0.9), (1.0, Y(13.15), 0.85), (0.78, Y(13.3), 0.5)],
                seg=8, c=cc, phase=math.pi / 8, caps=False)
        # dragon coiled round the end: helix body (ridged), head near the collar facing the rod
        P3, RR = [], []
        turns, n = 2.2, 26
        for i in range(n + 1):
            f = i / n
            a = 2 * math.pi * turns * f + (0 if sgn > 0 else math.pi)
            P3.append((C + 1.5 * math.cos(a), Y(1.4 + 7.4 * f), C + 1.5 * math.sin(a)))
            RR.append((0.3 + 0.5 * f) * (1.15 if i % 2 else 0.88))
        tube(m, "gold", P3, RR, seg=6, t=0.5, amp=0.4, cap=False)
        for i in range(2, n, 2):   # dorsal fins along the coil
            p0, p1 = np.array(P3[i]), np.array(P3[i + 1])
            radial = p0 - np.array([C, p0[1], C])
            radial /= np.linalg.norm(radial)
            d = (p1 - p0) / (np.linalg.norm(p1 - p0) + 1e-9)
            w = np.cross(d, radial) * 0.2
            r0 = RR[i]
            m.pyramid("solid", "gold", [tuple(p0 + radial * r0 * 0.8 - w), tuple(p0 + radial * r0 * 0.8 + w), tuple(p1 + radial * r0 * 0.8)],
                      tuple(p0 + radial * (r0 + 0.55) - d * 0.3), tb=0.6, ta=0.95)
        hd = np.array(P3[-1])
        fwd = np.array([0, sgn * 1.0, 0])
        out = (hd - np.array([C, hd[1], C]))
        out /= np.linalg.norm(out)
        snout = hd + fwd * 1.9 + out * 0.3
        side = np.cross(fwd, out)
        base = [hd - side * 0.8 - out * 0.4, hd + side * 0.8 - out * 0.4, hd + side * 0.8 + out * 0.9, hd - side * 0.8 + out * 0.9]
        m.pyramid("solid", "gold", [tuple(b) for b in base], tuple(snout), tb=0.65, ta=0.95)
        for s2 in (1, -1):   # horns sweeping back
            m.pyramid("solid", "gold", [tuple(hd + side * s2 * 0.3 + out * 0.4), tuple(hd + side * s2 * 0.6 + out * 0.4),
                                        tuple(hd + side * s2 * 0.45 + out * 0.7)], tuple(hd - fwd * 1.1 + out * 1.0 + side * s2 * 0.5), tb=0.7, ta=1.0)
            R.sphere(m, "glow", "ember", tuple(hd + fwd * 0.5 + side * s2 * 0.42 + out * 0.35), 0.13, t=0.6)
    return m


# ------------------------------------------------------------------ knuckle (foo-dog duster)
def foo_head(m, cx, cy, z0, z1):
    """Low-poly guardian lion head sitting on a ring: skull, snout, brow, ears, mane spikes, red eyes, flames."""
    zc = (z0 + z1) / 2
    m.box("solid", "gold", (cx - 1.5, cy, z0 - 0.4), (cx + 1.5, cy + 2.6, z1 + 0.2), t=(0.85, 0.3, 0.7, 0.45, 0.55, 0.6))
    m.box("solid", "gold", (cx - 1.0, cy + 0.2, z1 + 0.2), (cx + 1.0, cy + 1.5, z1 + 1.3), t=(0.9, 0.35, 0.8, 0.5, 0.6, 0.65))
    m.box("solid", "iron", (cx - 0.8, cy + 0.15, z1 + 1.3), (cx + 0.8, cy + 0.65, z1 + 1.4), t=(0.2,) * 6)   # mouth
    m.box("solid", "gold", (cx - 1.4, cy + 1.9, z1 + 0.2), (cx + 1.4, cy + 2.4, z1 + 0.7), t=(0.95, 0.4, 0.85, 0.5, 0.6, 0.6))
    for s in (1, -1):
        R.sphere(m, "glow", "ember", (cx + s * 0.62, cy + 1.75, z1 + 0.42), 0.24, t=0.62)
        m.pyramid("solid", "gold", [(cx + s * 1.5, cy + 2.2, z0), (cx + s * 1.5, cy + 2.2, zc), (cx + s * 0.9, cy + 2.6, zc)],
                  (cx + s * 1.9, cy + 3.4, zc - 0.3), tb=0.6, ta=0.95)
        m.pyramid("solid", "gold", [(cx + s * 1.0, cy + 0.0, z1 + 1.2), (cx + s * 0.4, cy + 0.0, z1 + 1.2), (cx + s * 0.7, cy + 0.6, z1 + 1.3)],
                  (cx + s * 0.75, cy - 0.5, z1 + 1.35), tb=0.9, ta=1.0)    # fangs
    for k in range(3):   # mane spikes behind and above
        a = math.radians(45 + 45 * k)
        base = [(cx + 1.3 * math.cos(a) - 0.4, cy + 1.3 + 1.3 * math.sin(a), z0 - 0.4),
                (cx + 1.3 * math.cos(a) + 0.4, cy + 1.3 + 1.3 * math.sin(a), z0 - 0.4),
                (cx + 1.3 * math.cos(a), cy + 1.3 + 1.3 * math.sin(a), z0 + 0.8)]
        m.pyramid("solid", "iron", base, (cx + 2.4 * math.cos(a), cy + 1.3 + 2.4 * math.sin(a), z0 - 0.1), tb=0.5, ta=0.8)


def band(m, ramp, c, R_, th, d, seg=10, t=0.6):
    """Ring round z at c: radial thickness th, half depth d, bevelled section (6 points), brighter on the outside."""
    ri, ro = R_ - th / 2, R_ + th / 2
    sec = [(ri, -d * 0.6, 0.35), (ri, d * 0.6, 0.35), (R_, d, 0.95), (ro, d * 0.6, 0.75), (ro, -d * 0.6, 0.55), (R_, -d, 0.8)]
    rings, ts = [], []
    for i in range(seg + 1):
        a = 2 * math.pi * (i % seg) / seg
        ring, tt = [], []
        for rr, h, tv in sec:
            ring.append((c[0] + rr * math.cos(a), c[1] + rr * math.sin(a), c[2] + h))
            tt.append(min(1.0, max(0.0, tv + 0.2 * math.cos(a - 2.3) * (0.5 if tv < 0.5 else 1.0))))
        rings.append(ring)
        ts.append(tt)
    m.loft("solid", ramp, rings, ts)


def make_knuckle():
    m = km.Mesh("kla_knuckle")
    z0, z1 = 7.0, 9.0
    xs = (2.5, 6.4, 10.3, 14.2)
    for x in xs:   # finger rings: wide bevelled bands (2.5 deep) so the row reads as one solid duster
        band(m, "gold", (x, 1.9, C), 1.45, 0.85, 1.25, seg=6 if FAR else 8)
    # palm bar: curved under the rings, joined at both ends, little curl at the right end
    bar = [(0.7, 1.4), (1.0, -0.4), (3.4, -1.2), (8.4, -1.55), (13.2, -1.2), (15.6, -0.6), (16.9, 0.4), (17.8, -0.5), (17.4, -1.5), (16.5, -1.3)]
    tube(m, "gold", [(x, y, C) for x, y in bar], [0.75, 0.85, 0.95, 1.0, 0.95, 0.85, 0.7, 0.55, 0.4, 0.25], seg=6, t=0.55, amp=0.35)
    for x in xs:
        foo_head(m, x, 3.3, z0, z1)
    return m


# ------------------------------------------------------------------ scythe, textured (vines live in the texture)
def make_scythe():
    """Same shape as kla_mesh_red.make_scythe; pole vines and head veins are painted into full-bright faces."""
    m = km.Mesh("kla_scythe")
    px, y0, y1 = 2.0, -11.6, 24.0
    cx = lambda y: px + 1.2 * (y - y0) / (y1 - y0) + 0.9 * math.sin(2 * math.pi * (y - y0) / (y1 - y0))

    def rad(y):
        r = 0.62 - 0.05 * math.sin(math.pi * (y - y0) / (y1 - y0))
        return r + (0.55 * ((y - 21.0) / 3.0) ** 2 if y > 21.0 else 0.0)
    iron = R.BLACK_RAMPS["iron"]
    rx, ry, rw, rh = R_POLE
    seg, dy = (5, 4) if FAR else (8, 2)
    ys = [y0 + dy * k for k in range(int((y1 - y0) / dy) + 1)] + [y1]
    ring = lambda y: [(C + cx(y) - px + rad(y) * math.cos(2 * math.pi * j / seg + math.pi / 8), y,
                       C + rad(y) * math.sin(2 * math.pi * j / seg + math.pi / 8)) for j in range(seg)]
    uvv = lambda y: ry + (y1 - y) / (y1 - y0) * rh
    for a_, b_ in zip(ys[:-1], ys[1:]):
        ra, rb = ring(a_), ring(b_)
        for j in range(seg):
            k = j + 1
            u0, u1 = rx + j / seg * rw, rx + k / seg * rw
            P4 = [ra[j], ra[k % seg], rb[k % seg], rb[j]]
            m.poly("glow", P4, [auv(u0, uvv(a_)), auv(u1, uvv(a_)), auv(u1, uvv(b_)), auv(u0, uvv(b_))],
                   ref=(C + cx((a_ + b_) / 2) - px, (a_ + b_) / 2, C))
    top = ring(y1)
    m.poly("solid", top, [km.ramp_uv("iron", 0.4)] * seg, ref=(C + cx(y1) - px, y1 - 1, C))

    def paint_pole(img):
        for yy in range(rh):
            for xx in range(rw):
                a = 2 * math.pi * (xx + 0.5) / rw + math.pi / 8
                t = 0.28 + 0.22 * math.cos(a - 0.9)
                img[ry + yy, rx + xx] = iron[min(len(iron) - 1, int(t * len(iron)))]
        strokes = []
        for k in range(2):  # two vines twisting up the pole, thin at the butt, thicker where they reach the head
            pts = []
            for i in range(0, 400):
                y = y0 + 1.0 + (22.5 - y0 - 1.0) * i / 399
                a = 0.55 * y + 1.3 * math.sin(0.43 * y + 1.7 * k) + k * math.pi - math.pi / 8
                pts.append(((a / (2 * math.pi)) % 1.0 * rw, (y1 - y) / (y1 - y0) * rh))
            strokes.append((pts, 0.9, 2.0))
        over(img[ry:ry + rh, rx:rx + rw], aa_strokes((rw, rh), strokes, wrap_x=True))
    m.paints.append(paint_pole)
    m.lathe("solid", "gold", [(0.6, y0 + 0.2, 0.4), (0.9, y0 - 0.2, 0.7), (0.9, y0 - 0.6, 0.6), (0.55, y0 - 0.8, 0.4)],
            seg=8, c=(C, C), phase=math.pi / 8, caps=False)
    m.lathe("solid", "iron", [(0.55, y0 - 0.8, 0.3), (0.38, y0 - 2.4, 0.45), (0.01, y0 - 4.4, 0.9)], seg=8, c=(C, C), phase=math.pi / 8)

    def th(p):
        x = p[0]
        if x > -1.5:
            return 0.6
        return 0.6 - 0.15 * min(1.0, (-1.5 - x) / 1.5) - 0.38 * min(1.0, (-1.5 - x) / (-1.5 - SC_XTIP))

    # the cutting edge is the inner (concave) curve: wide honed bevel, silver; the outer curve is a dark spine
    def across(p):  # 0 at the cutting edge .. 1 at the spine; None off the blade
        if p[0] > -2.0:
            return None
        return min(1.0, max(0.0, (p[1] - sc_lo(p[0])) / max(0.05, sc_w(p[0]))))

    def bev(p):  # edge wedge as wide as the blade allows, so the point and edge read as ground steel
        d = across(p)
        w = max(0.05, sc_w(p[0])) if d is not None else 1.0
        return min(1.3 if d is not None and d < 0.5 else 0.26 if d is not None else 0.38, 0.42 * w)

    def face_t(p):
        d = across(p)
        if d is None:
            return 0.12 + 0.6 * (p[1] + 2.1) / 11.0
        return 0.95 if d < 0.2 else 0.66 if d < 0.3 else 0.14 + 0.22 * d
    steel = R.BLACK_RAMPS["steel"]
    # one main vein from the socket out along the middle of the blade toward the tip, thinning as it goes; a few
    # branches reach back toward the spine (never across the honed edge)
    mid = lambda x, d: (x, sc_lo(x) + d * sc_w(x))
    blade = [mid(x, 0.52 + 0.06 * math.sin(0.7 * x)) for x in np.linspace(-3.0, -23.5, 34)]
    V = [[sc_pt(q) for q in path] for path in R.HEAD_VINES]
    strokes = [(V[0][:7] + blade, 2.8, 0.5)]
    for xb in (-7.0, -11.5, -16.0, -20.0):
        a = mid(xb, 0.52 + 0.06 * math.sin(0.7 * xb))
        strokes.append(([a, mid(xb - 1.2, 0.72), mid(xb - 2.6, 0.88)], 1.6, 0.5))
    strokes += [(V[i], 1.8, 0.8) for i in (1, 4, 5, 6)]
    face = face_painter_aa(steel, face_t, strokes)

    def rim(p):
        d = across(p)
        if d is None:
            return (0.82, 0.3)
        return (1.0, 0.85) if d < 0.5 else (0.42, 0.22)
    plate(m, HEAD_N, (C + cx(y1) - px, y1), th, bev, "steel", cap_t=lambda p: 0.3, rim=rim, cap_tex=(R_HEAD, face),
          step=1.15)
    return m


# ------------------------------------------------------------------ icon (flat sprite for gui/ground/fixed)
def render_icon(mesh, atlas, angle_deg, out_png, size=ICON, ss=4):
    """Rasterise the mesh front view (z toward viewer), rotated about z, into a size x size RGBA sprite."""
    A = np.asarray(atlas, np.float32)
    rot = math.radians(angle_deg)
    cr, sr = math.cos(rot), math.sin(rot)
    tris = []
    for mat, P, UV in mesh.polys:
        P = np.array(P, float)
        for i in range(1, len(P) - 1):
            tris.append((mat, P[[0, i, i + 1]], [UV[0], UV[i], UV[i + 1]]))
    allp = np.array([p for _, P, _ in tris for p in P])
    xy = np.stack([allp[:, 0] * cr - allp[:, 1] * sr, allp[:, 0] * sr + allp[:, 1] * cr], 1)
    lo, hi = xy.min(0), xy.max(0)
    S = size * ss
    scale = (S - 2 * ss) / max(hi - lo)
    off = (S - (hi - lo) * scale) / 2
    col = np.zeros((S, S, 3), np.float32)
    zb = np.full((S, S), -1e9, np.float32)
    light = np.array([-0.45, 0.6, 0.66])
    light /= np.linalg.norm(light)
    for mat, P, UV in tris:
        n = np.cross(P[1] - P[0], P[2] - P[0])
        if np.linalg.norm(n) < 1e-12 or n[2] <= 0:      # back faces / edge-on
            continue
        n /= np.linalg.norm(n)
        q = np.stack([P[:, 0] * cr - P[:, 1] * sr, P[:, 0] * sr + P[:, 1] * cr], 1)
        q = (q - lo) * scale + off
        q[:, 1] = S - q[:, 1]
        x0, y0 = np.floor(q.min(0)).astype(int)
        x1, y1 = np.ceil(q.max(0)).astype(int)
        x0, y0, x1, y1 = max(x0, 0), max(y0, 0), min(x1, S - 1), min(y1, S - 1)
        if x1 < x0 or y1 < y0:
            continue
        gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
        (ax, ay), (bx, by), (cx_, cy_) = q
        den = (by - cy_) * (ax - cx_) + (cx_ - bx) * (ay - cy_)
        if abs(den) < 1e-12:
            continue
        w0 = ((by - cy_) * (gx - cx_) + (cx_ - bx) * (gy - cy_)) / den
        w1 = ((cy_ - ay) * (gx - cx_) + (ax - cx_) * (gy - cy_)) / den
        w2 = 1 - w0 - w1
        inside = (w0 >= 0) & (w1 >= 0) & (w2 >= 0)
        if not inside.any():
            continue
        z = w0 * P[0, 2] + w1 * P[1, 2] + w2 * P[2, 2]
        uv = np.array(UV)
        u = w0 * uv[0, 0] + w1 * uv[1, 0] + w2 * uv[2, 0]
        v = w0 * uv[0, 1] + w1 * uv[1, 1] + w2 * uv[2, 1]
        tx = np.clip((u * km.ATLAS).astype(int), 0, km.ATLAS - 1)
        ty = np.clip((v * km.ATLAS).astype(int), 0, km.ATLAS - 1)
        tex = A[ty, tx]
        ok = inside & (tex[..., 3] > 127) & (z > zb[y0:y1 + 1, x0:x1 + 1])
        shade = 1.0 if mat == "glow" else 0.72 + 0.45 * max(0.0, float(np.dot(n, light)))
        sub = col[y0:y1 + 1, x0:x1 + 1]
        sub[ok] = tex[..., :3][ok] * shade
        zb[y0:y1 + 1, x0:x1 + 1][ok] = z[ok]
    cov = (zb > -1e8).reshape(size, ss, size, ss).mean((1, 3))
    rgb = col.reshape(size, ss, size, ss, 3).sum((1, 3)) / np.maximum(1, (zb > -1e8).reshape(size, ss, size, ss).sum((1, 3)))[..., None]
    out = np.zeros((size, size, 4), np.uint8)
    solid = cov >= 0.4
    out[solid, :3] = np.clip(rgb[solid], 0, 255)
    out[solid, 3] = 255
    edge = np.zeros_like(solid)                         # 1 px dark outline so it reads on any slot
    for dy, dx in ((0, 1), (0, -1), (1, 0), (-1, 0)):
        edge |= np.roll(solid, (dy, dx), (0, 1))
    edge &= ~solid
    out[edge] = (14, 6, 8, 255)
    Image.fromarray(out, "RGBA").save(out_png)
    return out


def lod_json(name, obj_json):
    """separate_transforms: OBJ mesh for hands/head, flat item_layers icon for gui / ground / fixed."""
    icon = f"{W.NS}:item/{name}_icon"

    def flat(display):
        # one zero-depth element = 2 quads (front + back); item_layers would add ~100 edge quads per 32px sprite
        return {"textures": {"icon": icon, "particle": icon},
                "elements": [{"from": [0, 0, 8], "to": [16, 16, 8], "shade": False,
                              "faces": {"south": {"uv": [0, 0, 16, 16], "texture": "#icon"},
                                        "north": {"uv": [16, 0, 0, 16], "texture": "#icon"}}}],
                "display": display}
    base = dict(obj_json)
    base.pop("gui_light", None)
    return {"loader": "neoforge:separate_transforms", "gui_light": "front",
            "textures": {"particle": icon},
            "base": base,
            "perspectives": {
                "gui": flat({"gui": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]}}),
                "ground": flat({"ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.5, 0.5, 0.5]}}),
                "fixed": flat({"fixed": {"rotation": [0, 180, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]}}),
            }}


# ------------------------------------------------------------------ knuckle display
def knuckle_display(g, s_tp, s_fp, push=0.2):
    """Ring row along the grip axis, heads out past the fist end, holes sideways (fingers through them).
    Display space (from ItemInHandLayer): +y = forward out of the fist, -z = toward the hand end.
    The vanilla sword maps item (1,1,0) to the grip axis; a knuckle row on model x is rz(45) from that."""
    import weapon_kit as wk
    c = np.array([8.0, 8.0, 8.0])
    g = np.array(g, float)
    vgrip = np.array([-4.0, -4.0, 0.0])
    p_item = np.array([-1.0, 1.0, 0.0]) / math.sqrt(2)  # vanilla item direction toward the hand end
    out = {}
    for k, rv, Tv, sv, s in (("thirdperson", (0, -90, 55), (0, 4.0, 0.5), 0.85, s_tp),
                             ("firstperson", (0, -90, 25), (1.13, 3.2, 1.13), 0.68, s_fp)):
        Rv = wk.rx(rv[0]) @ wk.ry(rv[1]) @ wk.rz(rv[2])
        Rk = Rv @ wk.rz(45)
        T = np.array(Tv) + Rv @ (sv * vgrip) - Rk @ (s * (g - c)) + Rv @ p_item * push
        r = wk.mk_disp(Rk, s, wk.clampT(T))
        out[k + "_righthand"] = r
        out[k + "_lefthand"] = {"rotation": [r["rotation"][0], -r["rotation"][1], -r["rotation"][2]],
                                "translation": list(r["translation"]), "scale": list(r["scale"])}
    return out


# ------------------------------------------------------------------ build
# 2026-12-07: all hand scales +15% ("a little bigger"); scythe held mid-pole; knuckle sized to the 4 px fist
BUILDERS = {"sword": (make_sword, [C, -6.5, C], 0.40, 0.30, 45, "sword"),
            "staff": (make_staff, [C, -1, C], 0.58, 0.35, 45, "staff"),
            "knuckle": (make_knuckle, [8.35, 1.9, 8.0], 0.34, 0.30, 0, "knuckle"),
            "scythe": (make_scythe, [8.6, 6.0, 8], 0.63, 0.39, 45, None)}


FAR = False  # True while building the far tier


def _halve(obj, name, param, lo):
    """Patch obj.name so its `param` (segment count, or outline step when lo < 0) is coarser; returns an undo."""
    import inspect
    orig = getattr(obj, name)
    sig = inspect.signature(orig)

    def f(*a, **k):
        b = sig.bind(*a, **k)
        b.apply_defaults()
        for prm, low in zip(param.split(","), (lo,) if isinstance(lo, int) else lo):
            v = b.arguments[prm]
            b.arguments[prm] = v * 2.0 if low < 0 else max(low, int(math.ceil(v / 2)))
        return orig(*b.args, **b.kwargs)
    setattr(obj, name, f)
    return lambda: setattr(obj, name, orig)


def build_far(key, disp, name):
    """Far tier: same outline, texture and display, about half the segments (rings 8->4, tubes 6->3, plate outline
    step x2). Used past ~12 blocks, where a ring is one or two pixels across; the texture carries the detail."""
    global FAR
    undo = [_halve(km.Mesh, "lathe", "seg", 4), _halve(R, "torus", "seg,tseg", (6, 3)),
            _halve(R, "sphere", "seg", 4), _halve(sys.modules[__name__], "tube", "seg", 3),
            _halve(sys.modules[__name__], "plate", "step", -1)]
    FAR = True
    try:
        mesh = BUILDERS[key][0]()
    finally:
        FAR = False
        for u in undo:
            u()
    MB.optimize(mesh, verbose=False)
    mesh.quads_ok = True
    mesh.name = name + "_far"
    W.export(mesh, disp)
    os.remove(os.path.join(W.ASSETS, "textures/item", mesh.name + ".png"))  # shares the near texture
    jpath = os.path.join(W.OUT, mesh.name + ".json")
    js = json.load(open(jpath, encoding="utf-8"))
    js["textures"] = {"particle": f"{W.NS}:item/{name}", "tex": f"{W.NS}:item/{name}"}
    json.dump(lod_json(name, js), open(os.path.join(W.ASSETS, "models/item", mesh.name + ".json"), "w", encoding="utf-8"), indent=1)
    return MB.baked_quads(mesh)


def build(key):
    fn, grip, hs, fs, icon_angle, pal = BUILDERS[key]
    km.ATLAS = SC_ATLAS if key in ("scythe", "sword") else 256
    mesh = fn()
    before = len(mesh.polys)
    MB.optimize(mesh, verbose=False)
    mesh.quads_ok = True
    saved = dict(W.RAMPS)
    W.RAMPS.update(PAL[pal] if pal else R.BLACK_RAMPS)
    try:
        disp = knuckle_display(grip, hs, fs) if key == "knuckle" else W.display_for(mesh, grip, hs, fs)
        W.export(mesh, disp)
    finally:
        W.RAMPS.clear()
        W.RAMPS.update(saved)
    png = os.path.join(W.OUT, mesh.name + ".png")
    img = np.array(Image.open(png).convert("RGBA"))
    paint_flame(img)
    for fn_ in mesh.paints:
        fn_(img)
    if key == "staff":
        paint_glyphs(img)
    Image.fromarray(img, "RGBA").save(png)
    icon_png = os.path.join(W.OUT, mesh.name + "_icon.png")
    render_icon(mesh, img, -icon_angle, icon_png)
    jpath = os.path.join(W.OUT, mesh.name + ".json")
    js = lod_json(mesh.name, json.load(open(jpath, encoding="utf-8")))
    json.dump(js, open(jpath, "w", encoding="utf-8"), indent=1)
    for src, sub in ((png, "textures/item"), (icon_png, "textures/item"), (jpath, "models/item")):
        shutil.copy(src, os.path.join(W.ASSETS, sub))
    far = build_far(key, disp, mesh.name)
    print(f"{key}: {before} polys -> {MB.baked_quads(mesh)} hand quads, far tier {far}; gui/ground/frame: 2-quad {ICON}px plane")


if __name__ == "__main__":
    for k in (sys.argv[1:] or ["sword", "staff", "knuckle", "scythe"]):
        build(k)
