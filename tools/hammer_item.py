"""War Hammer item from the user's Blockbench model: python -I tools/hammer_item.py [path/to/Hammer.bbmodel]

Reads cubes (with element rotation) and mesh elements from the .bbmodel, writes an OBJ item model through the
same pipeline as the Kla weapons (mesh_budget.optimize, 32 px icon on a 2-quad plane, separate_transforms LOD).
"""
import base64
import io
import json
import math
import os
import shutil
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import numpy as np
from PIL import Image

import kla_mesh as km
import kla_mesh_weapons as W
import kla_ref_weapons as K
import mesh_budget as MB

SRC = r"C:\Users\j0ka9\Downloads\Hammer (1).bbmodel"
NAME = "hammer"
GRIP = [0.0, 6.0, 0.0]           # on the leather wrap between the two bands (y 4.3-7.7), just above the pommel
HAND_SCALE, FP_SCALE = 0.46, 0.32


def rot_matrix(r):
    """Blockbench element rotation (degrees), Euler ZYX: X applied first."""
    ax, ay, az = (math.radians(v) for v in r)
    Rx = np.array([[1, 0, 0], [0, math.cos(ax), -math.sin(ax)], [0, math.sin(ax), math.cos(ax)]])
    Ry = np.array([[math.cos(ay), 0, math.sin(ay)], [0, 1, 0], [-math.sin(ay), 0, math.cos(ay)]])
    Rz = np.array([[math.cos(az), -math.sin(az), 0], [math.sin(az), math.cos(az), 0], [0, 0, 1]])
    return Rz @ Ry @ Rx


# corners per face, seen from outside: top-left, top-right, bottom-right, bottom-left
FACES = {
    "north": lambda a, b: [(b[0], b[1], a[2]), (a[0], b[1], a[2]), (a[0], a[1], a[2]), (b[0], a[1], a[2])],
    "south": lambda a, b: [(a[0], b[1], b[2]), (b[0], b[1], b[2]), (b[0], a[1], b[2]), (a[0], a[1], b[2])],
    "east": lambda a, b: [(b[0], b[1], b[2]), (b[0], b[1], a[2]), (b[0], a[1], a[2]), (b[0], a[1], b[2])],
    "west": lambda a, b: [(a[0], b[1], a[2]), (a[0], b[1], b[2]), (a[0], a[1], b[2]), (a[0], a[1], a[2])],
    "up": lambda a, b: [(a[0], b[1], a[2]), (b[0], b[1], a[2]), (b[0], b[1], b[2]), (a[0], b[1], b[2])],
    "down": lambda a, b: [(a[0], a[1], b[2]), (b[0], a[1], b[2]), (b[0], a[1], a[2]), (a[0], a[1], a[2])],
}


def load(path, min_size=0.0):
    """min_size > 0 drops cubes whose longest side is below it (the far tier: studs and rivets under ~2 px)."""
    d = json.load(open(path, encoding="utf-8"))
    tex = d["textures"][0]
    uw, uh = tex.get("uv_width", d["resolution"]["width"]), tex.get("uv_height", d["resolution"]["height"])
    img = Image.open(io.BytesIO(base64.b64decode(tex["source"].split(",", 1)[1]))).convert("RGBA")
    m = km.Mesh(NAME)
    off = np.array([8.0, 0.0, 8.0])  # centre the handle on the item's x/z centre
    for e in d["elements"]:
        if e.get("export") is False or e.get("visibility") is False:
            continue
        R = rot_matrix(e.get("rotation", [0, 0, 0]))
        o = np.array(e.get("origin", [0, 0, 0]), float)
        if e.get("type", "cube") == "cube":
            a, b = np.array(e["from"], float), np.array(e["to"], float)
            if max(b - a) < min_size:
                continue
            ref = R @ ((a + b) / 2 - o) + o + off
            for fname, f in e["faces"].items():
                if f.get("texture") is None or fname not in FACES:
                    continue
                u0, v0, u1, v1 = f["uv"]
                P = [R @ (np.array(p) - o) + o + off for p in FACES[fname](a, b)]
                UV = [(u0 / uw, v0 / uh), (u1 / uw, v0 / uh), (u1 / uw, v1 / uh), (u0 / uw, v1 / uh)]
                m.poly("solid", P, UV, ref=ref)
        else:  # mesh: vertices relative to the element origin
            V = {k: R @ np.array(v, float) + o + off for k, v in e["vertices"].items()}
            centre = sum(V.values()) / len(V)
            for f in e["faces"].values():
                ks = list(f["vertices"])
                if len(ks) < 3:
                    continue
                if len(ks) == 4:  # Blockbench does not store quads in cyclic order: sort round the centroid
                    c = sum(V[k] for k in ks) / 4
                    n = np.cross(V[ks[1]] - V[ks[0]], V[ks[2]] - V[ks[0]])
                    if np.linalg.norm(n) < 1e-9:
                        n = np.cross(V[ks[2]] - V[ks[0]], V[ks[3]] - V[ks[0]])
                    n /= np.linalg.norm(n)
                    ax_ = V[ks[0]] - c
                    ax_ /= np.linalg.norm(ax_)
                    ay_ = np.cross(n, ax_)
                    ks.sort(key=lambda k: math.atan2(np.dot(V[k] - c, ay_), np.dot(V[k] - c, ax_)))
                m.poly("solid", [V[k] for k in ks], [(f["uv"][k][0] / uw, f["uv"][k][1] / uh) for k in ks], ref=centre)
    return m, img


def build(path=SRC):
    mesh, img = load(path)
    before = len(mesh.polys)
    MB.optimize(mesh, verbose=False)
    mesh.quads_ok = True
    disp = W.display_for(mesh, [8.0 + GRIP[0], GRIP[1], 8.0 + GRIP[2]], HAND_SCALE, FP_SCALE)
    W.export(mesh, disp)  # writes obj/mtl/json and a ramp atlas png; the real texture replaces it below
    png = os.path.join(W.OUT, NAME + ".png")
    img.save(png)
    atlas = np.array(img)
    icon_png = os.path.join(W.OUT, NAME + "_icon.png")
    K.render_icon(mesh, atlas, -45, icon_png)
    jpath = os.path.join(W.OUT, NAME + ".json")
    js = K.lod_json(NAME, json.load(open(jpath, encoding="utf-8")))
    json.dump(js, open(jpath, "w", encoding="utf-8"), indent=1)
    for src, sub in ((png, "textures/item"), (icon_png, "textures/item"), (jpath, "models/item")):
        shutil.copy(src, os.path.join(W.ASSETS, sub))
    far, _ = load(path, min_size=1.8)  # far tier, same texture and display (client/FarModels)
    MB.optimize(far, verbose=False)
    far.quads_ok = True
    far.name = NAME + "_far"
    W.export(far, disp)
    os.remove(os.path.join(W.ASSETS, "textures/item", far.name + ".png"))
    fj = json.load(open(os.path.join(W.OUT, far.name + ".json"), encoding="utf-8"))
    fj["textures"] = {"particle": f"{W.NS}:item/{NAME}", "tex": f"{W.NS}:item/{NAME}"}
    json.dump(K.lod_json(NAME, fj), open(os.path.join(W.ASSETS, "models/item", far.name + ".json"), "w", encoding="utf-8"), indent=1)
    lo, hi = mesh.bounds()
    print(f"hammer: {before} faces -> {MB.baked_quads(mesh)} hand quads, far tier {MB.baked_quads(far)}; bounds {lo.round(1)} {hi.round(1)}")
    return mesh


if __name__ == "__main__":
    m = build(sys.argv[1] if len(sys.argv) > 1 else SRC)
    assert MB.baked_quads(m) > 100, "hammer lost most of its faces"
