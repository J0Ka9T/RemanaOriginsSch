"""Generate Thai-themed Minecraft Java item models (.bbmodel + .json + .png).

Texel density: 2 px per model unit (geometry snapped to 0.5).
Java constraints: one rotation axis per cube, angle in {-45,-22.5,0,22.5,45},
coords inside [-16, 32].
"""
import base64, io, json, math, os, random, sys, uuid
import numpy as np
from PIL import Image

OUT = sys.argv[1] if len(sys.argv) > 1 else "out"
NS = "kubejs"
PX = 2  # pixels per unit


def hexc(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


def ramp(*hs):
    return [hexc(h) for h in hs]


GOLD = ramp("#4a2c0a", "#7d5114", "#b07a1e", "#dca432", "#f5cf5a", "#fff0b0")
RED = ramp("#2c0606", "#5a0e0e", "#861818", "#ad2a22", "#d2513a")
BLACK = ramp("#08070a", "#15121a", "#221d29", "#342c3d", "#4a4055")
STEEL = ramp("#2e353f", "#4e5866", "#76828f", "#a3aeba", "#cfd8e1", "#f4f8fb")
WOOD = ramp("#2e1a0c", "#4c2c14", "#6d421f", "#8f5a2d", "#b27a45")
RUBY = ramp("#3a0410", "#7a0c20", "#be1a38", "#ec4d66", "#ffc2cb")
EMER = ramp("#042c20", "#0b5a3e", "#179069", "#5bd6a6", "#d4fff0")
PEARL = [hexc(h) for h in ("#e9f1f2", "#f3dbe8", "#d3f0f3", "#e3dcf6", "#fbf7e6", "#c9e3ea")]

# ---------------------------------------------------------------- painters
# painter(w, h, face, info) -> np.uint8 array (h, w, 4)
# info: dict with 'rng', 'long' ('u'|'v'), 'bright' (side in face coords or None)


def fill(w, h, c):
    a = np.zeros((h, w, 4), np.uint8)
    a[:, :] = c
    return a


def bevel(a, pal, lo=1, hi=None):
    """Light top/left edge, dark bottom/right edge (pixel-art bevel)."""
    h, w = a.shape[:2]
    if hi is None:
        hi = len(pal) - 2
    if h >= 3:
        a[0, :] = pal[hi]
        a[-1, :] = pal[lo]
    if w >= 3:
        a[:, 0] = np.maximum(a[:, 0], 0)  # keep
        a[1:-1 if h >= 3 else h, 0] = pal[min(hi, len(pal) - 1)] if w >= 4 else a[1:-1 if h >= 3 else h, 0]
        a[1:-1 if h >= 3 else h, -1] = pal[lo]
    return a


def speckle(a, pal, idx, rng, p=0.08):
    h, w = a.shape[:2]
    for y in range(h):
        for x in range(w):
            if rng.random() < p:
                a[y, x] = pal[idx]
    return a


PRAJAM = [  # four-petal "prajam yam" motif, 5x5
    "..d..",
    ".dhd.",
    "dhghd",
    ".dhd.",
    "..d..",
]


def stamp(a, x0, y0, motif, cmap):
    h, w = a.shape[:2]
    for j, row in enumerate(motif):
        for i, ch in enumerate(row):
            if ch == ".":
                continue
            x, y = x0 + i, y0 + j
            if 0 <= x < w and 0 <= y < h:
                a[y, x] = cmap[ch]


def motif_band(a, motif, cmap, gap=2):
    """Repeat motif along the long axis, centered on the short axis."""
    h, w = a.shape[:2]
    m = len(motif)
    if min(w, h) < m:
        return a
    step = m + gap
    if h >= w:
        x0 = (w - m) // 2
        n = (h - gap) // step
        off = (h - n * step + gap) // 2
        for k in range(n):
            stamp(a, x0, off + k * step, motif, cmap)
    else:
        y0 = (h - m) // 2
        n = (w - gap) // step
        off = (w - n * step + gap) // 2
        for k in range(n):
            stamp(a, off + k * step, y0, motif, cmap)
    return a


def p_gold(w, h, face, info):
    a = fill(w, h, GOLD[3])
    speckle(a, GOLD, 4, info["rng"], 0.03)
    return bevel(a, GOLD, lo=1, hi=5)


def p_gold_lai(w, h, face, info):
    a = p_gold(w, h, face, info)
    motif_band(a, PRAJAM, {"d": GOLD[1], "h": GOLD[5], "g": RUBY[2]}, gap=1)
    return a


def p_gold_ribbed(w, h, face, info):
    """Gold band with engraved rings across the long axis (for ferrules)."""
    a = fill(w, h, GOLD[3])
    if face in ("up", "down"):
        a[:, :] = GOLD[4]
        return bevel(a, GOLD, 2, 5)
    for y in range(h):
        a[y, :] = (GOLD[5], GOLD[4], GOLD[3], GOLD[2])[y % 4] if h >= 4 else GOLD[3 + (y % 2)]
    a[:, -1] = GOLD[1]
    return a


def p_red_lai(w, h, face, info):
    a = fill(w, h, RED[2])
    speckle(a, RED, 3, info["rng"], 0.07)
    speckle(a, RED, 1, info["rng"], 0.05)
    if min(w, h) >= 5:
        motif_band(a, PRAJAM, {"d": GOLD[2], "h": GOLD[4], "g": GOLD[5]}, gap=3)
    # thin gold pinstripes along the edges of the long axis
    if h > w and w >= 5:
        a[:, 0] = GOLD[2]
        a[:, -1] = GOLD[1]
    elif w > h and h >= 5:
        a[0, :] = GOLD[3]
        a[-1, :] = GOLD[1]
    return a


def p_red(w, h, face, info):
    a = fill(w, h, RED[2])
    speckle(a, RED, 3, info["rng"], 0.08)
    return bevel(a, RED, 1, 4)


def p_black_pearl(w, h, face, info):
    """Black lacquer with mother-of-pearl inlay (ประดับมุก)."""
    rng = info["rng"]
    a = fill(w, h, BLACK[2])
    speckle(a, BLACK, 3, rng, 0.06)
    if min(w, h) >= 5:
        cm = {"d": PEARL[5], "h": PEARL[0], "g": PEARL[1]}
        m = [
            "..d..",
            ".h.h.",
            "d.g.d",
            ".h.h.",
            "..d..",
        ]
        motif_band(a, m, cm, gap=1)
        # iridescent flecks
        for y in range(h):
            for x in range(w):
                if tuple(a[y, x]) != BLACK[2] and tuple(a[y, x]) != BLACK[3] and rng.random() < 0.35:
                    a[y, x] = PEARL[rng.randrange(len(PEARL))]
    else:
        speckle(a, PEARL, rng.randrange(len(PEARL)), rng, 0.12)
    return bevel(a, BLACK, 0, 4)


def p_black(w, h, face, info):
    a = fill(w, h, BLACK[2])
    speckle(a, BLACK, 3, info["rng"], 0.1)
    return bevel(a, BLACK, 0, 4)


def p_cord(w, h, face, info):
    """Spiral cord wrap: dark-red cord (lit top pixel) over black gaps."""
    a = fill(w, h, BLACK[1])
    if face in ("up", "down"):
        a[:, :] = BLACK[2]
        return a
    for y in range(h):
        for x in range(w):
            k = (x + y) % 4
            if k == 0:
                a[y, x] = RED[4]
            elif k == 1:
                a[y, x] = RED[3]
            elif k == 2:
                a[y, x] = RED[1]
            else:
                a[y, x] = BLACK[0]
    return a


def p_wood(w, h, face, info):
    rng = info["rng"]
    a = fill(w, h, WOOD[3])
    vertical = h >= w
    n = w if vertical else h
    cols = [WOOD[rng.choice((2, 3, 3, 4))] for _ in range(n)]
    for i, c in enumerate(cols):
        if vertical:
            a[:, i] = c
        else:
            a[i, :] = c
    speckle(a, WOOD, 1, rng, 0.04)
    return bevel(a, WOOD, 1, 4)


def steel_face(w, h, face, info, edge):
    """Steel. info['bright'] names the face side ('l','r','t','b') nearest
    the cutting edge. edge=True paints the bright bevel part."""
    rng = info["rng"]
    side = info.get("bright")
    a = fill(w, h, STEEL[3] if not edge else STEEL[4])
    # soft mottling (forged look)
    speckle(a, STEEL, 2 if not edge else 3, rng, 0.05)
    if face in ("up", "down") and not side:
        a[:, :] = STEEL[2]
        return a
    if side:
        # gradient across the short axis toward bright side
        if side in ("l", "r"):
            for x in range(w):
                t = x / max(1, w - 1)
                if side == "l":
                    t = 1 - t
                if edge:
                    a[:, x] = STEEL[5] if t > 0.99 else STEEL[4]
                else:
                    a[:, x] = STEEL[2] if t < 0.01 and w >= 2 else a[:, x]
            if not edge and w >= 2 and not info.get("nofuller"):
                fx = (w - 1) // 2 if side == "r" else w // 2
                a[:, fx] = STEEL[1]  # fuller groove (ร่องเลือด)
        else:
            for y in range(h):
                t = y / max(1, h - 1)
                if side == "t":
                    t = 1 - t
                if edge:
                    a[y, :] = STEEL[5] if t > 0.99 else STEEL[4]
                else:
                    a[y, :] = STEEL[2] if t < 0.01 and h >= 2 else a[y, :]
            if not edge and h >= 2 and not info.get("nofuller"):
                fy = (h - 1) // 2 if side == "b" else h // 2
                a[fy, :] = STEEL[1]
    return a


def _across(w, h, face, info, cols_fn):
    """Paint columns/rows across the blade width, ordered back->edge."""
    side = info.get("bright")
    a = fill(w, h, STEEL[3])
    if side in ("l", "r"):
        n = w
        cols = cols_fn(n)
        for i in range(n):
            a[:, i if side == "r" else n - 1 - i] = cols[i]
    elif side in ("t", "b"):
        n = h
        cols = cols_fn(n)
        for i in range(n):
            a[i if side == "b" else n - 1 - i, :] = cols[i]
    return a


def p_steel(w, h, face, info):
    side = info.get("bright")
    if face in ("north", "south") or (side and face in ("up", "down") and False):
        def cols(n):
            base = [STEEL[2], STEEL[1], STEEL[3], STEEL[3], STEEL[4]]
            if n <= 2:
                return [STEEL[2], STEEL[3]][:n]
            if n == 3:
                return [STEEL[2], STEEL[1], STEEL[3]]
            return [STEEL[2], STEEL[1]] + [STEEL[3]] * (n - 3) + [STEEL[4]]
        return _across(w, h, face, info, cols)
    if side is None:
        return fill(w, h, STEEL[2])
    # thin faces: back of spine (dark) vs. faces toward the edge
    return _across(w, h, face, info, lambda n: [STEEL[2]] * n)


def p_edge(w, h, face, info):
    side = info.get("bright")
    if side is None:
        # the cutting face itself (edge-on) -> brightest
        return fill(w, h, STEEL[5])
    def cols(n):
        if n == 1:
            return [STEEL[5]]
        if n == 2:
            return [STEEL[4], STEEL[5]]
        return [STEEL[3]] + [STEEL[4]] * (n - 2) + [STEEL[5]]
    return _across(w, h, face, info, cols)


def p_steel_engraved(w, h, face, info):
    """Blade base with gold-inlaid kanok engraving (คร่ำทอง)."""
    a = p_steel(w, h, face, info)
    if face in ("north", "south") and h >= 6 and w >= 3:
        for y in range(1, h - 1):
            for x in range(w):
                if (y % 4 == 1) or ((y % 4 == 3) and x % 2 == 0):
                    a[y, x] = GOLD[4] if y % 4 == 1 else GOLD[3]
        a[0, :] = GOLD[5]
    return a


def gem(pal):
    def p(w, h, face, info):
        a = fill(w, h, pal[2])
        if w >= 2 and h >= 2:
            a[-1, :] = pal[1]
            a[:, -1] = pal[1]
            a[0, 0] = pal[4]
            if w >= 3 and h >= 3:
                a[1, 1] = pal[3]
                a[0, 1] = pal[3]
                a[-1, -1] = pal[0]
        else:
            a[:, :] = pal[3]
        return a
    return p


MATS = {
    "gold": p_gold, "gold_lai": p_gold_lai, "gold_ribbed": p_gold_ribbed,
    "red_lai": p_red_lai, "red": p_red, "black_pearl": p_black_pearl,
    "black": p_black, "cord": p_cord, "wood": p_wood, "steel": p_steel,
    "edge": p_edge, "steel_engraved": p_steel_engraved,
    "ruby": gem(RUBY), "emerald": gem(EMER),
}

# ---------------------------------------------------------------- model building

# face -> (u axis, v axis) with sign, in local cube axes (x,y,z); v runs "down"
FACE_AXES = {
    "north": (("x", -1), ("y", -1)),
    "south": (("x", 1), ("y", -1)),
    "east": (("z", -1), ("y", -1)),
    "west": (("z", 1), ("y", -1)),
    "up": (("x", 1), ("z", 1)),
    "down": (("x", 1), ("z", -1)),
}
FACE_NORMAL = {"north": ("z", -1), "south": ("z", 1), "east": ("x", 1),
               "west": ("x", -1), "up": ("y", 1), "down": ("y", -1)}


def bright_side(face, world_dir):
    """Map a local axis direction like '+x' to l/r/t/b on a face, or None."""
    if not world_dir:
        return None
    ax, sg = world_dir[1], (1 if world_dir[0] == "+" else -1)
    (ua, us), (va, vs) = FACE_AXES[face]
    if ax == ua:
        return "r" if sg == us else "l"
    if ax == va:
        return "b" if sg == vs else "t"
    return None


class Model:
    def __init__(self, name):
        self.name = name
        self.els = []
        self.groups = {}  # name -> list of uuids
        self.order = []

    def box(self, name, frm, to, mat, group, rot=None, faces=None, bright=None, skip=()):
        """rot = (axis, angle, origin). faces: per-face material override.
        bright: '+x' etc., local direction of the cutting edge."""
        for v in list(frm) + list(to):
            assert -16 <= v <= 32, (name, frm, to)
        if rot:
            assert rot[1] in (-45, -22.5, 0, 22.5, 45), rot
        e = dict(name=name, frm=[round(v, 4) for v in frm], to=[round(v, 4) for v in to],
                 mat=mat, rot=rot, faces=faces or {}, bright=bright, skip=set(skip),
                 uuid=str(uuid.uuid4()))
        self.els.append(e)
        if group not in self.groups:
            self.groups[group] = []
            self.order.append(group)
        self.groups[group].append(e["uuid"])
        return e

    def cbox(self, name, c, size, mat, group, **kw):
        frm = [c[i] - size[i] / 2 for i in range(3)]
        to = [c[i] + size[i] / 2 for i in range(3)]
        return self.box(name, frm, to, mat, group, **kw)


def face_px(e, face):
    d = [e["to"][i] - e["frm"][i] for i in range(3)]
    idx = {"x": 0, "y": 1, "z": 2}
    (ua, _), (va, _) = FACE_AXES[face]
    return max(1, round(d[idx[ua]] * PX)), max(1, round(d[idx[va]] * PX))


def build_texture(model, seed):
    rects = []
    for ei, e in enumerate(model.els):
        for f in FACE_AXES:
            if f in e["skip"]:
                continue
            w, h = face_px(e, f)
            rects.append((ei, f, w, h))
    # shelf pack, tallest first
    order = sorted(range(len(rects)), key=lambda i: (-rects[i][3], -rects[i][2]))
    for size in [s for s in (32, 64, 128, 256, 512) if s >= getattr(model, "min_tex", 32)]:
        # skyline packing: drop each rect where the skyline under it is lowest
        pos = {}
        sky = np.zeros(size, int)
        ok = True
        for i in order:
            _, _, w, h = rects[i]
            if w > size:
                ok = False
                break
            best = None
            for x in range(0, size - w + 1):
                y = sky[x:x + w].max()
                if y + h <= size and (best is None or y < best[1]):
                    best = (x, y)
            if best is None:
                ok = False
                break
            x, y = int(best[0]), int(best[1])
            pos[i] = (x, y)
            sky[x:x + w] = y + h
        if ok:
            break
    img = np.zeros((size, size, 4), np.uint8)
    uvs = {}
    for i, (ei, f, w, h) in enumerate(rects):
        e = model.els[ei]
        mat = e["faces"].get(f, e["mat"])
        rng = random.Random(f"{seed}-{ei}-{f}")
        info = {"rng": rng, "bright": bright_side(f, e["bright"])}
        tile = MATS[mat](w, h, f, info)
        x, y = pos[i]
        img[y:y + h, x:x + w] = tile
        uvs[(ei, f)] = [x, y, x + w, y + h]
    return Image.fromarray(img, "RGBA"), uvs, size


def euler_xyz_from_matrix(R):
    """MC ItemTransform uses Quaternionf.rotationXYZ -> R = Rx*Ry*Rz."""
    # R = Rx(a) Ry(b) Rz(c)
    b = math.asin(max(-1, min(1, R[0, 2])))
    if abs(math.cos(b)) > 1e-6:
        a = math.atan2(-R[1, 2], R[2, 2])
        c = math.atan2(-R[0, 1], R[0, 0])
    else:
        a = math.atan2(R[2, 1], R[1, 1])
        c = 0.0
    return [round(math.degrees(v), 2) for v in (a, b, c)]


def rx(d):
    t = math.radians(d); c, s = math.cos(t), math.sin(t)
    return np.array([[1, 0, 0], [0, c, -s], [0, s, c]])


def ry(d):
    t = math.radians(d); c, s = math.cos(t), math.sin(t)
    return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])


def rz(d):
    t = math.radians(d); c, s = math.cos(t), math.sin(t)
    return np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]])


def mk_disp(R, s, T):
    return {"rotation": euler_xyz_from_matrix(R), "translation": [round(v, 2) for v in T],
            "scale": [round(s, 3)] * 3}


def clampT(T):
    return [max(-80, min(80, v)) for v in T]


def long_weapon_display(grip, bmin, bmax, hand_scale=0.85, fp_scale=0.68, gui_len=21.0):
    """Model built along +Y. Pre-rotate -45deg about Z so it matches the
    vanilla handheld diagonal, then reuse vanilla handheld transforms and
    shift so `grip` lands where a vanilla sword's grip sits."""
    c = np.array([8.0, 8.0, 8.0])
    g = np.array(grip, float)
    pre = rz(-45)
    vgrip = np.array([-4.0, -4.0, 0.0])  # vanilla sword grip offset from center
    out = {}

    def hand(rv, Tv, sv, s):
        Rv = rx(rv[0]) @ ry(rv[1]) @ rz(rv[2])
        R = Rv @ pre
        T = np.array(Tv) + Rv @ (sv * vgrip) - R @ (s * (g - c))
        return mk_disp(R, s, clampT(T))

    tp = hand((0, -90, 55), (0, 4.0, 0.5), 0.85, hand_scale)
    fp = hand((0, -90, 25), (1.13, 3.2, 1.13), 0.68, fp_scale)
    out["thirdperson_righthand"] = tp
    out["firstperson_righthand"] = fp
    # vanilla handheld lefthand: mirrored rotation (y,z negated), same translation
    for k in ("thirdperson", "firstperson"):
        r = out[k + "_righthand"]
        out[k + "_lefthand"] = {"rotation": [r["rotation"][0], -r["rotation"][1], -r["rotation"][2]],
                                "translation": list(r["translation"]), "scale": list(r["scale"])}
    bc = (np.array(bmin) + np.array(bmax)) / 2
    diag = np.array(bmax) - np.array(bmin)
    L = math.hypot(diag[0], diag[1]) + 0.01
    sg = min(1.6, gui_len / L)
    R = pre
    out["gui"] = mk_disp(R, sg, clampT(-(R @ (sg * (bc - c)))))
    sgr = sg * 0.55
    out["ground"] = mk_disp(R, sgr, clampT([0, 2, 0] - R @ (sgr * (bc - c))))
    Rf = ry(180) @ pre
    sf = sg * 0.95
    out["fixed"] = mk_disp(Rf, sf, clampT(-(Rf @ (sf * (bc - c)))))
    return out


def corner_points(model):
    pts = []
    for e in model.els:
        f, t = e["frm"], e["to"]
        for x in (f[0], t[0]):
            for y in (f[1], t[1]):
                for z in (f[2], t[2]):
                    pts.append(rotate_point([x, y, z], e["rot"]))
    return np.array(pts)


def fit_disp(model, R, box=15.0, offset=(0, 0, 0), max_scale=1.6):
    """Scale + translate so the rotated model fills a `box`-unit square
    (X/Y in view) centered on the slot."""
    c = np.array([8.0, 8.0, 8.0])
    P = (R @ (corner_points(model) - c).T).T
    ext = P.max(0) - P.min(0)
    s = min(max_scale, box / max(ext[0], ext[1]))
    mid = (P.max(0) + P.min(0)) / 2
    T = np.array(offset, float) - s * mid
    return mk_disp(R, s, clampT(T))


def fit_long(model, disp):
    pre = rz(-45)
    disp["gui"] = fit_disp(model, pre, 15.5)
    disp["ground"] = fit_disp(model, pre, 8.0, (0, 2, 0))
    disp["fixed"] = fit_disp(model, ry(180) @ pre, 14.0)
    return disp


def rotate_point(p, rot):
    if not rot:
        return p
    ax, ang, o = rot
    M = {"x": rx, "y": ry, "z": rz}[ax](ang)
    return M @ (np.array(p) - np.array(o)) + np.array(o)


def bounds(model):
    pts = []
    for e in model.els:
        f, t = e["frm"], e["to"]
        for x in (f[0], t[0]):
            for y in (f[1], t[1]):
                for z in (f[2], t[2]):
                    pts.append(rotate_point([x, y, z], e["rot"]))
    pts = np.array(pts)
    return pts.min(0), pts.max(0)


def export(model, display, seed, outdir):
    os.makedirs(outdir, exist_ok=True)
    img, uvs, size = build_texture(model, seed)
    png = os.path.join(outdir, model.name + ".png")
    img.save(png)
    buf = io.BytesIO(); img.save(buf, "PNG")
    b64 = "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode()

    tex_uuid = str(uuid.uuid4())
    bb_els, js_els = [], []
    for ei, e in enumerate(model.els):
        rot = [0, 0, 0]
        origin = [(e["frm"][i] + e["to"][i]) / 2 for i in range(3)]
        if e["rot"]:
            ax, ang, o = e["rot"]
            rot["xyz".index(ax)] = ang
            origin = list(o)
        faces_bb, faces_js = {}, {}
        for f in FACE_AXES:
            if (ei, f) not in uvs:
                faces_bb[f] = {"uv": [0, 0, 0, 0], "texture": None}  # Blockbench wants all six faces
                continue
            u = uvs[(ei, f)]
            faces_bb[f] = {"uv": u, "texture": 0}
            faces_js[f] = {"uv": [round(v * 16 / size, 4) for v in u], "texture": "#0"}
        bb_els.append({
            "name": e["name"], "box_uv": False, "rescale": False, "locked": False,
            "light_emission": 0, "render_order": "default", "allow_mirror_modeling": True,
            "shade": True, "export": True, "scope": 0,
            "from": e["frm"], "to": e["to"], "autouv": 0, "color": 0,
            "origin": [round(v, 4) for v in origin], "rotation": rot,
            "faces": faces_bb, "type": "cube", "uuid": e["uuid"],
        })
        je = {"name": e["name"], "from": e["frm"], "to": e["to"], "faces": faces_js}
        if e["rot"]:
            ax, ang, o = e["rot"]
            je["rotation"] = {"angle": ang, "axis": ax, "origin": [round(v, 4) for v in o]}
        js_els.append(je)

    groups, outliner = [], []
    for gi, g in enumerate(model.order):
        gu = str(uuid.uuid4())
        groups.append({
            "name": g, "uuid": gu, "export": True, "locked": False, "scope": 0,
            "origin": [8, 8, 8], "rotation": [0, 0, 0], "color": gi % 8, "children": [],
            "reset": False, "shade": True, "mirror_uv": False, "visibility": True,
            "autouv": 0, "isOpen": False,
        })
        outliner.append({"uuid": gu, "isOpen": False, "children": list(model.groups[g])})
    bb = {
        "meta": {"format_version": "5.0", "model_format": "java_block", "box_uv": False},
        "name": model.name, "parent": "", "ambientocclusion": False, "front_gui_light": False,
        "visible_box": [1, 1, 0], "variable_placeholders": "", "variable_placeholder_buttons": [],
        "unhandled_root_fields": {},
        "resolution": {"width": size, "height": size},
        "elements": bb_els, "groups": groups, "outliner": outliner,
        "textures": [{
            "path": "", "name": model.name + ".png", "folder": "item", "namespace": NS,
            "id": "0", "group": "", "width": size, "height": size, "uv_width": size,
            "uv_height": size, "particle": True, "use_as_default": False,
            "layers_enabled": False, "sync_to_project": "", "render_mode": "default",
            "render_sides": "auto", "pbr_channel": "color", "frame_time": 1,
            "frame_order_type": "loop", "frame_order": "", "frame_interpolate": False,
            "visible": True, "internal": True, "saved": False, "uuid": tex_uuid, "source": b64,
        }],
        "display": display,
    }
    with open(os.path.join(outdir, model.name + ".bbmodel"), "w", encoding="utf-8") as fh:
        json.dump(bb, fh, indent=1)
    js = {
        "credit": "Thai weapon set - generated for LenlorCraft",
        "texture_size": [size, size],
        "gui_light": "front" if False else "side",
        "textures": {"0": f"{NS}:item/{model.name}", "particle": f"{NS}:item/{model.name}"},
        "elements": js_els, "display": display,
    }
    with open(os.path.join(outdir, model.name + ".json"), "w", encoding="utf-8") as fh:
        json.dump(js, fh, indent=1)
    return size, len(model.els)


# ---------------------------------------------------------------- weapons

def lotus_finial(m, cx, cz, y, up, group, big=2.0):
    """Stacked lotus-bud / prang tip. up=+1 grows upward, -1 downward."""
    tiers = [(big, 1.0, "gold_ribbed"), (big - 0.5, 1.0, "gold"), (big - 1.0, 1.0, "gold"), (0.5, 1.0, "gold")]
    tiers = [t for t in tiers if t[0] > 0]
    for i, (s, hgt, mat) in enumerate(tiers):
        y2 = y + up * hgt
        m.box(f"finial_{i}", [cx - s / 2, min(y, y2), cz - s / 2], [cx + s / 2, max(y, y2), cz + s / 2], mat, group)
        y = y2
    return y


def make_dab():
    """ดาบไทย - Thai dab: long cord-wrapped grip, small gold guard, gently
    curved single-edged blade with clipped point, gold-inlaid ricasso."""
    m = Model("thai_dab")
    X, Z = 8.0, 8.0
    # pommel: lotus bud pointing down + ruby
    m.box("pommel_ring", [6.75, -12, 6.75], [9.25, -11, 9.25], "gold_lai", "pommel")
    m.box("pommel_cup", [7, -13, 7], [9, -12, 9], "gold_ribbed", "pommel")
    m.box("pommel_bud", [7.5, -14, 7.5], [8.5, -13, 8.5], "gold", "pommel")
    m.box("pommel_tip", [7.75, -14.5, 7.75], [8.25, -14, 8.25], "gold", "pommel")
    m.box("pommel_ruby_s", [7.5, -12, 9.25], [8.5, -11, 9.5], "ruby", "pommel")
    m.box("pommel_ruby_n", [7.5, -12, 6.5], [8.5, -11, 6.75], "ruby", "pommel")
    # grip
    m.box("grip_low", [7, -11, 7], [9, -6, 9], "cord", "grip")
    m.box("grip_band", [6.75, -6, 6.75], [9.25, -5, 9.25], "gold_ribbed", "grip")
    m.box("grip_high", [7, -5, 7], [9, -1.5, 9], "cord", "grip")
    m.box("grip_collar", [6.75, -1.5, 6.75], [9.25, -0.5, 9.25], "gold_lai", "grip")
    # guard (กระบัง) - oval approximated by a cross of two plates + red core
    m.box("guard_long", [5, -0.5, 6.5], [11, 0.5, 9.5], "gold_lai", "guard")
    m.box("guard_wide", [5.5, -0.5, 6], [10.5, 0.5, 10], "gold", "guard")
    m.box("guard_lacquer", [6, 0.5, 6.75], [10, 1, 9.25], "red", "guard")
    m.box("guard_ruby_s", [7.5, -0.5, 10], [8.5, 0.5, 10.25], "ruby", "guard")
    m.box("guard_ruby_n", [7.5, -0.5, 5.75], [8.5, 0.5, 6], "ruby", "guard")
    m.box("habaki", [6.75, 1, 7.25], [9.25, 2.5, 8.75], "gold_ribbed", "guard")
    # blade: spine core (z 1.0 thick) + thinner bevel/edge (z 0.5) on +x.
    # Spine drifts -x toward the tip (backward curve), blade widens (ปลายผาย).
    segs = [  # y0, y1, spine x0, spine x1, edge x1
        (2.5, 7.0, 6.5, 8.0, 9.0),
        (7.0, 12.0, 6.5, 8.0, 9.5),
        (12.0, 17.0, 6.0, 7.5, 9.5),
        (17.0, 22.0, 5.5, 7.0, 9.5),
        (22.0, 26.0, 5.0, 6.5, 9.0),
    ]
    for i, (y0, y1, s0, s1, e1) in enumerate(segs):
        mat = "steel_engraved" if i == 0 else "steel"
        sk = ()
        m.box(f"blade_spine_{i}", [s0, y0, 7.5], [s1, y1, 8.5], mat, "blade", bright="+x", skip=sk)
        m.box(f"blade_edge_{i}", [s1, y0, 7.75], [e1, y1, 8.25], "edge", "blade", bright="+x", skip=sk)
    # clipped point: edge line steps back toward the spine (stair = 1 texel)
    m.box("tip_spine", [5.0, 26, 7.5], [6.5, 29, 8.5], "steel", "blade", bright="+x")
    for k, (y0, x1) in enumerate(((26, 8.5), (27, 8.0), (28, 7.5), (29, 7.0))):
        m.box(f"tip_edge_{k}", [6.5 if y0 < 29 else 5.0, y0, 7.75], [x1, y0 + 1, 8.25], "edge", "blade", bright="+x")
    m.box("tip_point_0", [5.0, 30, 7.75], [6.5, 30.5, 8.25], "edge", "blade", bright="+x")
    m.box("tip_point_1", [5.0, 30.5, 7.75], [5.5, 31, 8.25], "edge", "blade", bright="+x")
    disp = long_weapon_display([8, -6, 8], *bounds(m), hand_scale=0.62, fp_scale=0.55)
    fit_long(m, disp)
    return m, disp


def p_tassel(w, h, face, info):
    """Silk tassel strands: vertical red streaks, darker toward the tips."""
    a = fill(w, h, RED[3])
    for y in range(h):
        for x in range(w):
            k = (x + (face in ("east", "west"))) % 2
            a[y, x] = RED[4] if (k == 0 and y < h * 0.6) else (RED[3] if k == 0 else RED[2])
        if y == h - 1:
            a[y, :] = RED[1]
    return a


MATS["tassel"] = p_tassel


def yomum(m, name, c, y0, y1, s, mat, group, cx=None):
    """Thai 12-corner indented section: two crossed boxes
    (s x s-1 and s-1 x s). The 0.5 notch shows each box's edge stripe."""
    cx = c if cx is None else cx
    m.box(name + "_a", [cx - s / 2, y0, c - (s - 1) / 2], [cx + s / 2, y1, c + (s - 1) / 2], mat, group)
    # two slabs on the +/-z sides (no overlap with _a -> no hidden/missing faces)
    m.box(name + "_b", [cx - (s - 1) / 2, y0, c + (s - 1) / 2], [cx + (s - 1) / 2, y1, c + s / 2], mat, group)
    m.box(name + "_c", [cx - (s - 1) / 2, y0, c - s / 2], [cx + (s - 1) / 2, y1, c - (s - 1) / 2], mat, group)


def lotus_ring(m, name, c, y, r, up, group, mat="gold", petal=(1.5, 2.0, 0.5), corner=True):
    """Ring of lotus petals around the Y axis. up=+1 opens upward,
    -1 opens downward. Petals tilt outward 22.5deg."""
    pw, ph, pt = petal
    y0, y1 = (y, y + ph) if up > 0 else (y - ph, y)
    for nm, axis, sgn in (("e", "x", 1), ("w", "x", -1), ("s", "z", 1), ("n", "z", -1)):
        if axis == "x":
            frm = [c + sgn * r - pt / 2, y0, c - pw / 2]
            to = [c + sgn * r + pt / 2, y1, c + pw / 2]
            rot = ("z", -22.5 * sgn * up, [c + sgn * r, y, c])
        else:
            frm = [c - pw / 2, y0, c + sgn * r - pt / 2]
            to = [c + pw / 2, y1, c + sgn * r + pt / 2]
            rot = ("x", 22.5 * sgn * up, [c, y, c + sgn * r])
        m.box(f"{name}_{nm}", frm, to, mat, group, rot=rot)
    if corner:
        k = r * 0.72
        for sx in (-1, 1):
            for sz in (-1, 1):
                m.box(f"{name}_c{sx}{sz}", [c + sx * k - 0.5, y0, c + sz * k - 0.5],
                      [c + sx * k + 0.5, y0 + ph * 0.75, c + sz * k + 0.5], mat, group)


def make_krabong():
    """Royal war club: 12-corner red-lacquer shaft with gold lai, lotus-petal
    rings cradling a black mother-of-pearl head with gold pyramid studs,
    tiered prang spire, red silk tassel at the butt."""
    m = Model("thai_krabong")
    c = 8.0

    def sq(name, y0, y1, s, mat, group, **kw):
        return m.box(name, [c - s / 2, y0, c - s / 2], [c + s / 2, y1, c + s / 2], mat, group, **kw)

    # tassel: strands around a gold tie
    for i, (dx, dz, ln) in enumerate(((-0.5, -0.5, 4.0), (0.5, -0.5, 3.5), (-0.5, 0.5, 3.5),
                                      (0.5, 0.5, 4.0), (0, -0.75, 3.0), (0, 0.75, 3.0),
                                      (-0.75, 0, 3.0), (0.75, 0, 3.5))):
        m.box(f"tassel_{i}", [c + dx - 0.25, -12 - ln, c + dz - 0.25], [c + dx + 0.25, -12, c + dz + 0.25],
              "tassel", "butt")
    sq("tassel_tie", -12.5, -11, 2.0, "gold_ribbed", "butt")
    sq("tassel_bead", -11, -10.5, 1.0, "ruby", "butt")
    # butt: lotus bud cup
    sq("butt_cup", -10.5, -9.5, 2.5, "gold_ribbed", "butt")
    yomum(m, "butt_ring", c, -9.5, -8.5, 3.5, "gold_lai", "butt")
    # grip
    sq("grip", -8.5, 0, 2.5, "cord", "grip")
    yomum(m, "guard", c, 0, 1, 4.5, "gold", "grip")
    for nm, frm, to in (("e", [10.25, 0.25, 7.75], [10.75, 0.75, 8.25]), ("w", [5.25, 0.25, 7.75], [5.75, 0.75, 8.25]),
                        ("s", [7.75, 0.25, 10.25], [8.25, 0.75, 10.75]), ("n", [7.75, 0.25, 5.25], [8.25, 0.75, 5.75])):
        m.box(f"guard_bead_{nm}", frm, to, "ruby", "grip")
    # shaft (tapers up)
    yomum(m, "shaft_low", c, 1, 8, 3.5, "red_lai", "shaft")
    yomum(m, "band_low", c, 8, 9, 4.0, "gold_ribbed", "shaft")
    yomum(m, "shaft_mid", c, 9, 15.5, 3.5, "red_lai", "shaft")
    yomum(m, "band_mid", c, 15.5, 16.5, 4.5, "gold_lai", "shaft")
    # upturned lotus cradling the head
    lotus_ring(m, "lotus_low", c, 16.5, 2.25, +1, "head", petal=(2.0, 2.0, 0.5), corner=False)
    # head
    yomum(m, "head_rim_low", c, 17.5, 18.5, 5.0, "gold", "head")
    yomum(m, "head", c, 18.5, 24.5, 4.5, "black_pearl", "head")
    yomum(m, "head_rim_high", c, 24.5, 25.5, 5.0, "gold", "head")
    # pyramid studs on the indented corners, rotated 45deg to point outward
    for yy, gem_row in ((19.25, False), (22.25, True)):
        for sx in (-1, 1):
            for sz in (-1, 1):
                p = [c + sx * 1.9, yy + 0.75, c + sz * 1.9]
                m.cbox(f"stud_{sx}{sz}_{yy}_base", p, [1.5, 1.5, 1.5], "gold", "head", rot=("y", 45, p))
                q = [c + sx * 2.55, yy + 0.75, c + sz * 2.55]
                m.cbox(f"stud_{sx}{sz}_{yy}_tip", q, [0.75, 0.75, 0.75], "ruby" if gem_row else "gold",
                       "head", rot=("y", 45, q))
    # stepped prang spire with corner antefixes
    tiers = [(25.5, 26.5, 4.0, "red"), (26.5, 27.5, 3.5, "gold_ribbed"), (27.5, 28.25, 3.0, "red"),
             (28.25, 29.0, 2.5, "gold_ribbed"), (29.0, 29.75, 2.0, "gold")]
    for i, (y0, y1, sz_, mat) in enumerate(tiers):
        yomum(m, f"crown_t{i}", c, y0, y1, sz_, mat, "crown")
        if i < 3:
            k = sz_ / 2 - 0.25
            for sx in (-1, 1):
                for sz in (-1, 1):
                    m.box(f"crown_leaf_{i}_{sx}{sz}", [c + sx * k - 0.25, y1, c + sz * k - 0.25],
                          [c + sx * k + 0.25, y1 + 0.75, c + sz * k + 0.25], "gold", "crown")
    sq("crown_t5", 29.75, 30.5, 1.0, "gold", "crown")
    sq("crown_tip", 30.5, 31.5, 0.5, "gold", "crown")
    disp = long_weapon_display([8, -4.5, 8], *bounds(m), hand_scale=0.95, fp_scale=0.8)
    fit_long(m, disp)
    return m, disp


def blade_part(m, name, start, theta, L, w0, w1, group, first=False, ext=(0.0, 0.0), dz=0.0,
               spine_mat="steel"):
    """Straight blade section from `start` on the spine line, heading theta
    degrees, edge on the clockwise side. Tapers w0->w1 over two sub-boxes.
    Returns the end point on the spine line."""
    d = np.array([math.cos(math.radians(theta)), math.sin(math.radians(theta)), 0])
    n = np.array([math.sin(math.radians(theta)), -math.cos(math.radians(theta)), 0])  # toward edge
    if -45 <= theta <= 45:
        axis_long, ang = "x", theta
    else:
        axis_long, ang = "y", theta + 90 if theta < 0 else theta - 90
    assert ang in (-45, -22.5, 0, 22.5, 45), (theta, ang)
    p = np.array(start, float)
    for k, (a0, a1, w) in enumerate(((0, L / 2, w0), (L / 2, L, (w0 + w1) / 2))):
        e0 = ext[0] if k == 0 else 0.25
        e1 = ext[1] if k == 1 else 0.25
        ln = (a1 - a0) + e0 + e1
        mid_along = (a0 - e0 + a1 + e1) / 2
        ws = round(max(0.5, w * 0.55) * 2) / 2
        we = max(0.5, w - ws)
        for part, off, t, zt, mat in (("spine", ws / 2, ws, 1.0, spine_mat if (first and k == 0) else "steel"),
                                      ("edge", ws + we / 2, we, 0.5, "edge")):
            ctr = p + d * mid_along + n * off
            ctr[2] = 8.0
            zz = zt + 0.03 * ((int(dz) * 2 + k) % 3)
            size = [ln, t, zz] if axis_long == "x" else [t, ln, zz]
            loc = rz(-ang) @ n
            bright = ("+y" if loc[1] > 0 else "-y") if axis_long == "x" else ("+x" if loc[0] > 0 else "-x")
            m.cbox(f"{name}_{part}_{k}", list(ctr), size, mat, group,
                   rot=("z", ang, list(ctr)) if ang else None, bright=bright)
    return p + d * L


def chain(m, name, start, segs, z, group):
    """Curving ribbon of boxes. segs: (direction_deg, length, thickness,
    depth, material). Each box starts where the previous ended."""
    p = np.array(list(start)[:2] + [z], float)
    for i, (th, L, t, dep, mat) in enumerate(segs):
        d = np.array([math.cos(math.radians(th)), math.sin(math.radians(th)), 0])
        a = th % 180
        if a > 90:
            a -= 180
        if -45 <= a <= 45:
            size, ang = [L + 0.3, t, dep], a
        else:
            size, ang = [t, L + 0.3, dep], a - 90 if a > 0 else a + 90
        ctr = p + d * L / 2
        ctr[2] = z
        m.cbox(f"{name}_{i}", list(ctr), size, mat, group, rot=("z", ang, list(ctr)) if ang else None)
        p = p + d * L
    return p


def make_kiao():
    """Thai naga war scythe: two-grip lacquered pole, gold naga head whose
    jaws hold a broad tapering blade with a gilded spine."""
    m = Model("thai_kiao")
    px, c = 2.0, 8.0

    def sq(name, y0, y1, s, mat, group, **kw):
        return m.box(name, [px - s / 2, y0, c - s / 2], [px + s / 2, y1, c + s / 2], mat, group, **kw)

    # pole, bottom to top
    sq("butt_tip", -15.5, -15, 0.5, "gold", "pole")
    sq("butt_bud", -15, -14, 1.5, "gold", "pole")
    sq("butt_cup", -14, -13, 2.5, "gold_ribbed", "pole")
    yomum(m, "butt_ring", c, -13, -12, 3.5, "gold_lai", "pole", cx=px)
    sq("grip_low", -12, -3, 2.5, "cord", "pole")
    yomum(m, "band_0", c, -3, -2, 3.5, "gold_ribbed", "pole", cx=px)
    sq("shaft_0", -2, 8, 2.5, "red_lai", "pole")
    yomum(m, "band_1", c, 8, 9, 3.5, "gold", "pole", cx=px)
    for nm, frm, to in (("s", [px - 0.5, 8.25, 9.75], [px + 0.5, 8.75, 10.0]),
                        ("n", [px - 0.5, 8.25, 6.0], [px + 0.5, 8.75, 6.25])):
        m.box(f"band_1_ruby_{nm}", frm, to, "ruby", "pole")
    sq("grip_high", 9, 14, 2.5, "cord", "pole")
    yomum(m, "band_2", c, 14, 15, 3.5, "gold_ribbed", "pole", cx=px)
    sq("shaft_1", 15, 21, 2.5, "red_lai", "pole")
    yomum(m, "collar", c, 21, 23, 3.5, "gold_lai", "naga", cx=px)

    # naga head facing +x
    m.box("naga_neck", [0.5, 23, 6.75], [4, 24.5, 9.25], "gold_ribbed", "naga")
    m.box("naga_skull", [0.5, 24.5, 6.5], [5.5, 27.5, 9.5], "gold", "naga")
    m.box("naga_brow", [3.5, 27.5, 6.75], [6, 28, 9.25], "gold_ribbed", "naga")
    m.box("naga_snout", [5.5, 25.75, 7.0], [8.5, 27.5, 9.0], "gold", "naga")
    m.box("naga_nose", [8.5, 26.25, 7.25], [9.0, 27.25, 8.75], "gold", "naga")
    m.box("naga_jaw", [5.5, 23.75, 7.25], [8.0, 24.75, 8.75], "gold", "naga")
    m.box("naga_fang_u", [7.5, 25.0, 7.25], [8.0, 25.75, 7.5], "edge", "naga")
    m.box("naga_fang_l", [7.0, 24.75, 8.5], [7.5, 25.25, 8.75], "edge", "naga")
    for nm, z0, z1, fz in (("s", 9.5, 9.75, 9.75), ("n", 6.25, 6.5, 6.25)):
        m.box(f"naga_eye_{nm}", [4.0, 26.25, z0], [5.0, 27.0, z1], "ruby", "naga")
        # side frill: flame curl sweeping back along the cheek
        chain(m, f"naga_frill_{nm}", [3.5, 25.0], [
            (180, 1.5, 1.0, 0.5, "gold_ribbed"),
            (157.5, 1.5, 0.75, 0.5, "gold"),
            (135, 1.5, 0.5, 0.5, "gold"),
        ], fz, "naga")
    # crest: one flame sweeping up and back, flicking up at the tip
    chain(m, "naga_crest", [4.5, 27.25], [
        (112.5, 1.75, 1.5, 1.0, "gold_ribbed"),
        (135, 1.75, 1.25, 1.0, "gold"),
        (157.5, 1.75, 1.0, 0.75, "gold"),
        (180, 1.25, 0.75, 0.5, "gold"),
        (135, 0.75, 0.5, 0.5, "gold"),
    ], c, "naga")
    chain(m, "naga_crest_inner", [3.0, 27.5], [
        (135, 1.5, 0.75, 1.25, "red"),
        (157.5, 1.5, 0.5, 1.25, "red"),
    ], c, "naga")
    m.box("naga_crest_gem", [4.0, 27.5, 7.5], [5.0, 28.5, 8.5], "ruby", "naga")

    # blade from the mouth: spine line starts inside the jaws
    p = np.array([6.0, 25.5, 8.0])
    plan = [  # theta, length, w0, w1
        (0.0, 8.0, 4.5, 4.5),
        (-22.5, 7.0, 4.5, 4.0),
        (-45.0, 6.0, 4.0, 3.0),
        (-67.5, 5.0, 3.0, 2.0),
        (-90.0, 3.0, 2.0, 1.0),
    ]
    for i, (th, L, w0, w1) in enumerate(plan):
        ext = (0.0 if i == 0 else 1.0, 0.0 if i == len(plan) - 1 else 1.0)
        p = blade_part(m, f"blade_{i}", p, th, L, w0, w1, "blade", first=(i == 0), ext=ext,
                       dz=i, spine_mat="steel_engraved")
    # gilded spine strip on the first section
    m.box("spine_gold", [8.5, 25.5, 7.4], [14.0, 26.0, 8.6], "gold_ribbed", "blade")
    disp = long_weapon_display([px, -7.5, 8], *bounds(m), hand_scale=0.98, fp_scale=0.8)
    fit_long(m, disp)
    return m, disp


def make_sanab():
    """สนับมือ - gold knuckle duster: four finger rings, lai-engraved strike
    bar topped with four prang crowns, ruby inlays, cord-wrapped palm bar,
    ช่อฟ้า (chofa) roof-finial hooks on both ends."""
    m = Model("thai_sanab")
    z0, z1 = 6.75, 9.25  # depth 2.5
    walls = [0.0, 4.0, 8.0, 12.0, 16.0]  # wall left x; wall width 1, hole width 3
    for i, wx in enumerate(walls):
        m.box(f"wall_{i}", [wx, 0, z0], [wx + 1, 3, z1], "gold", "rings")
    m.box("bar_bottom", [0, -1, z0], [17, 0, z1], "gold_ribbed", "rings")
    m.box("bar_top", [0, 3, z0], [17, 5.5, z1], "gold_lai", "rings")
    m.box("strike_plate", [0.5, 5.5, 6.5], [16.5, 6.5, 9.5], "gold", "strike")
    for i in range(4):
        x = 2.5 + 4 * i
        # prang crown over each knuckle
        m.box(f"crown_{i}_0", [x - 1.25, 6.5, 7], [x + 1.25, 7.5, 9], "gold_ribbed", "strike")
        m.box(f"crown_{i}_1", [x - 0.75, 7.5, 7.5], [x + 0.75, 8.5, 8.5], "red", "strike")
        m.box(f"crown_{i}_2", [x - 0.5, 8.5, 7.5], [x + 0.5, 9.5, 8.5], "gold", "strike")
        m.box(f"crown_{i}_3", [x - 0.25, 9.5, 7.75], [x + 0.25, 10.5, 8.25], "gold", "strike")
    # palm bar
    m.box("strut_l", [2, -3, 7.25], [3.5, -1, 8.75], "gold", "grip")
    m.box("strut_r", [13.5, -3, 7.25], [15, -1, 8.75], "gold", "grip")
    m.box("palm_bar", [2.5, -4.5, 7], [14.5, -3, 9], "cord", "grip")
    m.box("palm_cap_l", [1.5, -4.75, 6.75], [2.5, -2.75, 9.25], "gold_ribbed", "grip")
    m.box("palm_cap_r", [14.5, -4.75, 6.75], [15.5, -2.75, 9.25], "gold_ribbed", "grip")
    m.box("palm_bud_l", [0.5, -4.25, 7.5], [1.5, -3.25, 8.5], "gold", "grip")
    m.box("palm_bud_r", [15.5, -4.25, 7.5], [16.5, -3.25, 8.5], "gold", "grip")
    m.box("palm_jewel_s", [7.75, -4.5, 9], [9.25, -3, 9.5], "emerald", "grip")
    m.box("palm_jewel_n", [7.75, -4.5, 6.5], [9.25, -3, 7], "emerald", "grip")
    # chofa hooks: lean outward from the strike plate ends, then curl up
    for side, x0, sgn in (("l", 0.5, -1), ("r", 16.5, 1)):
        p1 = [x0 + sgn * 0.6, 7.2, 8.0]
        m.cbox(f"chofa_{side}_0", p1, [1.0, 2.5, 1.0], "gold", "strike", rot=("z", -22.5 * sgn, p1))
        p2 = [x0 + sgn * 1.35, 8.7, 8.0]
        m.cbox(f"chofa_{side}_1", p2, [0.75, 1.5, 0.75], "gold", "strike", rot=("z", -45 * sgn, p2))
        p3 = [x0 + sgn * 1.45, 9.55, 8.0]
        m.cbox(f"chofa_{side}_2", p3, [0.5, 0.75, 0.5], "ruby", "strike")

    # display: worn across the fingers. Display frame (vanilla hand): +Y ~ forward,
    # +Z ~ down, X ~ sideways. Map model +X -> forward, +Y (strike) -> down.
    c = np.array([8.0, 8.0, 8.0])
    bmin, bmax = bounds(m)
    bc = (bmin + bmax) / 2
    grip = np.array([8.5, -2.0, 8.0])  # between palm bar and rings
    Rh = np.array([[0, 0, 1], [1, 0, 0], [0, 1, 0]], float)
    s = 0.42
    T = np.array([0, 3.0, 1.0]) - Rh @ (s * (grip - c))
    tp = mk_disp(Rh, s, clampT(T))
    Rf = ry(-90) @ rz(25) @ rz(-90)  # fp: rings row runs up the screen like a blade
    sf = 0.42
    Tf = np.array([1.13, 3.2, 1.13]) - Rf @ (sf * (grip - c))
    fp = mk_disp(Rf, sf, clampT(Tf))
    disp = {"thirdperson_righthand": tp, "firstperson_righthand": fp}
    for k in ("thirdperson", "firstperson"):
        r = disp[k + "_righthand"]
        disp[k + "_lefthand"] = {"rotation": [r["rotation"][0], -r["rotation"][1], -r["rotation"][2]],
                                 "translation": list(r["translation"]), "scale": list(r["scale"])}
    Rg = rx(15) @ ry(-25)
    sg = 0.85
    disp["gui"] = fit_disp(m, Rg, 14.5)
    disp["ground"] = fit_disp(m, np.eye(3), 8.0, (0, 2, 0))
    Rfx = ry(180)
    disp["fixed"] = fit_disp(m, Rfx, 13.0)
    return m, disp


if __name__ == "__main__":
    for i, fn in enumerate((make_dab, make_krabong, make_kiao, make_sanab)):
        m, d = fn()
        size, n = export(m, d, i, OUT)
        print(f"{m.name}: {n} cubes, texture {size}x{size}")
