"""Tiny mesh toolkit for Kla's weapons -> Wavefront OBJ + MTL + palette atlas (NeoForge `neoforge:obj` loader).

Units are model pixels (16 = one block), y up, same frame as the old cube models, so the display
transforms from weapon_kit carry over. Colour comes from a ramp atlas: each vertex carries a ramp
position t (0 dark .. 1 bright), the UV interpolates it, so metal gets smooth stepped gradients.
Materials: solid (Ka 0), glow (Ka 1 -> full-bright via emissive_ambient), cloth (alpha fringe in atlas).
"""
import json
import math
import os

import numpy as np
from PIL import Image

ATLAS = 64
STRIP_H = 4
RAMP_ROWS = {"steel": 0, "gold": 1, "iron": 2, "ember": 3, "leather": 4}
CLOTH = (0, 24, 32, 56)  # atlas rect x0,y0,x1,y1


def ramp_uv(name, t):
    t = min(1.0, max(0.0, t))
    u = (0.5 + t * (ATLAS - 1.0)) / ATLAS
    v = (RAMP_ROWS[name] * STRIP_H + STRIP_H / 2) / ATLAS
    return (u, v)


def cloth_uv(u, v):
    x0, y0, x1, y1 = CLOTH
    return ((x0 + 0.5 + u * (x1 - x0 - 1)) / ATLAS, (y0 + 0.5 + v * (y1 - y0 - 1)) / ATLAS)


def build_atlas(ramps, cloth_cols, path):
    """ramps: {name: [rgba,...]}; cloth_cols: dict(base, fold, edge_a, edge_b, fringe)."""
    img = np.zeros((ATLAS, ATLAS, 4), np.uint8)
    for name, row in RAMP_ROWS.items():
        cols = ramps[name]
        for x in range(ATLAS):
            img[row * STRIP_H:(row + 1) * STRIP_H, x] = cols[min(len(cols) - 1, x * len(cols) // ATLAS)]
    x0, y0, x1, y1 = CLOTH
    w, h = x1 - x0, y1 - y0
    for y in range(h):
        for x in range(w):
            c = cloth_cols["base"]
            if x % 4 == 1:
                c = cloth_cols["fold"]
            if x < 2:
                c = cloth_cols["edge_a"]
            if x >= w - 2:
                c = cloth_cols["edge_b"]
            if y == h - 7:
                c = cloth_cols["edge_a"]
            if y >= h - 5 and (x + y) % 2 == 0:
                c = (0, 0, 0, 0)  # zig-zag fringe cut
            img[y0 + y, x0 + x] = c
    Image.fromarray(img, "RGBA").save(path)


class Mesh:
    def __init__(self, name):
        self.name = name
        self.polys = []  # (mat, [pos], [uv])
        self.paints = []  # callables(img) run on the atlas after it is built

    def poly(self, mat, P, UV, ref=None, both=False):
        P = [np.array(p, float) for p in P]
        keep = [0]
        for i in range(1, len(P)):  # drop duplicate neighbours (collapsed tips)
            if np.linalg.norm(P[i] - P[keep[-1]]) > 1e-6:
                keep.append(i)
        if len(keep) > 1 and np.linalg.norm(P[keep[-1]] - P[keep[0]]) < 1e-6:
            keep.pop()
        if len(keep) < 3:
            return
        P = [P[i] for i in keep]
        UV = [UV[i] for i in keep]
        n = np.zeros(3)
        for i in range(len(P)):  # Newell normal
            a, b = P[i], P[(i + 1) % len(P)]
            n += np.array([(a[1] - b[1]) * (a[2] + b[2]), (a[2] - b[2]) * (a[0] + b[0]), (a[0] - b[0]) * (a[1] + b[1])])
        if np.linalg.norm(n) < 1e-9:
            return
        if ref is not None and np.dot(n, sum(P) / len(P) - np.array(ref, float)) < 0:
            P, UV = P[::-1], UV[::-1]
        self.polys.append((mat, P, UV))
        if both:
            self.polys.append((mat, P[::-1], UV[::-1]))

    # ---- shapes -------------------------------------------------------
    def loft(self, mat, ramp, rings, ts, cap_start=False, cap_end=False, closed=True, mat_override=None):
        """rings: list of rings (list of 3D pts), ts: matching ramp positions. Faces joined between neighbours."""
        cen = [np.mean(np.array(r), axis=0) for r in rings]
        for i in range(len(rings) - 1):
            ref = (cen[i] + cen[i + 1]) / 2
            n = len(rings[i])
            for j in range(n if closed else n - 1):
                k = (j + 1) % n
                P = [rings[i][j], rings[i][k], rings[i + 1][k], rings[i + 1][j]]
                T = [ts[i][j], ts[i][k], ts[i + 1][k], ts[i + 1][j]]
                self.poly(mat, P, [ramp_uv(ramp, t) for t in T], ref=ref)
        for cap, idx in ((cap_start, 0), (cap_end, -1)):
            if cap:
                r, t = rings[idx], ts[idx]
                other = cen[1] if idx == 0 else cen[-2]
                self.poly(mat, r, [ramp_uv(ramp, x) for x in t], ref=cen[idx] - (other - cen[idx]))

    def lathe(self, mat, ramp, profile, seg=12, c=(8.0, 8.0), phi0=2.3, amp=0.25, caps=True, phase=0.0):
        """Revolve profile [(r, y, t)] round the vertical axis at (x=c[0], z=c[1]); t gets baked side light."""
        rings, ts = [], []
        for r, y, t in profile:
            ring, tt = [], []
            for s in range(seg):
                a = 2 * math.pi * s / seg + phase
                ring.append((c[0] + r * math.cos(a), y, c[1] + r * math.sin(a)))
                tt.append(min(1.0, max(0.0, t + amp * math.cos(a - phi0))))
            rings.append(ring)
            ts.append(tt)
        self.loft(mat, ramp, rings, ts, cap_start=caps and profile[0][0] > 0.05, cap_end=caps and profile[-1][0] > 0.05)

    def box(self, mat, ramp, lo, hi, t=(0.9, 0.3, 0.7, 0.55, 0.45, 0.6)):
        """Axis box; t = top, bottom, +z, -z, +x, -x ramp positions."""
        (x0, y0, z0), (x1, y1, z1) = lo, hi
        ctr = ((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2)
        faces = [((x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1), t[0]),
                 ((x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1), t[1]),
                 ((x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1), t[2]),
                 ((x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0), t[3]),
                 ((x1, y0, z0), (x1, y0, z1), (x1, y1, z1), (x1, y1, z0), t[4]),
                 ((x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0), t[5])]
        for a, b, c, d, tt in faces:
            self.poly(mat, [a, b, c, d], [ramp_uv(ramp, tt)] * 4, ref=ctr)

    def pyramid(self, mat, ramp, base, apex, tb=0.7, ta=1.0):
        """base: list of 3D pts (ring), apex point."""
        ctr = (np.mean(np.array(base), axis=0) + np.array(apex)) / 2
        n = len(base)
        for j in range(n):
            self.poly(mat, [base[j], base[(j + 1) % n], apex],
                      [ramp_uv(ramp, tb), ramp_uv(ramp, tb), ramp_uv(ramp, ta)], ref=ctr)
        self.poly(mat, base, [ramp_uv(ramp, tb)] * n, ref=ctr)

    def gem(self, center, size=(0.7, 0.9, 0.4), axis_z=1, t=0.85):
        """Glowing diamond proud of a face (apex towards +z when axis_z=1, -z when -1)."""
        cx, cy, cz = center
        sx, sy, sz = size
        ring = [(cx - sx, cy, cz), (cx, cy + sy, cz), (cx + sx, cy, cz), (cx, cy - sy, cz)]
        self.pyramid("glow", "ember", ring, (cx, cy, cz + axis_z * sz), tb=0.55, ta=t)

    def ribbon(self, top, length, width, angle_deg, wave=0.35, steps=10, z_wave_phase=0.0):
        """Silk ribbon hanging from `top`, flared by angle about z; gently waved in z; both sides drawn."""
        a = math.radians(angle_deg)
        d = np.array([math.sin(a), -math.cos(a), 0.0])   # down the ribbon
        wv = np.array([math.cos(a), math.sin(a), 0.0])    # across the ribbon
        top = np.array(top, float)
        rows = []
        for i in range(steps + 1):
            s = i / steps
            z = wave * math.sin(s * 5.0 + z_wave_phase) * s
            c = top + d * (length * s) + np.array([0, 0, z])
            rows.append((c - wv * width / 2, c + wv * width / 2, s))
        for i in range(steps):
            l0, r0, s0 = rows[i]
            l1, r1, s1 = rows[i + 1]
            self.poly("cloth", [l0, r0, r1, l1],
                      [cloth_uv(0, s0), cloth_uv(1, s0), cloth_uv(1, s1), cloth_uv(0, s1)], both=True)

    # ---- bounds / export ---------------------------------------------
    def bounds(self):
        pts = np.array([p for _, P, _ in self.polys for p in P])
        return pts.min(0), pts.max(0)

    def write(self, outdir, atlas_png_name, resource_ns="remanaoriginssch"):
        vs, vts, vns, idx = {}, {}, {}, {}
        lines_v, lines_vt, lines_vn, faces = [], [], [], {}

        def key(store, lst, val, fmt):
            k = tuple(round(float(x), 5) for x in val)
            if k not in store:
                store[k] = len(store) + 1
                lst.append(fmt % k)
            return store[k]

        for mat, P, UV in self.polys:
            n = np.zeros(3)
            for i in range(len(P)):
                a, b = P[i], P[(i + 1) % len(P)]
                n += np.array([(a[1] - b[1]) * (a[2] + b[2]), (a[2] - b[2]) * (a[0] + b[0]), (a[0] - b[0]) * (a[1] + b[1])])
            n /= np.linalg.norm(n)
            ni = key(vns, lines_vn, n, "vn %.5f %.5f %.5f")
            vi = [key(vs, lines_v, (p[0] / 16, p[1] / 16, p[2] / 16), "v %.5f %.5f %.5f") for p in P]
            ti = [key(vts, lines_vt, (u, 1 - v), "vt %.5f %.5f") for u, v in UV]  # standard OBJ: v up
            # one OBJ face = one baked quad in NeoForge; mesh_budget.optimize() makes 4-vert faces planar + convex
            if getattr(self, "quads_ok", False) and len(P) == 4:
                tris = [(0, 1, 2, 3)]
            else:
                tris = [(0, i, i + 1) for i in range(1, len(P) - 1)]
            for t in tris:
                faces.setdefault(mat, []).append("f " + " ".join(f"{vi[q]}/{ti[q]}/{ni}" for q in t))
        os.makedirs(outdir, exist_ok=True)
        obj = os.path.join(outdir, self.name + ".obj")
        with open(obj, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(f"# {self.name} generated by kla_mesh.py\nmtllib {self.name}.mtl\no {self.name}\n")
            fh.write("\n".join(lines_v) + "\n" + "\n".join(lines_vt) + "\n" + "\n".join(lines_vn) + "\n")
            for mat, fl in faces.items():
                fh.write(f"usemtl kla_{mat}\n" + "\n".join(fl) + "\n")
        with open(os.path.join(outdir, self.name + ".mtl"), "w", encoding="utf-8", newline="\n") as fh:
            for mat in ("solid", "glow", "cloth"):
                ka = "1 1 1" if mat == "glow" else "0 0 0"
                fh.write(f"newmtl kla_{mat}\nKa {ka}\nKd 1 1 1\nd 1\nmap_Kd #tex\n\n")
        return obj


def cyl_x(m, mat, ramp, x0, x1, y, z, r, seg=10, t=0.5, amp=0.3):
    """Cylinder lying along x (for palm bars)."""
    rings, ts = [], []
    for x in (x0, x1):
        ring, tt = [], []
        for s in range(seg):
            a = 2 * math.pi * s / seg
            ring.append((x, y + r * math.cos(a), z + r * math.sin(a)))
            tt.append(min(1.0, max(0.0, t + amp * math.cos(a - 2.3))))
        rings.append(ring)
        ts.append(tt)
    m.loft(mat, ramp, rings, ts, cap_start=True, cap_end=True)
