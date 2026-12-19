"""Turn Kaggle's accelerator-quota JSON into something a human can read."""

from __future__ import annotations

import re
from typing import Any, Iterator


def _walk(node: Any, prefix: str = "") -> Iterator[tuple[str, Any]]:
    if isinstance(node, dict):
        for key, value in node.items():
            path = f"{prefix}.{key}" if prefix else str(key)
            yield from _walk(value, path)
    elif isinstance(node, list):
        for index, value in enumerate(node):
            yield from _walk(value, f"{prefix}[{index}]")
    else:
        yield prefix, node


def _number(value: Any) -> float | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        return float(value)
    if isinstance(value, str):
        text = value.strip().replace(",", "")
        if text.lower().endswith("s"):
            text = text[:-1]
        try:
            return float(text)
        except ValueError:
            return None
    return None


def _human(path: str) -> str:
    leaf = path.split(".")[-1]
    leaf = re.sub(r"\[\d+\]", "", leaf)
    leaf = re.sub(r"(?<!^)(?=[A-Z])", " ", leaf).replace("_", " ")
    return leaf.strip().title()


def summarize(data: Any) -> dict:
    rows = list(_walk(data))
    out: dict[str, Any] = {
        "gpu": {"used": None, "total": None, "remaining": None},
        "tpu": {"used": None, "total": None, "remaining": None},
        "rows": [],
    }

    for kind in ("gpu", "tpu"):
        total = used = remaining = None
        for path, value in rows:
            lowered = path.lower()
            leaf = lowered.rsplit(".", 1)[-1]
            number = _number(value)
            if number is None or kind not in lowered:
                continue
            if "used" in leaf or "consumed" in leaf:
                used = number if used is None else used
            elif "remaining" in leaf or "left" in leaf:
                remaining = number if remaining is None else remaining
            elif leaf == "quota" or (
                "minimum" not in leaf
                and any(word in leaf for word in ("limit", "total", "allowed"))
            ):
                total = number

        if total is None and used is not None and remaining is not None:
            total = used + remaining

        biggest = max([item for item in (total, used, remaining) if item is not None] or [0])
        if biggest > 1000:  # Kaggle usually reports seconds
            if total is not None:
                total /= 3600
            if used is not None:
                used /= 3600
            if remaining is not None:
                remaining /= 3600

        out[kind] = {"used": used, "total": total, "remaining": remaining}

    interesting = []
    for path, value in rows:
        lowered = path.lower()
        if any(word in lowered for word in ("gpu", "tpu", "quota", "accelerator")):
            interesting.append((_human(path), str(value)))
    out["rows"] = interesting[:20]
    out["raw"] = data
    return out
