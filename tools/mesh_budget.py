"""Make a kla_mesh.Mesh cheap to render as a NeoForge OBJ item model.

NeoForge 21.1 ObjModel.makeQuad bakes ONE BakedQuad per OBJ face: a triangle still costs a full quad
(last vertex repeated) and a face with more than 4 vertices is cut to its first 4. So runtime cost of a
mesh item = number of OBJ faces, same as any vanilla item model (no extra per-frame work).

optimize(mesh) cuts that number without changing the look:
  1. drops sub-texel slivers (area < min_area px^2) and exact duplicate faces;
  2. drops buried faces: a face whose sample points all hit, within `bury` px in front of it, a solid face
     turned toward it (back sides of glow decals, faces pressed against another part);
  3. pairs coplanar triangles that share an edge into one convex quad;
  4. leaves every face with 3 or 4 vertices (n-gons split into a quad fan), so write() emits 1 face per quad.
budget_report(mesh) gives the quad count against vanilla references.

Self-check: python -I tools/mesh_budget.py
"""
import math
import time

import numpy as np

VANILLA = {"diamond_sword (generated)": 66, "old Kla cube sword": 228}


def _area_normal(P):
    n = np.zeros(3)
    for i in range(len(P)):
        a, b = P[i], P[(i + 1) % len(P)]
        n += np.array([(a[1] - b[1]) * (a[2] + b[2]), (a[2] - b[2]) * (a[0] + b[0]), (a[0] - b[0]) * (a[1] + b[1])])
    ln = np.linalg.norm(n)
    return ln / 2, (n / ln if ln > 1e-12 else n)


def _planar(P, n, tol):
    c = np.mean(P, axis=0)
    return all(abs(np.dot(p - c, n)) < tol for p in P)


def _convex(P, n):
    s = None
    for i in range(len(P)):
        a, b, c = P[i - 1], P[i], P[(i + 1) % len(P)]
        d = np.dot(np.cross(b - a, c - b), n)
        if abs(d) < 1e-9:
            continue
        if s is None:
            s = d > 0
        elif (d > 0) != s:
            return False
    return True


def _split(mat, P, UV, tol):
    """-> list of faces with 3-4 verts. Planar convex n-gon: quad fan; else triangle fan."""
    n = len(P)
    if n <= 3:
        return [(mat, P, UV)]
    _, nrm = _area_normal(P)
    if n == 4:
        if _planar(P, nrm, tol) and _convex(P, nrm):
            return [(mat, P, UV)]
        return [(mat, [P[0], P[1], P[2]], [UV[0], UV[1], UV[2]]), (mat, [P[0], P[2], P[3]], [UV[0], UV[2], UV[3]])]
    out = []
    i = 1
    while i < n - 1:
        if i + 2 <= n - 1:
            q = [P[0], P[i], P[i + 1], P[i + 2]]
            if _planar(q, nrm, tol) and _convex(q, nrm):
                out.append((mat, q, [UV[0], UV[i], UV[i + 1], UV[i + 2]]))
                i += 2
                continue
        out.append((mat, [P[0], P[i], P[i + 1]], [UV[0], UV[i], UV[i + 1]]))
        i += 1
    return out


def _tri_soup(faces):
    tris = []
    for _, P, _ in faces:
        for i in range(1, len(P) - 1):
            tris.append((P[0], P[i], P[i + 1]))
    return np.array(tris, float).reshape(-1, 3, 3)


def _hits(origins, dirs, T, max_t):
    """Vectorised Moller-Trumbore: does each ray hit, at 1e-4 < t <= max_t, a triangle that FACES it?
    Only an opposing face counts as an occluder (decal back pressed on a surface, two parts face to face);
    a same-facing hit is just the next facet of a bent surface and must not cull."""
    v0, e1, e2 = T[:, 0], T[:, 1] - T[:, 0], T[:, 2] - T[:, 0]
    nt = np.cross(e1, e2)
    nt /= np.linalg.norm(nt, axis=1, keepdims=True) + 1e-12
    res = np.zeros(len(origins), bool)
    for s in range(0, len(origins), 256):
        o, d = origins[s:s + 256, None, :], dirs[s:s + 256, None, :]
        p = np.cross(d, e2[None])
        det = np.einsum("rtk,tk->rt", p, e1)
        ok = np.abs(det) > 1e-12
        inv = np.where(ok, 1.0 / np.where(ok, det, 1.0), 0.0)
        tv = o - v0[None]
        u = np.einsum("rtk,rtk->rt", tv, p) * inv
        q = np.cross(tv, e1[None])
        v = np.einsum("rk,rtk->rt", d[:, 0], q) * inv
        t = np.einsum("tk,rtk->rt", e2, q) * inv
        facing = np.einsum("rk,tk->rt", d[:, 0], nt) < -0.3
        h = ok & facing & (u >= -1e-6) & (v >= -1e-6) & (u + v <= 1 + 1e-6) & (t > 1e-4) & (t <= max_t)
        res[s:s + 256] = h.any(axis=1)
    return res


def _pair_triangles(faces, tol):
    """Merge coplanar triangle pairs sharing an edge (same material, matching UVs) into convex quads."""
    tris = [i for i, f in enumerate(faces) if len(f[1]) == 3]
    edge = {}
    for i in tris:
        P = faces[i][1]
        for k in range(3):
            a, b = tuple(np.round(P[k], 5)), tuple(np.round(P[(k + 1) % 3], 5))
            edge.setdefault(frozenset((a, b)), []).append((i, k))
    used, out = set(), []
    for i in tris:
        if i in used:
            continue
        mat, P, UV = faces[i]
        _, n0 = _area_normal(P)
        best = None
        for k in range(3):
            a, b = tuple(np.round(P[k], 5)), tuple(np.round(P[(k + 1) % 3], 5))
            for j, kj in edge.get(frozenset((a, b)), []):
                if j == i or j in used or faces[j][0] != mat:
                    continue
                Pj, UVj = faces[j][1], faces[j][2]
                _, n1 = _area_normal(Pj)
                if np.dot(n0, n1) < 0.9995:
                    continue
                far = (kj + 2) % 3  # j's vertex not on the shared edge
                # shared edge in i is P[k] -> P[k+1]; insert j's far vertex between them
                Q = [P[(k + 1) % 3], P[(k + 2) % 3], P[k], Pj[far]]
                UQ = [UV[(k + 1) % 3], UV[(k + 2) % 3], UV[k], UVj[far]]
                # UVs on the shared edge must agree (one texture mapping across the quad)
                ia = [m for m in range(3) if np.allclose(Pj[m], P[k], atol=1e-5)]
                ib = [m for m in range(3) if np.allclose(Pj[m], P[(k + 1) % 3], atol=1e-5)]
                if not ia or not ib or not (np.allclose(UVj[ia[0]], UV[k]) and np.allclose(UVj[ib[0]], UV[(k + 1) % 3])):
                    continue
                if _planar(Q, n0, tol) and _convex(Q, n0):
                    best = (j, Q, UQ)
                    break
            if best:
                break
        if best:
            used.update((i, best[0]))
            out.append((mat, best[1], best[2]))
    keep = [f for i, f in enumerate(faces) if i not in used]
    return keep + out


def _uv_affine(P, UV, n, tol=1e-3):
    """True when UV is one affine map of position over all points (so one quad can carry it)."""
    c = np.mean(P, axis=0)
    e1 = P[1] - P[0]
    e1 = e1 / (np.linalg.norm(e1) + 1e-12)
    e2 = np.cross(n, e1)
    A = np.array([[np.dot(p - c, e1), np.dot(p - c, e2), 1.0] for p in P])
    B = np.array(UV, float)
    coef, *_ = np.linalg.lstsq(A, B, rcond=None)
    return np.abs(A @ coef - B).max() < tol


def _merge_quads(faces, tol):
    """Repeatedly join two coplanar quads sharing an edge when the union is a convex quad with one UV map
    (straight runs of a pole or blade strip)."""
    changed = True
    while changed:
        changed = False
        edge = {}
        for i, (mat, P, _) in enumerate(faces):
            if len(P) != 4:
                continue
            for k in range(4):
                edge.setdefault(frozenset((tuple(np.round(P[k], 5)), tuple(np.round(P[(k + 1) % 4], 5)))), []).append((i, k))
        dead, new = set(), []
        for lst in edge.values():
            if len(lst) != 2:
                continue
            (i, ki), (j, kj) = lst
            if i in dead or j in dead or faces[i][0] != faces[j][0]:
                continue
            _, Pi, Ui = faces[i]
            _, Pj, Uj = faces[j]
            _, ni = _area_normal(Pi)
            _, nj = _area_normal(Pj)
            if np.dot(ni, nj) < 0.9999:
                continue
            # i: ... a=Pi[ki] -> b=Pi[ki+1] shared; j walks it b -> a. Union: b, i-rest..., a, j-rest...
            Q = [Pi[(ki + 1 + m) % 4] for m in range(4)]          # b, c, d, a
            UQ = [Ui[(ki + 1 + m) % 4] for m in range(4)]
            R = [Pj[(kj + 1 + m) % 4] for m in range(4)]          # a, e, f, b (j's order starting after b->a)
            UR = [Uj[(kj + 1 + m) % 4] for m in range(4)]
            poly = Q[1:3] + [Q[3]] + R[1:3] + [R[3]]               # c, d, a, e, f, b
            upoly = UQ[1:3] + [UQ[3]] + UR[1:3] + [UR[3]]
            # drop the two shared vertices when collinear with their neighbours
            out, uout = [], []
            for m in range(6):
                p0, p1, p2 = poly[m - 1], poly[m], poly[(m + 1) % 6]
                if np.linalg.norm(np.cross(p1 - p0, p2 - p1)) < 1e-6 * max(1.0, np.linalg.norm(p2 - p0)) ** 2:
                    continue
                out.append(p1)
                uout.append(upoly[m])
            if len(out) != 4 or not _planar(out, ni, tol) or not _convex(out, ni):
                continue
            if not _uv_affine(np.array(poly), upoly, ni):
                continue
            dead.update((i, j))
            new.append((faces[i][0], out, uout))
            changed = True
        faces = [f for i, f in enumerate(faces) if i not in dead] + new
    return faces


def optimize(mesh, min_area=0.02, bury=0.3, planar_tol=0.02, solid_mats=("solid",), verbose=True):
    t0 = time.perf_counter()
    before = len(mesh.polys)
    faces, seen = [], set()
    for mat, P, UV in mesh.polys:
        P = [np.asarray(p, float) for p in P]
        area, _ = _area_normal(P)
        if area < min_area:
            continue
        key = (mat, tuple(sorted(tuple(np.round(p, 4)) for p in P)), tuple(np.round(_area_normal(P)[1], 3)))
        if key in seen:
            continue
        seen.add(key)
        faces.append((mat, P, list(UV)))
    n_small = before - len(faces)
    # buried faces: every sample point (centre + 4 points pulled toward it) blocked by solid within `bury`
    T = _tri_soup([f for f in faces if f[0] in solid_mats])
    origins, dirs, owner = [], [], []
    for idx, (_, P, _) in enumerate(faces):
        _, n = _area_normal(P)
        c = np.mean(P, axis=0)
        samples = [c] + [c + 0.7 * (p - c) for p in P]
        for s in samples:
            origins.append(s + n * 1e-3)
            dirs.append(n)
            owner.append(idx)
    hit = _hits(np.array(origins), np.array(dirs), T, bury) if len(T) else np.zeros(len(origins), bool)
    owner = np.array(owner)
    buried = {i for i in range(len(faces)) if hit[owner == i].all()}
    faces = [f for i, f in enumerate(faces) if i not in buried]
    split = [g for f in faces for g in _split(*f, planar_tol)]
    merged = _merge_quads(_pair_triangles(split, planar_tol), planar_tol)
    mesh.polys = merged
    stats = dict(before=before, small_or_dup=n_small, buried=len(buried), after=len(merged),
                 tris=sum(len(f[1]) == 3 for f in merged), ms=round((time.perf_counter() - t0) * 1000))
    if verbose:
        print(f"  optimize {mesh.name}: {stats}")
    return stats


def baked_quads(mesh):
    """Faces NeoForge will bake (after optimize every poly is one face)."""
    return sum(1 if len(P) <= 4 else math.ceil((len(P) - 2) / 2) for _, P, _ in mesh.polys)


def budget_report(mesh, budget):
    q = baked_quads(mesh)
    ref = ", ".join(f"{k} {v}" for k, v in VANILLA.items())
    flag = "OK" if q <= budget else "OVER"
    print(f"  {mesh.name}: {q} baked quads (budget {budget}, {flag}; {ref})")
    return q <= budget


# ---------------------------------------------------------------- self-check
if __name__ == "__main__":
    import os
    import sys
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    import kla_mesh as km

    m = km.Mesh("selftest")
    m.box("solid", "steel", (0, 0, 0), (4, 4, 4))                       # 6 quads, all visible
    uv = [km.ramp_uv("ember", 0.5)] * 4
    m.poly("glow", [(1, 1, 4.05), (3, 1, 4.05), (3, 3, 4.05), (1, 3, 4.05)], uv, both=True)  # decal: back side buried
    m.poly("solid", [(0, 0, 0), (1e-3, 0, 0), (0, 1e-3, 0)], uv[:3])    # sliver
    m.poly("solid", [(5, 0, 0), (7, 0, 0), (7, 2, 0)], uv[:3])          # two coplanar tris -> one quad
    m.poly("solid", [(5, 0, 0), (7, 2, 0), (5, 2, 0)], uv[:3])
    # a 1x6 strip of coplanar quads with one UV map must merge into a single quad
    for k in range(6):
        m.poly("solid", [(10, k, 0), (11, k, 0), (11, k + 1, 0), (10, k + 1, 0)],
               [(0.1, 0.01 * k), (0.2, 0.01 * k), (0.2, 0.01 * (k + 1)), (0.1, 0.01 * (k + 1))])
    st = optimize(m, verbose=False)
    assert st["buried"] == 1, st
    assert st["small_or_dup"] == 1, st
    assert baked_quads(m) == 6 + 1 + 1 + 1, (baked_quads(m), st)
    assert all(len(P) in (3, 4) for _, P, _ in m.polys)
    print("selftest ok", st)
