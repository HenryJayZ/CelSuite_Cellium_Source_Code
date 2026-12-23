#!/usr/bin/env python3
"""Rebuild app/src/main/assets/cel_expressions.bin from Anim/<Gender>/*.json."""
from __future__ import annotations

import argparse
import json
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ANIM = ROOT / "cellium" / "ui" / "avatar" / "Anim"
BINARY = ROOT.parent / "app" / "src" / "main" / "assets" / "cel_expressions.bin"
GENDERS = ("Female", "Male", "Chibi", "Detailed Female", "Detailed Male")
KINDS = (
    "eyelid", "eyebrow", "icon", "stem", "bottom_bar", "mid_bar",
    "exclamation", "blush", "tear", "perm_blush", "cartoon_sweat", "dust",
)
KIND_INDEX = {k: i for i, k in enumerate(KINDS)}


def build():
    entries = []
    for g_idx, gender in enumerate(GENDERS):
        for path in sorted((ANIM / gender).glob("*.json")):
            raw = json.loads(path.read_text(encoding="utf-8"))
            entries.append((g_idx, path.stem, raw))
    out = bytearray()
    out += b"CEL1"
    out += struct.pack(">i", len(entries))
    for g_idx, name, raw in entries:
        name_b = name.encode("utf-8")
        flags = 0
        if raw.get("blink_enabled", True):
            flags |= 1
        if raw.get("blink_left", True):
            flags |= 2
        if raw.get("blink_right", True):
            flags |= 4
        pts = raw.get("points", [])
        out += struct.pack(">BBH", g_idx, flags, len(name_b))
        out += name_b
        out += struct.pack(
            ">fffffH",
            float(raw.get("left_depth", 55.0)),
            float(raw.get("right_depth", 55.0)),
            float(raw.get("left_eyebrow_dip", 4.0)),
            float(raw.get("right_eyebrow_dip", 4.0)),
            float(raw.get("fade_opacity", 0.0)),
            len(pts),
        )
        for p in pts:
            x = max(-32768, min(32767, int(round(float(p[0]) * 10.0))))
            y = max(-32768, min(32767, int(round(float(p[1]) * 10.0))))
            kind = str(p[2])
            if kind not in KIND_INDEX:
                raise SystemExit(f"{gender}/{name}: unknown kind {kind!r}")
            ks = KIND_INDEX[kind] | (0x80 if bool(p[3]) else 0)
            out += struct.pack(">hhB", x, y, ks)
    return bytes(out), len(entries)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=str(BINARY))
    args = ap.parse_args()
    blob, count = build()
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(blob)
    print(f"PACKED {count} expressions -> {out} ({len(blob)} bytes)")


if __name__ == "__main__":
    main()
