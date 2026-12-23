#!/usr/bin/env python3
"""Audit and normalize the 380 shipped dot-matrix expressions.

Checks every Anim/<Gender>/*.json file for:
  * face centering in the canonical 600x400 canvas;
  * each eyebrow's horizontal alignment with its eye socket;
  * blink geometry (eyelid travel needed to close the eye per side);
  * Android cel_expressions.bin parity with the JSON source.

With --fix it shifts faces to x=300 and centres each eyebrow over its eye
socket while preserving every expression's intentional asymmetry (raised
brows, side-eye pupils, winks, etc.). With --preview-dir it renders every
expression at rest, half-blink and full-blink to PNG contact sheets.
"""
from __future__ import annotations

import argparse
import json
import math
import struct
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ANIM = ROOT / "cellium" / "ui" / "avatar" / "Anim"
BINARY = ROOT.parent / "app" / "src" / "main" / "assets" / "cel_expressions.bin"
GENDERS = ("Female", "Male", "Chibi", "Detailed Female", "Detailed Male")
KINDS = (
    "eyelid", "eyebrow", "icon", "stem", "bottom_bar", "mid_bar",
    "exclamation", "blush", "tear", "perm_blush", "cartoon_sweat", "dust",
)
CENTER = 300.0


def _by_side(points):
    by = defaultdict(list)
    for p in points:
        if isinstance(p, (list, tuple)) and len(p) >= 4:
            by[(str(p[2]), bool(p[3]))].append((float(p[0]), float(p[1])))
    return by


def _bbox_center_x(pts):
    if not pts:
        return None
    xs = [p[0] for p in pts]
    return (min(xs) + max(xs)) * 0.5


def _face_center(points):
    by = _by_side(points)
    left = _bbox_center_x(by.get(("eyelid", True), []))
    right = _bbox_center_x(by.get(("eyelid", False), []))
    if left is not None and right is not None:
        return (left + right) * 0.5
    for fallback in ("icon", "eyebrow", "stem", "mid_bar"):
        left = _bbox_center_x(by.get((fallback, True), []))
        right = _bbox_center_x(by.get((fallback, False), []))
        if left is not None and right is not None:
            return (left + right) * 0.5
    if left is not None:
        return left
    if right is not None:
        return right
    # Crash expressions have only icon/dust particles; their dust cloud is the
    # face silhouette, so centre that instead of the lopsided crash glyph.
    dust_pts = by.get(("dust", True), []) + by.get(("dust", False), [])
    if dust_pts:
        return _bbox_center_x(dust_pts)
    all_pts = [(float(p[0]), float(p[1])) for p in points if len(p) >= 4]
    return _bbox_center_x(all_pts)


def _eyebrow_offsets(points):
    by = _by_side(points)
    out = []
    for left in (True, False):
        lid = _bbox_center_x(by.get(("eyelid", left), []))
        brow = _bbox_center_x(by.get(("eyebrow", left), []))
        if lid is not None and brow is not None:
            out.append((left, brow - lid))
    return out


def blink_gaps(points):
    """Per-side downward eyelid travel needed to close each eye."""
    by = _by_side(points)
    gaps = {}
    for left in (True, False):
        lids = by.get(("eyelid", left), [])
        eye_kinds = [k for k in ("stem", "mid_bar", "bottom_bar") if by.get((k, left))]
        if not lids or not eye_kinds:
            gaps[left] = 0.0
            continue
        lid_bottom = max(p[1] for p in lids)
        eye_bottom = max(
            [p[1] for p in lids]
            + [p[1] for k in eye_kinds for p in by.get((k, left), [])]
        )
        gaps[left] = max(0.0, round(eye_bottom - lid_bottom, 3))
    return gaps


def _num(value):
    value = round(float(value), 3)
    if abs(value - round(value)) < 1e-9:
        return int(round(value))
    return value


def _round_points(points):
    out = []
    for p in points:
        out.append([_num(p[0]), _num(p[1]), str(p[2]), bool(p[3])])
    return out


def _shift_points(points, dx, dy=0.0, kind=None, left=None):
    out = []
    for p in points:
        x, y, k, side = float(p[0]), float(p[1]), str(p[2]), bool(p[3])
        if (kind is None or k == kind) and (left is None or side == left):
            x += dx
            y += dy
        out.append([round(x, 3), round(y, 3), k, side])
    return out


def load_all():
    data = {}
    for gender in GENDERS:
        folder = ANIM / gender
        for path in sorted(folder.glob("*.json")):
            raw = json.loads(path.read_text(encoding="utf-8"))
            data[(gender, path.stem)] = (path, raw)
    return data


def audit(data):
    stats = {}
    for gender in GENDERS:
        rows = [(name, raw) for (g, name), (_p, raw) in data.items() if g == gender]
        face_err = []
        brow_err = []
        blink_enabled = 0
        blink_zero = []
        for name, raw in rows:
            pts = raw.get("points", [])
            fc = _face_center(pts)
            if fc is not None:
                face_err.append(abs(fc - CENTER))
            brow_err.extend(abs(dx) for _left, dx in _eyebrow_offsets(pts))
            if raw.get("blink_enabled", True):
                blink_enabled += 1
                gaps = blink_gaps(pts)
                if any(g <= 0 for g in gaps.values()):
                    blink_zero.append((name, gaps))
        stats[gender] = {
            "expressions": len(rows),
            "face_max_error": round(max(face_err), 3) if face_err else 0.0,
            "brow_max_error": round(max(brow_err), 3) if brow_err else 0.0,
            "brow_mean_error": round(sum(brow_err) / len(brow_err), 3) if brow_err else 0.0,
            "blink_enabled": blink_enabled,
            "closed_eye_expressions": blink_zero,
        }
    return stats


def fix(data):
    changed_faces = 0
    changed_brows = 0
    max_face_shift = 0.0
    max_brow_shift = 0.0
    for key, (path, raw) in sorted(data.items()):
        pts = raw.get("points", [])
        fc = _face_center(pts)
        if fc is not None and abs(CENTER - fc) > 0.05:
            dx = round(CENTER - fc, 3)
            if abs(dx) <= 20.0:
                pts = _shift_points(pts, dx)
                max_face_shift = max(max_face_shift, abs(dx))
                changed_faces += 1
        # Centre each eyebrow over its eye socket, preserving width and height.
        by = _by_side(pts)
        for left in (True, False):
            lid_cx = _bbox_center_x(by.get(("eyelid", left), []))
            brow_pts = by.get(("eyebrow", left), [])
            brow_cx = _bbox_center_x(brow_pts)
            if lid_cx is not None and brow_cx is not None and abs(lid_cx - brow_cx) > 0.05:
                dx = round(lid_cx - brow_cx, 3)
                pts = _shift_points(pts, dx, kind="eyebrow", left=left)
                max_brow_shift = max(max_brow_shift, abs(dx))
                by = _by_side(pts)
                changed_brows += 1
        raw["points"] = _round_points(pts)
        path.write_text(json.dumps(raw, ensure_ascii=False, indent=2, allow_nan=False), encoding="utf-8")
    return {
        "changed_faces": changed_faces,
        "changed_brows": changed_brows,
        "max_face_shift": round(max_face_shift, 3),
        "max_brow_shift": round(max_brow_shift, 3),
    }


def read_binary():
    if not BINARY.is_file():
        return None
    raw = BINARY.read_bytes()
    if raw[:4] != b"CEL1":
        return None
    idx = 4
    count = struct.unpack_from(">i", raw, idx)[0]
    idx += 4
    out = {}
    for _ in range(count):
        gidx = raw[idx]
        flags = raw[idx + 1]
        idx += 2
        nlen = struct.unpack_from(">H", raw, idx)[0]
        idx += 2
        name = raw[idx:idx + nlen].decode("utf-8")
        idx += nlen
        ldep, rdep, ldip, rdip, fade = struct.unpack_from(">fffff", raw, idx)
        idx += 20
        pc = struct.unpack_from(">H", raw, idx)[0]
        idx += 2
        pts = []
        for _j in range(pc):
            x, y, ks = struct.unpack_from(">hhB", raw, idx)
            idx += 5
            pts.append((round(x / 10.0, 1), round(y / 10.0, 1), KINDS[ks & 0x7F], bool(ks & 0x80)))
        gender = GENDERS[gidx] if gidx < len(GENDERS) else str(gidx)
        out[(gender, name)] = {
            "points": pts,
            "flags": flags,
            "left_depth": ldep,
            "right_depth": rdep,
            "left_dip": ldip,
            "right_dip": rdip,
            "fade": fade,
        }
    return out


def binary_mismatches(data):
    binary = read_binary()
    if binary is None:
        return None
    mismatches = []
    for key, (_path, raw) in sorted(data.items()):
        b = binary.get(key)
        if b is None:
            mismatches.append((key, "missing from binary"))
            continue
        jp = []
        for p in raw.get("points", []):
            jp.append((round(float(p[0]), 1), round(float(p[1]), 1), str(p[2]), bool(p[3])))
        bp = b["points"]
        if len(jp) != len(bp):
            mismatches.append((key, f"point count {len(jp)} != {len(bp)}"))
            continue
        bad = 0
        for a, c in zip(jp, bp):
            if a[2] != c[2] or a[3] != c[3] or abs(a[0] - c[0]) > 0.11 or abs(a[1] - c[1]) > 0.11:
                bad += 1
        if bad:
            mismatches.append((key, f"{bad} point(s) differ"))
    if len(binary) != len(data):
        mismatches.append((("binary", "*"), f"entry count {len(binary)} != {len(data)}"))
    return mismatches


def render_previews(data, out_dir: Path):
    from PIL import Image, ImageDraw
    out_dir.mkdir(parents=True, exist_ok=True)
    colors = {
        "eyelid": (168, 85, 247), "eyebrow": (192, 132, 252),
        "mid_bar": (168, 85, 247), "bottom_bar": (168, 85, 247),
        "stem": (248, 244, 255), "blush": (244, 114, 182),
        "perm_blush": (244, 114, 182), "tear": (56, 189, 248),
        "cartoon_sweat": (103, 232, 249), "exclamation": (248, 113, 113),
        "icon": (192, 132, 252), "dust": (245, 248, 255),
    }
    layer = {k: i for i, k in enumerate(("blush", "perm_blush", "dust", "bottom_bar", "mid_bar", "stem", "icon", "tear", "cartoon_sweat", "exclamation", "eyelid", "eyebrow"))}

    def draw_expression(raw, progress):
        img = Image.new("RGB", (600, 400), (5, 7, 17))
        d = ImageDraw.Draw(img)
        pts = raw.get("points", [])
        gaps = blink_gaps(pts)
        by = _by_side(pts)
        lid_bottom = {}
        for left in (True, False):
            lids = by.get(("eyelid", left), [])
            lid_bottom[left] = max((p[1] for p in lids), default=0.0)
        order = sorted(range(len(pts)), key=lambda i: (layer.get(str(pts[i][2]), 4), i))
        for i in order:
            p = pts[i]
            x, y, kind, left = float(p[0]), float(p[1]), str(p[2]), bool(p[3])
            side_blink = raw.get("blink_left" if left else "blink_right", True)
            prog = progress if (raw.get("blink_enabled", True) and side_blink) else 0.0
            drop = prog * gaps.get(left, 0.0)
            alpha = 1.0
            if kind == "eyelid":
                y += drop
            elif kind == "eyebrow":
                dip = float(raw.get("left_eyebrow_dip" if left else "right_eyebrow_dip", 4.0) or 4.0)
                y += dip * prog
            elif kind in ("stem", "mid_bar", "bottom_bar"):
                edge = lid_bottom[left] + drop
                if prog > 0.01 and y < edge:
                    alpha = max(0.0, 1.0 - min(1.0, (drop / max(1.0, gaps.get(left, 1.0))) * 2.2))
            r = 4.0
            c = tuple(int(v * alpha) for v in colors.get(kind, (168, 85, 247)))
            d.rounded_rectangle((x - r, y - r, x + r, y + r), radius=1.4, fill=c)
        return img

    for gender in GENDERS:
        rows = [(name, raw) for (g, name), (_p, raw) in sorted(data.items()) if g == gender]
        cols = 4
        cell_w, cell_h = 300, 200
        sheet = Image.new("RGB", (cols * cell_w, math.ceil(len(rows) / cols) * cell_h), (0, 0, 0))
        for idx, (name, raw) in enumerate(rows):
            states = [draw_expression(raw, 0.0).resize((100, 67)),
                      draw_expression(raw, 0.5).resize((100, 67)),
                      draw_expression(raw, 1.0).resize((100, 67))]
            cx = (idx % cols) * cell_w
            cy = (idx // cols) * cell_h
            for k, im in enumerate(states):
                sheet.paste(im, (cx + 5 + k * 97, cy + 28))
            label = ImageDraw.Draw(sheet)
            label.text((cx + 6, cy + 8), f"{gender}: {name}", fill=(230, 230, 255))
        sheet.save(out_dir / f"{gender.replace(' ', '_')}_preview.png")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--fix", action="store_true")
    ap.add_argument("--preview-dir", default="")
    args = ap.parse_args()
    data = load_all()
    before = audit(data)
    print("BEFORE")
    print(json.dumps(before, indent=2))
    if args.fix:
        result = fix(data)
        print("FIXED", json.dumps(result))
        data = load_all()
        after = audit(data)
        print("AFTER")
        print(json.dumps(after, indent=2))
    mism = binary_mismatches(data)
    if mism is not None:
        print("BINARY_MISMATCHES", len(mism))
        for item in mism[:20]:
            print(" ", item)
    if args.preview_dir:
        render_previews(data, Path(args.preview_dir))
        print("PREVIEWS_WRITTEN", args.preview_dir)


if __name__ == "__main__":
    main()
