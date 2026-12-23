"""Multi-provider Illume image generation + local artwork gallery.

Ported from Android ``ai/MultiImagineClient.kt``:
- Pollinations (free, optional key; auto fallback to AI Horde / open model)
- AI Horde (free keyless community cluster)
- HuggingFace Inference Router (BYOK)
- OpenAI Images (BYOK)
- Custom OpenAI-compatible /images/generations endpoint
- Kaggle GPU is handled by the existing ``cellium.services.kaggle_image`` backend.
"""

from __future__ import annotations

import base64
import io
import json
import os
import shutil
import time
import uuid
from pathlib import Path
from typing import Callable

import requests
from PIL import Image

from cellium.core.utils import _DATA_ROOT, F_SETTINGS, load_json, save_json

F_ILLUME = _DATA_ROOT / "cerebrium_illume.json"
GALLERY_DIR = _DATA_ROOT / "illume_gallery"
UA = "Cel.Cellium-PC/2612.19.0"

PROVIDERS = [
    {
        "id": "aihorde",
        "label": "AI Horde (Free · Keyless)",
        "requires_key": False,
        "models": [
            "Auto (Fastest)", "Deliberate", "ICBINP - I Can't Believe It's Not Photography",
            "Realistic Vision", "Nova Anime XL", "AlbedoBase XL (SDXL)", "AIO Pixel Art",
        ],
    },
    {
        "id": "pollinations",
        "label": "Pollinations (Key / Free)",
        "requires_key": False,
        "models": ["flux", "turbo", "sana"],
    },
    {
        "id": "kaggle",
        "label": "Kaggle GPU (Free 30h/wk)",
        "requires_key": True,
        "models": [
            "stabilityai/sdxl-turbo", "black-forest-labs/FLUX.1-schnell",
            "stabilityai/stable-diffusion-xl-base-1.0",
        ],
    },
    {
        "id": "huggingface",
        "label": "HuggingFace (BYOK)",
        "requires_key": True,
        "models": ["black-forest-labs/FLUX.1-schnell", "stabilityai/stable-diffusion-xl-base-1.0"],
    },
    {
        "id": "openai",
        "label": "OpenAI Images (BYOK)",
        "requires_key": True,
        "models": ["gpt-image-1", "dall-e-3"],
    },
    {
        "id": "custom",
        "label": "Custom Endpoint",
        "requires_key": False,
        "models": ["flux"],
    },
]

SIZE_PRESETS = ("1024x1024 (1:1)", "1024x576 (16:9)", "576x1024 (9:16)", "960x720 (4:3)", "720x960 (3:4)")
QUICK_STYLES = [
    ("Anime", "anime style, vibrant colors, detailed illustration, clean linework"),
    ("Retro Cel", "retro cel animation style, 90s anime aesthetic, film grain"),
    ("Chibi", "chibi style, cute big eyes, soft shading, adorable"),
    ("Dark Fantasy", "dark fantasy, dramatic lighting, moody atmosphere, intricate details"),
    ("Cyberpunk", "cyberpunk, neon lights, futuristic city, high detail"),
    ("Watercolor", "watercolor painting, soft washes, paper texture, artistic"),
]


def provider_by_id(provider_id: str) -> dict:
    pid = str(provider_id or "pollinations").lower()
    for item in PROVIDERS:
        if item["id"] == pid:
            return item
    return PROVIDERS[0]


def parse_size(text: str, default=(1024, 1024)) -> tuple[int, int]:
    try:
        raw = str(text or "").split(" (")[0].lower().replace("×", "x")
        w, h = raw.split("x", 1)
        return max(64, min(2048, int(w))), max(64, min(2048, int(h)))
    except Exception:
        return default


def _combined_prompt(prompt: str, negative: str) -> str:
    p = str(prompt or "").strip()
    neg = str(negative or "").strip()
    if neg:
        p += f". Avoid: {neg}"
    return p


def _save_image_bytes(data: bytes, prefix: str = "illume") -> Path:
    if not data:
        raise RuntimeError("The provider returned an empty image.")
    GALLERY_DIR.mkdir(parents=True, exist_ok=True)
    try:
        img = Image.open(io.BytesIO(data))
        img.load()
        if img.mode not in ("RGB", "RGBA"):
            img = img.convert("RGB")
        dest = GALLERY_DIR / f"{prefix}_{int(time.time() * 1000)}_{uuid.uuid4().hex[:6]}.png"
        img.save(dest, "PNG")
        return dest
    except Exception as exc:
        raise RuntimeError(f"The provider returned an invalid image: {exc}") from exc


def _download(url: str, timeout: int = 90) -> bytes:
    resp = requests.get(url, headers={"User-Agent": UA}, timeout=timeout)
    if resp.status_code != 200:
        raise RuntimeError(f"Image download HTTP {resp.status_code}")
    return resp.content


def _pollinations(
    prompt: str,
    negative: str,
    width: int,
    height: int,
    seed: int,
    model: str,
    api_key: str = "",
    on_status: Callable[[str], None] | None = None,
) -> bytes:
    full = _combined_prompt(prompt, negative)
    candidates = []
    want = (model or "flux").strip()
    for candidate in (want, "flux", "sana"):
        if candidate and candidate.lower() not in [c.lower() for c in candidates]:
            candidates.append(candidate)
    last_error = ""
    headers = {"User-Agent": UA}
    for candidate in candidates:
        if on_status:
            on_status(f"Generating via Pollinations ({candidate})…")
        if api_key:
            base = "https://gen.pollinations.ai/image/" + requests.utils.quote(full, safe="")
            hdrs = dict(headers)
            hdrs["Authorization"] = f"Bearer {api_key}"
        else:
            base = "https://image.pollinations.ai/prompt/" + requests.utils.quote(full, safe="")
            hdrs = headers
        params = {"width": width, "height": height, "seed": seed, "model": candidate, "nologo": "true"}
        try:
            resp = requests.get(base, params=params, headers=hdrs, timeout=120)
            if resp.status_code == 200 and resp.content:
                return resp.content
            last_error = f"HTTP {resp.status_code}"
            if resp.status_code == 402:
                continue
        except Exception as exc:
            last_error = str(exc)
    raise RuntimeError(f"Pollinations failed ({last_error or 'no response'}).")


def _aihorde(
    prompt: str,
    negative: str,
    width: int,
    height: int,
    model: str = "Auto (Fastest)",
    on_status: Callable[[str], None] | None = None,
    max_wait: int = 150,
) -> bytes:
    models = [] if not model or model.lower().startswith("auto") else [model]
    payload = {
        "prompt": _combined_prompt(prompt, negative),
        "params": {"width": width, "height": height, "steps": 25, "cfg_scale": 7.0, "sampler_name": "k_euler"},
        "models": models,
        "nsfw": False,
        "censor_nsfw": True,
        "trusted_workers": False,
        "r2": True,
    }
    if on_status:
        on_status("Submitting to AI Horde (free community cluster)…")
    resp = requests.post(
        "https://aihorde.net/api/v2/generate/async",
        headers={"apikey": "0000000000", "Content-Type": "application/json", "User-Agent": UA},
        json=payload,
        timeout=40,
    )
    if resp.status_code not in (200, 202):
        raise RuntimeError(f"AI Horde HTTP {resp.status_code}: {resp.text[:240]}")
    job_id = (resp.json() or {}).get("id")
    if not job_id:
        raise RuntimeError("AI Horde returned no job id.")
    deadline = time.time() + max_wait
    while time.time() < deadline:
        time.sleep(3 if on_status else 1)
        chk = requests.get(
            f"https://aihorde.net/api/v2/generate/check/{job_id}",
            headers={"apikey": "0000000000", "User-Agent": UA},
            timeout=25,
        )
        data = chk.json() if chk.status_code == 200 else {}
        if on_status and data.get("queue_position") is not None:
            on_status(f"AI Horde queue #{data.get('queue_position')} …")
        if data.get("faulted"):
            raise RuntimeError("AI Horde could not generate this image.")
        if data.get("done"):
            status = requests.get(
                f"https://aihorde.net/api/v2/generate/status/{job_id}",
                headers={"apikey": "0000000000", "User-Agent": UA},
                timeout=40,
            )
            gens = (status.json() or {}).get("generations") or []
            if not gens:
                raise RuntimeError("AI Horde finished without an image.")
            img = gens[0].get("img") or ""
            if img.startswith("http"):
                return _download(img)
            try:
                return base64.b64decode(img)
            except Exception as exc:
                raise RuntimeError("AI Horde returned unreadable image data.") from exc
    raise RuntimeError("AI Horde timed out waiting for a worker.")


def _huggingface(prompt: str, negative: str, width: int, height: int, seed: int, model: str, api_key: str) -> bytes:
    if not api_key:
        raise RuntimeError("HuggingFace requires your HF API token.")
    model = (model or "black-forest-labs/FLUX.1-schnell").strip()
    payload = {
        "inputs": _combined_prompt(prompt, negative),
        "parameters": {"width": width, "height": height, "seed": seed},
    }
    resp = requests.post(
        f"https://router.huggingface.co/hf-inference/models/{model}",
        headers={"Authorization": f"Bearer {api_key}", "Content-Type": "application/json", "User-Agent": UA},
        json=payload,
        timeout=180,
    )
    if resp.status_code != 200:
        raise RuntimeError(f"HuggingFace HTTP {resp.status_code}: {resp.text[:300]}")
    return resp.content


def _openai_images(prompt: str, negative: str, width: int, height: int, model: str, api_key: str) -> bytes:
    if not api_key:
        raise RuntimeError("OpenAI Images requires an OpenAI API key.")
    model = (model or "gpt-image-1").strip()
    size = "1024x1024"
    if width > height * 1.2:
        size = "1536x1024" if model.startswith("gpt-image") else "1792x1024"
    elif height > width * 1.2:
        size = "1024x1536" if model.startswith("gpt-image") else "1024x1792"
    payload = {"model": model, "prompt": _combined_prompt(prompt, negative), "n": 1, "size": size}
    resp = requests.post(
        "https://api.openai.com/v1/images/generations",
        headers={"Authorization": f"Bearer {api_key}", "Content-Type": "application/json", "User-Agent": UA},
        json=payload,
        timeout=180,
    )
    if resp.status_code != 200:
        raise RuntimeError(f"OpenAI Images HTTP {resp.status_code}: {resp.text[:300]}")
    data = ((resp.json() or {}).get("data") or [{}])[0]
    if data.get("b64_json"):
        return base64.b64decode(data["b64_json"])
    if data.get("url"):
        return _download(data["url"])
    raise RuntimeError("OpenAI Images returned no image.")


def _custom_endpoint(prompt: str, negative: str, width: int, height: int, seed: int, model: str, api_key: str, base_url: str) -> bytes:
    base = str(base_url or "").strip()
    if not base:
        raise RuntimeError("Set your Custom Image Endpoint URL first.")
    endpoint = base if base.rstrip("/").endswith("/images/generations") else base.rstrip("/") + "/images/generations"
    headers = {"Content-Type": "application/json", "User-Agent": UA}
    if api_key:
        headers["Authorization"] = f"Bearer {api_key}"
    payload = {
        "model": model or "flux",
        "prompt": _combined_prompt(prompt, negative),
        "n": 1,
        "size": f"{width}x{height}",
        "seed": seed,
        "response_format": "b64_json",
    }
    resp = requests.post(endpoint, headers=headers, json=payload, timeout=180)
    if resp.status_code != 200:
        raise RuntimeError(f"Custom endpoint HTTP {resp.status_code}: {resp.text[:300]}")
    data = resp.json() or {}
    item = (data.get("data") or [{}])[0] if isinstance(data, dict) else {}
    if isinstance(item, dict) and item.get("b64_json"):
        return base64.b64decode(item["b64_json"])
    if isinstance(item, dict) and item.get("url"):
        return _download(item["url"])
    raise RuntimeError("Custom endpoint returned no image (expected data[0].b64_json or url).")


def imagine_keys(settings: dict) -> dict:
    keys = settings.get("user_custom_keys") or {}

    def first(*names):
        for name in names:
            val = str(keys.get(name) or settings.get(name) or "").strip()
            if val:
                return val
        return ""

    return {
        "pollinations": first("Pollinations AI (Free · No Key)", "imagine_pollinations_key"),
        "huggingface": first("Huggingface", "Hugging Face", "HuggingFace Router") or str(settings.get("kaggle_hf_token") or ""),
        "openai": str(keys.get("OpenAI") or settings.get("imagine_openai_key") or "").strip(),
        "custom_url": str(settings.get("imagine_custom_url") or ""),
        "custom_key": str(settings.get("imagine_custom_key") or ""),
    }


def generate_remote_image(
    provider: str,
    prompt: str,
    settings: dict,
    *,
    negative: str = "",
    width: int = 1024,
    height: int = 1024,
    seed: int = -1,
    model: str = "",
    on_status: Callable[[str], None] | None = None,
) -> dict:
    """Generate one image via a non-Kaggle provider and save it in the gallery."""
    provider = str(provider or "pollinations").lower()
    seed = int(seed) if int(seed) >= 0 else int(time.time()) % 2_147_483_647
    keys = imagine_keys(settings)
    if provider == "pollinations":
        data = _pollinations(prompt, negative, width, height, seed, model, keys["pollinations"], on_status)
        used_model = model or "flux"
    elif provider == "aihorde":
        data = _aihorde(prompt, negative, width, height, model, on_status)
        used_model = model or "Auto (Fastest)"
    elif provider == "huggingface":
        data = _huggingface(prompt, negative, width, height, seed, model, keys["huggingface"])
        used_model = model
    elif provider == "openai":
        data = _openai_images(prompt, negative, width, height, model, keys["openai"])
        used_model = model or "gpt-image-1"
    elif provider == "custom":
        data = _custom_endpoint(prompt, negative, width, height, seed, model, keys["custom_key"], keys["custom_url"])
        used_model = model or "flux"
    else:
        raise ValueError(f"Unknown Illume provider: {provider}")
    path = _save_image_bytes(data, prefix=provider)
    return {
        "path": str(path),
        "seed": seed,
        "width": width,
        "height": height,
        "provider": provider,
        "model": used_model,
        "prompt": str(prompt or ""),
        "negative": str(negative or ""),
    }


# ---------------------------------------------------------------- gallery store

def generate_kolab_gpu(settings: dict, prompt: str, *, negative: str = "",
                       width: int = 832, height: int = 1216, seed: int = -1,
                       steps: int = 8, guidance: float = 2.0, batch: int = 1) -> list[dict]:
    """Route an Illume job to an active Kolab box's GPU image endpoint.

    Falls back by raising so the caller can use the classic/Kaggle backend.
    """
    image_url = str(settings.get("kolab_image_url") or "").strip().rstrip("/")
    if not image_url:
        raise RuntimeError("No active Kolab image endpoint")
    if not bool(settings.get("kolab_gpu_enabled", True)):
        raise RuntimeError("Kolab GPU routing disabled")
    user = str(settings.get("kolab_bridge_user") or "kolab")
    password = str(settings.get("kolab_bridge_pass") or "")
    payload = {
        "prompt": prompt, "negative": negative, "width": int(width), "height": int(height),
        "seed": int(seed), "steps": max(1, min(20, int(steps))),
        "guidance": float(guidance), "batch": max(1, min(4, int(batch))),
    }
    resp = requests.post(f"{image_url}/imagine", json=payload, auth=(user, password), timeout=420)
    resp.raise_for_status()
    data = resp.json()
    images = data.get("images") or []
    if not images:
        raise RuntimeError("Kolab GPU returned no images")
    GALLERY_DIR.mkdir(parents=True, exist_ok=True)
    results = []
    for idx, b64 in enumerate(images):
        raw = base64.b64decode(b64)
        path = GALLERY_DIR / f"kolab_{int(time.time() * 1000)}_{idx}_{uuid.uuid4().hex[:6]}.png"
        path.write_bytes(raw)
        results.append({
            "path": str(path), "prompt": prompt, "provider": "Kolab GPU",
            "model": "Kolab Box GPU", "seed": (int(seed) + idx) if int(seed) >= 0 else -1,
            "negative": negative, "width": int(width), "height": int(height),
        })
    return results


def load_artworks() -> list[dict]:
    raw = load_json(F_ILLUME, {"artworks": []})
    if isinstance(raw, dict):
        rows = raw.get("artworks") or []
    elif isinstance(raw, list):
        rows = raw
    else:
        rows = []
    out = []
    for item in rows:
        if isinstance(item, dict) and item.get("path"):
            out.append(item)
    return out


def save_artworks(rows: list[dict]) -> None:
    save_json(F_ILLUME, {"version": 1, "artworks": list(rows)})


def add_artwork(path: str, *, prompt: str = "", provider: str = "", model: str = "",
                seed: int = -1, negative: str = "", width: int = 0, height: int = 0,
                extra: dict | None = None) -> dict:
    entry = {
        "id": f"art_{int(time.time() * 1000)}_{uuid.uuid4().hex[:6]}",
        "path": str(path),
        "prompt": str(prompt or ""),
        "provider": str(provider or ""),
        "model": str(model or ""),
        "seed": seed,
        "negative": str(negative or ""),
        "width": int(width or 0),
        "height": int(height or 0),
        "createdAtMs": int(time.time() * 1000),
    }
    if isinstance(extra, dict):
        entry.update(extra)
    rows = load_artworks()
    rows.insert(0, entry)
    save_artworks(rows[:500])
    return entry


def copy_into_gallery(source: str | Path, prefix: str = "kaggle") -> Path:
    src = Path(source)
    if not src.is_file():
        raise FileNotFoundError(str(src))
    GALLERY_DIR.mkdir(parents=True, exist_ok=True)
    dest = GALLERY_DIR / f"{prefix}_{int(time.time() * 1000)}_{uuid.uuid4().hex[:6]}{src.suffix or '.png'}"
    shutil.copy2(src, dest)
    return dest


def delete_artwork(entry_id: str, delete_file: bool = True) -> bool:
    rows = load_artworks()
    kept, removed = [], []
    for row in rows:
        if str(row.get("id")) == str(entry_id):
            removed.append(row)
        else:
            kept.append(row)
    if not removed:
        return False
    save_artworks(kept)
    if delete_file:
        for row in removed:
            path = str(row.get("path") or "")
            if path:
                try:
                    p = Path(path)
                    # Only remove files inside our managed gallery.
                    if p.is_file() and str(p.resolve()).startswith(str(GALLERY_DIR.resolve())):
                        p.unlink()
                except Exception:
                    pass
    return True


def export_provider_keys_hint(settings: dict) -> dict:
    """Small status helper for the Illume page config panel."""
    keys = imagine_keys(settings)
    return {
        "pollinations": bool(keys["pollinations"]),
        "huggingface": bool(keys["huggingface"]),
        "openai": bool(keys["openai"]),
        "custom": bool(keys["custom_url"]),
    }


def describe_size(text: str) -> tuple[int, int]:
    return parse_size(text)
